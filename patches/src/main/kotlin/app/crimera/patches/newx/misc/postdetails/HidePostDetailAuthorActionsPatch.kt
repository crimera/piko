package app.crimera.patches.newx.misc.postdetails

import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.bytecode.methodReference
import app.crimera.patches.common.destinationRegisterOrNull
import app.crimera.patches.common.requireAtMostOne
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.valueReachesRegister
import app.crimera.patches.newx.misc.inlineactions.provesParameterValue
import app.crimera.patches.newx.models.fieldForToStringLabel
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.SETTINGS_REGISTRY_DESCRIPTOR
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.p0Register
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val FOCAL_POST_STATE_PREFIX = "FocalPostState(timelinePostState="
private const val FOLLOW_BUTTON_STATE_LABEL = ", followButtonState="
private const val SHOW_MESSAGE_BUTTON_LABEL = ", showMessageButton="
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val STRING_BUILDER_DESCRIPTOR = "Ljava/lang/StringBuilder;"

private val STATIC_INVOKE_OPCODES = setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)
private val ALL_INVOKE_OPCODES =
    STATIC_INVOKE_OPCODES +
        setOf(
            Opcode.INVOKE_VIRTUAL,
            Opcode.INVOKE_VIRTUAL_RANGE,
            Opcode.INVOKE_INTERFACE,
            Opcode.INVOKE_INTERFACE_RANGE,
            Opcode.INVOKE_DIRECT,
            Opcode.INVOKE_DIRECT_RANGE,
            Opcode.INVOKE_SUPER,
            Opcode.INVOKE_SUPER_RANGE,
        )
private val IGET_OPCODES =
    setOf(
        Opcode.IGET,
        Opcode.IGET_WIDE,
        Opcode.IGET_OBJECT,
        Opcode.IGET_BOOLEAN,
        Opcode.IGET_BYTE,
        Opcode.IGET_CHAR,
        Opcode.IGET_SHORT,
    )

private val focalPostStateToStringFingerprint =
    Fingerprint(
        name = "toString",
        returnType = STRING_DESCRIPTOR,
        parameters = emptyList(),
        filters = listOf(string(FOCAL_POST_STATE_PREFIX)),
    )

private data class StringBuilderAppend(
    val index: Int,
    val receiverRegister: Int,
    val argumentRegister: Int,
    val parameterType: String,
)

private fun callArgumentRegisters(
    instruction: Instruction,
    parameterTypes: List<CharSequence>,
    hasReceiver: Boolean,
): List<Int>? {
    val widths = parameterTypes.map { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
    val receiverWidth = if (hasReceiver) 1 else 0
    return when (instruction) {
        is FiveRegisterInstruction -> {
            val regs =
                listOf(
                    instruction.registerC,
                    instruction.registerD,
                    instruction.registerE,
                    instruction.registerF,
                    instruction.registerG,
                )
            val result = mutableListOf<Int>()
            var pos = receiverWidth
            for (width in widths) {
                if (pos >= instruction.registerCount || pos >= regs.size) return null
                result += regs[pos]
                pos += width
            }
            result
        }
        is RegisterRangeInstruction -> {
            val result = mutableListOf<Int>()
            var reg = instruction.startRegister + receiverWidth
            val end = instruction.startRegister + instruction.registerCount
            for (width in widths) {
                if (reg + width > end) return null
                result += reg
                reg += width
            }
            result
        }
        else -> null
    }
}

private fun staticParameterRegisters(
    registerCount: Int,
    parameterTypes: List<CharSequence>,
): List<Int> {
    val totalWords = parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2 else 1 }
    var reg = registerCount - totalWords
    return parameterTypes.map { type ->
        val current = reg
        reg += if (type.toString() == "J" || type.toString() == "D") 2 else 1
        current
    }
}

private fun methodByOrNull(reference: MethodReference): Method? {
    val owner = classDefByOrNull(reference.definingClass) ?: return null
    val expectedParams = reference.parameterTypes.map(CharSequence::toString)
    val candidates =
        owner.methods.filter { method ->
            method.definingClass == reference.definingClass &&
                method.name == reference.name &&
                method.returnType == reference.returnType &&
                method.parameterTypes.map(CharSequence::toString) == expectedParams
        }
    return requireAtMostOne("NewX method reference $reference", candidates)
}

