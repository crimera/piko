/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.theme

import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.packageMetadata
import app.morphe.patcher.patch.resourceFile
import app.morphe.util.findElementByAttributeValueOrThrow
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.FileWriter
import java.nio.file.Files

private const val STOCK_PRISM_OVERFLOW_STAMP_BACKGROUND =
    "piko_stock_prism_overflow_stamp_background"
private const val STOCK_LEGACY_OVERFLOW_STAMP_BACKGROUND =
    "piko_stock_legacy_overflow_stamp_background"
private const val CREATION_BUTTON_BACKGROUND =
    "piko_creation_button_background"
private const val STOCK_CREATION_BUTTON_BACKGROUND = "#ff191c1f"
private const val STOCK_CLIPS_COMPOSER_BACKGROUND =
    "piko_stock_clips_composer_background"
private const val STOCK_CLIPS_COMPOSER_BACKGROUND_COLOR = "#ff25292e"
private const val STORY_LOADING_BACKGROUND = "piko_story_loading_background"
private const val STOCK_STORY_LOADING_BACKGROUND = "#ff25292e"
// Instagram inlines or drops these aliases in some releases.
private val optionalStockColors = setOf(
    "baseline_neutral_10_with_surface_tint_dark_alpha_14",
    "abc_decor_view_status_guard_light",
    "igds_primary_background",
)

internal data class Api31BaseSnapshot(
    val dayColors: Map<String, String>,
    val nightColors: Map<String, String>,
)

private val onMediaChromeAttrs =
    setOf(
        "igds_color_primary_text_on_media",
        "igds_color_icon_on_media",
        "igds_color_primary_button_on_media",
        "muteIconPrimaryColor",
    )

private val onMediaAttrsPointingAtGuardLight =
    setOf(
        "sc_primary_icon_on_media",
        "sc_primary_text_on_media",
        "sc_always_white",
    )

// Instagram 456 shares CardView white between these previously themed surfaces and foregrounds.
private val themedWhiteSurfaceAttrs =
    setOf(
        "colorSurface",
        "igds_color_bio_pill_active_background",
        "igds_color_clips_tab_inverted_background",
        "igds_color_cta_banner_background",
        "igds_color_elevated_background",
        "igds_color_elevated_background_intent_card",
        "igds_color_meta_ai_card_background",
        "igds_color_pill_active_background",
        "igds_color_primary_background",
        "igds_color_prism_card_background",
        "igds_color_prism_pill_active_background",
        "igds_color_sticker_background",
        "sc_card_background",
        "sc_popover_background",
        "sc_surface_background",
    )

private val amoledDayOverrides =
    mapOf(
        PRISM_BLACK to "#ff000000",
    )

private val amoledNightOverrides =
    mapOf(
        "igds_secondary_background" to "@color/bds_black",
        "igds_elevated_background" to "@color/bds_black",
        "ig_splash_screen_background" to "@color/bds_black",
        "main_activity_splash_background" to "@color/bds_black",
        "basel_splash_screen_background" to "@color/bds_black",
        PRISM_BLACK to "#ff000000",
    )

private val stockLightOverflowStampBackgrounds =
    mapOf(
        "@color/igds_prism_gray_01" to
            (STOCK_PRISM_OVERFLOW_STAMP_BACKGROUND to "#fff3f5f7"),
        "@color/bds_grey_1" to
            (STOCK_LEGACY_OVERFLOW_STAMP_BACKGROUND to "#ffefefef"),
    )

private val materialYouLightColorMappings =
    mapOf(
        STORY_LOADING_BACKGROUND to STOCK_STORY_LOADING_BACKGROUND,
    )

private val materialYouLightDrawableMappings =
    mapOf(
        "clips_composer_background" to "@drawable/$STOCK_CLIPS_COMPOSER_BACKGROUND",
    )

private val materialYouCreationButtonMappings =
    mapOf(
        CREATION_BUTTON_BACKGROUND to "@android:color/system_neutral2_800",
    )

internal fun Document.remapSurfaceAndMediaColors() {
    val items = getElementsByTagName("item")
    for (index in 0 until items.length) {
        val item = items.item(index) as? Element ?: continue
        val name = item.getAttribute("name")
        if (name in onMediaChromeAttrs) {
            item.textContent = "@color/bds_white"
        } else if (
            name in onMediaAttrsPointingAtGuardLight &&
            item.textContent == "@color/abc_decor_view_status_guard_light"
        ) {
            item.textContent = "@color/bds_white"
        } else if (
            (name in themedWhiteSurfaceAttrs && item.textContent == "@color/cardview_light_background") ||
            (name == "igds_color_primary_background" && item.textContent == "@color/bds_white")
        ) {
            item.textContent = "@color/background_floating_material_light"
        }
    }
}

