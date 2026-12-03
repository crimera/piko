/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.actionBar.userProfileActionBarButton

import app.crimera.patches.instagram.entity.profileinfo.GetProfileUserExtensionFingerprint
import app.crimera.patches.instagram.entity.profileinfo.profileInfoEntity
import app.crimera.patches.instagram.utils.Constants.ACTIONBAR_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.USER_DETAIL_VIEW_MODEL_CLASS
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.addFlags
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.p0Register
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

private const val ACTIVITY_CLASS = "Landroid/app/Activity;"
private const val IG_LINEAR_LAYOUT_CLASS = "Lcom/instagram/common/ui/base/IgLinearLayout;"

/**
 * Builds the profile action bar buttons, after removing the previous ones from both layouts.
 */
internal object ProfileActionBarBuilderFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf(
        ACTIVITY_CLASS,
        "Landroid/content/Context;",
        USER_SESSION_CLASS,
        IG_LINEAR_LAYOUT_CLASS,
        IG_LINEAR_LAYOUT_CLASS,
        "L",
        "Ljava/util/List;",
        "Lkotlin/jvm/functions/Function1;",
    ),
    filters = listOf(
        methodCall(smali = "Landroid/view/ViewGroup;->removeAllViews()V"),
        methodCall(smali = "Landroid/view/ViewGroup;->removeAllViews()V", location = MatchAfterImmediately()),
        // Buttons of the action bar.
        methodCall(smali = "Ljava/util/List;->iterator()Ljava/util/Iterator;", location = MatchAfterImmediately()),
    ),
)

/**
 * Creates an action bar icon from its model.
 */
internal object ProfileActionIconFactoryFingerprint : Fingerprint(
    classFingerprint = ProfileActionBarBuilderFingerprint,
    returnType = "Landroid/widget/ImageView;",
    parameters = listOf("Landroid/content/Context;", USER_SESSION_CLASS, "L", "L"),
    filters = listOf(
        // Drawable of the model.
        fieldAccess(type = "I", opcode = Opcode.IGET),
        opcode(Opcode.RETURN_OBJECT),
    ),
)

// Static profile action bar builder parameters.
private const val BUILDER_ACTIVITY_PARAMETER = 0
private const val BUILDER_USER_SESSION_PARAMETER = 2
private const val BUILDER_LAYOUT_PARAMETER = 4
private const val BUILDER_ACTION_BAR_RELATED_PARAMETER = 5

val userProfileActionBarButtonPatch =
    patch(
        description = "This patch is adds support for adding buttons on user profile action bar.",
    ) {
        compatibleWith(COMPATIBILITY_INSTAGRAM)
        dependsOn(profileInfoEntity)

        execute {
            val actionBarRelatedClass = classDefBy(
                ProfileActionBarBuilderFingerprint.originalMethod.parameterTypes[BUILDER_ACTION_BAR_RELATED_PARAMETER].toString(),
            )
            val profileHeaderFieldInActionBarRelatedClass = actionBarRelatedClass.instanceFields.singleOrNull { field ->
                classDefByOrNull(field.type)?.instanceFields?.any { it.type == USER_DETAIL_VIEW_MODEL_CLASS } == true
            }
                ?: throw PatchException("Expected one profile header referenced by the action bar")
            val userDetailViewModelFieldInProfileHeaderRelatedClass =
                classDefBy(profileHeaderFieldInActionBarRelatedClass.type).instanceFields.single { it.type == USER_DETAIL_VIEW_MODEL_CLASS }
            val getProfileUser = GetProfileUserExtensionFingerprint.originalMethod

            ProfileActionIconFactoryFingerprint.let {
                val drawableRead = it.instructionMatches.first().getInstruction<TwoRegisterInstruction>()
                val modelRegister = drawableRead.registerB
                val drawableField = it.instructionMatches.first().fieldReference
                val returnIndex = it.instructionMatches.last().index
                val viewRegister = it.instructionMatches.last().getInstruction<OneRegisterInstruction>().registerA
                it.method.addInstructionsAtControlFlowLabel(
                    returnIndex,
                    """
                    move-object/from16 t0, v$modelRegister
                    iget t1, t0, $drawableField
                    move-object/from16 t0, v$viewRegister
                    invoke-static {t0, t1}, $ACTIONBAR_DESCRIPTOR->hideProfileCreateButton(Landroid/view/View;I)V
                    """.trimIndent(),
                )
            }

            ProfileActionBarBuilderFingerprint.method.apply {
                val activityRegister = p0Register + BUILDER_ACTIVITY_PARAMETER
                val userSessionRegister = p0Register + BUILDER_USER_SESSION_PARAMETER
                val layoutRegister = p0Register + BUILDER_LAYOUT_PARAMETER
                val actionBarRelatedRegister = p0Register + BUILDER_ACTION_BAR_RELATED_PARAMETER
                val injectionIndex = ProfileActionBarBuilderFingerprint.instructionMatches.last().index
                val resumeInstruction = getInstruction(injectionIndex)
                val code =
                    """
                    move-object/from16 t0, v$actionBarRelatedRegister
                    if-eqz t0, :piko
                    iget-object t0, t0, $profileHeaderFieldInActionBarRelatedClass

                    if-eqz t0, :piko
                    iget-object t0, t0, $userDetailViewModelFieldInProfileHeaderRelatedClass
                    invoke-static {t0}, $getProfileUser
                    move-result-object t0
                    if-eqz t0, :piko
                    move-object/from16 t1, v$userSessionRegister
                    move-object/from16 t2, v$layoutRegister
                    move-object/from16 t3, v$activityRegister
                    invoke-static {t3, t2, t1, t0}, $ACTIONBAR_DESCRIPTOR->userProfileActionBarButton(${ACTIVITY_CLASS}Landroid/view/ViewGroup;${USER_SESSION_CLASS}Ljava/lang/Object;)V
                    """.trimIndent()

                addInstructionsWithLabels(
                    injectionIndex,
                    code,
                    ExternalLabel("piko", resumeInstruction),
                )
            }

            addFlags("profileActionBarFlags")
        }
    }
