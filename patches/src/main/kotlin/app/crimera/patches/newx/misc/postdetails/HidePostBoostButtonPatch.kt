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
private const val BOOST_CTA_STATE_FIELD = "boostCtaState"

private val availablePostBoostFingerprint =
    toStringModelFingerprint(AVAILABLE_POST_CLASS, BOOST_CTA_STATE_FIELD)

@Suppress("unused")
val newXHidePostBoostButtonPatch =
    patch(
        name = "NewX: Hide Boost button",
        description = "Hides the Boost promotion button on NewX posts.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)

        val hideBoostButton =
            newXToggle(
                id = "newx.post_actions_media.hide_boost_button",
                category = Categories.POST_ACTIONS_MEDIA,
                strings = settingStrings(
                    "piko_newx_hide_boost_button_title",
                    summary = "piko_newx_hide_boost_button_summary",
                ),
                order = 120,
                defaultValue = false,
            )

        execute {
            val postMatch =
                requireExactlyOne(
                    "NewX AvailablePost.toString (Boost CTA)",
                    availablePostBoostFingerprint.matchAllOrNull().orEmpty(),
                ) { it.originalClassDef.type }
            val boostCtaStateField =
                postMatch.originalMethod.fieldForOutlinedToStringField(BOOST_CTA_STATE_FIELD)
            if (!boostCtaStateField.type.startsWith("L")) {
                throw PatchException(
                    "Expected object field for '$BOOST_CTA_STATE_FIELD', got $boostCtaStateField",
                )
            }
            mutableClassDefBy(postMatch.originalClassDef.type).clearFieldsInConstructorWhenEnabled(
                settingId = hideBoostButton.id,
                fields = listOf(boostCtaStateField),
                label = "NewX AvailablePost Boost CTA",
            )
        }
    }
