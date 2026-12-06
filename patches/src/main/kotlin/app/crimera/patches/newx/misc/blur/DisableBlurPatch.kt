/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.blur

import app.crimera.bytecode.Target
import app.crimera.bytecode.insertHook
import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.common.valueReachesRegister
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.SettingReadRegisterConstraint
import app.crimera.patches.settings.ToggleSettingDefinition
import app.crimera.patches.settings.injectRead
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.numberOfParameterRegisters
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import app.morphe.util.cloneMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val HAZE_SCOPE = "Ldev/chrisbanes/haze/"
private const val BOOLEAN_DESCRIPTOR = "Z"
private const val RESOLVED_HAZE_BLUR_STYLE_LABEL = "ResolvedHazeBlurStyle(blurEnabled="

private object ResolvedHazeBlurStyleFingerprint : Fingerprint(
    definingClass = HAZE_SCOPE,
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    filters = listOf(string(RESOLVED_HAZE_BLUR_STYLE_LABEL)),
)

private val INVOKE_OPCODES =
    setOf(
        Opcode.INVOKE_VIRTUAL,
        Opcode.INVOKE_VIRTUAL_RANGE,
        Opcode.INVOKE_STATIC,
        Opcode.INVOKE_STATIC_RANGE,
        Opcode.INVOKE_DIRECT,
        Opcode.INVOKE_DIRECT_RANGE,
        Opcode.INVOKE_INTERFACE,
        Opcode.INVOKE_INTERFACE_RANGE,
    )

/**
 * Resolves the `blurEnabled` boolean field from `ResolvedHazeBlurStyle.toString()`.
 * Accepts both direct `StringBuilder.append(Z)` sequences and R8-outlined `StringBuilder` helpers.
 */
internal fun resolveBlurEnabledField(toStringMethod: Method): FieldReference {
    val instructions = toStringMethod.implementation?.instructions?.toList().orEmpty()
    val labelIndices =
        instructions.indices.filter { index ->
            instructions[index].opcode in setOf(Opcode.CONST_STRING, Opcode.CONST_STRING_JUMBO) &&
                instructions[index].getReference<StringReference>()?.string == RESOLVED_HAZE_BLUR_STYLE_LABEL
        }
    val labelIndex =
        requireExactlyOne("NewX Haze ResolvedHazeBlurStyle blurEnabled label in $toStringMethod", labelIndices)
    val stopIndex =
        ((labelIndex + 1) until instructions.size).firstOrNull { index ->
            instructions[index].opcode in setOf(
                Opcode.CONST_STRING,
                Opcode.CONST_STRING_JUMBO,
                Opcode.RETURN_OBJECT,
            )
        } ?: instructions.size
    val p0 = toStringMethod.p0Register
    val candidates =
        ((labelIndex + 1) until stopIndex).mapNotNull { igetIndex ->
            val instruction = instructions[igetIndex]
            if (instruction.opcode != Opcode.IGET_BOOLEAN) return@mapNotNull null
            val twoReg = instruction as? TwoRegisterInstruction ?: return@mapNotNull null
            val field = instruction.getReference<FieldReference>() ?: return@mapNotNull null
            if (field.definingClass != toStringMethod.definingClass) return@mapNotNull null
            if (!instructions.valueReachesRegister(-1, p0, igetIndex, twoReg.registerB)) return@mapNotNull null
            val reachesBooleanInvoke =
                ((igetIndex + 1) until stopIndex).any { callIndex ->
                    val call = instructions[callIndex]
                    if (call.opcode !in INVOKE_OPCODES) return@any false
                    val callee = call.getReference<MethodReference>() ?: return@any false
                    val slotRegisters = call.booleanArgumentRegisters(callee)
                    slotRegisters.any { reg ->
                        instructions.valueReachesRegister(igetIndex, twoReg.registerA, callIndex, reg)
                    }
                }
            field.takeIf { reachesBooleanInvoke }
        }.distinctBy { it.toString() }
    return requireExactlyOne("NewX Haze ResolvedHazeBlurStyle blurEnabled field in $toStringMethod", candidates)
}

private fun Instruction.booleanArgumentRegisters(callee: MethodReference): List<Int> {
    val regs = registersUsed
    val startOffset =
        if (opcode in setOf(Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE)) 0 else 1
    var cursor = startOffset
    val result = mutableListOf<Int>()
    for (paramType in callee.parameterTypes) {
        val type = paramType.toString()
        if (cursor >= regs.size) return emptyList()
        if (type == BOOLEAN_DESCRIPTOR) result += regs[cursor]
        cursor += if (type == "J" || type == "D") 2 else 1
    }
    return result
}

/**
 * Finds the unique primary constructor on [styleClass] that writes [blurEnabledField] from one
 * `"Z"` parameter, returning `(constructor, parameterIndex)`.
 */
