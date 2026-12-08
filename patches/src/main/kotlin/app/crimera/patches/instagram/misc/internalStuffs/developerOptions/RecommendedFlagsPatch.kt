/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.internalStuffs.developerOptions

import app.crimera.patches.instagram.misc.hookFlags.hookFlagsPatch
import app.crimera.patches.instagram.misc.hookFlags.StringFlagCheckMethodFingerprint
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.HOOK_FLAGS_DESCRIPTOR
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch

private object DoubleFlagCheckMethodFingerprint : Fingerprint(
    classFingerprint = StringFlagCheckMethodFingerprint,
    returnType = "D",
    parameters = listOf("L", "D", "J"),
)

@Suppress("unused")
val recommendedFlagsPatch =
    patch(
        name = "Recommended flags",
        description = "Developer flags suggested by the community",
        default = true,
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)
        dependsOn(settingsPatch, hookFlagsPatch)
        execute {
            enableSettings("recommendedFlags")
            StringFlagCheckMethodFingerprint.method.addInstructions(
                0,
                """
                invoke-static/range {p3 .. p4}, $HOOK_FLAGS_DESCRIPTOR->handleStringFlags(J)Ljava/lang/String;
                move-result-object v0
                if-eqz v0, :original
                return-object v0
                :original
                nop
                """.trimIndent(),
            )
            DoubleFlagCheckMethodFingerprint.method.addInstructions(
                0,
                """
                invoke-static/range {p4 .. p5}, $HOOK_FLAGS_DESCRIPTOR->handleDoubleFlags(J)Ljava/lang/Double;
                move-result-object v0
                if-eqz v0, :original
                invoke-virtual {v0}, Ljava/lang/Double;->doubleValue()D
                move-result-wide v0
                return-wide v0
                :original
                nop
                """.trimIndent(),
            )
        }
    }