internal fun Document.preserveCreationButtonContrastItems(): Int {
    var replacements = 0
    val items = getElementsByTagName("item")
    for (index in 0 until items.length) {
        val item = items.item(index) as? Element ?: continue
        if (
            item.getAttribute("name") == "igds_color_creation_button" &&
            item.textContent == "@color/igds_prism_gray_1500"
        ) {
            item.textContent = "@color/$CREATION_BUTTON_BACKGROUND"
            replacements++
        }
    }
    return replacements
}

internal fun Document.preserveLightOverflowStampBackgroundItems(): Int {
    var replacements = 0
    val items = getElementsByTagName("item")
    for (index in 0 until items.length) {
        val item = items.item(index) as? Element ?: continue
        if (item.getAttribute("name") != "igds_color_stamp_background") continue

        val (resourceName) = stockLightOverflowStampBackgrounds[item.textContent] ?: continue
        item.textContent = "@color/$resourceName"
        replacements++
    }
    return replacements
}

internal fun preserveLightOverflowStampBackgrounds() {
    ensureColorsXml("res/values")
    document("res/values/colors.xml").use { document ->
        stockLightOverflowStampBackgrounds.values.forEach { (name, value) ->
            document.upsertColor(name, value)
        }
    }

    var stampBackgroundReplacements = 0
    listOf(
        "res/values/styles.xml",
        "res/values-night/styles.xml",
    ).forEach { path ->
        if (!resourceFile(path).exists()) return@forEach
        document(path).use { document ->
            stampBackgroundReplacements +=
                document.preserveLightOverflowStampBackgroundItems()
        }
    }
    check(stampBackgroundReplacements > 0) {
        "Unable to preserve light overflow stamp backgrounds"
    }
}

internal fun preserveCreationButtonContrast() {
    ensureColorsXml("res/values")
    document("res/values/colors.xml").use { document ->
        document.upsertColor(
            CREATION_BUTTON_BACKGROUND,
            STOCK_CREATION_BUTTON_BACKGROUND,
        )
    }
    document("res/values/public.xml").use { document ->
        document.ensurePublicResource("color", CREATION_BUTTON_BACKGROUND)
    }

    var replacements = 0
    listOf(
        "res/values/styles.xml",
        "res/values-night/styles.xml",
    ).forEach { path ->
        if (!resourceFile(path).exists()) return@forEach
        document(path).use { document ->
            replacements += document.preserveCreationButtonContrastItems()
        }
    }
    check(replacements > 0) {
        "Unable to preserve creation button contrast"
    }
}

internal fun preserveLightStoryBackground() {
    // Light surfaces share this color with stories, whose controls stay white.
    writeColors("res/values", mapOf(STORY_LOADING_BACKGROUND to STOCK_STORY_LOADING_BACKGROUND))
    listOf("res/values-night", "res/values-v31", "res/values-night-v31").forEach { path ->
        writeColors(path, mapOf(STORY_LOADING_BACKGROUND to "@color/$PRISM_GRAY_09"))
    }
    document("res/values/public.xml").use { document ->
        document.ensurePublicResource("color", STORY_LOADING_BACKGROUND)
    }

    var replacements = 0
    listOf("res/values/styles.xml", "res/values-night/styles.xml").forEach { path ->
        if (!resourceFile(path).exists()) return@forEach
        document(path).use { document ->
            val items = document.getElementsByTagName("item")
            for (index in 0 until items.length) {
                val item = items.item(index) as? Element ?: continue
                if (
                    item.getAttribute("name") == "igds_color_stories_loading_background" &&
                    item.textContent == "@color/$PRISM_GRAY_09"
                ) {
                    item.textContent = "@color/$STORY_LOADING_BACKGROUND"
                    replacements++
                }
            }
        }
    }
    check(replacements > 0) { "Unable to preserve the light story background" }
}

// The same stock color can play different roles, even within a single selector.
// Keep the original reference per role so disabling Material You restores every state.
internal class ButtonColors {
    val stock = mutableMapOf<String, String>()
    val materialYou = mutableMapOf<String, String>()

