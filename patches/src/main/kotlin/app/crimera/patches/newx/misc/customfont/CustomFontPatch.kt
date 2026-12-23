/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.customfont

import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.settings.action
import app.crimera.patches.settings.group
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.toggle
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.FONT_CLASS
import app.crimera.patches.newx.utils.Constants.FONT_UPDATE_DESCRIPTOR
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.common.scopedMatchAllOrNull
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/**
 * Matches the Compose paragraph intrinsics constructor (AndroidParagraphIntrinsics, obfuscated
 * to `androidx/compose/ui/text/platform/d` through 12.26.x and moved to `androidx/compose/ui/text/c`
 * with an added trailing boolean parameter in 12.27.0-alpha.01, and to `androidx/compose/ui/text/b`
 * with a second trailing boolean in 12.52.0). The constructor resolves the
 * paragraph's [android.graphics.Typeface] from the text style and applies it to the
 * paragraph TextPaint. NewX renders Compose-first, so this single constructor carries every
 * text surface (timeline, buttons, settings). Legacy View text has its own dedicated patch
 * set; it is intentionally not hooked here.
 *
 * The scope is the stable `androidx/compose/ui/text` library prefix, narrowed to constructors
 * calling `Paint.setTypeface`. Sibling callers in that prefix (font resolution helpers,
 * MetricAffectingSpan updates) are not constructors, so exactly one match is expected.
 */
private object ComposeParagraphTypefaceFingerprint : Fingerprint(
    definingClass = "androidx/compose/ui/text",
    name = "<init>",
    returnType = "V",
    filters =
        listOf(
            methodCall(
                smali = "Landroid/graphics/Paint;->setTypeface(Landroid/graphics/Typeface;)Landroid/graphics/Typeface;",
            ),
        ),
)

/**
 * Matches Compose's MetricAffectingSpan typeface updates. These run after paragraph
 * initialization and otherwise overwrite the custom typeface for styled text ranges.
 */
private object ComposeSpanTypefaceFingerprint : Fingerprint(
    definingClass = "androidx/compose/ui/text/android/style",
    filters =
        listOf(
            methodCall(
                smali = "Landroid/graphics/Paint;->setTypeface(Landroid/graphics/Typeface;)Landroid/graphics/Typeface;",
            ),
        ),
)

private const val CHAR_SEQUENCE_DESCRIPTOR = "Ljava/lang/CharSequence;"

private const val PROCESS_COMPOSE_EMOJI_DESCRIPTOR =
    "$FONT_UPDATE_DESCRIPTOR->processComposeEmoji($CHAR_SEQUENCE_DESCRIPTOR)$CHAR_SEQUENCE_DESCRIPTOR"

