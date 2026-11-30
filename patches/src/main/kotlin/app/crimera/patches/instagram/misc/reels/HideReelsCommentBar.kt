/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.reels

import app.crimera.patches.common.parameterRegisterStart
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resourceLiteral
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction

private const val VIEWER_SOURCE = "Lcom/instagram/clips/intf/ClipsViewerSource;"
private const val VIEW = "Landroid/view/View;"
private const val INTEGER = "Ljava/lang/Integer;"
private const val COMMENT_BAR = "$PATCHES_DESCRIPTOR/ReelsCommentBar;"
private const val SHOULD_HIDE = "$COMMENT_BAR->shouldHide(Ljava/lang/Enum;)Z"

private object NativeCommentBar : Fingerprint(
    name = "onViewCreated",
    parameters = listOf(VIEW, "Landroid/os/Bundle;"),
    returnType = "V",
    filters = listOf(
        resourceLiteral(ResourceType.ID, "comment_composer_text_view"),
        methodCall(smali = "$VIEW->requireViewById(I)$VIEW", location = MatchAfterImmediately()),
        opcode(Opcode.MOVE_RESULT_OBJECT, location = MatchAfterImmediately()),
        fieldAccess(definingClass = "this", type = VIEW, opcode = Opcode.IPUT_OBJECT, location = MatchAfterImmediately()),
        fieldAccess(definingClass = "this", type = VIEWER_SOURCE, opcode = Opcode.IGET_OBJECT),
        resourceLiteral(ResourceType.ID, "clips_viewer_cta_button_stub"),
        opcode(Opcode.RETURN_VOID),
    ),
)

// Instagram uses the same view for a tagged user's name when the viewer supplies a label.
private object TaggedMediaLabel : Fingerprint(
    parameters = emptyList(), returnType = "V",
    filters = listOf(
        fieldAccess(definingClass = "this", opcode = Opcode.IGET_OBJECT),
        opcode(Opcode.INSTANCE_OF, location = MatchAfterImmediately()),
        fieldAccess(type = "Ljava/lang/String;", opcode = Opcode.IGET_OBJECT),
        methodCall(smali = "Landroid/widget/TextView;->setText(Ljava/lang/CharSequence;)V"),
    ),
)

private object CommentBarAction : Fingerprint(
    parameters = emptyList(), returnType = "V",
    filters = listOf(
        fieldAccess(definingClass = "this", opcode = Opcode.IGET_OBJECT),
        methodCall(parameters = emptyList(), returnType = INTEGER, location = MatchAfterImmediately()),
        methodCall(parameters = emptyList(), returnType = INTEGER),
        methodCall(smali = "Lcom/instagram/igds/components/mediabutton/IgdsMediaButton;->setLabel(Ljava/lang/CharSequence;)V"),
    ),
)

private object InlineCommentBar : Fingerprint(
    parameters = listOf("Lcom/instagram/clips/intf/ClipsViewerConfig;", "L", "L"),
    returnType = "L",
    filters = listOf(
        methodCall(parameters = listOf(VIEWER_SOURCE, USER_SESSION_CLASS, "Z", "Z", "Z"), returnType = "Z"),
        opcode(Opcode.MOVE_RESULT, location = MatchAfterImmediately()),
        opcode(Opcode.IF_NEZ, location = MatchAfterImmediately()),
        fieldAccess(definingClass = VIEWER_SOURCE, type = VIEWER_SOURCE, opcode = Opcode.SGET_OBJECT, location = MatchAfterImmediately()),
        opcode(Opcode.IF_EQ, location = MatchAfterImmediately()),
        literal("enable_comment_composer_in_viewer".hashCode()),
        methodCall(parameters = listOf("I"), returnType = "Z", location = MatchAfterImmediately()),
    ),
)

@Suppress("unused")
val hideReelsCommentBarPatch = patch(
    name = "Hide Reels comment bar",
    description = "Hides the comment bar at the bottom of Reels",
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)
    dependsOn(settingsPatch)

    execute {
        val native = NativeCommentBar.match()
        val action = CommentBarAction.match(native.originalClassDef).instructionMatches
        val custom = TaggedMediaLabel.match(native.originalClassDef).instructionMatches
        val config = action[0].fieldReference
        val customLabel = custom[2].fieldReference
        require(config == custom[0].fieldReference && (1..2).all { action[it].methodReference.definingClass == config.type })
        val prompt = native.instructionMatches[3].fieldReference
        val source = native.instructionMatches[4].fieldReference
        val receiver = parameterRegisterStart(native.method)
        require(receiver in 3..15)
        native.method.addInstructionsAtControlFlowLabel(native.instructionMatches.last().index, """
            iget-object v0, p0, $prompt
            if-eqz v0, :done
            iget-object v1, p0, $source
            invoke-static {v1}, $SHOULD_HIDE
            move-result v1
            if-eqz v1, :done
            iget-object v1, p0, $config
            instance-of v2, v1, ${customLabel.definingClass}
            if-eqz v2, :comment
            move-object v2, v1
            check-cast v2, ${customLabel.definingClass}
            iget-object v2, v2, $customLabel
            if-nez v2, :done
            :comment
            invoke-virtual {v1}, ${action[1].methodReference}
            move-result-object v2
            invoke-virtual {v1}, ${action[2].methodReference}
            move-result-object v1
            invoke-static {v0, v2, v1}, $COMMENT_BAR->removePrompt($VIEW$INTEGER$INTEGER)V
            :done
            nop
        """.trimIndent())

        // The inline renderer and its layout calculation must both take their native hidden branch.
        val inline = InlineCommentBar.matchAll()
        require(inline.size == 2) { "Expected the Reels inline comment bar and its layout calculation" }
        for (match in inline) {
            val read = match.instructionMatches[3]
            val branch = match.instructionMatches[4]
            val scratch = read.instruction.registersUsed.single()
            val (viewer, excluded) = branch.instruction.registersUsed
            require(excluded == scratch && viewer != scratch)
            val hidden = match.method.getInstruction<BuilderOffsetInstruction>(branch.index).target.location.index
            match.method.addInstructionsWithLabels(read.index, """
                invoke-static/range {v$viewer .. v$viewer}, $SHOULD_HIDE
                move-result v$scratch
                if-nez v$scratch, :hidden
            """.trimIndent(), ExternalLabel("hidden", match.method.getInstruction(hidden)))
        }

        enableSettings("hideReelsCommentBar")
    }
}
