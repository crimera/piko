package app.crimera.patches.newx.misc.postdetails

import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.models.clearFieldsInConstructorWhenEnabled
import app.crimera.patches.newx.models.fieldForOutlinedToStringLabel
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string

private const val FOCAL_POST_STATE_PREFIX = "FocalPostState(timelinePostState="
private const val FOLLOW_BUTTON_STATE_LABEL = ", followButtonState="
private const val IS_SUBSCRIBE_ELIGIBLE_LABEL = ", isSubscribeEligible="
private const val SHOW_MESSAGE_BUTTON_LABEL = ", showMessageButton="
private const val STRING_DESCRIPTOR = "Ljava/lang/String;"

private val focalPostStateToStringFingerprint =
    Fingerprint(
        name = "toString",
        returnType = STRING_DESCRIPTOR,
        parameters = emptyList(),
        filters = listOf(string(FOCAL_POST_STATE_PREFIX)),
    )

@Suppress("unused")
val newXHidePostDetailAuthorActionsPatch =
    patch(
        name = "NewX: Hide post author actions",
        description = "Hides the Follow and Message buttons for post authors on post details.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)

        val hidePostDetailAuthorActions =
            newXToggle(
                // Keep this persisted key stable for users upgrading from the original label.
                id = "newx.post_actions_media.hide_post_detail_profile_actions",
                category = Categories.POST_ACTIONS_MEDIA,
                strings = settingStrings("piko_newx_hide_post_detail_author_actions_title", summary = "piko_newx_hide_post_detail_author_actions_summary"),
                order = 110,
                defaultValue = false,
            )
        val hidePostDetailSubscribeButton =
            newXToggle(
                id = "newx.post_actions_media.hide_post_detail_subscribe_button",
                category = Categories.POST_ACTIONS_MEDIA,
                strings = settingStrings("piko_newx_hide_post_detail_subscribe_button_title", summary = "piko_newx_hide_post_detail_subscribe_button_summary"),
                order = 115,
                defaultValue = false,
            )

        execute {
            val stateMatch =
                requireExactlyOne(
                    "NewX FocalPostState.toString",
                    focalPostStateToStringFingerprint.matchAllOrNull().orEmpty(),
                ) { it.originalClassDef.type }
            val followButtonStateField =
                stateMatch.originalMethod.fieldForOutlinedToStringLabel(FOLLOW_BUTTON_STATE_LABEL)
            if (!followButtonStateField.type.startsWith("L")) {
                throw PatchException(
                    "Expected object field for '$FOLLOW_BUTTON_STATE_LABEL', got $followButtonStateField",
                )
            }
            val showMessageButtonField =
                stateMatch.originalMethod.fieldForOutlinedToStringLabel(SHOW_MESSAGE_BUTTON_LABEL)
            if (showMessageButtonField.type != "Z") {
                throw PatchException(
                    "Expected boolean field for '$SHOW_MESSAGE_BUTTON_LABEL', got $showMessageButtonField",
                )
            }
            val isSubscribeEligibleField =
                stateMatch.originalMethod.fieldForOutlinedToStringLabel(IS_SUBSCRIBE_ELIGIBLE_LABEL)
            if (isSubscribeEligibleField.type != "Z") {
                throw PatchException(
                    "Expected boolean field for '$IS_SUBSCRIBE_ELIGIBLE_LABEL', got $isSubscribeEligibleField",
                )
            }
            val stateClass = mutableClassDefBy(stateMatch.originalClassDef.type)
            stateClass.clearFieldsInConstructorWhenEnabled(
                settingId = hidePostDetailAuthorActions.id,
                fields = listOf(followButtonStateField, showMessageButtonField),
                label = "NewX FocalPostState",
            )
            stateClass.clearFieldsInConstructorWhenEnabled(
                settingId = hidePostDetailSubscribeButton.id,
                fields = listOf(isSubscribeEligibleField),
                label = "NewX FocalPostState subscribe button",
            )
        }
    }