    fun reference(original: String, target: String): String {
        if (original == target) return original
        check(original.startsWith("@color/")) { "Unexpected button color $original" }
        val name = "piko_button_${original.substringAfter('/')}__${target.substringAfter('/')}"
        stock[name] = original
        materialYou[name] = target
        return "@color/$name"
    }

    fun install(legacyAmoled: Boolean) {
        if (legacyAmoled) {
            writeColors("res/values", stock)
        } else {
            val legacy = materialYou.mapValues { (_, color) ->
                if (color == LINK_ON_WHITE) materialYouLightFallbackAliases.getValue("piko_dynamic_primary") else color
            }
            writeColors("res/values", legacy)
            writeColors("res/values-v31", stock)
        }
        document("res/values/public.xml").use { public ->
            public.ensurePublicResources(stock.keys.map { PublicName("color", it) })
        }
    }
}

private const val LINK_ON_WHITE = "@android:color/system_accent1_600"

private data class ButtonSelectorSpec(
    val defaultColor: String? = "@color/badge_color",
    val pressedColor: String? = "@color/bds_blue_1",
    val disabledColor: String = "@color/igds_secondary_text",
)

private val textButton = ButtonSelectorSpec()

private val buttonSelectors =
    mapOf(
        "emphasized_action_color" to ButtonSelectorSpec(disabledColor = "@color/bds_blue_2"),
        "reg_blue_text_link_color" to textButton,
        "igds_prism_indigo_primary_button_background" to
            ButtonSelectorSpec(disabledColor = "@color/material_unselected_track"),
        "igds_prism_indigo_primary_button_background_dark" to
            ButtonSelectorSpec(null, null, "@color/material_unselected_track"),
        "igds_prism_indigo_primary_button_label" to ButtonSelectorSpec(null, null),
        "igds_prism_indigo_primary_borderless_button_label" to textButton,
        "igds_prism_indigo_primary_borderless_button_label_dark" to textButton,
        "igds_prism_v2_indigo_primary_borderless_button_label" to textButton,
        "igds_prism_borderless_button_link_indigo" to textButton,
        "igds_prism_borderless_button_link_indigo_dark" to textButton,
        "igds_prism_v2_borderless_button_link_indigo" to textButton,
        "igds_prism_v2_borderless_button_link_indigo_dark" to textButton,
    )

internal fun Document.retintButtonSelector(name: String, colors: ButtonColors) {
    val spec = buttonSelectors.getValue(name)
    val items = getElementsByTagName("item")
    for (index in 0 until items.length) {
        val item = items.item(index) as? Element ?: continue
        val target =
            when {
                item.getAttribute("android:state_pressed") == "true" -> spec.pressedColor
                item.getAttribute("android:state_enabled") == "false" -> spec.disabledColor
                (0 until item.attributes.length).none {
                    item.attributes.item(it).nodeName.startsWith("android:state_")
                } -> spec.defaultColor
                else -> null
            } ?: continue
        item.setAttribute("android:color", colors.reference(item.getAttribute("android:color"), target))
    }
}

private val buttonAndLinkColorAttrs =
    setOf(
        "igds_color_background_primary_button_strong",
        "igds_color_background_primary_button_stronger",
        "igds_color_background_primary_button_weak",
        "igds_color_background_primary_button_weaker",
        "igds_color_primary_button_indigo_strong",
        "igds_color_primary_button_indigo_weak",
        "igds_color_text_and_icon_borderless_button",
        "igds_color_text_and_icon_borderless_button_strong",
        "igds_color_text_and_icon_borderless_button_stronger",
        "igds_color_text_and_icon_borderless_button_weak",
        "igds_color_text_and_icon_borderless_button_weaker",
        "igds_color_text_and_icon_link_strong",
        "igds_color_text_and_icon_link_stronger",
        "igds_color_text_and_icon_link_strongest",
        "igds_color_text_and_icon_link_weak",
        "igds_color_link",
        "igds_color_link_on_white",
    )

internal fun Document.remapButtonAndLinkColors(colors: ButtonColors) {
    val items = getElementsByTagName("item")
    for (index in 0 until items.length) {
        val item = items.item(index) as? Element ?: continue
        val name = item.getAttribute("name")
        if (name !in buttonAndLinkColorAttrs) continue

        val value = item.textContent
        val legacyLink = (name == "igds_color_link" || name == "igds_color_link_on_white") &&
            (value == "@color/bds_blue_8" || value == "@color/bds_blue_1")
        if (
            value.startsWith("@color/igds_prism_indigo_") ||
            value.startsWith("@color/igds_prism_blue_") ||
            value.startsWith("@color/igds_prism_bright_text_link_") ||
            legacyLink
        ) {
            // White reply stickers stay white even when the surrounding screen is dark.
            val target = if (name == "igds_color_link_on_white") LINK_ON_WHITE else "@color/badge_color"
            item.textContent = colors.reference(value, target)
        }
    }
}

