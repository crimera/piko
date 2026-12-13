/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.theme

import app.morphe.patcher.patch.packageMetadata
import app.morphe.patcher.patch.resourceFile
import java.io.File

// Android system palette shades, in the order SeedPalette uses for the shade index.
private val seedShades = listOf(0, 10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000)
private val seedFamilies = listOf("accent1", "accent2", "accent3", "neutral1", "neutral2")
private val systemShadeReference =
    Regex("""@android:color/system_(accent[123]|neutral[12])_(\d+)""")

/**
 * Maps a system palette reference to its seed sentinel color, `0x015A0000 | family << 8 | shadeIndex`,
 * which the runtime replaces with a color computed from the user's seed. Other values give null.
 */
internal fun seedSentinelHex(value: String): String? {
    val match = systemShadeReference.matchEntire(value) ?: return null
    val family = seedFamilies.indexOf(match.groupValues[1])
    val shade = seedShades.indexOf(match.groupValues[2].toInt())
    check(shade >= 0) { "Unknown system palette shade: $value" }
    return "#%08x".format(0x015A0000 or (family shl 8) or shade)
}

private fun Map<String, String>.toSentinels(): Map<String, String> =
    mapValues { (_, value) -> seedSentinelHex(value) ?: value }

internal fun seededOverlayValues(values: OverlayValues): OverlayValues {
    val seeded =
        OverlayValues(
            day = values.day.toSentinels(),
            night = values.night.toSentinels(),
            dayApi34 = null,
            nightApi34 = null,
            dayDrawables = values.dayDrawables.toSentinels(),
            nightDrawables = values.nightDrawables.toSentinels(),
        )
    // A system color left in place would ignore the seed, so fail instead of shipping it.
    listOf(seeded.day, seeded.night, seeded.dayDrawables, seeded.nightDrawables).forEach { map ->
        map.forEach { (name, value) ->
            check("@android:color/system_" !in value) { "No seed sentinel for $name: $value" }
        }
    }
    return seeded
}

private fun writeSeedOverlay(
    assetName: String,
    values: OverlayValues,
): File =
    buildThemeOverlayTable(
        sourceManifest = resourceFile("AndroidManifest.xml"),
        sourcePublic = resourceFile("res/values/public.xml"),
        packageName = packageMetadata.packageName,
        outputFile = resourceFile("assets/piko/$assetName", copy = false),
        values = supportedOverlayValues(seededOverlayValues(values)),
    )

internal fun writeSeedOverlays() {
    writeSeedOverlay("material_you_light_seed.arsc", materialYouOverlayValues(night = false))
    writeSeedOverlay("material_you_light_white_seed.arsc", materialYouOverlayValues(night = false, whiteBackground = true))
    writeSeedOverlay("material_you_dark_seed.arsc", materialYouOverlayValues(night = true))
    writeSeedOverlay("amoled_material_you_seed.arsc", amoledMaterialYouOverlayValues())
}