internal fun resolveToStringFieldFollowingLabel(
    toStringMethod: Method,
    label: String,
    resolveMethod: (MethodReference) -> Method? = ::methodByOrNull,
): FieldReference {
    val instructions =
        toStringMethod.implementation?.instructions?.toList()
            ?: throw PatchException("toString method has no implementation: $toStringMethod")
    val labelIndex =
        requireExactlyOne(
            "Model label '$label' in $toStringMethod",
            instructions.indices.filter { index ->
                val insn = instructions[index]
                (insn.opcode == Opcode.CONST_STRING || insn.opcode == Opcode.CONST_STRING_JUMBO) &&
                    (insn as? ReferenceInstruction)?.reference?.toString() == label
            },
        ) { "index=$it" }
    val labelRegister = (instructions[labelIndex] as OneRegisterInstruction).registerA

    data class LabelConsumerCall(
        val callIndex: Int,
        val method: MethodReference,
        val isStatic: Boolean,
        val argumentRegisters: List<Int>,
        val matchedLabelParamIndices: List<Int>,
    )

    val consumerCalls =
        (labelIndex + 1 until instructions.size).mapNotNull { callIndex ->
            val insn = instructions[callIndex]
            if (insn.opcode !in ALL_INVOKE_OPCODES) return@mapNotNull null
            val called = insn.getReference<MethodReference>() ?: return@mapNotNull null
            val isStatic = insn.opcode in STATIC_INVOKE_OPCODES
            val argRegs = callArgumentRegisters(insn, called.parameterTypes, hasReceiver = !isStatic) ?: return@mapNotNull null
            val matchedParams =
                called.parameterTypes.indices.filter { paramIndex ->
                    called.parameterTypes[paramIndex].toString() == STRING_DESCRIPTOR &&
                        instructions.valueReachesRegister(labelIndex, labelRegister, callIndex, argRegs[paramIndex])
                }
            if (matchedParams.isEmpty()) return@mapNotNull null
            LabelConsumerCall(callIndex, called, isStatic, argRegs, matchedParams)
        }
    val consumer =
        requireExactlyOne("Model label '$label' consumer in $toStringMethod", consumerCalls) {
            "index=${it.callIndex} (${it.method})"
        }

    // Direct StringBuilder.append(String) pattern is handled by the shared library helper.
    if (consumer.method.definingClass == STRING_BUILDER_DESCRIPTOR && consumer.method.name == "append") {
        return toStringMethod.fieldForToStringLabel(label)
    }

    // R8 outlines consecutive StringBuilder label+field appends (including paired booleans via d4.z).
    if (!consumer.isStatic) {
        throw PatchException("Unsupported non-static toString helper consumer for '$label': ${consumer.method}")
    }
    val labelParamIndex =
        requireExactlyOne("Helper parameter index for '$label' in ${consumer.method}", consumer.matchedLabelParamIndices)
    val helper =
        resolveMethod(consumer.method)
            ?: throw PatchException("Could not resolve R8 toString helper ${consumer.method}")
    val helperImpl =
        helper.implementation
            ?: throw PatchException("R8 toString helper has no implementation: ${consumer.method}")
    val helperInstructions = helperImpl.instructions.toList()
    val helperParams = staticParameterRegisters(helperImpl.registerCount, consumer.method.parameterTypes)
    val labelParamRegister = helperParams[labelParamIndex]

    val appends =
        helperInstructions.indices.mapNotNull { index ->
            val insn = helperInstructions[index]
            if (insn.opcode != Opcode.INVOKE_VIRTUAL && insn.opcode != Opcode.INVOKE_VIRTUAL_RANGE) {
                return@mapNotNull null
            }
            val ref = insn.getReference<MethodReference>() ?: return@mapNotNull null
            if (ref.definingClass != STRING_BUILDER_DESCRIPTOR ||
                ref.name != "append" ||
                ref.returnType != STRING_BUILDER_DESCRIPTOR ||
                ref.parameterTypes.size != 1
            ) {
                return@mapNotNull null
            }
            val receiverReg =
                when (insn) {
                    is FiveRegisterInstruction -> insn.registerC
                    is RegisterRangeInstruction -> insn.startRegister
                    else -> return@mapNotNull null
                }
            val appendArgs = callArgumentRegisters(insn, ref.parameterTypes, hasReceiver = true) ?: return@mapNotNull null
            val argReg = requireExactlyOne("StringBuilder.append argument register in ${consumer.method}", appendArgs)
            StringBuilderAppend(index, receiverReg, argReg, ref.parameterTypes[0].toString())
        }

    val labelAppendPos =
        requireExactlyOne(
            "StringBuilder.append for '$label' in ${consumer.method}",
            appends.indices.filter { pos ->
                appends[pos].parameterType == STRING_DESCRIPTOR &&
                    helper.provesParameterValue(appends[pos].index, appends[pos].argumentRegister, labelParamRegister)
            },
        ) { "append[${appends[it].index}]" }

    if (labelAppendPos + 1 >= appends.size) {
        throw PatchException("No value append follows '$label' in ${consumer.method}")
    }
    val labelAppend = appends[labelAppendPos]
    val valueAppend = appends[labelAppendPos + 1]
    if (valueAppend.receiverRegister != labelAppend.receiverRegister) {
        throw PatchException(
            "Value append after '$label' targets different StringBuilder register in ${consumer.method}",
        )
    }

    val valueParamIndex =
        requireExactlyOne(
            "Helper value parameter for '$label' in ${consumer.method}",
            helperParams.indices.filter { paramIndex ->
                helper.provesParameterValue(valueAppend.index, valueAppend.argumentRegister, helperParams[paramIndex])
            },
        ) { "p$it" }
    val valueCallArgRegister = consumer.argumentRegisters[valueParamIndex]

    val candidateFields =
        (0 until consumer.callIndex).mapNotNull { igetIndex ->
            val insn = instructions[igetIndex]
            if (insn.opcode !in IGET_OPCODES) return@mapNotNull null
            val field = insn.getReference<FieldReference>() ?: return@mapNotNull null
            if (field.definingClass != toStringMethod.definingClass) return@mapNotNull null
            val dstReg = (insn as TwoRegisterInstruction).registerA
            field.takeIf {
                instructions.valueReachesRegister(igetIndex, dstReg, consumer.callIndex, valueCallArgRegister)
            }
        }.distinctBy(FieldReference::toString)

    return requireExactlyOne("Model field for '$label' via ${consumer.method}", candidateFields) {
        "${it.name}:${it.type}"
    }
}

