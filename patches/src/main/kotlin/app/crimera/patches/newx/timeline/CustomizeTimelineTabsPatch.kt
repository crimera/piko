package app.crimera.patches.newx.timeline

import app.crimera.patches.newx.misc.inlineactions.nextUseOf
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.Groups
import app.crimera.patches.settings.choice
import app.crimera.patches.settings.group
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.singleChoice
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.TIMELINE_TAB_FILTER_DESCRIPTOR
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.OBJECT_MOVE_OPCODES
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.VariableRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val OBJECT_ARRAY_DESCRIPTOR = "[Ljava/lang/Object;"
private const val OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
private const val TOPIC_FILTER_FLAG = "co_timeline_topic_filter_enabled"
private const val TIMELINE_TAB_FILTER_METHOD =
    "$TIMELINE_TAB_FILTER_DESCRIPTOR->filter($OBJECT_DESCRIPTOR)$OBJECT_DESCRIPTOR"

private object HomeTabbedComponentFingerprint : Fingerprint(
    name = "<init>",
    returnType = "V",
    filters = listOf(string(TOPIC_FILTER_FLAG)),
    custom = { method, _ ->
        method.hasHomeTabRouteCreation()
    },
)

private data class HomeTabRouteCreation(
    val arrayIndex: Int,
    val arrayResultRegister: Int,
)

@Suppress("unused")
val customizeNewXTimelineTabsPatch =
    patch(
        name = "NewX: Customize timeline tabs",
        description = "Lets you hide the For You or Following tab from the NewX home timeline.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXExtensionPatch)

        newXSettings {
            category(Categories.TIMELINE) {
                group(Groups.TIMELINE_TABS) {
                    singleChoice(
                        id = "newx.timeline.tab_visibility",
                        strings = settingStrings("piko_newx_timeline_tabs_title", summary = "piko_newx_timeline_tabs_summary"),
                        order = 100,
                        defaultValue = "show_both",
                        rebootApp = true,
                        options =
                            listOf(
                                choice("show_both", "piko_newx_timeline_tabs_show_both"),
                                choice("hide_for_you", "piko_newx_timeline_tabs_hide_for_you"),
                                choice("hide_following", "piko_newx_timeline_tabs_hide_following"),
                            ),
                    )
                }
            }
        }

        execute {
            val match = requireExactlyOne(
                "NewX HomeTabbedComponent constructor",
                HomeTabbedComponentFingerprint.scopedMatchAll(),
            ) { it.originalMethod.toString() }
            val creation = match.method.resolveHomeTabRouteCreation()
            val register = creation.arrayResultRegister

            match.method.insertHook(
                index = creation.arrayIndex + 2,
                // The old plain insertion never moved labels off the list factory call, so any
                // branch that reached it kept skipping the filter and has to keep doing so.
                relocateBranchTargets = false,
            ) {
                invokeStatic(methodReference(TIMELINE_TAB_FILTER_METHOD), register)
                moveResult(register, OBJECT_DESCRIPTOR)
                checkCast(register, OBJECT_ARRAY_DESCRIPTOR)
            }
        }
    }

private fun Method.hasHomeTabRouteCreation(): Boolean {
    val methodInstructions = implementation?.instructions?.toList() ?: return false
    return methodInstructions.indices.any { index ->
        methodInstructions.isHomeTabRouteArray(index) &&
            hasHomeTabListFactory(index, p0Register)
    }
}
private fun MutableMethod.resolveHomeTabRouteCreation(): HomeTabRouteCreation {
    val arrayIndex = requireExactlyOne(
        "NewX home tab route array in $this",
        instructions.indices.filter { index ->
            instructions.isHomeTabRouteArray(index) &&
                hasHomeTabListFactory(index, p0Register)
        },
    )
    val result = instructions[arrayIndex + 1] as? OneRegisterInstruction
        ?: throw PatchException("NewX home tab route result has no destination register in $this")
    return HomeTabRouteCreation(arrayIndex, result.registerA)
}

