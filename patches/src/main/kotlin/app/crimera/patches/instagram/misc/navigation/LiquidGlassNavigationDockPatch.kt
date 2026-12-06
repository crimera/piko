/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.navigation

import app.crimera.patches.common.parameterRegisterStart
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.resource.ResourceType
import app.morphe.patcher.resourceLiteral
import app.morphe.patcher.string
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val EXTENSION = "$PATCHES_DESCRIPTOR/navigation/LiquidGlassDock;"
private const val VIEW = "Landroid/view/View;"
private const val DRAWABLE = "Landroid/graphics/drawable/Drawable;"
private const val ACTIVITY = "Landroid/app/Activity;"
private const val OUTLINE_PROVIDER = "Landroid/view/ViewOutlineProvider;"

private object ApplyTabBarStyleFingerprint : Fingerprint(
    strings = listOf("MainTabUtil.applyTabBarStyle"),
)

private object ApplyFloatingTabBarStyleFingerprint : Fingerprint(
    classFingerprint = ApplyTabBarStyleFingerprint,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    parameters = listOf(ACTIVITY, VIEW, "Ljava/lang/Integer;", "I"),
    returnType = "V",
    filters = listOf(
        resourceLiteral(ResourceType.COLOR, "floating_tab_bar_shadow"),
        methodCall(definingClass = "Landroid/graphics/drawable/InsetDrawable;", name = "<init>"),
        fieldAccess(
            definingClass = OUTLINE_PROVIDER,
            name = "BACKGROUND",
            opcode = Opcode.SGET_OBJECT,
        ),
        methodCall(
            parameters = listOf(VIEW, OUTLINE_PROVIDER, "I"),
            returnType = "V",
            opcode = Opcode.INVOKE_STATIC,
            location = MatchAfterWithin(4),
        ),
    ),
)

private object ApplyStandardTabBarStyleFingerprint : Fingerprint(
    classFingerprint = ApplyTabBarStyleFingerprint,
    accessFlags = listOf(AccessFlags.PRIVATE, AccessFlags.FINAL),
    parameters = listOf(ACTIVITY, VIEW, "L", "L", "L", "Ljava/lang/Integer;", "I", "I"),
    returnType = "V",
    filters = listOf(
        methodCall(definingClass = "Landroid/graphics/drawable/ColorDrawable;", name = "<init>"),
        fieldAccess(
            definingClass = OUTLINE_PROVIDER,
            name = "BACKGROUND",
            opcode = Opcode.SGET_OBJECT,
        ),
    ),
)

private object UpdateTabBarBackgroundColorFingerprint : Fingerprint(
    classFingerprint = ApplyTabBarStyleFingerprint,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    parameters = listOf(VIEW, "I"),
    returnType = "V",
    filters = listOf(
        methodCall(definingClass = "Landroid/graphics/drawable/DrawableWrapper;", name = "getDrawable"),
    ),
)

private object UpdateFloatingGradientFingerprint : Fingerprint(
    classFingerprint = ApplyTabBarStyleFingerprint,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    parameters = listOf(ACTIVITY, VIEW, "I"),
    returnType = "V",
    filters = listOf(
        methodCall(definingClass = "Landroid/graphics/drawable/GradientDrawable;", name = "setOrientation"),
    ),
)

private object DefaultMainTabClassFingerprint : Fingerprint(
    strings = listOf("notification_type_count"),
    parameters = listOf("L"),
    returnType = "V",
)

private object DefaultMainTabSelectedPillFingerprint : Fingerprint(
    classFingerprint = DefaultMainTabClassFingerprint,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    parameters = listOf("L"),
    returnType = "V",
    filters = listOf(
        literal(0x42900000L),
        literal(0x010100a1L),
        methodCall(
            definingClass = "Landroid/graphics/drawable/StateListDrawable;",
            name = "addState",
        ),
    ),
)

private object ReelsOverlayComponentFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    parameters = listOf("L"),
    strings = listOf(
        "clips_info_overlay_component",
        "trans_key_scrubber",
        "clips_ufi_component",
    ),
    filters = listOf(
        string("clips_info_overlay_component"),
    ),
)

private object ReelsAttachedScrubberFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    strings = listOf("trans_key_scrubber"),
    filters = listOf(
        methodCall(
            name = "<init>",
            parameters = listOf("L", "J"),
            opcode = Opcode.INVOKE_DIRECT,
        ),
        string("trans_key_scrubber"),
    ),
)

