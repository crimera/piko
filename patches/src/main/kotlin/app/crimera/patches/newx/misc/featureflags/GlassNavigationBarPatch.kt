/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.featureflags

import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAll
import app.crimera.patches.newx.misc.extension.newXExtensionPatch
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.Constants.EXTENSION_PACKAGE
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val GLASS_PACKAGE = "Lcom/x/ui/common/glass/"
private const val HAZE_GLASS_PACKAGE = "Ldev/chrisbanes/haze/glass/"
private const val EXPANSION_ANIMATION_LABEL = "GlassBottomBarExpansion"
private const val GLASS_NAVIGATION_BAR_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/GlassNavigationBar;"
private const val GLASS_BOTTOM_NAV_FEATURE_SWITCH = "android_x_lite_glass_bottom_nav_enabled"

/** The feature switch accessor that reads the glass bottom navigation switch. */
private object GlassBottomNavFeatureSwitchFingerprint : Fingerprint(
    strings = listOf(GLASS_BOTTOM_NAV_FEATURE_SWITCH),
)

/** Stock expanded bar height (dp). */
private val STOCK_HEIGHT_BITS = java.lang.Float.floatToRawIntBits(62.0f)

/** Stock tint alphas of the glass styles: 0.75 for the primary style, 0.5 and 0.4 for the dock styles. */
private val STOCK_TINT_ALPHA_BITS =
    setOf(0.75f, 0.5f, 0.4f).map { java.lang.Float.floatToRawIntBits(it) }.toSet()

private fun Method.code(): List<Instruction> = implementation?.instructions?.toList().orEmpty()

private fun Instruction.floatLiteralBitsOrNull(): Int? =
    if (opcode == Opcode.CONST_HIGH16 || opcode == Opcode.CONST) {
        (this as? NarrowLiteralInstruction)?.narrowLiteral
    } else {
        null
    }

private fun Instruction.methodReferenceOrNull(): MethodReference? =
    (this as? ReferenceInstruction)?.reference as? MethodReference

private fun Instruction.isMathMaxFloat(): Boolean =
    opcode == Opcode.INVOKE_STATIC &&
        methodReferenceOrNull()?.let {
            it.definingClass == "Ljava/lang/Math;" && it.name == "max" &&
                it.parameterTypes.map(CharSequence::toString) == listOf("F", "F") && it.returnType == "F"
        } == true

private fun Instruction.isString(value: String): Boolean =
    (opcode == Opcode.CONST_STRING || opcode == Opcode.CONST_STRING_JUMBO) &&
        ((this as ReferenceInstruction).reference as? StringReference)?.string == value

/** `invoke-static` that keeps working for registers that the 35c form cannot encode. */
private fun invokeWithRegister(
    register: Int,
    descriptor: String,
) = if (register <= 15) {
    "invoke-static {v$register}, $descriptor"
} else {
    "invoke-static/range {v$register .. v$register}, $descriptor"
}

private fun mutableMethodOf(
    classType: String,
    method: Method,
): MutableMethod =
    mutableClassDefBy(classType).methods.first {
        it.name == method.name &&
            it.returnType == method.returnType &&
            it.parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString)
    }

/** Routes the glass bottom navigation feature switch through the on/off setting. */
private fun MutableMethod.overrideFeatureSwitch() {
    val code = instructions
    val keyIndex = code.indexOfFirst { it.isString(GLASS_BOTTOM_NAV_FEATURE_SWITCH) }
    val readIndex =
        (keyIndex + 1 until code.size).firstOrNull { index ->
            code[index].methodReferenceOrNull()?.let { it.returnType == "Z" && it.parameterTypes.isNotEmpty() } == true
        } ?: throw PatchException("Glass bottom navigation feature switch read was not found")
    val moveResult = code[readIndex + 1]
    if (moveResult.opcode != Opcode.MOVE_RESULT) {
        throw PatchException("Unexpected instruction after glass bottom navigation feature switch read: $moveResult")
    }
    val register = (moveResult as OneRegisterInstruction).registerA
    addInstructions(
        readIndex + 2,
        """
            ${invokeWithRegister(register, "$GLASS_NAVIGATION_BAR_DESCRIPTOR->isEnabled(Z)Z")}
            move-result v$register
        """,
    )
}