private fun List<Instruction>.isHomeTabRouteArray(index: Int): Boolean {
    val instruction = getOrNull(index) ?: return false
    if (instruction.opcode != Opcode.FILLED_NEW_ARRAY &&
        instruction.opcode != Opcode.FILLED_NEW_ARRAY_RANGE
    ) {
        return false
    }
    if ((instruction as? VariableRegisterInstruction)?.registerCount != 2) return false
    val arrayType = instruction.getReference<TypeReference>()?.type ?: return false
    // The route element descriptor changes between declared releases. The
    // following immutable-list factory is the semantic discriminator, so do
    // not make that obfuscated descriptor part of the fingerprint.
    return arrayType.startsWith("[L") && arrayType.endsWith(';')
}

private fun Method.hasHomeTabListFactory(
    arrayIndex: Int,
    receiverRegister: Int,
): Boolean {
    val code = implementation?.instructions?.toList() ?: return false
    val arrayResult = code.getOrNull(arrayIndex + 1) ?: return false
    if (arrayResult.opcode != Opcode.MOVE_RESULT_OBJECT) return false
    val arrayRegister = (arrayResult as? OneRegisterInstruction)?.registerA ?: return false

    val factoryIndex = nextUseOf(arrayRegister, arrayIndex + 1) ?: return false
    val factory = code[factoryIndex]
    if (factory.opcode != Opcode.INVOKE_STATIC &&
        factory.opcode != Opcode.INVOKE_STATIC_RANGE
    ) {
        return false
    }
    val reference = factory.getReference<MethodReference>() ?: return false
    if (reference.parameterTypes.map(CharSequence::toString) != listOf(OBJECT_ARRAY_DESCRIPTOR)) {
        return false
    }
    if (factory.registersUsed != listOf(arrayRegister)) return false
    val returnType = reference.returnType
    if (!returnType.startsWith("L") || !returnType.endsWith(';') || returnType == OBJECT_DESCRIPTOR) {
        return false
    }
    val resultInstruction = code.getOrNull(factoryIndex + 1) ?: return false
    if (resultInstruction.opcode != Opcode.MOVE_RESULT_OBJECT) return false
    val resultRegister = (resultInstruction as? OneRegisterInstruction)?.registerA ?: return false

    return code.hasSingleHomeTabFieldConsumer(
        startIndex = factoryIndex + 2,
        resultRegister = resultRegister,
        returnType = returnType,
        receiverRegister = receiverRegister,
    )
}

private fun List<Instruction>.hasSingleHomeTabFieldConsumer(
    startIndex: Int,
    resultRegister: Int,
    returnType: String,
    receiverRegister: Int,
): Boolean {
    val receiverAliases = linkedSetOf(receiverRegister)
    for (index in 0 until startIndex) {
        val instruction = this[index]
        if (instruction.opcode !in OBJECT_MOVE_OPCODES) continue
        val move = instruction as? TwoRegisterInstruction ?: continue
        if (move.registerB in receiverAliases) receiverAliases += move.registerA else receiverAliases -= move.registerA
    }
    val valueRegisters = linkedSetOf(resultRegister)
    var consumerCount = 0
    for (index in startIndex until size) {
        val instruction = this[index]

        if (instruction.opcode in OBJECT_MOVE_OPCODES) {
            val move = instruction as? TwoRegisterInstruction ?: return false
            if (move.registerB in valueRegisters) valueRegisters += move.registerA else valueRegisters -= move.registerA
            if (move.registerB in receiverAliases) receiverAliases += move.registerA else receiverAliases -= move.registerA
            continue
        }

        if (instruction.opcode == Opcode.IPUT_OBJECT) {
            val field = instruction.getReference<FieldReference>() ?: return false
            val store = instruction as? TwoRegisterInstruction ?: return false
            if (store.registerA in valueRegisters) {
                if (field.type != returnType || store.registerB !in receiverAliases) return false
                consumerCount++
                valueRegisters -= store.registerA
            }
            continue
        }

        if (instruction.registersUsed.any { it in valueRegisters }) return false
    }

    return consumerCount == 1
}
