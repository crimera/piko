/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.ghostMode

import app.crimera.patches.common.parameterRegisterStart
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PREF_CALL_DESCRIPTOR
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags

private object ReelsSeenRequestFingerprint : Fingerprint(
    filters = listOf(string("clips/write_seen_state/")),
)

private object RecordSeenReelFingerprint : Fingerprint(
    classFingerprint = ReelsSeenRequestFingerprint,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("Ljava/lang/String;", "Ljava/lang/String;"),
    returnType = "V",
)

private object RecordReelProgressFingerprint : Fingerprint(
    classFingerprint = ReelsSeenRequestFingerprint,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    parameters = listOf("L", "Ljava/lang/String;", "J", "J"),
    returnType = "V",
    custom = { method, owner -> method.parameterTypes.firstOrNull() == owner.type },
)

@Suppress("unused")
val pauseReelsWatchHistoryPatch = patch(name = "Pause Reels watch history") {
    dependsOn(settingsPatch)
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    execute {
        // Skip new records before they enter the persistent upload queue.
        // Blocking only the upload would let paused views be sent after resuming.
        listOf(RecordSeenReelFingerprint.method, RecordReelProgressFingerprint.method).forEach { method ->
            check(parameterRegisterStart(method) > 0) { "No local register in ${method.name}" }
            method.addInstructionsWithLabels(
                0,
                """
                $PREF_CALL_DESCRIPTOR->pauseReelsWatchHistory()Z
                move-result v0
                if-eqz v0, :record
                return-void
                """.trimIndent(),
                ExternalLabel("record", method.getInstruction(0)),
            )
        }
        enableSettings("pauseReelsWatchHistory")
    }
}
