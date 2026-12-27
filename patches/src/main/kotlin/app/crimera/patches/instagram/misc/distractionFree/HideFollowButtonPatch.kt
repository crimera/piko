/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.distractionFree

import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PREF_DESCRIPTOR
import app.crimera.patches.instagram.utils.enableSettings
import app.crimera.patches.instagram.utils.storyBindingFingerprint
import app.crimera.patches.instagram.utils.storyComponentType
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode

@Suppress("unused")
val hideFollowButtonPatch = patch(
    name = "Hide follow button",
    description = "Hides the follow button on feed posts, reels and stories.",
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)
    dependsOn(settingsPatch)

    execute {
        hideFeedFollowButton()
        hideReelFollowButton()
        hideStoryFollowButton()

        enableSettings("hideFollowButton")
    }
}

private fun hideFeedFollowButton() {
    // Changing the shared button would also affect comments, suggestions and Reels.
    val header = Fingerprint(
        returnType = "L",
        parameters = listOf("L"),
        filters = listOf(
            string(
                "null cannot be cast to non-null type " +
                    "instagram.features.feed.ui.rows.mediaheader.domain.uicontract.MediaHeaderUiState",
            ),

            opcode(Opcode.IF_EQZ),
            fieldAccess(opcode = Opcode.IGET_OBJECT, location = MatchAfterImmediately()),
            fieldAccess(type = "Z", opcode = Opcode.IGET_BOOLEAN, location = MatchAfterImmediately()),
            opcode(Opcode.IF_NEZ, MatchAfterImmediately()),
            literal(1, location = MatchAfterImmediately()),
            methodCall(
                name = "getValue",
                returnType = "Ljava/lang/Object;",
                location = MatchAfterImmediately(),
            ),

            string("feed_timeline"),
            opcode(Opcode.IF_EQZ),
            fieldAccess(type = "Z", opcode = Opcode.IGET_BOOLEAN, location = MatchAfterImmediately()),
            opcode(Opcode.IF_NEZ, MatchAfterImmediately()),
            opcode(Opcode.IF_EQZ, MatchAfterImmediately()),
            methodCall(
                smali = "Ljava/lang/Enum;->name()Ljava/lang/String;",
                location = MatchAfterImmediately(),
            ),
            opcode(Opcode.MOVE_RESULT_OBJECT, MatchAfterImmediately()),
            string("feed_live_preview_follow_", location = MatchAfterImmediately()),
        ),
    ).match()

    val layoutCheck = header.instructionMatches[1]
    val renderCheck = header.instructionMatches[8]
    val register = layoutCheck.instruction.registersUsed.singleOrNull()
        ?: throw PatchException("Expected one feed follow button visibility register")

    if (renderCheck.instruction.registersUsed != listOf(register)) {
        throw PatchException("Unexpected feed follow button visibility branch")
    }

    header.method.addInstructionsAtControlFlowLabel(
        layoutCheck.index,
        """
        invoke-static/range {v$register .. v$register}, $PREF_DESCRIPTOR->showFeedFollowButton(Z)Z
        move-result v$register
        """.trimIndent(),
    )
}

private fun hideReelFollowButton() {
    val reels = Fingerprint(
        returnType = "L",
        filters = listOf(
            fieldAccess(
                definingClass = "Lcom/instagram/clips/intf/ClipsViewerSource;",
                opcode = Opcode.SGET_OBJECT,
            ),
            opcode(Opcode.IF_EQ, MatchAfterImmediately()),
            opcode(Opcode.MOVE_OBJECT_FROM16, MatchAfterImmediately()),
            fieldAccess(
                definingClass = "Lcom/instagram/clips/intf/ClipsViewerConfig;",
                type = "Z",
                opcode = Opcode.IGET_BOOLEAN,
                location = MatchAfterImmediately(),
            ),
            literal(1, location = MatchAfterImmediately()),
            opcode(Opcode.IF_EQZ, MatchAfterImmediately()),
            literal(0, location = MatchAfterImmediately()),
            string("clips_viewer_follow_button"),
        ),
    ).match()

    val enabled = reels.instructionMatches[4]
    val disabled = reels.instructionMatches[6]
    val register = disabled.instruction.registersUsed.singleOrNull()
        ?: throw PatchException("Expected one Reels follow button visibility register")

    if (enabled.instruction.registersUsed != listOf(register)) {
        throw PatchException("Unexpected Reels follow button visibility result")
    }

    // The visible branch jumps past the instruction that sets the flag to zero.
    reels.method.addInstructionsAtControlFlowLabel(
        disabled.index + 1,
        """
        invoke-static/range {v$register .. v$register}, $PREF_DESCRIPTOR->showReelsFollowButton(Z)Z
        move-result v$register
        """.trimIndent(),
    )
}

private fun hideStoryFollowButton() {
    val binding = storyBindingFingerprint(
        storyComponentType("StoryFollowButtonViewComponent"),
        filters = listOf(
            opcode(Opcode.CHECK_CAST),
            methodCall(smali = "Ljava/lang/Number;->intValue()I"),
            opcode(Opcode.MOVE_RESULT, MatchAfterImmediately()),
            literal(8, location = MatchAfterImmediately()),
            opcode(Opcode.IF_EQZ, MatchAfterImmediately()),
        ),
    )

    val state = binding.instructionMatches[2]
    val visibilityCheck = binding.instructionMatches[4]
    val register = state.instruction.registersUsed.singleOrNull()
        ?: throw PatchException("Expected one story follow button state register")

    if (visibilityCheck.instruction.registersUsed != listOf(register)) {
        throw PatchException("Unexpected story follow button visibility branch")
    }

    // State zero uses the native path that hides both story follow button variants.
    binding.method.addInstructions(
        state.index + 1,
        """
        invoke-static/range {v$register .. v$register}, $PREF_DESCRIPTOR->storyFollowButtonState(I)I
        move-result v$register
        """.trimIndent(),
    )
}