internal fun resolveHazeBlurEnabledConstructor(
    styleClass: ClassDef,
    blurEnabledField: FieldReference,
): Pair<Method, Int> {
    val candidates =
        styleClass.methods.mapNotNull { method ->
            if (method.name != "<init>" || AccessFlags.SYNTHETIC.isSet(method.accessFlags)) return@mapNotNull null
            val impl = method.implementation ?: return@mapNotNull null
            val instructions = impl.instructions.toList()
            val p0 = method.p0Register
            val paramTypes = method.parameterTypes.map(CharSequence::toString)
            val paramRegs = IntArray(paramTypes.size)
            var nextReg = p0 + 1
            for (i in paramTypes.indices) {
                paramRegs[i] = nextReg
                nextReg += if (paramTypes[i] == "J" || paramTypes[i] == "D") 2 else 1
            }
            val matchedParamIndices =
                instructions.withIndex().flatMap { (index, instruction) ->
                    if (instruction.opcode != Opcode.IPUT_BOOLEAN) return@flatMap emptyList()
                    val field = instruction.getReference<FieldReference>() ?: return@flatMap emptyList()
                    if (field.toString() != blurEnabledField.toString()) return@flatMap emptyList()
                    val twoReg = instruction as? TwoRegisterInstruction ?: return@flatMap emptyList()
                    if (!instructions.valueReachesRegister(-1, p0, index, twoReg.registerB)) {
                        return@flatMap emptyList()
                    }
                    paramTypes.indices.filter { paramIdx ->
                        paramTypes[paramIdx] == BOOLEAN_DESCRIPTOR &&
                            instructions.valueReachesRegister(-1, paramRegs[paramIdx], index, twoReg.registerA)
                    }
                }.distinct()
            if (matchedParamIndices.isEmpty()) return@mapNotNull null
            val paramIndex =
                requireExactlyOne(
                    "NewX Haze blurEnabled constructor parameter for $method",
                    matchedParamIndices,
                )
            method to paramIndex
        }
    return requireExactlyOne("NewX Haze resolved blur style constructor in ${styleClass.type}", candidates) {
        it.first.toString()
    }
}

private fun patchHazeBlurConstructor(
    styleClass: MutableClass,
    constructor: MutableMethod,
    blurEnabledParamIndex: Int,
    disableBlur: ToggleSettingDefinition,
) {
    val implementation =
        constructor.implementation
            ?: throw PatchException("NewX Haze blur style constructor has no implementation: $constructor")
    val locals = implementation.registerCount - constructor.numberOfParameterRegisters
    val target =
        if (locals < 1) {
            constructor.cloneMutable(additionalRegisters = 1).also { widened ->
                styleClass.methods.remove(constructor)
                styleClass.methods.add(widened)
            }
        } else {
            constructor
        }

    val receiverRegister = target.p0Register
    val parameterRegisters =
        (receiverRegister until receiverRegister + target.numberOfParameterRegisters).toList()
    val precedingParameterRegisters =
        target.parameterTypes.take(blurEnabledParamIndex).sumOf { type ->
            if (type.toString() == "J" || type.toString() == "D") 2 else 1
        }
    val inputRegister = receiverRegister + 1 + precedingParameterRegisters
    if (inputRegister > 255) {
        throw PatchException(
            "NewX Haze blur constructor input register exceeds bytecode limits: v$inputRegister",
        )
    }

    val read =
        disableBlur.injectRead(
            method = target,
            index = 0,
            excludedRegisters = parameterRegisters,
            registerConstraint = SettingReadRegisterConstraint.FOUR_BIT,
        )
    if (read.register in parameterRegisters) {
        throw PatchException(
            "NewX Haze blur setting register aliases a constructor parameter: v${read.register}",
        )
    }

    target.insertHook(
        index = read.nextIndex,
        relocateBranchTargets = false,
    ) {
        ifEqz(read.register, Target.Original)
        constInt(inputRegister, 0)
    }
}

@Suppress("unused")
val newXDisableBlurPatch =
    patch(
        name = "NewX: Disable blur effects",
        description =
            "Disables Haze blur in NewX Compose UI while preserving configured fallback tint and scrim effects.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        val disableBlur =
            newXToggle(
                id = "newx.appearance.disable_blur",
                category = Categories.APPEARANCE,
                strings = settingStrings("piko_newx_disable_blur"),
                order = 100,
                defaultValue = false,
                rebootApp = true,
            )

        execute {
            val styleMatch =
                requireExactlyOne(
                    "NewX Haze resolved blur style model",
                    ResolvedHazeBlurStyleFingerprint.scopedMatchAllOrNull().orEmpty(),
                )
            val blurEnabledField = resolveBlurEnabledField(styleMatch.originalMethod)
            val (ctorDef, blurEnabledParamIndex) =
                resolveHazeBlurEnabledConstructor(styleMatch.originalClassDef, blurEnabledField)
            val styleClass = mutableClassDefBy(styleMatch.originalClassDef.type)
            val ctorMethod =
                requireExactlyOne(
                    "NewX mutable Haze blur style constructor",
                    styleClass.methods.filter { candidate -> candidate.toString() == ctorDef.toString() },
                )
            patchHazeBlurConstructor(styleClass, ctorMethod, blurEnabledParamIndex, disableBlur)
        }
    }
