/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.ghostMode.story

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

/**
 * The compact holder's constructor is inlined into its view factory.
 */
internal fun storyRootViewField(classType: String): FieldReference {
    if (classDefBy(classType).directMethods.none { it.name == "<init>" }) {
        return storyHolderFactoryFingerprint(classType).instructionMatches.last().fieldReference
    }
    return generateSequence(classType) { classDefBy(it).superclass }
        .firstNotNullOf { constructorRootViewFingerprint(it).matchOrNull() }
        .instructionMatches.first().fieldReference
}

internal fun addStoryProgressCaptureHook(
    method: MutableMethod,
    bridgeMethodName: String,
) {
    method.addInstruction(
        0,
        "invoke-static/range {p0 .. p0}, $STORY_SEEN_BRIDGE_DESCRIPTOR->$bridgeMethodName(Ljava/lang/Object;)V",
    )
}

internal fun addStoryProgressBridgeHook(
    method: MutableMethod,
    controllerClass: String,
    sessionField: FieldReference,
    itemField: FieldReference,
    reelField: FieldReference,
    reelModelField: FieldReference,
    reelTypeField: FieldReference,
    rootViewField: FieldReference,
) {
    method.addInstructions(
        0,
        """
        check-cast p0, $controllerClass
        iget-object p1, p0, $sessionField
        iget-object p2, p0, $itemField
        if-eqz p2, :piko_story_progress_unavailable
        iget-object p3, p0, $reelField
        if-eqz p3, :piko_story_progress_unavailable
        iget-object p4, p3, $reelModelField
        if-eqz p4, :piko_story_progress_unavailable
        iget-object p4, p4, $reelTypeField
        iget-object p0, p0, $rootViewField
        if-eqz p0, :piko_story_progress_unavailable
        invoke-static {p1, p2, p3, p4, p0}, $STORY_SEEN_BUTTON_DESCRIPTOR->captureCurrentStoryFromProgress(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V
        return-void
        :piko_story_progress_unavailable
        invoke-static {}, $STORY_SEEN_BUTTON_DESCRIPTOR->invalidateCurrentStory()V
        return-void
        """.trimIndent(),
    )
}

internal fun addStoryHeaderCaptureHook(holderClass: String, reelClass: String) {
    val binding = storyHeaderBindingFingerprint(holderClass, reelClass).match()
    val toolbarField = binding.instructionMatches[1]
    val bindToolbar = binding.instructionMatches.last()
    val holder = toolbarField.instruction.registersUsed
    val arguments = bindToolbar.instruction.registersUsed
    if (holder.size != 2 || arguments.size != 9 || holder[0] != arguments[6]) {
        throw PatchException("Expected the story holder to supply the toolbar")
    }
    val capture = "$STORY_SEEN_BRIDGE_DESCRIPTOR->captureFromHeaderBind(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V"

    // The binder reuses p1, p2 and p3 for the toolbar and two booleans before it returns.
    binding.method.addInstructions(
        bindToolbar.index + 1,
        """
        move-object/from16 t0, v${arguments[0]}
        move-object/from16 t1, v${arguments[1]}
        move-object/from16 t2, v${arguments[2]}
        move-object/from16 t3, v${holder[1]}
        invoke-static {t0, t1, t2, t3}, $capture
        """.trimIndent(),
    )
    binding.method.addInstructions(
        0,
        """
        move-object/from16 t0, p$STORY_HEADER_SESSION_PARAMETER
        move-object/from16 t1, p$STORY_HEADER_ITEM_PARAMETER
        move-object/from16 t2, p$STORY_HEADER_REEL_PARAMETER
        move-object/from16 t3, p$STORY_HEADER_HOLDER_PARAMETER
        invoke-static {t0, t1, t2, t3}, $capture
        """.trimIndent(),
    )
}

internal fun addStoryHeaderBridgeHook(
    method: MutableMethod,
    holderClass: String,
    rootViewField: FieldReference,
    reelModelField: FieldReference,
    reelTypeField: FieldReference,
) {
    method.addInstructions(
        0,
        """
        check-cast p2, ${reelModelField.definingClass}
        check-cast p3, $holderClass
        if-eqz p1, :piko_story_header_unavailable
        if-eqz p2, :piko_story_header_unavailable
        if-eqz p3, :piko_story_header_unavailable
        iget-object p4, p3, $rootViewField
        if-eqz p4, :piko_story_header_unavailable
        iget-object p5, p2, $reelModelField
        if-eqz p5, :piko_story_header_unavailable
        iget-object p5, p5, $reelTypeField
        move-object p3, p5
        invoke-static/range {p0 .. p4}, $STORY_SEEN_BUTTON_DESCRIPTOR->captureCurrentStoryFromHeader(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V
        return-void
        :piko_story_header_unavailable
        invoke-static {}, $STORY_SEEN_BUTTON_DESCRIPTOR->invalidateCurrentStory()V
        return-void
        """.trimIndent(),
    )
}
