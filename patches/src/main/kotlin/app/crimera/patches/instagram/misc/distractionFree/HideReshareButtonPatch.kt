/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.distractionFree

import app.crimera.patches.instagram.entity.decoder.MEDIA_CLASS_NAME
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PREF_CALL_DESCRIPTOR
import app.crimera.patches.instagram.utils.enableSettings
import app.crimera.patches.instagram.utils.hideFeedUfiStates
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction

// Credits: brosssh
// https://github.com/brosssh/morphe-patches/commit/6a781ef8e0951ad5aa898fa17d094cfbfa5dd9fb

private val mediaNotesFlagHash = "enable_media_notes_production".hashCode()

private object MediaNotesFlagReadFingerprint : Fingerprint(
    definingClass = MEDIA_CLASS_NAME,
    isStatic = false,
    parameters = listOf("I"),
    returnType = "Ljava/lang/Object;",
    filters = listOf(
        literal(mediaNotesFlagHash),
        opcode(Opcode.IF_NE, location = MatchAfterImmediately()),
        fieldAccess(definingClass = "this", opcode = Opcode.IGET_OBJECT, location = MatchAfterImmediately()),
        fieldAccess(type = "Ljava/lang/Boolean;", opcode = Opcode.IGET_OBJECT, location = MatchAfterImmediately()),
        opcode(Opcode.RETURN_OBJECT, location = MatchAfterImmediately()),
    ),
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

            // The model accessor serves every key. Only intercept the matched notes branch.
            MediaNotesFlagReadFingerprint.match().let { match ->
                val read = match.instructionMatches[2].index
                match.method.addInstructions(
                    read,
                    """
                    $hideEverywhere
                    move-result t0
                    if-eqz t0, :piko
                    sget-object t0, Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;
                    return-object t0
                    """.trimIndent(),
                    ExternalLabel("piko", match.method.getInstruction(read)),
                )
            }

            // If it's trying to get the value for our field of interest via the Pando native library,
            // force the value to false instead
            LiveTreeGetOptionalBooleanFingerprint.method.addInstructions(
                0,
                """
                const v0, $mediaNotesFlagHash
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
            literal(mediaNotesFlagHash),
            methodCall(smali = "Ljava/lang/Boolean;->booleanValue()Z"),
            opcode(Opcode.MOVE_RESULT, location = MatchAfterImmediately()),
            opcode(Opcode.IF_EQZ, location = MatchAfterImmediately()),
            string("itas-android"),
        ),
    ).match()
    val gate = reelState.instructionMatches[3].index
    val method = reelState.method
    val hidden = method.getInstruction<BuilderOffsetInstruction>(gate).target.location.index
    // All Reels layouts derive the repost button and count from this state, including the server fallback.
    method.addInstructions(
        gate + 1,
        """
        $PREF_CALL_DESCRIPTOR->hideReelReshareButton()Z
        move-result t0
        if-nez t0, :hidden
        """.trimIndent(),
        ExternalLabel("hidden", method.getInstruction(hidden)),
    )
}
