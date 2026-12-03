/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.appicon

import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.morphe.patcher.patch.ImageSize
import app.morphe.patcher.patch.Patch
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.colorOption
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.imageOption
import app.morphe.patcher.patch.listDecodableFiles
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.morphe.util.asSequence
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import java.util.logging.Logger

// The resources the adaptive icon is built from. They are added by this patch, so they cannot
// collide with a resource of the app.
private const val ICON_IMAGE = "piko_app_icon_image"
private const val ICON_FOREGROUND = "piko_app_icon_foreground"
private const val ICON_BACKGROUND = "piko_app_icon_background"

private const val RECOMMENDED_ICON_SIZE = 432
private const val LARGEST_ICON_SIZE = 4096

private const val DEFAULT_BACKGROUND_COLOR = "#FFFFFFFF"
private const val LAUNCHER_CATEGORY = "android.intent.category.LAUNCHER"

private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
private val COLOR = Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")

// Only these hold an icon. A resource of any other type cannot be shown as an app icon.
private val ICON_RESOURCE_TYPES = setOf("mipmap", "drawable")

// The attributes that name the icon of an element. The round icon is replaced as well, because
// some launchers show it instead of the icon.
private val ICON_ATTRIBUTES = listOf("android:icon", "android:roundIcon")

// Must be named in the 'app.morphe' namespace, otherwise the log is not published.
private val logger = Logger.getLogger(Patch::class.java.name)

/** An image of a PNG file. */
private class AppIconImage(val width: Int, val bytes: ByteArray)

/** A resource reference such as `@mipmap/ic_instagram_launcher`, of a type and a name. */
private data class IconReference(val type: String, val name: String)

@Suppress("unused")
val customAppIconPatch =
    patch(
        name = "Custom app icon",
        description = "Replaces the Instagram app icon with an image of your own.",
        default = false,
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)

        val appIcon by imageOption(
            key = "appIcon",
            title = "App icon image",
            description = """
                A square PNG image to use as the app icon, 432x432 pixels is recommended.

                The image replaces the icon of Instagram everywhere it is shown: the launcher,
                the app list of the system settings and the app info screen.
            """.trimIndent(),
            required = true,
            allowedExtensions = listOf("png"),
            recommendedSize = ImageSize(RECOMMENDED_ICON_SIZE, RECOMMENDED_ICON_SIZE),
        ) { value ->
            // The reason is logged, as a failed option validation does not say what is wrong.
            value == null || loadIconOrNull(value) != null
        }

        val backgroundColor by colorOption(
            key = "backgroundColor",
            default = DEFAULT_BACKGROUND_COLOR,
            title = "Icon background color",
            description =
                "The color behind the image. It shows where the image is transparent, and where " +
                    "a launcher that masks the icon into a shape shows more than the image.",
        ) { value -> value == null || value.isBlank() || value.matches(COLOR) }

        execute {
            val icon = appIcon?.let(::loadIcon) ?: throw PatchException("No app icon image was chosen")
            val background = backgroundColor.toColor()

            // The layers of the adaptive icon, written before the icon itself so that everything
            // it references exists when the resources are encoded.
            writeResource("res/drawable-xxxhdpi/$ICON_IMAGE.png", icon.bytes)
            writeResource("res/drawable/$ICON_FOREGROUND.xml", iconForegroundXml())
            writeResource("res/drawable/$ICON_BACKGROUND.xml", iconBackgroundXml(background))

            // The icon resources are replaced where they are, so everything that points at them
            // shows the new icon: the manifest, the app shortcuts and the splash screen.
            val references = launcherIconReferences()
            if (references.isEmpty()) {
                throw PatchException("Could not find the app icon in AndroidManifest.xml")
            }

            references.forEach { reference ->
                val iconXmls = listDecodableFiles("res/${reference.type}*/${reference.name}.xml")

                if (iconXmls.isEmpty()) {
                    // The icon has no adaptive icon yet. The raster images it may have are kept
                    // for Android 7 and older, which an adaptive icon would not show there.
                    writeResource(
                        "res/${reference.type}-anydpi-v26/${reference.name}.xml",
                        adaptiveIconXml(),
                    )
                } else {
                    // Every configuration is replaced, or the one left behind would still be
                    // shown, as Android prefers the icon of the newest version it knows.
                    iconXmls.forEach { path -> writeResource(path, adaptiveIconXml()) }
                }
            }
        }
    }

private fun launcherIconReferences(): List<IconReference> =
    document("AndroidManifest.xml").use(::iconReferences)

/**
 * The icon resources of the application itself and of every activity that can be launched from
 * a launcher, as a type and a name, or nothing if the manifest names none.
 */
