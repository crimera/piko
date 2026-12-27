/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.profileheader

import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.newx.models.clearFieldsInConstructorWhenEnabled
import app.crimera.patches.newx.models.fieldForOutlinedToStringField
import app.crimera.patches.newx.models.toStringModelFingerprint
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch

private const val PROFILE_MENU_ITEMS_CLASS = "ProfileMenuItems"
private const val ASK_GROK_ITEM_FIELD = "askGrokItem"

private val profileMenuItemsToStringFingerprint =
    toStringModelFingerprint(PROFILE_MENU_ITEMS_CLASS, ASK_GROK_ITEM_FIELD)

@Suppress("unused")
val newXHideProfileGrokButtonPatch =
    patch(
        name = "NewX: Hide profile Grok button",
        description = "Hides the Grok button from NewX profile headers.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        category("NewX patches")

        val hideProfileGrokButton =
            newXToggle(
                id = "newx.post_actions_media.hide_profile_grok_button",
                category = Categories.POST_ACTIONS_MEDIA,
                strings = settingStrings("piko_newx_hide_profile_grok_button_title", summary = "piko_newx_hide_profile_grok_button_summary"),
                order = 165,
                defaultValue = false,
            )

        execute {
            val menuItemsMatch =
                requireExactlyOne(
                    "NewX ProfileMenuItems.toString",
                    profileMenuItemsToStringFingerprint.matchAllOrNull().orEmpty(),
                ) { it.originalClassDef.type }
            val askGrokItemField =
                menuItemsMatch.originalMethod.fieldForOutlinedToStringField(ASK_GROK_ITEM_FIELD)
            mutableClassDefBy(menuItemsMatch.originalClassDef.type).clearFieldsInConstructorWhenEnabled(
                settingId = hideProfileGrokButton.id,
                fields = listOf(askGrokItemField),
                label = "NewX ProfileMenuItems",
            )
        }
    }