internal fun installReelsBottomDimenHook(
    method: MutableMethod,
    initIndex: Int,
) {
    val regs = method.getInstruction(initIndex).registersUsed
    if (regs.size < 4 || regs[3] != regs[2] + 1) {
        throw PatchException("Reels style prop constructor expected wide register pair, got $regs")
    }
    val longReg = regs[2]

    method.addInstructionsAtControlFlowLabel(
        initIndex,
        """
        invoke-static/range {v$longReg .. v${longReg + 1}}, $EXTENSION->adjustReelsOverlayBottomDimen(J)J
        move-result-wide v$longReg
        """.trimIndent(),
    )
}

internal fun findPrecedingWideStylePropInit(
    method: MutableMethod,
    beforeIndex: Int,
): Int {
    val start = (beforeIndex - 15).coerceAtLeast(0)
    return (beforeIndex - 1 downTo start).firstOrNull { index ->
        val instr = method.getInstruction(index)
        val ref = instr.getReference<MethodReference>()
        instr.opcode == Opcode.INVOKE_DIRECT &&
            ref?.name == "<init>" &&
            ref.parameterTypes.size == 2 &&
            ref.parameterTypes[1].toString() == "J"
    } ?: throw PatchException("Reels overlay missing preceding bottom padding style prop <init>")
}

internal fun installFloatingContentInsetHook(method: MutableMethod) {
    val valueOfIndex = method.instructions.indexOfFirst { instr ->
        val ref = instr.getReference<MethodReference>()
        instr.opcode == Opcode.INVOKE_STATIC &&
            ref?.definingClass == "Ljava/lang/Integer;" &&
            ref.name == "valueOf" &&
            ref.parameterTypes.map(CharSequence::toString) == listOf("I")
    }
    if (valueOfIndex < 0) {
        throw PatchException("Floating tab bar missing Integer.valueOf(I) for content inset")
    }

    val insetRegister = method.getInstruction(valueOfIndex).registersUsed.firstOrNull()
        ?: throw PatchException("Floating tab bar content inset missing register")
    val activityRegister = parameterRegisterStart(method)

    method.addInstructionsAtControlFlowLabel(
        valueOfIndex,
        """
        move-object/from16 t0, v$activityRegister
        move/from16 t1, v$insetRegister
        invoke-static {t0, t1}, $EXTENSION->adjustFloatingContentInset(${ACTIVITY}I)I
        move-result t0
        move/from16 v$insetRegister, t0
        """.trimIndent(),
    )
}

internal fun installForceFloatingStyleHook(method: MutableMethod) {
    if (method.parameterTypes.size < 3) {
        throw PatchException("MainTabUtil.applyTabBarStyle unexpected parameter count: ${method.parameterTypes.size}")
    }
    val styleType = method.parameterTypes[2].toString()
    val checkTagIndex = method.instructions.indexOfFirst { instr ->
        val ref = instr.getReference<MethodReference>()
        instr.opcode == Opcode.INVOKE_STATIC &&
            ref?.definingClass == method.definingClass &&
            ref.parameterTypes.map(CharSequence::toString) == listOf(VIEW) &&
            ref.returnType == styleType
    }
    if (checkTagIndex < 0) {
        throw PatchException("MainTabUtil.applyTabBarStyle missing tag lookup before switch")
    }

    val floatingField = (0 until checkTagIndex)
        .mapNotNull { idx ->
            val instr = method.getInstruction(idx)
            if (instr.opcode != Opcode.SGET_OBJECT) return@mapNotNull null
            val ref = instr.getReference<FieldReference>() ?: return@mapNotNull null
            if (ref.definingClass == styleType && ref.type == styleType) ref else null
        }
        .getOrNull(1)
        ?: throw PatchException("MainTabUtil.applyTabBarStyle missing FLOATING enum reference")

    val styleRegister = parameterRegisterStart(method) + 2

    method.addInstructionsAtControlFlowLabel(
        checkTagIndex,
        """
        invoke-static {}, $EXTENSION->shouldForceFloatingTabBarStyle()Z
        move-result t0
        if-eqz t0, :piko_keep_style
        sget-object t0, ${floatingField.definingClass}->${floatingField.name}:${floatingField.type}
        move-object/from16 v$styleRegister, t0
        """.trimIndent(),
        ExternalLabel("piko_keep_style", method.getInstruction(checkTagIndex)),
    )
}

internal fun installFloatingTabBarHook(
    method: MutableMethod,
    outlineCallIndex: Int,
) {
    val viewRegister = method.getInstruction(outlineCallIndex).registersUsed.firstOrNull()
        ?: throw PatchException("Floating tab bar outline call missing view register")

    method.addInstructionsAtControlFlowLabel(
        outlineCallIndex + 1,
        """
        move-object/from16 t0, v$viewRegister
        invoke-static {t0}, $EXTENSION->onFloatingTabBarStyled($VIEW)V
        """.trimIndent(),
    )
}

