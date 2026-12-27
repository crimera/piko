/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.appicon

import app.crimera.patches.instagram.misc.extension.hooks.instagramInitHook
import app.crimera.patches.instagram.misc.settings.IgFragmentActivityOnCreate
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.imageOption
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.patch.stringOption
import app.morphe.patcher.string
import app.morphe.patcher.util.registersUsed
import app.morphe.util.asSequence
import app.morphe.util.indexOfFirstInstructionOrThrow
import com.android.tools.smali.dexlib2.Opcode
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File

private const val STOCK_LAUNCHER = "com.instagram.android.activity.MainTabActivity"
private const val PIKO_LAUNCHER = "app.morphe.extension.instagram.launcher."
private const val ICON_LAUNCH_ACTIVITY = "app.morphe.extension.instagram.patches.customise.appicon.AppIconLauncherActivity"
private const val STOCK_CATEGORY = "app.morphe.extension.instagram.category.STOCK_ICON"
private const val LAUNCHER_CATEGORY = "android.intent.category.LAUNCHER"
private const val EXTENSION = "Lapp/morphe/extension/instagram/patches/customise/appicon/AppIcons;"
private const val PM = "Landroid/content/pm/PackageManager;"
private const val COMPONENT_STATE_ARGS = "Landroid/content/ComponentName;II"

private object ComponentDefaultsFingerprint : Fingerprint(
    returnType = "I",
    filters = listOf(
        methodCall(smali = "$PM->setComponentEnabledSetting($COMPONENT_STATE_ARGS)V"),
        string("default-state"),
        string("cmp_manager.persist_state"),
    ),
)

private object DeferredComponentWriteFingerprint : Fingerprint(
    returnType = "L",
    parameters = listOf("L", "Ljava/lang/String;", "Ljava/lang/reflect/Method;", "[Ljava/lang/Object;"),
    filters = listOf(
        string("setComponentEnabledSetting"),
        string("createNotificationChannelGroups"),
        string("createNotificationChannels"),
        methodCall(smali = "Landroid/os/Handler;->post(Ljava/lang/Runnable;)Z"),
    ),
)

private object AppUpgradeReceiverFingerprint : Fingerprint(
    definingClass = "Lcom/instagram/push/InstagramAppUpgradeEventReceiver;",
    name = "onReceive",
    parameters = listOf("Landroid/content/Context;", "Landroid/content/Intent;"),
    returnType = "V",
)

@Suppress("unused")
val changeAppIconPatch = patch(
    name = "Change app icon",
    description = "Adds an option in Piko settings to change the home screen icon.\n" +
        "To use your own image, select it when patching",
    default = true,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)
    dependsOn(settingsPatch)

    val icons = mapOf(
        "Automatic" to "automatic",
        "Original" to "original",
        "Felipe" to "felipe",
        "Fire" to "flame",
        "Floral" to "floral",
        "Haruko" to "haruko",
        "Humberto" to "humberto",
        "K-pop" to "kpop",
        "Metal" to "metal",
        "Neon" to "neon",
        "Ricky" to "ricky",
        "Slime" to "slime",
        "Throwback" to "throwback",
        "Uzo" to "uzo",
        "Zipeng" to "zipeng",
        "Custom" to "custom",
    )
    val appIcon by stringOption(
        key = "appIcon",
        default = "automatic",
        values = icons,
        title = "App icon",
        description = "The icon shown on the APK, in Android settings, and initially on your home screen.\n" +
            "Automatic uses your custom image if provided, or the original Instagram icon.\n" +
            "Only the home screen icon can be changed later in Piko settings",
    ) { it == null || it in icons.values }

    val customIcon by imageOption(
        key = "customIcon",
        title = "Custom icon",
        description = "Select a PNG, JPEG, or WebP image to add to the icon choices in Piko settings",
        allowedExtensions = listOf("png", "jpg", "jpeg", "webp"),
    )

    execute {
        val preset = appIcon?.takeUnless { it == "automatic" }
        val image = customIcon?.takeIf { it.isNotBlank() }?.let(::File)
        require(preset != "custom" || image != null) { "Select an image in Custom icon to use the Custom app icon" }
        val imageHash = image?.let { writeCustomIcon(it) { path -> resourceFile(path, copy = false) } }
        document("AndroidManifest.xml").use { addIconLaunchers(it, preset, imageHash) }
        instagramInitHook.fingerprint.method.apply {
            addInstruction(
                indexOfFirstInstructionOrThrow(Opcode.INVOKE_SUPER) + 1,
                "invoke-static/range {p0 .. p0}, $EXTENSION->initialize(Landroid/app/Application;)V",
            )
        }
        // A package replacement can start Instagram in the background without creating an activity.
        for (entry in listOf(IgFragmentActivityOnCreate, AppUpgradeReceiverFingerprint)) {
            entry.method.addInstruction(0, "invoke-static {}, $EXTENSION->onAppReady()V")
        }
        val defaults = ComponentDefaultsFingerprint.match()
        val setState = defaults.instructionMatches.first()
        val registers = setState.instruction.registersUsed
        check(registers.size == 4)
        defaults.method.replaceInstruction(
            setState.index,
            "invoke-static {${registers.joinToString { "v$it" }}}, $EXTENSION->setInstagramComponentState($PM$COMPONENT_STATE_ARGS)V",
        )
        // Returning null lets Android finish enabling the new launcher before ShortcutManager checks its owner.
        val deferred = DeferredComponentWriteFingerprint.match()
        deferred.method.addInstructions(
            deferred.instructionMatches.last().index,
            """
                invoke-static/range {p3 .. p4}, $EXTENSION->isLauncherStateWrite(Ljava/lang/reflect/Method;[Ljava/lang/Object;)Z
                move-result t0
                if-eqz t0, :defer
                const/4 t0, 0x0
                return-object t0
                :defer
                nop
            """.trimIndent(),
        )
        enableSettings("changeAppIcon")
    }
}