internal fun installButtonColors(legacyAmoled: Boolean): Map<String, String> {
    val colors = ButtonColors()
    listOf("res/values/styles.xml", "res/values-night/styles.xml").forEach { path ->
        if (resourceFile(path).exists()) {
            document(path).use { it.remapButtonAndLinkColors(colors) }
        }
    }
    buttonSelectors.keys.forEach { name ->
        val path = "res/color/$name.xml"
        check(resourceFile(path).isFile) { "Unable to find button color selector $name" }
        document(path).use { it.retintButtonSelector(name, colors) }
    }
    colors.install(legacyAmoled)
    return colors.materialYou
}

private const val SPLASH_STYLE_PREFIX = "Piko.Theme.Splash."
private const val SPLASH_MONOCHROME_COLOR_REF =
    "@color/ig_splash_system_monochrome_foreground"

private data class SplashThemeMode(
    val key: String,
    val background: String,
    val lightSystemBars: Boolean,
    val lightMonochrome: Boolean,
    val monochromeBranding: String,
)

private enum class SplashStyleVariant(
    val key: String,
) {
    Default("Default"),
    PulseGradient("PulseGradient"),
    PulseMonochrome("PulseMonochrome"),
    ViewFinderMonochrome("ViewFinderMonochrome"),
}

private data class MonochromeSplashCopy(
    val source: String,
    val baseResource: String,
    val animatedResource: String,
    val color: String,
)

private val lightSplash = SplashThemeMode(
    key = "Light",
    background = "#ffffffff",
    lightSystemBars = true,
    lightMonochrome = true,
    monochromeBranding = "from_meta_black_padded",
)
private val darkSplash = SplashThemeMode(
    key = "Dark",
    background = "#ff1a1a1a",
    lightSystemBars = false,
    lightMonochrome = false,
    monochromeBranding = "from_meta_white_padded",
)
private val amoledSplash = darkSplash.copy(key = "Amoled", background = "#ff000000")
private val materialLightSplash = lightSplash.copy(
    key = "MaterialYouLight",
    background = "@android:color/system_accent1_50",
)
private val materialDarkSplash = darkSplash.copy(
    key = "MaterialYouDark",
    background = "@android:color/system_neutral1_900",
)

// Android resolves the persisted name before Instagram can observe a system night-mode change.
private val systemSplashModes = mapOf(
    "System" to (lightSplash to darkSplash),
    "SystemAmoled" to (lightSplash to amoledSplash),
    "SystemMaterialYou" to (materialLightSplash to materialDarkSplash),
    "SystemMaterialYouAmoled" to (materialLightSplash to amoledSplash),
    "SystemMaterialYouWhite" to (lightSplash to materialDarkSplash),
    "SystemMaterialYouWhiteAmoled" to (lightSplash to amoledSplash),
)
private val splashThemeModes =
    listOf(lightSplash, darkSplash, amoledSplash, materialLightSplash, materialDarkSplash) +
        systemSplashModes.map { (key, modes) -> modes.first.copy(key = key) }

private val monochromeSplashCopies =
    listOf(
        MonochromeSplashCopy(
            source = "ig_splash_pulse_black_system_animated",
            baseResource = "piko_splash_pulse_monochrome_base_light",
            animatedResource = "piko_splash_pulse_monochrome_light",
            color = "#ff000000",
        ),
        MonochromeSplashCopy(
            source = "ig_splash_pulse_black_system_animated",
            baseResource = "piko_splash_pulse_monochrome_base_dark",
            animatedResource = "piko_splash_pulse_monochrome_dark",
            color = "#ffffffff",
        ),
        MonochromeSplashCopy(
            source = "ig_splash_view_finder_black_system_animated",
            baseResource = "piko_splash_view_finder_monochrome_base_light",
            animatedResource = "piko_splash_view_finder_monochrome_light",
            color = "#ff000000",
        ),
        MonochromeSplashCopy(
            source = "ig_splash_view_finder_black_system_animated",
            baseResource = "piko_splash_view_finder_monochrome_base_dark",
            animatedResource = "piko_splash_view_finder_monochrome_dark",
            color = "#ffffffff",
        ),
    )

