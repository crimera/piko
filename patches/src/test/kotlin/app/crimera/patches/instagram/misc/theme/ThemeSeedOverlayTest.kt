/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.theme

import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import java.nio.file.Files
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ThemeSeedOverlayTest {
    @Test
    fun managerOnlyOffersLegacyAmoled() {
        assertEquals(listOf("amoled"), themePatch.options.map { (key, _) -> key })
        assertEquals(false, themePatch.options["amoled"].default)
    }

    @Test
    fun whiteBackgroundAppliesToBothLightStylesWithoutChangingMediaIcons() {
        val style = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument()
        val root = style.createElement("style")
        style.appendChild(root)
        fun item(name: String, color: String) = style.createElement("item").apply {
            setAttribute("name", name)
            textContent = "@color/$color"
            root.appendChild(this)
        }
        val light = item("igds_color_primary_background", "bds_white")
        val prism = item("igds_color_primary_background", "cardview_light_background")
        val dark = item("igds_color_primary_background", "bds_black")
        val icon = item("igds_color_icon_on_media", "bds_white")
        style.remapSurfaceAndMediaColors()
        val white = materialYouOverlayValues(night = false, whiteBackground = true).day
        for (background in listOf(light, prism)) {
            assertEquals("#ffffffff", white[background.textContent.removePrefix("@color/")])
        }
        assertEquals("@color/bds_black", dark.textContent)
        assertEquals("@color/bds_white", icon.textContent)
    }

    @Test
    fun whiteBackgroundKeepsAccentAndContrast() {
        val backgrounds = materialYouNamedMappings.filterValues { it == "@color/piko_dynamic_background" }.keys
        fun checkWhite(original: Map<String, String>, white: Map<String, String>) {
            assertEquals("#ffffffff", white["igds_primary_background"])
            assertEquals("#ffffffff", white["igds_secondary_background"])
            assertEquals(original.mapValues { (key, value) -> if (key in backgrounds) "#ffffffff" else value }, white)
        }
        val regular = materialYouOverlayValues(night = false)
        val white = materialYouOverlayValues(night = false, whiteBackground = true)
        checkWhite(regular.day, white.day)
        checkWhite(regular.night, white.night)
        checkWhite(regular.dayApi34!!, white.dayApi34!!)
        checkWhite(regular.nightApi34!!, white.nightApi34!!)
        assertEquals(regular.dayDrawables, white.dayDrawables)
        assertEquals(regular.nightDrawables, white.nightDrawables)
        val seeded = seededOverlayValues(white)
        checkWhite(seededOverlayValues(regular).day, seeded.day)
        assertNull(seeded.dayApi34)
        assertNull(seeded.nightApi34)
    }

    @Test
    fun mapsSystemShadeToSentinel() {
        assertEquals("#015a0008", seedSentinelHex("@android:color/system_accent1_600"))
        assertEquals("#015a040b", seedSentinelHex("@android:color/system_neutral2_900"))
        assertNull(seedSentinelHex("@android:color/system_primary_dark"))
        assertNull(seedSentinelHex("#ff000000"))
    }

    @Test
    fun unknownShadeFailsLoudly() {
        assertFailsWith<IllegalStateException> {
            seedSentinelHex("@android:color/system_accent1_650")
        }
    }

    @Test
    fun seededValuesHaveNoSystemColorRefs() {
        val overlays =
            listOf(
                materialYouOverlayValues(night = false),
                materialYouOverlayValues(night = true),
                amoledMaterialYouOverlayValues(),
            )
        for (original in overlays) {
            val v = seededOverlayValues(original)
            val all = v.day.values + v.night.values + v.dayDrawables.values + v.nightDrawables.values
            assertTrue(all.none { it.contains("@android:color/system_") })
            assertNull(v.dayApi34)
            assertNull(v.nightApi34)
            assertEquals(original.day.keys, v.day.keys)
            assertEquals(original.dayDrawables.keys, v.dayDrawables.keys)
        }
    }

    @Test
    fun unmappedSystemColorFailsLoudly() {
        val literal = mapOf("a" to "#ff000000")
        val unmapped = mapOf("a" to "@android:color/system_primary_light")
        assertFailsWith<IllegalStateException> {
            seededOverlayValues(OverlayValues(day = unmapped, night = literal))
        }
        assertFailsWith<IllegalStateException> {
            seededOverlayValues(OverlayValues(day = literal, night = unmapped))
        }
        assertFailsWith<IllegalStateException> {
            seededOverlayValues(
                OverlayValues(
                    day = literal,
                    night = literal,
                    dayDrawables = literal,
                    nightDrawables = unmapped,
                ),
            )
        }
    }

    @Test
    fun amoledSeedKeepsPureBlackLiterals() {
        val v = seededOverlayValues(amoledMaterialYouOverlayValues())
        assertEquals("#ff000000", v.day["igds_primary_background"])
        assertEquals("#ff000000", v.day[PRISM_BLACK])
    }

    @Test
    fun mediaForegroundStaysWhiteAndReelsSelectionStaysDark() {
        assertFalse("bds_white" in materialYouNamedMappings)
        val overlays =
            listOf(
                materialYouOverlayValues(night = false),
                materialYouOverlayValues(night = false, whiteBackground = true),
                materialYouOverlayValues(night = true),
                amoledMaterialYouOverlayValues(),
            )
        for (overlay in overlays) {
            for (colors in listOf(overlay.day, overlay.night, overlay.dayApi34!!, overlay.nightApi34!!)) {
                assertFalse("bds_white" in colors)
                assertEquals("@android:color/system_neutral1_800", colors[PRISM_GRAY_09])
            }
            val seeded = seededOverlayValues(overlay).day
            assertFalse("bds_white" in seeded)
            assertEquals("#015a030a", seeded[PRISM_GRAY_09])
        }
    }

    @Test
    fun primaryButtonKeepsStockStatesUntilMaterialYouIsApplied() {
        val xml = """
            <selector xmlns:android="http://schemas.android.com/apk/res/android">
                <item android:state_pressed="true" android:color="@color/igds_prism_indigo_04"/>
                <item android:state_enabled="false" android:color="@color/igds_prism_indigo_01"/>
                <item android:color="@color/ai_command_from_others_end_color"/>
            </selector>
        """.trimIndent()
        val selector = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
        val colors = ButtonColors()
        selector.retintButtonSelector("igds_prism_indigo_primary_button_background", colors)
        val items = selector.getElementsByTagName("item")
        fun states(table: Map<String, String>) = (0 until items.length).map {
            val ref = (items.item(it) as Element).getAttribute("android:color")
            table.getValue(ref.removePrefix("@color/"))
        }

        assertEquals(
            listOf("@color/igds_prism_indigo_04", "@color/igds_prism_indigo_01", "@color/ai_command_from_others_end_color"),
            states(colors.stock),
        )
        val light = materialYouOverlayValues(night = false).withButtonColors(colors.materialYou)
        assertEquals(listOf("#015a0009", "#015a0303", "#015a0008"), states(seededOverlayValues(light).day))
        assertEquals("@android:color/system_surface_container_highest_light", states(light.dayApi34!!)[1])
        val amoled = amoledOverlayValues(Api31BaseSnapshot(emptyMap(), emptyMap()))
        assertTrue(colors.stock.keys.none { it in amoled.day || it in amoled.night })
    }

    @Test
    fun legacyLightLinkCanUseThreeDifferentStatesForTheSameStockColor() {
        val xml = """
            <selector xmlns:android="http://schemas.android.com/apk/res/android">
                <item android:state_pressed="true" android:color="@color/ai_command_from_others_end_color"/>
                <item android:state_enabled="false" android:color="@color/ai_command_from_others_end_color"/>
                <item android:color="@color/ai_command_from_others_end_color"/>
            </selector>
        """.trimIndent()
        val selector = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
        val colors = ButtonColors()
        selector.retintButtonSelector("igds_prism_borderless_button_link_indigo", colors)
        val light = materialYouOverlayValues(night = false, whiteBackground = true).withButtonColors(colors.materialYou)
        val items = selector.getElementsByTagName("item")
        val states = (0 until items.length).map {
            val key = (items.item(it) as Element).getAttribute("android:color").removePrefix("@color/")
            assertEquals("@color/ai_command_from_others_end_color", colors.stock[key])
            light.day.getValue(key)
        }
        assertEquals(
            listOf("system_accent1_700", "system_neutral2_700", "system_accent1_600"),
            states.map { it.removePrefix("@android:color/") },
        )
    }

    @Test
    fun buttonAndLinkAttrsUseThePrimaryActionColor() {
        val xml = """
            <resources>
                <style name="IgdsSemanticColorsLight">
                    <item name="igds_color_background_primary_button_strong">@color/igds_prism_indigo_1100</item>
                    <item name="igds_color_text_and_icon_borderless_button">@color/igds_prism_indigo_1100</item>
                    <item name="igds_color_link">@color/bds_blue_8</item>
                    <item name="igds_color_prism_pill_active_background">@color/igds_prism_indigo_000</item>
                    <item name="igds_color_link_on_white">@color/bds_blue_8</item>
                </style>
                <style name="IgdsPrismSemanticColorsExperimentDark">
                    <item name="igds_color_link">@color/igds_prism_bright_text_link_dark</item>
                    <item name="igds_color_link_on_white">@color/igds_prism_blue_08</item>
                </style>
            </resources>
        """.trimIndent()
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
        val colors = ButtonColors()
        document.remapButtonAndLinkColors(colors)
        val items = document.getElementsByTagName("item")
        fun key(index: Int) = items.item(index).textContent.removePrefix("@color/")
        assertEquals("igds_prism_indigo_000", key(3))
        assertEquals("@color/bds_blue_8", colors.stock[key(2)])
        assertEquals("@color/bds_blue_8", colors.stock[key(4)])
        assertEquals("@color/igds_prism_blue_08", colors.stock[key(6)])
        val light = materialYouOverlayValues(night = false).withButtonColors(colors.materialYou)
        for (index in 0..2) assertEquals("@android:color/system_accent1_600", light.day[key(index)])
        for (palette in listOf(materialYouOverlayValues(night = true), amoledMaterialYouOverlayValues())) {
            val dark = seededOverlayValues(palette.withButtonColors(colors.materialYou)).night
            assertEquals("#015a0004", dark[key(5)])
            for (index in listOf(4, 6)) assertEquals("#015a0008", dark[key(index)])
        }
    }

    @Test
    fun buttonStatesFollowTheActivePalette() {
        for (white in listOf(false, true)) {
            val light = materialYouOverlayValues(night = false, whiteBackground = white)
            for (colors in listOf(light.day, light.night)) {
                assertEquals("@android:color/system_accent1_600", colors["badge_color"])
                assertEquals("@android:color/system_accent1_700", colors["bds_blue_1"])
                assertEquals("@android:color/system_neutral1_100", colors["material_unselected_track"])
                assertEquals("@android:color/system_neutral2_700", colors["igds_secondary_text"])
                assertEquals("@android:color/system_accent1_200", colors["igds_prism_indigo_06"])
                assertNull(colors["igds_prism_primary_button_background_indigo"])
            }
            for (colors in listOf(light.dayApi34!!, light.nightApi34!!)) {
                assertEquals("@android:color/system_surface_container_highest_light", colors["material_unselected_track"])
                assertEquals("@android:color/system_accent1_700", colors["bds_blue_1"])
                assertEquals("@android:color/system_accent1_200", colors["igds_prism_indigo_06"])
            }
            val seeded = seededOverlayValues(light).day
            assertEquals("#015a0008", seeded["badge_color"])
            assertEquals("#015a0009", seeded["bds_blue_1"])
            assertEquals("#015a0303", seeded["material_unselected_track"])
            assertEquals("#015a0004", seeded["igds_prism_indigo_06"])
        }
        val dark = materialYouOverlayValues(night = true)
        for (colors in listOf(dark.day, dark.night)) {
            assertEquals("@android:color/system_accent1_200", colors["badge_color"])
            assertEquals("@android:color/system_accent1_100", colors["bds_blue_1"])
            assertEquals("@android:color/system_neutral1_800", colors["material_unselected_track"])
            assertEquals("@android:color/system_neutral2_200", colors["igds_secondary_text"])
            assertEquals("@android:color/system_accent1_700", colors["igds_prism_indigo_06"])
        }
        for (colors in listOf(dark.dayApi34!!, dark.nightApi34!!)) {
            assertEquals("@android:color/system_surface_container_highest_dark", colors["material_unselected_track"])
            assertEquals("@android:color/system_accent1_100", colors["bds_blue_1"])
            assertEquals("@android:color/system_accent1_700", colors["igds_prism_indigo_06"])
        }
        val amoled = amoledMaterialYouOverlayValues()
        assertEquals("@android:color/system_accent1_700", amoled.day["igds_prism_indigo_06"])
        assertEquals("@android:color/system_neutral1_800", amoled.day["material_unselected_track"])
    }

    @Test
    fun sharedPrismColorsFollowTheActivePalette() {
        val light = seededOverlayValues(materialYouOverlayValues(night = false)).day
        val dark = seededOverlayValues(materialYouOverlayValues(night = true)).night
        assertEquals("#015a0003", light["igds_elevated_highlight_background"])
        assertEquals("#015a0002", light["bds_grey_1"])
        assertEquals("#015a0002", light["igds_prism_gray_01"])
        for (alias in listOf("gallerykit_selection_circle_selected", "ai_command_from_others_end_color")) {
            assertEquals("#015a0003", light[alias])
            assertEquals("#015a000a", dark[alias])
        }
    }

    @Test
    fun composePrismColorBridgeBuildsWithAccentOverrides() {
        val owner = "Lcom/example/Theme;"
        val holderField = ImmutableFieldReference("Lcom/example/Holder;", "A00", "Lcom/example/Palette;")
        val refresh = ImmutableMethodReference("Lcom/example/Holder;", "pikoRefreshPrismPalette", emptyList(), "V")
        val backgroundField = ImmutableFieldReference("Lcom/example/Palette;", "A00", "J")
        val accentField = ImmutableFieldReference("Lcom/example/Colors;", "INDIGO_1000", "J")
        val originalField = ImmutableFieldReference(owner, "pikoPrismOriginal0", "J")
        val method = createComposePrismColorBridge(
            owner = owner,
            paletteRuntime = ComposePrismPaletteRuntime(
                backgroundFields = listOf(backgroundField),
                holders = listOf(ComposePrismPaletteHolder(holderField, refresh)),
            ),
            colorOverrides = listOf(
                ComposePrismColorOverride(
                    field = accentField,
                    shadeSlot = 8,
                    originalField = originalField,
                ),
            ),
        )
        assertEquals(listOf("I", "Z", "[I"), method.parameterTypes.map { it.toString() })
        assertTrue(method.implementation!!.instructions.count() > 20)
    }

    @Test
    fun splashResourcesKeepExistingIdsAndAllocateInOrderPerType() {
        val xml = """
            <resources>
                <public type="style" name="existing" id="0x7f030005"/>
                <public type="drawable" name="icon" id="0x7f010001"/>
                <public type="style" name="fallback" id="0x7f030001"/>
            </resources>
        """.trimIndent()
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
        val resources = listOf(
            PublicName("style", "existing"),
            PublicName("style", "light"),
            PublicName("drawable", "animated"),
            PublicName("style", "dark"),
        )
        document.ensurePublicResources(resources)
        document.ensurePublicResources(resources)

        val entries = document.getElementsByTagName("public")
        assertEquals(
            listOf(
                "existing" to "0x7f030005", "icon" to "0x7f010001", "fallback" to "0x7f030001",
                "light" to "0x7f030006", "animated" to "0x7f010002", "dark" to "0x7f030007",
            ),
            (0 until entries.length).map { index ->
                val entry = entries.item(index) as Element
                entry.getAttribute("name") to entry.getAttribute("id")
            },
        )
        assertFailsWith<IllegalStateException> {
            document.ensurePublicResources(listOf(PublicName("drawable", "light")))
        }
    }

    @Test
    fun sentinelsEncodeAsArgb8InTable() {
        val dir = Files.createTempDirectory("seed-overlay-test").toFile()
        try {
            val manifest = dir.resolve("AndroidManifest.xml").apply {
                writeText(
                    """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.instagram.android"/>""",
                )
            }
            val public = dir.resolve("public.xml").apply {
                writeText(
                    """<?xml version="1.0" encoding="utf-8"?>
<resources package="com.instagram.android" id="0x7f">
  <public type="color" name="seed_a" id="0x7f010000"/>
  <public type="color" name="seed_b" id="0x7f010001"/>
</resources>""",
                )
            }
            val colors = mapOf("seed_a" to "#015a0008", "seed_b" to "#ff000000")
            val out = buildThemeOverlayTable(
                sourceManifest = manifest,
                publicResources = OverlayPublicResources(public),
                packageName = "com.instagram.android",
                outputFile = dir.resolve("out.arsc"),
                values = OverlayValues(day = colors, night = colors),
            )
            // Res_value: size=8, res0=0, dataType=TYPE_INT_COLOR_ARGB8 (0x1c), data LE.
            val pattern = byteArrayOf(8, 0, 0, 0x1c, 8, 0, 0x5a, 1)
            val bytes = out.readBytes()
            var matches = 0
            for (i in 0..bytes.size - pattern.size) {
                if (pattern.indices.all { bytes[i + it] == pattern[it] }) matches++
            }
            // One match per qualifier config holding the color (v31 and night-v31).
            assertEquals(2, matches)
        } finally {
            dir.deleteRecursively()
        }
    }
}
