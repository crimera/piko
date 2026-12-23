/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.dm

import app.crimera.patches.instagram.misc.extension.sharedExtensionPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.anyInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.literal
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.string
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val HELPER = "$PATCHES_DESCRIPTOR/dm/BidiStyle;"
private const val CHAR_SEQUENCE = "Ljava/lang/CharSequence;"
private const val STRING = "Ljava/lang/String;"
private const val MAP = "Ljava/util/Map;"
private const val FUNCTION = "Lkotlin/jvm/functions/Function1;"

/** Compose's AndroidParagraphIntrinsics constructor. */
private object ParagraphIntrinsicsFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    parameters = listOf("L", "L", "L", STRING, "Ljava/util/List;", "Ljava/util/List;"),
    filters = listOf(string("Invalid TextDirection.")),
)

private object ComposeCommentFingerprint : Fingerprint(
    returnType = "V",
    isStatic = true,
    filters = listOf(
        string("hash_tag"),
        // 461 reads this tag from a string table, where it is entry 1685.
        anyInstruction(string("row_comment_textview_comment"), literal(1685)),
    ),
)

private object LithoCommentTextFingerprint : Fingerprint(
    name = "invoke",
    returnType = "Ljava/lang/Object;",
    parameters = listOf(),
    filters = listOf(string("\u2067"), string("\u2069"), string("\u2066"), string("\u200f"), string("\u200e")),
)

/** Sent and received messages, and the quoted message shown above a reply. */
private object MessageBodyFingerprint : Fingerprint(
    returnType = "V",
    isStatic = true,
    filters = listOf(string("TextMessageInternal")),
)

/** The reply shown under a quoted message. */
private object ReplyBodyFingerprint : Fingerprint(
    returnType = "V",
    isStatic = true,
    filters = listOf(string("ExpandableTextMessageInternal")),
)

/** Absent where the message composer is still a platform EditText, which already follows its content. */
private object ComposeMessageEditorFingerprint : Fingerprint(
    name = "invoke",
    returnType = "Ljava/lang/Object;",
    filters = listOf(string("row_thread_composer_edittext")),
)

private fun MethodReference.types() = parameterTypes.map(CharSequence::toString)

/** Register of a static call's parameter, relative to the first one. */
private fun List<String>.registerOffset(parameter: Int) =
    parameter + take(parameter).count { it == "J" || it == "D" }

private val Instruction.firstRegister get() = (this as RegisterRangeInstruction).startRegister

private fun MutableMethod.rangeCalls(predicate: (List<String>) -> Boolean) =
    instructions.withIndex().filter { (_, instruction) ->
        instruction.opcode == Opcode.INVOKE_STATIC_RANGE &&
            predicate(instruction.getReference<MethodReference>()!!.types())
    }