private fun splashStyleName(mode: SplashThemeMode, variant: SplashStyleVariant): String =
    "$SPLASH_STYLE_PREFIX${mode.key}.${variant.key}"

private fun splashIconResource(
    mode: SplashThemeMode,
    variant: SplashStyleVariant,
): String =
    when (variant) {
        SplashStyleVariant.Default -> "instagram_padded"
        SplashStyleVariant.PulseGradient -> "ig_splash_pulse_gradient_system_animated"
        SplashStyleVariant.PulseMonochrome ->
            if (mode.lightMonochrome) {
                "piko_splash_pulse_monochrome_light"
            } else {
                "piko_splash_pulse_monochrome_dark"
            }
        SplashStyleVariant.ViewFinderMonochrome ->
            if (mode.lightMonochrome) {
                "piko_splash_view_finder_monochrome_light"
            } else {
                "piko_splash_view_finder_monochrome_dark"
            }
    }

private fun splashBrandingResource(
    mode: SplashThemeMode,
    variant: SplashStyleVariant,
): String =
    when (variant) {
        SplashStyleVariant.Default, SplashStyleVariant.PulseGradient ->
            "from_meta_gradient_padded"
        SplashStyleVariant.PulseMonochrome, SplashStyleVariant.ViewFinderMonochrome ->
            mode.monochromeBranding
    }

private fun writeMonochromeSplashDrawables() {
    val drawableDir = resourceFile("res/drawable-v31")
    monochromeSplashCopies.forEach { copy ->
        val baseXml = resourceFile("res/drawable-v31/\$${copy.source}__0.xml")
        val animatedXml = resourceFile("res/drawable-v31/${copy.source}.xml")
        check(baseXml.isFile && animatedXml.isFile) {
            "Unable to find splash monochrome drawable ${copy.source}"
        }

        val baseContent = baseXml.readText()
        check(baseContent.contains(SPLASH_MONOCHROME_COLOR_REF)) {
            "Unexpected splash monochrome vector ${copy.source}"
        }
        drawableDir
            .resolve("${copy.baseResource}.xml")
            .writeText(baseContent.replace(SPLASH_MONOCHROME_COLOR_REF, copy.color))

        val animatedReference = "@drawable/\$${copy.source}__0"
        val animatedContent = animatedXml.readText()
        check(animatedContent.contains(animatedReference)) {
            "Unexpected splash monochrome animation ${copy.source}"
        }
        drawableDir
            .resolve("${copy.animatedResource}.xml")
            .writeText(animatedContent.replace(animatedReference, "@drawable/${copy.baseResource}"))
    }
}

private fun writeSplashStyles(stylesPath: String, modes: List<SplashThemeMode>) {
    document(stylesPath).use { document ->
        val existingStyles =
            document.getElementsByTagName("style").let { styles ->
                (0 until styles.length)
                    .mapNotNull { index -> (styles.item(index) as? Element)?.getAttribute("name") }
                    .toSet()
            }
        val resources = document.documentElement
        modes.forEach { mode ->
            SplashStyleVariant.entries.forEach variantLoop@{ variant ->
                val styleName = splashStyleName(mode, variant)
                if (styleName in existingStyles) {
                    return@variantLoop
                }
                resources.appendChild(
                    document.createElement("style").apply {
                        setAttribute("name", styleName)
                        setAttribute("parent", "@style/Base.Theme.Launcher")
                        addSplashItem("android:windowSplashScreenBackground", mode.background)
                        addSplashItem(
                            "android:windowSplashScreenAnimatedIcon",
                            "@drawable/${splashIconResource(mode, variant)}",
                        )
                        addSplashItem(
                            "android:windowSplashScreenBrandingImage",
                            "@drawable/${splashBrandingResource(mode, variant)}",
                        )
                        addSplashItem(
                            "android:windowSplashScreenIconBackgroundColor",
                            mode.background,
                        )
                        addSplashItem("android:windowBackground", mode.background)
                        addSplashItem("android:statusBarColor", mode.background)
                        addSplashItem("android:navigationBarColor", mode.background)
                        addSplashItem(
                            "android:windowLightStatusBar",
                            mode.lightSystemBars.toString(),
                        )
                        addSplashItem(
                            "android:windowLightNavigationBar",
                            mode.lightSystemBars.toString(),
                        )
                    },
                )
            }
        }
    }
}

private fun Element.addSplashItem(name: String, value: String) {
    appendChild(
        ownerDocument.createElement("item").apply {
            setAttribute("name", name)
            textContent = value
        },
    )
}

