/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.developerOptions

import app.crimera.patches.instagram.misc.distractionFree.suggestedProfiles.inboxSuggestionsPatch
import app.crimera.patches.instagram.misc.hookFlags.hookFlagChecks
import app.crimera.patches.instagram.misc.hookFlags.hookFlagsPatch
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.packageMetadata
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.morphe.util.inputStreamFromBundledResource

@Suppress("unused")
val recommendedFlagsPatch =
    patch(
        name = "Recommended flags",
        description = "Developer flags suggested by the community",
        default = true,
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)
        dependsOn(settingsPatch, hookFlagsPatch, inboxSuggestionsPatch)
        execute {
            val version = packageMetadata.versionName
            val catalog =
                inputStreamFromBundledResource("instagram/recommended_flags", "$version.json")
                    ?: throw PatchException("Missing recommended flags for Instagram $version")
            catalog.use { input ->
                val asset = resourceFile("assets/piko/recommended_flags.json", copy = false)
                asset.parentFile.mkdirs()
                asset.outputStream().use { input.copyTo(it) }
            }

            enableSettings("recommendedFlags")
            hookFlagChecks(
                overrideCheck = "hasStringOverrideForParam",
                parameters = listOf("L", "Ljava/lang/String;", "J"),
                returnType = "Ljava/lang/String;",
                specifier = 3,
                handler = "handleStringFlags(J)Ljava/lang/String;",
                onOverride = "return-object v0",
            )
            hookFlagChecks(
                overrideCheck = "hasDoubleOverrideForParam",
                parameters = listOf("L", "D", "J"),
                returnType = "D",
                specifier = 4,
                handler = "handleDoubleFlags(J)Ljava/lang/Double;",
                onOverride = """
                    invoke-virtual {v0}, Ljava/lang/Double;->doubleValue()D
                    move-result-wide v0
                    return-wide v0
                """.trimIndent(),
            )
        }
    }
