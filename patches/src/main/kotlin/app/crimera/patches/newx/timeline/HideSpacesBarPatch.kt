package app.crimera.patches.newx.timeline

import app.crimera.bytecode.RegisterLimit
import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.valueReachesRegister
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.SETTINGS_REGISTRY_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.p0Register
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val FLOW_PACKAGE_PREFIX = "Lkotlinx/coroutines/flow/"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val UNIT_DESCRIPTOR = "Lkotlin/Unit;"
private const val LIST_DESCRIPTOR = "Ljava/util/List;"

private val spacesBarRefreshFingerprint =
    Fingerprint(
        returnType = OBJECT_DESCRIPTOR,
        filters =
            listOf(
                string("DefaultSpacesBarProvider: "),
                string("refresh: isRefresh="),
            ),
    )

private data class SpacesBarStateFlowUpdate(
    val field: FieldReference,
    val setValueMethod: MethodReference,
    val isInterfaceCall: Boolean,
)

private fun resolveSpacesBarItemsStateFlowUpdate(method: Method): SpacesBarStateFlowUpdate {
    val instructions =
        method.implementation?.instructions?.toList()
            ?: throw PatchException("Method has no implementation: ${method.definingClass}->${method.name}")

    val candidates = mutableListOf<SpacesBarStateFlowUpdate>()
    for (igetIndex in instructions.indices) {
        val iget = instructions[igetIndex]
        if (iget.opcode != Opcode.IGET_OBJECT) continue
        val field = (iget as? ReferenceInstruction)?.reference as? FieldReference ?: continue
        if (field.definingClass != method.definingClass) continue
        if (!field.type.startsWith(FLOW_PACKAGE_PREFIX)) continue

        val flowReg = (iget as TwoRegisterInstruction).registerA
        for (callIndex in (igetIndex + 1) until instructions.size) {
            val call = instructions[callIndex]
            val isInterface =
                when (call.opcode) {
                    Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE -> false
                    Opcode.INVOKE_INTERFACE, Opcode.INVOKE_INTERFACE_RANGE -> true
                    else -> continue
                }
            val called = (call as? ReferenceInstruction)?.reference as? MethodReference ?: continue
            if (called.returnType != "V") continue
            if (called.parameterTypes.size != 1 || called.parameterTypes[0].toString() != OBJECT_DESCRIPTOR) continue
            if (!called.definingClass.startsWith(FLOW_PACKAGE_PREFIX)) continue

            val receiverReg =
                when (call) {
                    is FiveRegisterInstruction -> call.registerC
                    is RegisterRangeInstruction -> call.startRegister
                    else -> continue
                }
            if (!instructions.valueReachesRegister(igetIndex, flowReg, callIndex, receiverReg)) continue

            candidates +=
                SpacesBarStateFlowUpdate(
                    field = field,
                    setValueMethod = called,
                    isInterfaceCall = isInterface,
                )
        }
    }

    return requireExactlyOne(
        "NewX Spaces bar items StateFlow update",
        candidates.distinctBy {
            "${it.field.definingClass}->${it.field.name}:${it.field.type}|${it.setValueMethod.definingClass}->${it.setValueMethod.name}:${it.isInterfaceCall}"
        },
    ) { "${it.field.name}:${it.field.type} via ${it.setValueMethod.name}" }
}

@Suppress("unused")
val newXHideSpacesBarPatch =
    patch(
        name = "NewX: Hide Spaces bar",
        description = "Hides the Spaces bar above NewX timelines.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        val hideSpacesBar =
            newXToggle(
                id = "newx.timeline.hide_spaces_bar",
                category = Categories.TIMELINE,
                strings = settingStrings("piko_newx_hide_spaces_bar_title", summary = "piko_newx_hide_spaces_bar_summary"),
                order = 250,
                defaultValue = false,
            )

        execute {
            val refreshMatch =
                requireExactlyOne(
                    "NewX DefaultSpacesBarProvider.refresh",
                    spacesBarRefreshFingerprint.matchAllOrNull().orEmpty(),
                ) { "${it.classDef.type}->${it.method.name}" }
            val refreshMethod = refreshMatch.method
            val stateFlowUpdate = resolveSpacesBarItemsStateFlowUpdate(refreshMethod)

            val unitClass =
                classDefByOrNull(UNIT_DESCRIPTOR)
                    ?: throw PatchException("NewX could not find $UNIT_DESCRIPTOR")
            val unitInstanceField =
                requireExactlyOne(
                    "Kotlin Unit singleton field",
                    unitClass.staticFields.filter { it.type == UNIT_DESCRIPTOR },
                ) { "${it.definingClass}->${it.name}:${it.type}" }

            // Gate DefaultSpacesBarProvider.refresh(isRefresh, continuation) so the provider clears its
            // items StateFlow and skips fetching; pollLoop catches any throwables and sleeps on its
            // default 5-minute interval between ticks.
            refreshMethod.insertHook(index = 0, relocateBranchTargets = false) {
                val settingRegister = scratchRegister(RegisterLimit.BYTE)
                constString(settingRegister, hideSpacesBar.id)
                invokeStatic(
                    methodReference(
                        "$SETTINGS_REGISTRY_DESCRIPTOR->getBooleanOrDefault(Ljava/lang/String;)Z",
                    ),
                    settingRegister,
                )
                moveResult(settingRegister, "Z")
                ifEqz(settingRegister, Target.Original)

                val thisRegister = refreshMethod.p0Register
                val receiverReg =
                    if (thisRegister <= 15) {
                        thisRegister
                    } else {
                        scratchRegister(RegisterLimit.FOUR_BIT).also { dst ->
                            move(dst, thisRegister, stateFlowUpdate.field.definingClass)
                        }
                    }
                val flowReg = scratchRegister(RegisterLimit.FOUR_BIT)
                val emptyListReg = scratchRegister(RegisterLimit.FOUR_BIT)

                iget(flowReg, receiverReg, stateFlowUpdate.field)
                invokeStatic(methodReference("Ljava/util/Collections;->emptyList()$LIST_DESCRIPTOR"))
                moveResult(emptyListReg, LIST_DESCRIPTOR)
                if (stateFlowUpdate.isInterfaceCall) {
                    invokeInterface(stateFlowUpdate.setValueMethod, flowReg, emptyListReg)
                } else {
                    invokeVirtual(stateFlowUpdate.setValueMethod, flowReg, emptyListReg)
                }

                sget(flowReg, unitInstanceField)
                returnObject(flowReg)
            }
        }
    }
