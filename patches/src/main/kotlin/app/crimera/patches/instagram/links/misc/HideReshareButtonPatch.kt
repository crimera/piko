/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.links.misc

import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PREF_CALL_DESCRIPTOR
import app.crimera.patches.instagram.utils.enableSettings
import app.crimera.patches.instagram.utils.hideFeedUfiStates
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.findFreeRegister
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction

// Credits: brosssh
// https://github.com/brosssh/morphe-patches/commit/6a781ef8e0951ad5aa898fa17d094cfbfa5dd9fb

// The hash code of the field of interest. It is used as the key of a hashmap
internal const val notesTag = "enable_media_notes_production"
internal val hashedFieldInteger = notesTag.hashCode()

internal object FeedResponseMediaParserFingerprint : Fingerprint(
    filters =
        listOf(
            string(notesTag),
            literal(hashedFieldInteger),
        ),
    returnType = "Ljava/lang/Boolean;",
)

internal object LiveTreeGetOptionalBooleanFingerprint : Fingerprint(
    name = "getOptionalBooleanValueByHashCode",
    definingClass = "Lcom/instagram/pando/livetree/LiveTreeJNI;",
)

@Suppress("unused")
val hideReshareButtonPatch =
    patch(
        name = "Hide reshare button",
        description = "Hides the reshare button on posts and reels",
    ) {
        dependsOn(settingsPatch)
        compatibleWith(COMPATIBILITY_INSTAGRAM)

        execute {

            // Shared media capabilities also control repost actions in the long-press preview.
            // Keep that behavior when both locations are selected.
            val hideEverywhere = "$PREF_CALL_DESCRIPTOR->hideReshareOnAllSurfaces()Z"

            FeedResponseMediaParserFingerprint.method.apply {
                addInstructionsWithLabels(
                    0,
                    """
                    $hideEverywhere
                    move-result v0
                    if-eqz v0, :piko
                    sget-object v0, Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;
                    return-object v0
                    """.trimMargin(),
                    ExternalLabel("piko", getInstruction(0)),
                )
            }

            // If it's trying to get the value for our field of interest via the Pando native library,
            // force the value to false instead
            LiveTreeGetOptionalBooleanFingerprint.method.addInstructions(
                0,
                """
                const v0, $hashedFieldInteger
                if-ne p1, v0, :nopatch
                $hideEverywhere
                move-result v0
                if-eqz v0, :nopatch
                sget-object v0, Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;
                return-object v0
                :nopatch
                nop
        """,
            )

            // The ALV2 feed state bypasses the Media/Pando getters above. Feed renderers
            // use this state field to hide the entire repost control, including its count.
            hideFeedUfiStates("$PREF_CALL_DESCRIPTOR->hideFeedReshareButton()Z", ", isRepostButtonEnabled=")
            hideReelReshareButton()

            enableSettings("hideReshareButton")
        }
    }

private fun hideReelReshareButton() {
    val reelState = Fingerprint(
        name = "invoke",
        parameters = emptyList(),
        returnType = "Ljava/lang/Object;",
        filters = listOf(
            literal(hashedFieldInteger),
            methodCall(smali = "Ljava/lang/Boolean;->booleanValue()Z"),
            opcode(Opcode.MOVE_RESULT, location = MatchAfterImmediately()),
            opcode(Opcode.IF_EQZ, location = MatchAfterImmediately()),
            string("itas-android"),
        ),
    ).match()
    val gate = reelState.instructionMatches[3].index
    val method = reelState.method
    val hidden = method.getInstruction<BuilderOffsetInstruction>(gate).target.location.index
    val scratch = method.findFreeRegister(gate + 1)
    // All Reels layouts derive the repost button and count from this state, including the server fallback.
    method.addInstructionsWithLabels(
        gate + 1,
        """
        $PREF_CALL_DESCRIPTOR->hideReelReshareButton()Z
        move-result v$scratch
        if-nez v$scratch, :hidden
        """.trimIndent(),
        ExternalLabel("hidden", method.getInstruction(hidden)),
    )
}
