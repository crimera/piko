/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.instagram.misc.userProfile

import app.crimera.patches.instagram.entity.userdata.userDataEntity
import app.crimera.patches.instagram.misc.settings.settingsPatch
import app.crimera.patches.instagram.utils.Constants.COMPATIBILITY_INSTAGRAM
import app.crimera.patches.instagram.utils.Constants.FOLLOW_LIST_DATA_CLASS
import app.crimera.patches.instagram.utils.Constants.PATCHES_DESCRIPTOR
import app.crimera.patches.instagram.utils.Constants.USER_SESSION_CLASS
import app.crimera.patches.instagram.utils.enableSettings
import app.crimera.utils.changeString
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.classDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import com.android.tools.smali.dexlib2.AccessFlags

private const val FOLLOW_DIFF_EXTENSION_CLASS = "$PATCHES_DESCRIPTOR/followList/FollowDiffHook;"

internal object FollowDiffOnRowBoundExtensionFingerprint : Fingerprint(
    definingClass = FOLLOW_DIFF_EXTENSION_CLASS,
    name = "onRowBound",
)

@Suppress("unused")
val followDiffTabsPatch =
    patch(
        name = "Followers & Following local diff tabs",
        description =
            "Adds local snapshot comparison and filter buttons to your own " +
                "Followers and Following tabs without extra API requests",
    ) {
        dependsOn(settingsPatch, userDataEntity)

        compatibleWith(COMPATIBILITY_INSTAGRAM)

        execute {
            val binderClass = FollowListBindViewFingerprint.originalClassDef
            val listTypeEnumClass =
                classDefBy(FollowListDataFactoryFingerprint.originalMethod.parameterTypes.first().toString())
            val listTypeField = binderClass.fields.first { it.type == listTypeEnumClass.type }
            val listTypeValueField = listTypeEnumClass.fields.first { field ->
                field.type == "Ljava/lang/String;" && !AccessFlags.STATIC.isSet(field.accessFlags)
            }

            val listConfigClass = FollowListConfigConstructorFingerprint.originalClassDef
            val listConfigField = binderClass.fields.first { it.type == listConfigClass.type }
            val followListDataField = listConfigClass.fields.first { it.type == FOLLOW_LIST_DATA_CLASS }

            val sessionField = binderClass.fields.first { it.type == USER_SESSION_CLASS }
            val targetUserIdField = FollowListDataFactoryFingerprint.instructionMatches.last().fieldReference

            FollowDiffOnRowBoundExtensionFingerprint.changeString("fieldName", listTypeField.name)
            FollowDiffOnRowBoundExtensionFingerprint.changeString("fieldName2", listTypeValueField.name)
            FollowDiffOnRowBoundExtensionFingerprint.changeString("fieldName3", listConfigField.name)
            FollowDiffOnRowBoundExtensionFingerprint.changeString("fieldName4", followListDataField.name)
            FollowDiffOnRowBoundExtensionFingerprint.changeString("fieldName5", targetUserIdField.name)
            FollowDiffOnRowBoundExtensionFingerprint.changeString("fieldName6", sessionField.name)

            FollowListBindViewFingerprint.let {
                it.method.addInstructionsAtControlFlowLabel(
                    it.instructionMatches.first().index,
                    "invoke-static/range {p0 .. p3}, $FOLLOW_DIFF_EXTENSION_CLASS->onRowBound(Ljava/lang/Object;ILandroid/view/View;Ljava/lang/Object;)V",
                )
            }

            enableSettings("followListDiffTabs")
        }
    }
