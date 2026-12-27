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
import app.crimera.patches.newx.misc.inlineactions.parameterRegister
import app.crimera.patches.newx.models.fieldForOutlinedToStringLabel
import app.crimera.patches.newx.models.resolveMutableMethodOwner
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.SettingReadRegisterConstraint
import app.crimera.patches.settings.ToggleSettingDefinition
import app.crimera.patches.settings.injectRead
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.numberOfParameterRegisters
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.util.cloneMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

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

/**
 * Finds the unique primary constructor on [styleClass] that writes [blurEnabledField] from one
 * `"Z"` parameter, returning `(constructor, parameterIndex)`.
 */
private fun resolveHazeBlurEnabledConstructor(
    styleClass: ClassDef,
    blurEnabledField: FieldReference,
): Pair<Method, Int> {
    val candidates =
        styleClass.methods.mapNotNull { method ->
            if (method.name != "<init>" || AccessFlags.SYNTHETIC.isSet(method.accessFlags)) return@mapNotNull null
            val instructions = method.implementation?.instructions?.toList() ?: return@mapNotNull null
            val p0 = method.p0Register
            val paramTypes = method.parameterTypes.map(CharSequence::toString)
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
                            instructions.valueReachesRegister(-1, method.parameterRegister(paramIdx), index, twoReg.registerA)
                    }
                }.distinct()
            if (matchedParamIndices.isEmpty()) return@mapNotNull null
            method to requireExactlyOne(
                "NewX Haze blurEnabled constructor parameter for $method",
                matchedParamIndices,
            )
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
    val inputRegister = target.parameterRegister(blurEnabledParamIndex)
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
                strings = settingStrings("piko_newx_disable_blur_title", summary = "piko_newx_disable_blur_summary"),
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
            val blurEnabledField = styleMatch.originalMethod.fieldForOutlinedToStringLabel(RESOLVED_HAZE_BLUR_STYLE_LABEL)
            val (ctorDef, blurEnabledParamIndex) =
                resolveHazeBlurEnabledConstructor(styleMatch.originalClassDef, blurEnabledField)
            val (styleClass, ctorMethod) = ctorDef.resolveMutableMethodOwner("NewX mutable Haze blur style constructor")
            patchHazeBlurConstructor(styleClass, ctorMethod, blurEnabledParamIndex, disableBlur)
        }
    }
