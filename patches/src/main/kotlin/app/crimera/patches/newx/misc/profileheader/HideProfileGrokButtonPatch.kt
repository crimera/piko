/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.crimera.patches.newx.misc.profileheader

import app.crimera.patches.common.requireExactlyOne
import app.crimera.patches.common.scopedMatchAllOrNull
import app.crimera.patches.newx.models.clearFieldsInConstructorWhenEnabled
import app.crimera.patches.newx.models.fieldForOutlinedToStringLabel
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.newXToggle
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.settings.settingStrings
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string

private const val STRING_DESCRIPTOR = "Ljava/lang/String;"
private const val PROFILE_MENU_ITEMS_PREFIX = "ProfileMenuItems(askGrokItem="

private val profileMenuItemsToStringFingerprint =
    Fingerprint(
        definingClass = "Lcom/x/profile/header/",
        name = "toString",
        returnType = STRING_DESCRIPTOR,
        parameters = emptyList(),
        filters = listOf(string(PROFILE_MENU_ITEMS_PREFIX)),
    )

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
                    profileMenuItemsToStringFingerprint.scopedMatchAllOrNull().orEmpty(),
                ) { it.originalClassDef.type }
            val askGrokItemField =
                menuItemsMatch.originalMethod.fieldForOutlinedToStringLabel(PROFILE_MENU_ITEMS_PREFIX)
            mutableClassDefBy(menuItemsMatch.originalClassDef.type).clearFieldsInConstructorWhenEnabled(
                settingId = hideProfileGrokButton.id,
                fields = listOf(askGrokItemField),
                label = "NewX ProfileMenuItems",
            )
        }
    }