@Suppress("unused")
val newXHidePostDetailAuthorActionsPatch =
    patch(
        name = "NewX: Hide post author actions",
        description = "Hides the Follow and Message buttons for post authors on post details.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        val hidePostDetailAuthorActions =
            newXToggle(
                // Keep this persisted key stable for users upgrading from the original label.
                id = "newx.post_actions_media.hide_post_detail_profile_actions",
                category = Categories.POST_ACTIONS_MEDIA,
                strings = settingStrings("piko_newx_hide_post_detail_author_actions"),
                order = 110,
                defaultValue = false,
            )

        execute {
            val stateMatch =
                requireExactlyOne(
                    "NewX FocalPostState.toString",
                    focalPostStateToStringFingerprint.matchAllOrNull().orEmpty(),
                ) { it.classDef.type }
            val stateType = stateMatch.classDef.type
            val followButtonStateField =
                resolveToStringFieldFollowingLabel(stateMatch.originalMethod, FOLLOW_BUTTON_STATE_LABEL)
            if (!followButtonStateField.type.startsWith("L")) {
                throw PatchException(
                    "Expected object field for '$FOLLOW_BUTTON_STATE_LABEL', got $followButtonStateField",
                )
            }
            val showMessageButtonField =
                resolveToStringFieldFollowingLabel(stateMatch.originalMethod, SHOW_MESSAGE_BUTTON_LABEL)
            if (showMessageButtonField.type != "Z") {
                throw PatchException(
                    "Expected boolean field for '$SHOW_MESSAGE_BUTTON_LABEL', got $showMessageButtonField",
                )
            }

            val mutableStateClass = mutableClassDefBy(stateType)
            val constructor =
                requireExactlyOne(
                    "NewX FocalPostState constructor",
                    mutableStateClass.methods.filter { method ->
                        if (method.name != "<init>") return@filter false
                        val insns = method.implementation?.instructions.orEmpty()
                        insns.any {
                            it.opcode == Opcode.IPUT_OBJECT &&
                                it.getReference<FieldReference>()?.toString() == followButtonStateField.toString()
                        } &&
                            insns.any {
                                it.opcode == Opcode.IPUT_BOOLEAN &&
                                    it.getReference<FieldReference>()?.toString() == showMessageButtonField.toString()
                            }
                    },
                ) { it.toString() }

            val implementation =
                constructor.implementation
                    ?: throw PatchException("FocalPostState constructor has no implementation: $constructor")
            if (implementation.registerCount < 2) {
                throw PatchException(
                    "FocalPostState constructor needs at least 2 registers: ${implementation.registerCount}",
                )
            }
            val thisRegister = constructor.p0Register
            val constructorInstructions = constructor.instructions.toList()
            if (constructorInstructions.any { it.destinationRegisterOrNull() == thisRegister }) {
                throw PatchException(
                    "FocalPostState constructor overwrites receiver register v$thisRegister: $constructor",
                )
            }
            val returnIndices =
                constructorInstructions.indices
                    .filter { constructorInstructions[it].opcode == Opcode.RETURN_VOID }
                    .sortedDescending()
            if (returnIndices.isEmpty()) {
                throw PatchException("FocalPostState constructor has no return-void instruction: $constructor")
            }

            // FocalPostState.<init> leaves locals = 0, so parameter registers above v0..v1 are dead
            // right before return-void. Use explicit low registers instead of ScratchPool.
            val receiverReg = if (thisRegister <= 15) thisRegister else 0
            val scratchReg = if (thisRegister <= 15) (if (thisRegister == 0) 1 else 0) else 1

            returnIndices.forEach { returnIndex ->
                constructor.insertHook(index = returnIndex, relocateBranchTargets = true) {
                    constString(scratchReg, hidePostDetailAuthorActions.id)
                    invokeStatic(
                        methodReference(
                            "$SETTINGS_REGISTRY_DESCRIPTOR->getBooleanOrDefault(Ljava/lang/String;)Z",
                        ),
                        scratchReg,
                    )
                    moveResult(scratchReg, "Z")
                    ifEqz(scratchReg, Target.Original)
                    if (thisRegister > 15) {
                        move(receiverReg, thisRegister, stateType)
                    }
                    constInt(scratchReg, 0)
                    iput(scratchReg, receiverReg, followButtonStateField)
                    iput(scratchReg, receiverReg, showMessageButtonField)
                }
            }
        }
    }