private fun writeSplashPublicResources() {
    val resources = buildList {
        splashThemeModes.forEach { mode ->
            SplashStyleVariant.entries.forEach { variant ->
                add(PublicName("style", splashStyleName(mode, variant)))
            }
        }
        monochromeSplashCopies.forEach { copy ->
            add(PublicName("drawable", copy.baseResource))
            add(PublicName("drawable", copy.animatedResource))
        }
    }
    document("res/values/public.xml").use { it.ensurePublicResources(resources) }
}

internal fun writeSplashThemes() {
    writeMonochromeSplashDrawables()
    writeSplashStyles("res/values-v31/styles.xml", splashThemeModes)
    writeSplashStyles(
        "res/values-night-v31/styles.xml",
        systemSplashModes.map { (key, modes) -> modes.second.copy(key = key) },
    )
    writeSplashPublicResources()
}

internal fun preserveLightClipsComposerContrast() {
    val sourcePath = "res/drawable/clips_composer_background.xml"
    val source = resourceFile(sourcePath)
    check(source.isFile) {
        "Unable to find the clips composer background"
    }

    val targetPath = "res/drawable/$STOCK_CLIPS_COMPOSER_BACKGROUND.xml"
    source.copyTo(
        resourceFile("res/drawable").resolve("$STOCK_CLIPS_COMPOSER_BACKGROUND.xml"),
        overwrite = true,
    )
    document(targetPath).use { document ->
        val solids = document.getElementsByTagName("solid")
        check(solids.length == 1) {
            "Unexpected clips composer background shape"
        }
        val solid = solids.item(0) as? Element
            ?: error("Unable to read the clips composer background fill")
        check(solid.getAttribute("android:color") in setOf(
            "?attr/igds_color_secondary_background", "?attr/igds_color_background_secondary",
        )) {
            "Unexpected clips composer background fill"
        }
        // Material You remaps the source token, so keep Instagram's stock light fill.
        solid.setAttribute("android:color", STOCK_CLIPS_COMPOSER_BACKGROUND_COLOR)
    }
    document("res/values/public.xml").use { document ->
        document.ensurePublicResource("drawable", STOCK_CLIPS_COMPOSER_BACKGROUND)
    }
}

internal fun remapSurfaceAndMediaColors() {
    listOf(
        "res/values/styles.xml",
        "res/values-night/styles.xml",
    ).forEach { path ->
        if (!resourceFile(path).exists()) return@forEach
        document(path).use { document ->
            document.remapSurfaceAndMediaColors()
        }
    }
}

internal fun captureApi31Base(): Api31BaseSnapshot {
    val values = readColors("res/values/colors.xml")
    val nightValues = readColors("res/values-night/colors.xml")
    val api31Values = readColors("res/values-v31/colors.xml")
    val api31NightValues = readColors("res/values-night-v31/colors.xml")

    return Api31BaseSnapshot(
        dayColors = resolveBaseColors(api31Values, values),
        nightColors = resolveBaseColors(
            api31NightValues,
            nightValues,
            api31Values,
            values,
        ),
    )
}

internal fun applyLegacyTheme(amoled: Boolean) {
    if (amoled) {
        applyLegacyAmoledTheme()
    } else {
        applyLegacyMaterialYouTheme()
    }
}

internal fun restoreApi31Base(
    snapshot: Api31BaseSnapshot,
) {
    writeColors(
        directoryPath = "res/values-v31",
        values = snapshot.dayColors,
    )
    writeColors(
        directoryPath = "res/values-night-v31",
        values = snapshot.nightColors,
    )
}

internal fun materialYouOverlayValues(night: Boolean, whiteBackground: Boolean = false): OverlayValues {
    val values = dynamicOverlayMappings(night, whiteBackground) + materialYouCreationButtonMappings +
        if (night) emptyMap() else materialYouLightColorMappings
    val api34Values = values + materialYouSwitchApi34Mappings(night)
    val drawableMappings =
        if (night) emptyMap() else materialYouLightDrawableMappings
    return OverlayValues(
        day = values,
        night = values,
        dayApi34 = api34Values,
        nightApi34 = api34Values,
        dayDrawables = drawableMappings,
        nightDrawables = drawableMappings,
    )
}

