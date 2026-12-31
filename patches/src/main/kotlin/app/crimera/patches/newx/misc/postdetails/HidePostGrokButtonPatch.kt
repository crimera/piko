/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.postdetails

import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.models.clearFieldsInConstructorWhenEnabled
import app.crimera.patches.newx.models.fieldForOutlinedToStringField
import app.crimera.patches.newx.models.toStringModelFingerprint
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch

private const val AVAILABLE_POST_CLASS = "AvailablePost"
private const val SHOW_ASK_GROK_BUTTON_FIELD = "showAskGrokButton"

private val availablePostGrokFingerprint =
    toStringModelFingerprint(AVAILABLE_POST_CLASS, SHOW_ASK_GROK_BUTTON_FIELD)

@Suppress("unused")
val newXHidePostGrokButtonPatch =
    patch(
        name = "NewX: Hide post Grok button",
        description = "Hides the Ask Grok button from NewX posts and post headers.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)

        val hidePostGrokButton =
            newXToggle(
                id = "newx.post_actions_media.hide_post_grok_button",
                category = Categories.POST_ACTIONS_MEDIA,
                strings = settingStrings(
                    "piko_newx_hide_post_grok_button_title",
                    summary = "piko_newx_hide_post_grok_button_summary",
                ),
                order = 160,
                defaultValue = false,
            )

        execute {
            val postMatch =
                requireExactlyOne(
                    "NewX AvailablePost.toString (Ask Grok button)",
                    availablePostGrokFingerprint.matchAllOrNull().orEmpty(),
                ) { it.originalClassDef.type }
            val showAskGrokField =
                postMatch.originalMethod.fieldForOutlinedToStringField(SHOW_ASK_GROK_BUTTON_FIELD)
            if (showAskGrokField.type != "Z") {
                throw PatchException(
                    "Expected boolean field for '$SHOW_ASK_GROK_BUTTON_FIELD', got $showAskGrokField",
                )
            }
            mutableClassDefBy(postMatch.originalClassDef.type).clearFieldsInConstructorWhenEnabled(
                settingId = hidePostGrokButton.id,
                fields = listOf(showAskGrokField),
                label = "NewX AvailablePost Ask Grok button",
            )
        }
    }