private fun iconReferences(manifest: Document): List<IconReference> {
    val references = linkedSetOf<IconReference>()
    val application = manifest.getElementsByTagName("application").item(0) as? Element ?: return emptyList()

    sequenceOf(application)
        .plus(
            application.childNodes.asSequence()
                .filter { it.nodeType == Node.ELEMENT_NODE }
                .map { it as Element }
                .filter { it.tagName == "activity" || it.tagName == "activity-alias" }
                .filter { it.hasLauncherIntent() },
        )
        .forEach { element ->
            ICON_ATTRIBUTES.forEach { attribute ->
                element.getAttribute(attribute).toIconReference()?.let(references::add)
            }
        }

    return references.toList()
}

/** If the element is launched from a launcher, as a long press menu or the app drawer. */
private fun Element.hasLauncherIntent(): Boolean =
    childNodes.asSequence()
        .filter { it.nodeType == Node.ELEMENT_NODE }
        .map { it as Element }
        .filter { it.tagName == "intent-filter" }
        .any { intentFilter ->
            intentFilter.childNodes.asSequence()
                .filter { it.nodeType == Node.ELEMENT_NODE }
                .map { it as Element }
                .any {
                    it.tagName == "category" && it.getAttribute("android:name") == LAUNCHER_CATEGORY
                }
        }

/**
 * A resource reference such as `@mipmap/ic_instagram_launcher`, or null for anything that is not
 * an icon of the app itself, such as a literal or a framework resource like `@android:mipmap/x`.
 */
private fun String.toIconReference(): IconReference? {
    if (!startsWith("@")) return null

    val reference = substring(1)
    if (reference.contains(':')) return null

    val separator = reference.indexOf('/')
    if (separator <= 0 || separator == reference.lastIndex) return null

    val type = reference.substring(0, separator)
    if (type !in ICON_RESOURCE_TYPES) return null

    val name = reference.substring(separator + 1)
    if (!name.all { it.isLetterOrDigit() || it == '_' || it == '.' }) return null

    return IconReference(type, name)
}

/** The image of the app icon, or null if there is none or it cannot be used as an icon. */
private fun loadIconOrNull(path: String) =
    try {
        loadIcon(path)
    } catch (exception: PatchException) {
        logger.warning(exception.message)
        null
    }

private fun loadIcon(path: String): AppIconImage {
    val file = File(path)
    if (!file.isFile) throw PatchException("The app icon image does not exist: $path")

    val bytes = file.readBytes()
    if (bytes.size < 24 || !bytes.copyOfRange(0, 8).contentEquals(PNG_SIGNATURE)) {
        throw PatchException("The app icon image is not a PNG image: ${file.name}")
    }

    // The signature is followed by the IHDR chunk, which starts with the width and the height.
    fun int(offset: Int) = (0 until 4).fold(0) { value, i -> (value shl 8) or (bytes[offset + i].toInt() and 0xFF) }

    val width = int(16)
    val height = int(20)
    if (width <= 0 || height <= 0) throw PatchException("The app icon image has no size: ${file.name}")

    // The image is stretched over a square area, so a different shape would be distorted.
    if (width != height) throw PatchException("The app icon image must be square, found ${width}x$height: ${file.name}")

    if (width > LARGEST_ICON_SIZE) {
        logger.warning("The app icon image is larger than needed: ${width}x$height, $path")
    } else if (width < RECOMMENDED_ICON_SIZE) {
        logger.warning("The app icon image is smaller than recommended: ${width}x$height, $path")
    }

    return AppIconImage(width, bytes)
}

/** The color of the option, or the default when it is empty. */
private fun String?.toColor(): String {
    val color = this?.trim().orEmpty()
    if (color.isEmpty()) return DEFAULT_BACKGROUND_COLOR
    return if (color.startsWith("#")) color else "#$color"
}

private fun writeResource(path: String, contents: ByteArray) {
    // Added without decoding what it replaces, if the APK has a file there.
    val file = resourceFile(path, false)
    file.parentFile?.mkdirs()
    file.writeBytes(contents)
}

private fun writeResource(path: String, contents: String) = writeResource(path, contents.toByteArray(Charsets.UTF_8))

private fun adaptiveIconXml() = """
    <?xml version="1.0" encoding="utf-8"?>
    <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
        <background android:drawable="@drawable/$ICON_BACKGROUND"/>
        <foreground android:drawable="@drawable/$ICON_FOREGROUND"/>
    </adaptive-icon>
""".trimIndent()

// The canvas of an adaptive icon is 108dp and the launcher masks the central 72dp of it. The image
// is drawn over the whole canvas, the way a 432x432 foreground of a stock adaptive icon is, so it is
// centred and its own transparent margin ends up outside the masked area. Drawing it inside the
// masked area instead would show that margin as a band of the background colour.
private fun iconForegroundXml() = """
    <?xml version="1.0" encoding="utf-8"?>
    <bitmap xmlns:android="http://schemas.android.com/apk/res/android"
        android:filter="true"
        android:gravity="fill"
        android:src="@drawable/$ICON_IMAGE"/>
""".trimIndent()

private fun iconBackgroundXml(color: String) = """
    <?xml version="1.0" encoding="utf-8"?>
    <shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
        <solid android:color="$color"/>
    </shape>
""".trimIndent()