internal fun OverlayValues.withButtonColors(buttonColors: Map<String, String>): OverlayValues {
    fun Map<String, String>.withButtons() = this + buttonColors.mapValues { (_, target) ->
        if (target.startsWith("@color/")) getValue(target.removePrefix("@color/")) else target
    }
    return copy(
        day = day.withButtons(),
        night = night.withButtons(),
        dayApi34 = dayApi34?.withButtons(),
        nightApi34 = nightApi34?.withButtons(),
    )
}

internal fun writeThemeOverlays(snapshot: Api31BaseSnapshot, buttonColors: Map<String, String>) {
    val publicResources = OverlayPublicResources(resourceFile("res/values/public.xml"))
    val missingColors = missingOptionalStockColors()

    fun write(name: String, values: OverlayValues) {
        buildThemeOverlayTable(
            sourceManifest = resourceFile("AndroidManifest.xml"),
            publicResources = publicResources,
            packageName = packageMetadata.packageName,
            outputFile = resourceFile("assets/piko/$name.arsc", copy = false),
            values = values.withoutColors(missingColors),
        )
    }

    fun writeMaterialYou(name: String, palette: OverlayValues) {
        val values = palette.withButtonColors(buttonColors)
        write(name, values)
        write("${name}_seed", seededOverlayValues(values))
    }

    writeMaterialYou("material_you_light", materialYouOverlayValues(night = false))
    writeMaterialYou("material_you_light_white", materialYouOverlayValues(night = false, whiteBackground = true))
    writeMaterialYou("material_you_dark", materialYouOverlayValues(night = true))
    writeMaterialYou("amoled_material_you", amoledMaterialYouOverlayValues())
    write("amoled", amoledOverlayValues(snapshot))
}

internal fun amoledMaterialYouOverlayValues(): OverlayValues {
    val values =
        amoledMaterialYouOverlayMappings() +
            amoledSplashMappings +
            materialYouCreationButtonMappings
    val api34Values = values + materialYouSwitchApi34Mappings(night = true)
    return OverlayValues(
        day = values,
        night = values,
        dayApi34 = api34Values,
        nightApi34 = api34Values,
    )
}

private fun materialYouSwitchApi34Mappings(night: Boolean): Map<String, String> =
    if (night) {
        mapOf(
            "material_selected_track" to "@android:color/system_primary_dark",
            "checkbox_image_tint" to "@android:color/system_on_primary_dark",
            "material_unselected_track" to
                "@android:color/system_surface_container_highest_dark",
            "material_track_border" to "@android:color/system_outline_dark",
            "checkbox_unchecked_enabled" to "@android:color/system_outline_dark",
        )
    } else {
        mapOf(
            "material_selected_track" to "@android:color/system_primary_light",
            "checkbox_image_tint" to "@android:color/system_on_primary_light",
            "material_unselected_track" to
                "@android:color/system_surface_container_highest_light",
            "material_track_border" to "@android:color/system_outline_light",
            "checkbox_unchecked_enabled" to "@android:color/system_outline_light",
        )
    }

internal fun amoledOverlayValues(snapshot: Api31BaseSnapshot): OverlayValues =
    (
        snapshot.nightColors +
            amoledSurfaceBaselineMappings +
            amoledNightOverrides +
            amoledSplashMappings +
            amoledSwitchMappings
    ).let { values ->
        OverlayValues(day = values, night = values)
    }

private fun applyLegacyAmoledTheme() {
    document("res/values-night/colors.xml").use { document ->
        val colors = document.getElementsByTagName("color")
        val existing =
            (0 until colors.length)
                .mapNotNull { index -> colors.item(index) as? Element }
                .associateBy { it.getAttribute("name") }
        amoledNightOverrides
            .filterKeys { it != PRISM_BLACK }
            .forEach { (name, value) ->
                existing[name]?.textContent = value
            }
    }

    document("res/values/colors.xml").use { document ->
        val colors = document.getElementsByTagName("color")
        amoledDayOverrides.forEach { (name, value) ->
            colors.findElementByAttributeValueOrThrow("name", name).textContent = value
        }
    }
}

private fun applyLegacyMaterialYouTheme() {
    val namedMappings = materialYouNamedMappings - missingOptionalStockColors()
    listOf(
        "res/values" to (materialYouLightFallbackAliases + materialYouNeutralConstantsHex),
        "res/values-night" to (materialYouDarkFallbackAliases + materialYouNeutralConstantsHex),
    ).forEach { (directoryPath, aliases) ->
        ensureColorsXml(directoryPath)
        document("$directoryPath/colors.xml").use { document ->
            (aliases + namedMappings).forEach { (name, value) ->
                document.upsertColor(name, value)
            }
        }
    }
}

