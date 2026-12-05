/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.theme

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ThemeSeedOverlayTest {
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
                sourcePublic = public,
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