private fun isComposeEmojiProcessingCall(instruction: Instruction): Boolean {
    if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return false
    val reference =
        (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return reference.definingClass.startsWith("Landroidx/emoji2/text/") &&
        reference.parameterTypes == listOf("I", "I", "I", CHAR_SEQUENCE_DESCRIPTOR) &&
        reference.returnType == CHAR_SEQUENCE_DESCRIPTOR
}

private fun isListEmptyCall(instruction: Instruction): Boolean {
    if (instruction.opcode != Opcode.INVOKE_INTERFACE) return false
    val reference =
        (instruction as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return reference.definingClass == "Ljava/util/List;" &&
        reference.name == "isEmpty" &&
        reference.parameterTypes.isEmpty() &&
        reference.returnType == "Z"
}

/**
 * Rewrites the register holding the Compose emoji text through the extension's
 * `processComposeEmoji`.
 *
 * This replaces a plain `addInstructions` insertion, which left incoming branches on the
 * original instruction: the labels stay there, so a path branching to that instruction keeps
 * skipping the hook exactly as before.
 */
private fun MutableMethod.insertEmojiProcessingHook(
    index: Int,
    resultRegister: Int,
) {
    insertHook(index = index, relocateBranchTargets = false) {
        invokeStatic(methodReference(PROCESS_COMPOSE_EMOJI_DESCRIPTOR), resultRegister)
        moveResult(resultRegister, CHAR_SEQUENCE_DESCRIPTOR)
    }
}

private fun MutableMethod.replaceSetTypeface(index: Int, label: String) {
    val instruction = instructions.getOrNull(index)
    if (instruction?.opcode != Opcode.INVOKE_VIRTUAL) {
        throw PatchException("$label typeface anchor is not invoke-virtual")
    }
    val invoke = instruction as Instruction35c
    replaceInstruction(
        index,
        "invoke-static {v${invoke.registerC}, v${invoke.registerD}}, $FONT_UPDATE_DESCRIPTOR->applyTypeface(Landroid/graphics/Paint;Landroid/graphics/Typeface;)V",
    )
}

@Suppress("unused")
val customFontPatch =
    patch(
        name = "NewX: Custom font",
        description = "Customise font style",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        newXSettings {
            category(Categories.APPEARANCE) {
                group(
                    id = "newx.appearance.fonts",
                    strings = settingStrings("piko_newx_font_title", summary = "piko_newx_font_summary"),
                    iconResourceName = "ic_vector_text_size",
                    order = 200,
                ) {
                    toggle(
                        id = "newx.content.system_font.enabled",
                        strings = settingStrings("piko_newx_system_font_title", summary = "piko_newx_system_font_summary"),
                        order = 50,
                        defaultValue = true,
                        rebootApp = true,
                    )
                    toggle(
                        id = "newx.content.custom_font.enabled",
                        strings = settingStrings("piko_newx_custom_font_title", summary = "piko_newx_custom_font_summary"),
                        order = 100,
                        defaultValue = false,
                        rebootApp = true,
                    )
                    action(
                        id = "newx.content.custom_font.add",
                        strings = settingStrings("piko_newx_add_font_title", summary = "piko_newx_add_font_summary"),
                        order = 110,
                        handlerClassDescriptor = "$FONT_CLASS\$AddFontAction;",
                    )
                    action(
                        id = "newx.content.custom_font.delete",
                        strings = settingStrings("piko_newx_delete_font_title"),
                        order = 120,
                        handlerClassDescriptor = "$FONT_CLASS\$DeleteFontAction;",
                    )
                    toggle(
                        id = "newx.content.custom_emoji_font.enabled",
                        strings = settingStrings("piko_newx_custom_emoji_font_title", summary = "piko_newx_custom_emoji_font_summary"),
                        order = 200,
                        defaultValue = false,
                        rebootApp = true,
                    )
                    action(
                        id = "newx.content.custom_emoji_font.add",
                        strings = settingStrings("piko_newx_add_emoji_font_title", summary = "piko_newx_add_emoji_font_summary"),
                        order = 210,
                        handlerClassDescriptor = "$FONT_CLASS\$AddEmojiFontAction;",
                    )
                    action(
                        id = "newx.content.custom_emoji_font.delete",
                        strings = settingStrings("piko_newx_delete_emoji_font_title"),
                        order = 220,
                        handlerClassDescriptor = "$FONT_CLASS\$DeleteEmojiFontAction;",
                    )
                }
            }
        }

        execute {
            val paragraphMatch = requireExactlyOne(
                "NewX Compose paragraph typeface anchor",
                ComposeParagraphTypefaceFingerprint.scopedMatchAll(),
            ) { it.originalMethod.toString() }
            val paragraphMethod = paragraphMatch.method
            if (paragraphMethod.name != "<init>" ||
                paragraphMethod.parameterTypes.size < 6 ||
                paragraphMethod.parameterTypes.firstOrNull()?.toString() != "Ljava/lang/String;"
            ) {
                throw PatchException(
                    "NewX compose paragraph typeface anchor is not the expected intrinsics " +
                        "constructor: $paragraphMethod",
                )
            }
            paragraphMethod.replaceSetTypeface(
                paragraphMatch.instructionMatches.last().index,
                "NewX compose paragraph",
            )

            val spanMatches = ComposeSpanTypefaceFingerprint.scopedMatchAllOrNull().orEmpty()
            val spanMethodNames = spanMatches.map { it.originalMethod.name }.toSet()
            if (spanMatches.size != 2 || spanMethodNames != setOf("updateDrawState", "updateMeasureState")) {
                throw PatchException(
                    "Expected Compose typeface span draw/measure anchors, found " +
                        spanMatches.joinToString { it.originalMethod.toString() },
                )
            }
            spanMatches.forEach { match ->
                match.method.replaceSetTypeface(match.instructionMatches.single().index, "Compose typeface span")
            }

            val emojiIndex = requireExactlyOne(
                "Compose EmojiCompat processing call",
                paragraphMethod.instructions.withIndex().filter { (_, instruction) ->
                    isComposeEmojiProcessingCall(instruction)
                },
            ) { "${it.index}:${it.value}" }.index
            val emojiResultInstruction = paragraphMethod.instructions.getOrNull(emojiIndex + 1)
            if (emojiResultInstruction?.opcode != Opcode.MOVE_RESULT_OBJECT) {
                throw PatchException("Compose EmojiCompat call is not followed by move-result-object")
            }
            val emojiResultRegister =
                (emojiResultInstruction as? OneRegisterInstruction)?.registerA
                    ?: throw PatchException("Compose emoji result register is unavailable")
            val mergeCandidates =
                paragraphMethod.instructions.withIndex().filter { (index, instruction) ->
                    index in (emojiIndex + 1)..(emojiIndex + 20) && isListEmptyCall(instruction)
                }
            if (mergeCandidates.size != 2) {
                throw PatchException(
                    "Expected two list checks after the Compose emoji merge, found " +
                        mergeCandidates.joinToString { "${it.index}:${it.value}" },
                )
            }
            // The first ordered check is the merge boundary; the second is the continuation check.
            val mergeIndex = mergeCandidates.first().index
            val bypassIndex = requireExactlyOne(
                "raw-text Compose emoji bypass",
                paragraphMethod.instructions.withIndex().filter { (index, instruction) ->
                    if (index !in (emojiIndex + 2) until mergeIndex) return@filter false
                    if (instruction.opcode != Opcode.MOVE_OBJECT) return@filter false
                    (instruction as? TwoRegisterInstruction)?.registerA == emojiResultRegister
                },
            ) { "${it.index}:${it.value}" }.index
            // Both hooks rewrite the same emoji-result register at two points on the merge path.
            // The later index is inserted first: the earlier insertion would shift it by two.
            paragraphMethod.insertEmojiProcessingHook(bypassIndex + 1, emojiResultRegister)
            paragraphMethod.insertEmojiProcessingHook(emojiIndex + 2, emojiResultRegister)
        }
    }