private fun readColors(path: String): Map<String, String> {
    if (!resourceFile(path).exists()) return emptyMap()

    return document(path).use { document ->
        buildMap {
            val colors = document.getElementsByTagName("color")
            for (index in 0 until colors.length) {
                val color = colors.item(index) as? Element ?: continue
                put(color.getAttribute("name"), color.textContent)
            }
        }
    }
}

private fun resolveBaseColors(
    vararg buckets: Map<String, String>,
): Map<String, String> =
    materialYouNamedMappings.keys.mapNotNull { name ->
        val value = buckets.firstNotNullOfOrNull { it[name] }
        if (value == null && name in optionalStockColors) {
            null
        } else {
            name to checkNotNull(value) { "Unable to resolve base color: $name" }
        }
    }.toMap()

private fun missingOptionalStockColors(): Set<String> = optionalStockColors - readColors("res/values/colors.xml").keys

private fun OverlayValues.withoutColors(missing: Set<String>): OverlayValues {
    if (missing.isEmpty()) return this
    return copy(
        day = day - missing,
        night = night - missing,
        dayApi34 = dayApi34?.minus(missing),
        nightApi34 = nightApi34?.minus(missing),
    )
}

private fun writeColors(
    directoryPath: String,
    values: Map<String, String>,
) {
    ensureColorsXml(directoryPath)
    document("$directoryPath/colors.xml").use { document ->
        values.forEach { (name, value) ->
            document.upsertColor(name, value)
        }
    }
}

private fun ensureColorsXml(directoryPath: String) {
    val directory = resourceFile(directoryPath)
    if (!directory.isDirectory) {
        Files.createDirectories(directory.toPath())
    }

    val colorsXml = directory.resolve("colors.xml")
    if (!colorsXml.exists()) {
        FileWriter(colorsXml).use {
            it.write("<?xml version=\"1.0\" encoding=\"utf-8\"?><resources></resources>")
        }
    }
}

private fun Document.upsertColor(name: String, value: String) {
    val existingColor = findColor(name)
    if (existingColor != null) {
        existingColor.textContent = value
    } else {
        documentElement.appendChild(
            createElement("color").apply {
                setAttribute("name", name)
                textContent = value
            },
        )
    }
}

private fun Document.ensurePublicResource(type: String, name: String) {
    ensurePublicResources(listOf(PublicName(type, name)))
}

internal fun Document.ensurePublicResources(resources: List<PublicName>) {
    val pending = linkedMapOf<String, String>()
    for ((type, name) in resources) {
        val previous = pending.put(name, type)
        check(previous == null || previous == type) { "Resource $name already exists with another type" }
    }
    if (pending.isEmpty()) return

    val idsByType = pending.values.toSet().associateWith { mutableListOf<Long>() }
    val publicNodes = getElementsByTagName("public")
    for (index in 0 until publicNodes.length) {
        val resource = publicNodes.item(index) as? Element ?: continue
        val name = resource.getAttribute("name")
        val type = resource.getAttribute("type")
        val requestedType = pending.remove(name)
        check(requestedType == null || requestedType == type) {
            "Resource $name already exists with another type"
        }
        if (pending.isEmpty()) return
        idsByType[type]?.add(resource.getAttribute("id").removePrefix("0x").toLong(16))
    }

    val lastIds = mutableMapOf<String, Long>()
    for ((name, type) in pending) {
        val lastId = lastIds.getOrPut(type) {
            val ids = idsByType.getValue(type)
            check(ids.isNotEmpty()) { "Unable to allocate public $type resource $name" }
            val prefix = ids.first() and 0xffff0000L
            check(ids.all { it and 0xffff0000L == prefix }) { "Unexpected public resource type IDs for $type" }
            ids.max()
        }
        val newId = lastId + 1L
        check((newId and 0xffff0000L) == (lastId and 0xffff0000L)) {
            "No public resource IDs remain for $type"
        }
        lastIds[type] = newId
        documentElement.appendChild(
            createElement("public").apply {
                setAttribute("type", type)
                setAttribute("name", name)
                setAttribute("id", "0x%08x".format(newId))
            },
        )
    }
}

private fun Document.findColor(name: String): Element? {
    val colors = getElementsByTagName("color")
    for (index in 0 until colors.length) {
        val color = colors.item(index) as? Element ?: continue
        if (color.getAttribute("name") == name) {
            return color
        }
    }

    return null
}
