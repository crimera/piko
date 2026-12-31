package app.crimera.patches.newx.misc.sharesheet

import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.misc.inlineactions.provesValueFromInstruction
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.EXTENSION_PACKAGE
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val SCREENSHOT_ITEM_KEY = "screenshot"
private const val SHARE_VIA_ITEM_KEY = "share_via"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"
private const val LIST_ADD = "$LIST_DESCRIPTOR->add(Ljava/lang/Object;)Z"
private const val MOVE_SCREENSHOT_FIRST =
    "$EXTENSION_PACKAGE/misc/ShareSheetItems;->moveScreenshotFirst(Ljava/util/List;Ljava/lang/Object;)V"

/** The share sheet's action row builder, identified by the stable keys it gives its items. */
private object ShareSheetActionRowFingerprint : Fingerprint(
    returnType = "V",
    strings = listOf(SHARE_VIA_ITEM_KEY, "copy_link", SCREENSHOT_ITEM_KEY),
)

private fun Instruction.isConstructorCall() =
    (opcode == Opcode.INVOKE_DIRECT || opcode == Opcode.INVOKE_DIRECT_RANGE) &&
        getReference<MethodReference>()?.name == "<init>"

/**
 * Follows [key] into the item constructed with it, and that item into the `List.add` that appends
 * it to the row. Every step is proven on all control-flow paths. Returns the index of that `add`.
 */
private fun Method.itemAddIndex(code: List<Instruction>, key: String): Int {
    val keyIndex =
        requireExactlyOne(
            "NewX share sheet '$key' item key",
            code.indices.filter { code[it].getReference<StringReference>()?.string == key },
        )
    val keyRegister = (code[keyIndex] as OneRegisterInstruction).registerA
    val constructorIndex =
        requireExactlyOne(
            "NewX share sheet '$key' item constructor",
            code.indices.filter { index ->
                code[index].isConstructorCall() &&
                    code[index].registersUsed.drop(1).any { argument ->
                        provesValueFromInstruction(keyIndex, keyRegister, index, argument)
                    }
            },
        ) { "$it: ${code[it].getReference<MethodReference>()}" }

    val receiver = code[constructorIndex].registersUsed.first()
    val itemType = code[constructorIndex].getReference<MethodReference>()!!.definingClass
    val allocationIndex =
        requireExactlyOne(
            "NewX share sheet '$key' item allocation",
            code.indices.filter { index ->
                code[index].opcode == Opcode.NEW_INSTANCE &&
                    code[index].getReference<TypeReference>()?.type == itemType &&
                    provesValueFromInstruction(
                        index,
                        (code[index] as OneRegisterInstruction).registerA,
                        constructorIndex,
                        receiver,
                    )
            },
        )
    val itemRegister = (code[allocationIndex] as OneRegisterInstruction).registerA
    return requireExactlyOne(
        "NewX share sheet '$key' item List.add",
        code.indices.filter { index ->
            code[index].getReference<MethodReference>()?.toString() == LIST_ADD &&
                provesValueFromInstruction(allocationIndex, itemRegister, index, code[index].registersUsed[1])
        },
    )
}

/** Fails unless one list, produced by a single call, receives the items added at both indices. */
private fun Method.requireSameList(code: List<Instruction>, firstAdd: Int, secondAdd: Int) {
    requireExactlyOne(
        "NewX share sheet action row list",
        code.indices.filter { index ->
            index > 0 &&
                code[index].opcode == Opcode.MOVE_RESULT_OBJECT &&
                code[index - 1].getReference<MethodReference>()?.returnType == LIST_DESCRIPTOR &&
                listOf(firstAdd, secondAdd).all { addIndex ->
                    provesValueFromInstruction(
                        index,
                        (code[index] as OneRegisterInstruction).registerA,
                        addIndex,
                        code[addIndex].registersUsed[0],
                    )
                }
        },
    )
}

@Suppress("unused")
val newXScreenshotFirstInShareSheetPatch =
    patch(
        name = "NewX: Show Screenshot first in share sheet",
        description = "Moves the Screenshot button to the start of the share sheet's action row.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)

        newXToggle(
            id = "newx.post_actions_media.share_sheet_screenshot_first",
            category = Categories.POST_ACTIONS_MEDIA,
            strings = settingStrings("piko_newx_share_sheet_screenshot_first_title"),
            order = 170,
            defaultValue = true,
        )

        execute {
            val actionRow =
                requireExactlyOne(
                    "NewX share sheet action row",
                    ShareSheetActionRowFingerprint.matchAllOrNull().orEmpty(),
                ) { it.originalMethod.toString() }.method

            val instructions = actionRow.instructions.toList()
            val addIndex = actionRow.itemAddIndex(instructions, SCREENSHOT_ITEM_KEY)
            actionRow.requireSameList(
                instructions,
                actionRow.itemAddIndex(instructions, SHARE_VIA_ITEM_KEY),
                addIndex,
            )
            if (instructions[addIndex + 1].opcode == Opcode.MOVE_RESULT) {
                throw PatchException("NewX share sheet screenshot List.add result is unexpectedly used")
            }
            val (listRegister, itemRegister) = instructions[addIndex].registersUsed

            // Labels stay on the original instruction: the path without a screenshot item joins here.
            actionRow.insertHook(index = addIndex + 1, relocateBranchTargets = false) {
                invokeStatic(methodReference(MOVE_SCREENSHOT_FIRST), listRegister, itemRegister)
            }
        }
    }