internal fun addIconLaunchers(manifest: Document, preset: String?, imageHash: String?) {
    val aliases = manifest.getElementsByTagName("activity-alias").asSequence().map { it as Element }.toList()
    val original = aliases.single { it.getAttribute("android:name") == STOCK_LAUNCHER }
    val application = original.parentNode as Element
    val sources = aliases.filter {
        it === original || it.getAttribute("android:name").startsWith("$STOCK_LAUNCHER.")
    }
    // Android resolves alias targets in declaration order. Keep the short-lived launcher in its own task.
    application.insertBefore(manifest.createElement("activity").apply {
        setAttribute("android:name", ICON_LAUNCH_ACTIVITY)
        setAttribute("android:exported", "false")
        setAttribute("android:taskAffinity", "")
        setAttribute("android:noHistory", "true")
        setAttribute("android:excludeFromRecents", "true")
        // Match InstagramMainActivity so Android shows its splash starting window as soon as the icon is tapped.
        // A translucent theme gets no starting window, so a cold start looks unresponsive until the main activity opens.
        // Instagram can substitute its splash activity during startup. It inherits this theme and must be able to resume.
        setAttribute("android:theme", "@style/Base.Theme.Launcher")
    }, sources.first())
    val launchers = sources.associate { source ->
        val stockName = source.getAttribute("android:name")
        val key = if (source === original) "original" else stockName.removePrefix("$STOCK_LAUNCHER.")
        val categories = source.getElementsByTagName("category").asSequence().map { it as Element }
        val launcherCategory = categories.single { it.getAttribute("android:name") == LAUNCHER_CATEGORY }
        val launcherFilter = launcherCategory.parentNode as Element
        val launcher = source.cloneNode(false) as Element
        launcher.setAttribute("android:name", PIKO_LAUNCHER + key)
        launcher.setAttribute("android:targetActivity", ICON_LAUNCH_ACTIVITY)
        launcher.appendChild(launcherFilter.cloneNode(true))
        source.getElementsByTagName("meta-data").asSequence().map { it as Element }
            .singleOrNull { it.getAttribute("android:name") == "android.app.shortcuts" }
            ?.let { launcher.appendChild(it.cloneNode(true)) }
        application.appendChild(launcher)

        // Instagram still manages its own components for deep links and account-specific icons.
        // Only the home-screen entry is separate, so its startup repair cannot undo a Piko choice.
        launcherCategory.setAttribute("android:name", STOCK_CATEGORY)
        key to launcher
    }

    // Android preserves alias overrides across updates, so "original" stays the manifest default.
    // It shows the icon chosen at patch time. "stock" keeps Instagram's original artwork.
    val initial = launchers.getValue("original")
    fun addChoice(name: String) = (initial.cloneNode(true) as Element).apply {
        setAttribute("android:name", PIKO_LAUNCHER + name)
        setAttribute("android:enabled", "false")
        application.appendChild(this)
    }
    val stock = addChoice("stock").apply {
        val icon = application.getAttribute("android:icon")
        setLauncherIcon(icon, application.getAttribute("android:roundIcon").ifEmpty { icon })
    }
    val custom = addChoice("custom")
    fun addMetadata(key: String, value: String) {
        custom.appendChild(manifest.createElement("meta-data").apply {
            setAttribute("android:name", key)
            setAttribute("android:value", value)
        })
    }
    if (imageHash != null) {
        custom.setLauncherIcon("@mipmap/piko_custom_app_icon")
        addMetadata("piko_custom_icon_hash", "sha256:$imageHash")
    }
    val selected = when (preset) {
        null -> if (imageHash == null) stock else custom
        "original" -> stock
        "custom" -> custom
        else -> launchers.getValue(preset)
    }
    if (preset != null) addMetadata("piko_patched_app_icon", selected.getAttribute("android:name"))
    val icon = selected.getAttribute("android:icon")
    val round = selected.getAttribute("android:roundIcon").ifEmpty { icon }
    application.setLauncherIcon(icon, round)
    initial.setLauncherIcon(icon, round)
}

private fun Element.setLauncherIcon(icon: String, round: String = icon) {
    setAttribute("android:icon", icon)
    setAttribute("android:roundIcon", round)
}