/** Replaces each `const` of the stock bar height with the patched height. */
private fun MutableMethod.replaceHeightLiterals(): Int {
    val indices =
        instructions.withIndex().filter { (_, it) -> it.floatLiteralBitsOrNull() == STOCK_HEIGHT_BITS }
    indices.reversed().forEach { (index, instruction) ->
        val register = (instruction as OneRegisterInstruction).registerA
        replaceInstruction(index, "invoke-static {}, $GLASS_NAVIGATION_BAR_DESCRIPTOR->getHeight()F")
        addInstructions(index + 1, "move-result v$register")
    }
    return indices.size
}

/** Routes the stock tint alphas of the glass styles through the extension. */
private fun MutableMethod.scaleTintAlphaLiterals(): Int {
    val indices =
        instructions.withIndex().filter { (_, it) ->
            it.floatLiteralBitsOrNull()?.let { bits -> bits in STOCK_TINT_ALPHA_BITS } == true
        }
    indices.reversed().forEach { (index, instruction) ->
        val register = (instruction as OneRegisterInstruction).registerA
        addInstructions(
            index + 1,
            """
                ${invokeWithRegister(register, "$GLASS_NAVIGATION_BAR_DESCRIPTOR->scaleTintAlpha(F)F")}
                move-result v$register
            """,
        )
    }
    return indices.size
}

/** Adds the extra distance to the bar's bottom padding (`max(4dp, navigation inset)`). */
private fun MutableMethod.adjustBottomPadding() {
    val maxIndex =
        instructions.withIndex().singleOrNull { (_, it) -> it.isMathMaxFloat() }?.index
            ?: throw PatchException("Glass bottom bar padding was not found")
    val moveResult = instructions[maxIndex + 1]
    if (moveResult.opcode != Opcode.MOVE_RESULT) {
        throw PatchException("Unexpected instruction after glass bottom bar padding: $moveResult")
    }
    val register = (moveResult as OneRegisterInstruction).registerA
    addInstructions(
        maxIndex + 2,
        """
            ${invokeWithRegister(register, "$GLASS_NAVIGATION_BAR_DESCRIPTOR->adjustBottomPadding(F)F")}
            move-result v$register
        """,
    )
}

/** Lets every return of the expansion-state getter report an expanded bar when Keep expanded is on. */
private fun MutableMethod.overrideExpandedState() {
    val returns = instructions.withIndex().filter { (_, it) -> it.opcode == Opcode.RETURN }
    if (returns.isEmpty()) throw PatchException("Glass bottom bar expansion state has no return")
    returns.reversed().forEach { (index, instruction) ->
        val register = (instruction as OneRegisterInstruction).registerA
        // A return is often a branch target: keep the branch landing on the override.
        addInstructionsAtControlFlowLabel(
            index,
            """
                ${invokeWithRegister(register, "$GLASS_NAVIGATION_BAR_DESCRIPTOR->isExpanded(Z)Z")}
                move-result v$register
            """.trimIndent(),
        )
    }
}

/**
 * The method of the bar's bottom padding (`max(4dp, navigation inset)`): the glass bottom bar composable itself,
 * or, from X 12.50, a helper of the glass classes that it calls (X uses the helper elsewhere too, so that what is
 * placed above the bar moves up with it).
 */
private fun bottomPaddingMethod(
    glassClasses: List<ClassDef>,
    barClass: ClassDef,
    barMethod: Method,
): Pair<ClassDef, Method> {
    if (barMethod.code().count { it.isMathMaxFloat() } == 1) return barClass to barMethod
    return barMethod
        .code()
        .filter { it.opcode == Opcode.INVOKE_STATIC }
        .mapNotNull { it.methodReferenceOrNull() }
        .filter { it.definingClass.startsWith(GLASS_PACKAGE) && it.returnType == "F" }
        .firstNotNullOfOrNull { reference ->
            val classDef = glassClasses.firstOrNull { it.type == reference.definingClass } ?: return@firstNotNullOfOrNull null
            classDef.methods
                .firstOrNull { method ->
                    method.name == reference.name &&
                        method.returnType == "F" &&
                        method.parameterTypes.map(CharSequence::toString) ==
                        reference.parameterTypes.map(CharSequence::toString) &&
                        method.code().count { it.isMathMaxFloat() } == 1
                }?.let { classDef to it }
        } ?: throw PatchException("Glass bottom bar padding was not found")
}

/** The glass bottom bar composable: it animates the bar expansion under a fixed label. */
private fun ClassDef.expansionMethodOrNull(): Method? =
    methods.firstOrNull { method -> method.code().any { it.isString(EXPANSION_ANIMATION_LABEL) } }

