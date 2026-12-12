package app.crimera.patches.newx.misc.mediatab

import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.removeInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

internal object ProfileTabsEmitFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;", "Lkotlin/coroutines/Continuation;"),
                                                         strings = listOf("x_lite_profile_combined_posts_highlights_enabled"),
                                                         custom = { method, classDef ->
                                                             classDef.type == "Lcom/x/profile/o;" && method.name == "emit"
                                                         },
)

@Suppress("unused")
val newxRestoreOldMediaTabPatch = patch(
    name = "NewX: Restore Old Media Tab",
    description = "Restores the old media tab (photos and videos shared by the account) on profiles.",
) {
    unsupportedOnMount()
    compatibleWith(COMPATIBILITY_NEW_X)
    category("NewX patches")

    execute {
        ProfileTabsEmitFingerprint.method.apply {
            val startIndex = instructions.indexOfFirst { instr ->
                instr.opcode == Opcode.IGET_OBJECT &&
                (instr as? ReferenceInstruction)?.reference?.toString() ==
                "Lcom/x/profile/v;->J:Lkotlinx/coroutines/flow/e3;"
            }
            if (startIndex < 0) error("Could not find v.J field read in Lcom/x/profile/o;->emit")

                val photosIndex = instructions.indexOfFirst { instr ->
                    instr.opcode == Opcode.SGET_OBJECT &&
                    (instr as? ReferenceInstruction)?.reference?.toString() ==
                    "Lcom/x/profile/d1;->Photos:Lcom/x/profile/d1;"
                }
                if (photosIndex < 0) error("Could not find d1.Photos reference in Lcom/x/profile/o;->emit")

                    val storeSlotIndex = (startIndex until photosIndex).first { idx ->
                        val instr = getInstruction(idx)
                        (instr.opcode == Opcode.MOVE_OBJECT_FROM16 || instr.opcode == Opcode.MOVE_OBJECT) &&
                        (instr as TwoRegisterInstruction).registerB == 1
                    }
                    val slotReg = (getInstruction(storeSlotIndex) as OneRegisterInstruction).registerA

                    val nextTabIndex = (photosIndex until instructions.size).first { idx ->
                        val instr = getInstruction(idx)
                        instr.opcode == Opcode.NEW_INSTANCE &&
                        (instr as? ReferenceInstruction)?.reference?.toString() == "Lcom/x/profile/z0;"
                    }

                    val replacementInstructions = listOf(
                        "new-instance v1, Lcom/x/profile/z0;",
                        "sget-object v8, Lcom/x/profile/d1;->Media:Lcom/x/profile/d1;",
                        "const/16 v10, 0xc",
                        "invoke-direct {v1, v8, v6, v14, v10}, Lcom/x/profile/z0;-><init>(Lcom/x/profile/d1;Lcom/x/models/fh;Ljava/util/List;I)V",
                                                         "move-object/from16 v$slotReg, v1",
                    )

                    val span = nextTabIndex - startIndex
                    if (span < replacementInstructions.size) {
                        error("Unexpected instruction span ($span) in com.x.profile.o;->emit")
                    }

                    replacementInstructions.forEachIndexed { offset, smali ->
                        replaceInstruction(startIndex + offset, smali)
                    }

                    val trailingCount = span - replacementInstructions.size
                    if (trailingCount > 0) {
                        removeInstructions(startIndex + replacementInstructions.size, trailingCount)
                    }
        }
    }
}
