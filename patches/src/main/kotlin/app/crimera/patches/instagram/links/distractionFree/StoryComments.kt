/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.links.distractionFree

import app.crimera.patches.instagram.entity.decoder.MEDIA_CLASS_NAME
import app.crimera.patches.instagram.utils.booleanStateField
import app.crimera.patches.instagram.utils.storyBindingFingerprint
import app.crimera.patches.instagram.utils.storyComponentType
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

internal fun hideStoryComments(preferenceCall: String) {
    for (marker in listOf("StoryCommentButtonViewComponent", "StoryCommentButtonMimicAdsViewComponent")) {
        val binding = storyBindingFingerprint(
            storyComponentType(marker),
            filters = listOf(
                opcode(Opcode.CHECK_CAST),
                fieldAccess(type = "Z", opcode = Opcode.IGET_BOOLEAN, location = MatchAfterWithin(5)),
            ),
        )
        val read = binding.instructionMatches.last()
        val registers = read.instruction.registersUsed
        val visible = registers[0]
        // Keep native hidden states; otherwise use the native hide path when disabled.
        binding.method.addInstructions(
            read.index + 1,
            """
            if-eqz v$visible, :original
            $preferenceCall
            move-result v$visible
            xor-int/lit8 v$visible, v$visible, 0x1
            """.trimIndent(),
            ExternalLabel("original", binding.method.getInstruction(read.index + 1)),
        )
    }

    val display = storyComponentType("StoryCommentsDisplayViewComponent")
    val binding = storyBindingFingerprint(
        display,
        filters = listOf(
            opcode(Opcode.CHECK_CAST),
            opcode(Opcode.INSTANCE_OF),
            opcode(Opcode.IF_EQZ, location = MatchAfterImmediately()),
            methodCall(definingClass = display, opcode = Opcode.INVOKE_DIRECT, parameters = emptyList(), returnType = "V", location = MatchAfterImmediately()),
            opcode(Opcode.RETURN_VOID, location = MatchAfterImmediately()),
        ),
    )
    val hidden = binding.instructionMatches[2].instruction.registersUsed.singleOrNull()
        ?: throw PatchException("Expected one story comment display state register")
    if (binding.instructionMatches[1].instruction.registersUsed.firstOrNull() != hidden) {
        throw PatchException("Unexpected story comment display visibility branch")
    }
    // The native hidden-state handler clears every comment provider, including recycled views.
    val branch = binding.instructionMatches[2]
    binding.method.addInstructions(
        branch.index,
        """
        if-nez v$hidden, :original
        $preferenceCall
        move-result v$hidden
        """.trimIndent(),
        ExternalLabel("original", binding.method.getInstruction(branch.index)),
    )

    hideStoryCommentPreviews(preferenceCall)
}

private fun hideStoryCommentPreviews(preferenceCall: String) {
    // The supplier now reads the backing list directly. Its setter still names the field by hash.
    val commentsField = Fingerprint(
        definingClass = MEDIA_CLASS_NAME,
        returnType = "V",
        parameters = listOf("Ljava/util/List;"),
        filters = listOf(
            fieldAccess(type = "Ljava/util/List;", opcode = Opcode.IPUT_OBJECT),
            literal("story_comments".hashCode()),
            methodCall(name = "updateOptionalTreeListByHashCode", location = MatchAfterImmediately()),
        ),
    ).instructionMatches.first().fieldReference
    // The regular and sponsored preview builders now get their comments from this
    // shared supplier. Captions are built separately by the same renderer.
    val supplier = Fingerprint(
        returnType = "Ljava/util/List;",
        parameters = listOf(MEDIA_CLASS_NAME),
        filters = listOf(fieldAccess(reference = commentsField, opcode = Opcode.IGET_OBJECT)),
    ).method
    supplier.addInstructions(
        0,
        """
        $preferenceCall
        move-result t0
        if-eqz t0, :original
        invoke-static {}, Ljava/util/Collections;->emptyList()Ljava/util/List;
        move-result-object t0
        return-object t0
        """.trimIndent(),
        ExternalLabel("original", supplier.getInstruction(0)),
    )

    val marker = "ViewState(showCommentButton="
    val buttonField = booleanStateField(marker, marker)
    val hintField = booleanStateField(marker, ", showSelfStoryHint=")
    val renderer = Fingerprint(
        returnType = "V",
        filters = listOf(fieldAccess(reference = buttonField, opcode = Opcode.IGET_BOOLEAN)),
    ).method
    for ((field, expectedReads) in listOf(buttonField to 2, hintField to 3)) {
        val reads = renderer.implementation!!.instructions.withIndex().filter {
            it.value.opcode == Opcode.IGET_BOOLEAN && it.value.getReference<FieldReference>() == field
        }
        if (reads.size != expectedReads) {
            throw PatchException("Unexpected story comment visibility reads: $field")
        }
        reads.reversed().forEach { (index, instruction) ->
            val registers = instruction.registersUsed
            if (registers.size != 2) throw PatchException("Expected story comment visibility registers")
            val visible = registers[0]
            renderer.addInstructions(
                index + 1,
                """
                if-eqz v$visible, :original
                $preferenceCall
                move-result v$visible
                xor-int/lit8 v$visible, v$visible, 0x1
                """.trimIndent(),
                ExternalLabel("original", renderer.getInstruction(index + 1)),
            )
        }
    }
}