@Suppress("unused")
val bidiPatch = patch(
    name = "Fix bidirectional text",
    description = "Lays out direct messages and comments in the direction of their own text " +
        "instead of the app language, so mixed right-to-left and left-to-right text keeps its order.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_INSTAGRAM)
    dependsOn(sharedExtensionPatch)

    execute {
        val intrinsics = ParagraphIntrinsicsFingerprint.method
        val textStyle = intrinsics.parameterTypes.first().toString()

        // Paragraph layout: honour the marker set by the comment and message hooks below.
        val textIndex = intrinsics.instructions.indexOfFirst {
            it.opcode == Opcode.IPUT_OBJECT && it.getReference<FieldReference>()?.type == CHAR_SEQUENCE
        }
        if (textIndex < 0) throw PatchException("Paragraph text field not found")
        val textRegister = intrinsics.getInstruction<TwoRegisterInstruction>(textIndex).registerA
        val styleParameter = intrinsics.implementation!!.registerCount - intrinsics.parameterTypes.size
        intrinsics.addInstructionsAtControlFlowLabel(
            textIndex,
            """
                move-object/from16 t0, v$styleParameter
                move-object/from16 t1, v$textRegister
                invoke-static { t0, t1 }, $HELPER->layoutMentions(Ljava/lang/Object;$CHAR_SEQUENCE)$CHAR_SEQUENCE
                move-result-object v$textRegister
            """,
        )
        val directionIndex = intrinsics.instructions.zipWithNext().indexOfFirst { (paragraph, direction) ->
            paragraph.opcode == Opcode.IGET_OBJECT && direction.opcode == Opcode.IGET &&
                paragraph.getReference<FieldReference>()?.definingClass == textStyle
        } + 1
        if (directionIndex !in 1 until ParagraphIntrinsicsFingerprint.instructionMatches.first().index) {
            throw PatchException("Paragraph direction not found")
        }
        val directionRegister = intrinsics.getInstruction<TwoRegisterInstruction>(directionIndex).registerA
        intrinsics.addInstructions(
            directionIndex + 1,
            """
                invoke-static/range { v$directionRegister .. v$directionRegister }, $HELPER->layoutDirection(I)I
                move-result v$directionRegister
            """,
        )

        // Comments.
        val comment = ComposeCommentFingerprint.method
        val tagIndex = ComposeCommentFingerprint.instructionMatches.last().index
        val (commentIndex, commentCall) = comment.rangeCalls { textStyle in it && MAP in it && FUNCTION in it }
            .firstOrNull { it.index > tagIndex } ?: throw PatchException("Comment text call not found")
        val commentTypes = commentCall.getReference<MethodReference>()!!.types()
        val commentStyleParameter = commentTypes.indexOf(textStyle)
        val annotatedString = commentTypes[commentStyleParameter - 1]
        val commentStyle = commentCall.firstRegister + commentTypes.registerOffset(commentStyleParameter)
        comment.addInstructions(
            commentIndex,
            """
                invoke-static/range { v${commentStyle - 1} .. v$commentStyle }, $HELPER->comment(${CHAR_SEQUENCE}Ljava/lang/Object;)Ljava/lang/Object;
                move-result-object v$commentStyle
                check-cast v$commentStyle, $textStyle
            """,
        )

        LithoCommentTextFingerprint.method.apply {
            instructions.withIndex().filter { it.value.opcode == Opcode.RETURN_OBJECT }.asReversed()
                .forEach { (index, instruction) ->
                    val result = (instruction as OneRegisterInstruction).registerA
                    addInstructionsAtControlFlowLabel(
                        index,
                        """
                            invoke-static/range { v$result .. v$result }, $HELPER->commentText(Ljava/lang/Object;)Ljava/lang/Object;
                            move-result-object v$result
                        """,
                    )
                }
        }

        // Messages use one renderer for plain text and another for styled text, which is text with links
        // or mentions and every quoted message.
        for (message in listOf(MessageBodyFingerprint.method, ReplyBodyFingerprint.method)) {
            val messageCalls = message.rangeCalls { types ->
                textStyle in types && FUNCTION in types && types.last() == "Z"
            }
            if (messageCalls.isEmpty()) throw PatchException("Message text call not found")
            messageCalls.asReversed().forEach { (index, call) ->
                val reference = call.getReference<MethodReference>()!!
                val types = reference.types()
                val renderer = mutableClassDefBy(reference.definingClass).methods.first {
                    it.name == reference.name && it.parameterTypes.map(CharSequence::toString) == types
                }.instructions.toList()

                // The renderer reads its default style when a bit of the last int argument is set:
                // and-int/lit16 bit, if-eqz, sget-object local, invoke-interface composer.consume(local).
                val localIndex = renderer.indices.first {
                    renderer[it].opcode == Opcode.SGET_OBJECT && renderer.getOrNull(it + 3)?.opcode == Opcode.CHECK_CAST &&
                        renderer[it + 3].getReference<TypeReference>()?.type == textStyle
                }
                val styleBit = (renderer[localIndex - 2] as NarrowLiteralInstruction).narrowLiteral
                val local = renderer[localIndex].getReference<FieldReference>()
                val consume = renderer[localIndex + 1].getReference<MethodReference>()

                val first = call.firstRegister
                val style = first + types.registerOffset(types.indexOf(textStyle))
                val textParameter = types.indexOf(annotatedString).takeIf { it >= 0 } ?: types.indexOf(STRING)
                val text = first + types.registerOffset(textParameter)
                val mask = first + types.registerOffset(types.lastIndexOf("I"))
                message.addInstructions(
                    index,
                    """
                        move-object/from16 t0, v$first
                        sget-object t1, $local
                        invoke-interface { t0, t1 }, $consume
                        move-result-object t1
                        move-object/from16 t0, v$style
                        move-object/from16 t2, v$text
                        invoke-static { t0, t1, t2 }, $HELPER->message(Ljava/lang/Object;Ljava/lang/Object;$CHAR_SEQUENCE)Ljava/lang/Object;
                        move-result-object v$style
                        check-cast v$style, $textStyle
                        const t0, ${styleBit.inv()}
                        and-int v$mask, v$mask, t0
                    """,
                )
            }
        }

        ComposeMessageEditorFingerprint.matchOrNull()?.let { match ->
            val editorTag = match.instructionMatches.last().index
            val (index, call) = match.method.rangeCalls { textStyle in it && FUNCTION in it && it.last() == "Z" }
                .firstOrNull { it.index > editorTag } ?: throw PatchException("Message editor call not found")
            val types = call.getReference<MethodReference>()!!.types()
            val styleParameterIndex = types.indexOf(textStyle)
            val style = call.firstRegister + types.registerOffset(styleParameterIndex)
            match.method.addInstructions(
                index,
                """
                    move-object/from16 t0, v$style
                    move-object/from16 t1, v${style + 2}
                    invoke-static { t0, t1 }, $HELPER->composer(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;
                    move-result-object v$style
                    check-cast v$style, $textStyle
                """,
            )
        }
    }
}