internal fun installStandardTabBarHook(method: MutableMethod) {
    val returnIndex = method.instructions.indexOfLast { it.opcode == Opcode.RETURN_VOID }
    if (returnIndex < 0) {
        throw PatchException("Standard tab bar method missing return-void")
    }
    val activityRegister = parameterRegisterStart(method) + 1
    val viewRegister = parameterRegisterStart(method) + 2

    method.addInstructionsAtControlFlowLabel(
        returnIndex,
        """
        move-object/from16 t0, v$activityRegister
        move-object/from16 t1, v$viewRegister
        invoke-static {t0, t1}, $EXTENSION->onFloatingTabBarStyled(${ACTIVITY}${VIEW})V
        """.trimIndent(),
    )
}

internal fun installColorUpdateHook(method: MutableMethod) {
    val viewRegister = parameterRegisterStart(method)
    val colorRegister = viewRegister + 1

    method.addInstructions(
        0,
        """
        move-object/from16 t0, v$viewRegister
        move/from16 t1, v$colorRegister
        invoke-static {t0, t1}, $EXTENSION->onTabBarColorUpdated(${VIEW}I)Z
        move-result t0
        if-eqz t0, :piko_continue
        return-void
        """.trimIndent(),
        ExternalLabel("piko_continue", method.getInstruction(0)),
    )
}

internal fun installGradientSuppressionHook(method: MutableMethod) {
    val heightRegister = parameterRegisterStart(method) + 2

    method.addInstructions(
        0,
        """
        invoke-static {}, $EXTENSION->shouldSuppressFloatingGradient()Z
        move-result t0
        if-eqz t0, :piko_continue
        const/4 t0, 0x0
        move/from16 v$heightRegister, t0
        """.trimIndent(),
        ExternalLabel("piko_continue", method.getInstruction(0)),
    )
}

internal fun installSelectedTabPillFilter(
    method: MutableMethod,
    addStateIndex: Int,
) {
    val setBgIndex = (addStateIndex + 1 until method.instructions.size).firstOrNull { index ->
        val instr = method.getInstruction(index)
        val ref = instr.getReference<MethodReference>()
        instr.opcode == Opcode.INVOKE_STATIC &&
            ref?.returnType == "V" &&
            ref.parameterTypes.map(CharSequence::toString) == listOf(DRAWABLE, VIEW, "I")
    } ?: throw PatchException("Expected tab pill background setter after StateListDrawable.addState")

    val registers = method.getInstruction(setBgIndex).registersUsed
    if (registers.size < 2) {
        throw PatchException("Tab pill background setter expected at least 2 registers")
    }
    val drawableRegister = registers[0]
    val viewRegister = registers[1]

    method.addInstructionsAtControlFlowLabel(
        setBgIndex,
        """
        move-object/from16 t0, v$viewRegister
        move-object/from16 t1, v$drawableRegister
        invoke-static {t0, t1}, $EXTENSION->filterTabItemBackground($VIEW$DRAWABLE)$DRAWABLE
        move-result-object t0
        move-object/from16 v$drawableRegister, t0
        """.trimIndent(),
    )
}

@Suppress("unused")
val liquidGlassNavigationDockPatch =
    patch(
        name = "Liquid glass navigation dock",
        description = "Replaces Instagram's bottom navigation bar across all tabs with translucent liquid glass and an animated selection droplet",
        default = false,
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)
        dependsOn(settingsPatch)

        execute {
            ApplyFloatingTabBarStyleFingerprint.let {
                installFloatingTabBarHook(it.method, it.instructionMatches.last().index)
                installFloatingContentInsetHook(it.method)
            }
            installForceFloatingStyleHook(ApplyTabBarStyleFingerprint.method)
            ApplyStandardTabBarStyleFingerprint.matchOrNull()?.let {
                installStandardTabBarHook(it.method)
            }
            installColorUpdateHook(UpdateTabBarBackgroundColorFingerprint.method)
            installGradientSuppressionHook(UpdateFloatingGradientFingerprint.method)
            DefaultMainTabSelectedPillFingerprint.matchOrNull()?.let {
                installSelectedTabPillFilter(it.method, it.instructionMatches.last().index)
            }
            ReelsOverlayComponentFingerprint.matchOrNull()?.let {
                val initIndex = findPrecedingWideStylePropInit(it.method, it.instructionMatches.last().index)
                installReelsBottomDimenHook(it.method, initIndex)
            }
            ReelsAttachedScrubberFingerprint.matchOrNull()?.let {
                installReelsBottomDimenHook(it.method, it.instructionMatches.first().index)
            }
            enableSettings("liquidGlassDock")
        }
    }
