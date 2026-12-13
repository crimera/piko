/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.stories.viewstorymention

import app.crimera.patches.instagram.entity.dialogbox.instagramDialogBoxEntity
import app.crimera.patches.instagram.entity.mediadata.mediaDataEntity
import app.crimera.patches.instagram.entity.userdata.userDataEntity
import app.crimera.patches.instagram.entity.videoData.videoDataEntity
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.misc.stories.handleStoryButtonPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.enableSettings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val PEOPLE_CELL_CLASS = "Lcom/instagram/igds/components/peoplecell/IgdsPeopleCell;"
private const val MENTIONS_CLASS = "$PATCHES_DESCRIPTOR/story/ViewStoryMentionsPatch;"
private const val PROFILE_CONFIG = "Lcom/instagram/profile/intf/UserDetailLaunchConfig;"
private const val ACTIVITY = "Landroid/app/Activity;"
private const val STRING = "Ljava/lang/String;"

private object ProfileConfigByUserIdFingerprint : Fingerprint(
    isStatic = true,
    returnType = "V",
    filters = listOf(
        string("reel_viewer_go_to_profile"),
        string("reelProfileOpener"),
        methodCall(
            opcode = Opcode.INVOKE_STATIC, parameters = listOf(USER_SESSION_CLASS, STRING, STRING, STRING),
            returnType = "L",
        ),
        methodCall(opcode = Opcode.INVOKE_VIRTUAL, parameters = emptyList(), returnType = PROFILE_CONFIG),
    ),
)

private object OpenProfileFingerprint : Fingerprint(
    isStatic = true,
    parameters = listOf(ACTIVITY, USER_SESSION_CLASS, PROFILE_CONFIG),
    returnType = "V",
    filters = listOf(string("profile")),
)

private object SupportingTextViewFingerprint : Fingerprint(
    definingClass = PEOPLE_CELL_CLASS,
    name = "getAdditionalSupportingTextView",
    parameters = emptyList(),
    returnType = "Landroid/widget/TextView;",
    filters = listOf(
        fieldAccess(definingClass = "this", type = "Landroid/widget/TextView;", opcode = Opcode.IGET_OBJECT),
    ),
)

/**
 * People cell setter with [parameters]. The supporting text setter is told apart by [field], the view it updates.
 */
private fun peopleCellSetterFingerprint(parameters: List<String>, field: FieldReference?) = Fingerprint(
    definingClass = PEOPLE_CELL_CLASS,
    returnType = "V",
    parameters = parameters,
    filters = field?.let { listOf(fieldAccess(reference = it, opcode = Opcode.IGET_OBJECT)) },
)

@Suppress("unused")
val viewStoryMentionsPatch =
    patch(
        name = "View story mentions",
        description = "Add option to view visible and hidden story mentions.",
    ) {
        dependsOn(settingsPatch, handleStoryButtonPatch, userDataEntity, mediaDataEntity, instagramDialogBoxEntity, videoDataEntity)

        compatibleWith(COMPATIBILITY_INSTAGRAM)

        execute {
            val profile = ProfileConfigByUserIdFingerprint.instructionMatches
            val builder = profile[2].methodReference
            val createConfig = profile[3].methodReference
            if (builder.returnType != createConfig.definingClass) {
                throw PatchException("Unexpected story profile builder type")
            }
            val openProfile = OpenProfileFingerprint.originalMethod
            Fingerprint(
                definingClass = MENTIONS_CLASS,
                name = "openProfile",
                parameters = listOf(ACTIVITY, USER_SESSION_CLASS, STRING, STRING, STRING),
                returnType = "V",
            ).method.addInstructions(
                0,
                """
                invoke-static/range {p1 .. p4}, $builder
                move-result-object p2
                invoke-virtual {p2}, $createConfig
                move-result-object p2
                invoke-static/range {p0 .. p2}, $openProfile
                """,
            )

            val supportingField = SupportingTextViewFingerprint.instructionMatches.first().fieldReference

            val setters = mapOf(
                "setPrimaryText" to listOf("Ljava/lang/CharSequence;", "Z"),
                "setSupportingText" to listOf("Ljava/lang/CharSequence;"),
                "setProfileImage" to listOf("Lcom/instagram/common/typedurl/ImageUrl;", "Landroid/view/View\$OnClickListener;"),
            )
            setters.forEach { (name, parameters) ->
                val target = peopleCellSetterFingerprint(
                    parameters,
                    supportingField.takeIf { name == "setSupportingText" },
                ).originalMethod

                Fingerprint(
                    definingClass = MENTIONS_CLASS,
                    name = name,
                    parameters = listOf(PEOPLE_CELL_CLASS) + parameters,
                    returnType = "V",
                    accessFlags = listOf(AccessFlags.PRIVATE, AccessFlags.STATIC),
                ).method.addInstruction(
                    0,
                    "invoke-virtual/range {p0 .. p${parameters.size}}, $target",
                )
            }

            enableSettings("viewStoryMentions")
        }
    }
