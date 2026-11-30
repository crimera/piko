/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.stories

import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PREF_CALL_DESCRIPTOR
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.findFreeRegister
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode

private object StorySwipeUpReplyFingerprint : Fingerprint(
    parameters = listOf("Landroid/view/MotionEvent;", "Landroid/view/MotionEvent;", "Ljava/lang/Object;", "F", "F", "Z"),
    returnType = "Z",
    filters = listOf(
        string("story_swipe_up"),
        methodCall(
            definingClass = "this",
            parameters = listOf("Ljava/lang/Integer;"),
            returnType = "V",
            opcode = Opcode.INVOKE_VIRTUAL,
        ),
        opcode(Opcode.RETURN, location = MatchAfterImmediately()),
        string("reelViewerListenerManager"),
    ),
)

@Suppress("unused")
val disableStorySwipeUpReplyPatch = patch(
    name = "Disable swipe-up quick reactions",
    description = "Adds a setting to prevent swiping up on a story from opening quick reactions",
) {
    dependsOn(settingsPatch)
    compatibleWith(COMPATIBILITY_INSTAGRAM)

    execute {
        StorySwipeUpReplyFingerprint.apply {
            val openReply = instructionMatches[1].index
            val handledReturn = instructionMatches[2].index
            val scratch = method.findFreeRegister(openReply)

            // Consume the swipe as usual so it cannot trigger another gesture handler.
            method.addInstructionsWithLabels(
                openReply,
                """
                $PREF_CALL_DESCRIPTOR->disableStorySwipeUpReply()Z
                move-result v$scratch
                if-nez v$scratch, :handled
                """.trimIndent(),
                ExternalLabel("handled", method.getInstruction(handledReturn)),
            )
        }
        enableSettings("disableStorySwipeUpReply")
    }
}