/** The no-argument boolean getter whose result targets the expansion animation. */
private fun Method.expansionStateGetter(): MethodReference {
    val code = code()
    val labelIndex = code.indexOfFirst { it.isString(EXPANSION_ANIMATION_LABEL) }
    return code
        .subList(0, labelIndex)
        .mapNotNull { it.methodReferenceOrNull()?.takeIf { _ -> it.opcode == Opcode.INVOKE_VIRTUAL } }
        .lastOrNull {
            it.definingClass.startsWith(GLASS_PACKAGE) && it.parameterTypes.isEmpty() && it.returnType == "Z"
        } ?: throw PatchException("Glass bottom bar expansion state was not found")
}

/** The glass styles holder: its static initializer builds the Haze glass styles. */
private fun ClassDef.isGlassStylesHolder(): Boolean =
    methods.firstOrNull { it.name == "<clinit>" }?.code()?.count { instruction ->
        instruction.opcode == Opcode.SPUT_OBJECT &&
            ((instruction as ReferenceInstruction).reference as FieldReference).type.startsWith(HAZE_GLASS_PACKAGE)
    }?.let { it >= 4 } == true

@Suppress("unused")
val newXGlassNavigationBarPatch =
    patch(
        default = false,
        name = "NewX: Glass navigation bar",
        description = "Adds an option to use the translucent, blurred glass bottom navigation bar.",
    ) {
        unsupportedOnMount(default = false)
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")
        dependsOn(newXExtensionPatch)

        newXToggle(
            id = "newx.navigation.glass_navigation_bar",
            category = Categories.NAVIGATION,
            strings = settingStrings("piko_newx_glass_navigation_bar"),
            order = 120,
            defaultValue = true,
            rebootApp = true,
        )

        newXToggle(
            id = "newx.navigation.glass_navigation_bar_keep_expanded",
            category = Categories.NAVIGATION,
            strings = settingStrings("piko_newx_glass_navigation_bar_keep_expanded"),
            order = 130,
            defaultValue = true,
            rebootApp = true,
        )

        execute {
            requireExactlyOne(
                "NewX glass bottom navigation feature switch read",
                GlassBottomNavFeatureSwitchFingerprint.scopedMatchAll(),
            ).method.overrideFeatureSwitch()

            val glassClasses = buildList { classDefForEach { if (it.type.startsWith(GLASS_PACKAGE)) add(it) } }
            if (glassClasses.isEmpty()) throw PatchException("NewX glass UI classes were not found")

            // Compact bar: its minimum height, measure policy and collapse offset all use the stock 62dp.
            var heightLiterals = 0
            glassClasses.forEach { classDef ->
                classDef.methods
                    .filter { method -> method.code().any { it.floatLiteralBitsOrNull() == STOCK_HEIGHT_BITS } }
                    .forEach { method ->
                        heightLiterals += mutableMethodOf(classDef.type, method).replaceHeightLiterals()
                    }
            }
            if (heightLiterals == 0) throw PatchException("Glass bottom bar height was not found")

            // Bottom offset and scroll collapse: both live in the glass bottom bar composable.
            val (barClass, barMethod) =
                glassClasses.firstNotNullOfOrNull { classDef ->
                    classDef.expansionMethodOrNull()?.let { classDef to it }
                } ?: throw PatchException("Glass bottom bar composable was not found")
            val expansionGetter = barMethod.expansionStateGetter()
            val (paddingClass, paddingMethod) = bottomPaddingMethod(glassClasses, barClass, barMethod)
            mutableMethodOf(paddingClass.type, paddingMethod).adjustBottomPadding()

            val stateClass =
                glassClasses.firstOrNull { it.type == expansionGetter.definingClass }
                    ?: throw PatchException("Glass bottom bar state class was not found")
            val stateGetter =
                stateClass.methods.first {
                    it.name == expansionGetter.name && it.parameterTypes.isEmpty() && it.returnType == "Z"
                }
            mutableMethodOf(stateClass.type, stateGetter).overrideExpandedState()

            // Lighter glass: tint alphas of the glass styles.
            val stylesHolder = glassClasses.singleOrNull { it.isGlassStylesHolder() }
                ?: throw PatchException("Glass styles holder was not found")
            val clinit = stylesHolder.methods.first { it.name == "<clinit>" }
            if (mutableMethodOf(stylesHolder.type, clinit).scaleTintAlphaLiterals() == 0) {
                throw PatchException("Glass style tint alphas were not found")
            }
        }
    }
