package app.crimera.patches.newx.timeline.postfilter

import app.crimera.patches.newx.utils.unsupportedOnMount
import app.crimera.patches.newx.misc.postoptions.FILTERED_REPLIES_ACTION
import app.crimera.patches.newx.misc.postoptions.newXPostOption
import app.crimera.patches.newx.settings.Categories
import app.crimera.patches.newx.settings.Groups
import app.crimera.patches.settings.choice
import app.crimera.patches.settings.customScreen
import app.crimera.patches.settings.group
import app.crimera.patches.settings.multiChoice
import app.crimera.patches.newx.settings.newXSettings
import app.crimera.patches.settings.settingStrings
import app.crimera.patches.settings.toggle
import app.crimera.patches.newx.timeline.newXTimelineFilterPatch
import app.crimera.patches.newx.utils.Constants.COMPATIBILITY_NEW_X
import app.morphe.patcher.patch.patch

private const val FILTERED_REPLIES_HANDLER =
    "Lapp/morphe/extension/newx/misc/FilteredRepliesPostOptionHandler;"

@Suppress("unused")
val newXHideVerifiedPostsPatch =
    patch(
        name = "NewX: Hide posts by verified account type",
        description = "Hides posts and replies authored by selected timeline-reported verification types.",
    ) {
        unsupportedOnMount()
        compatibleWith(COMPATIBILITY_NEW_X)
        dependsOn(newXTimelineTextModelAdapterPatch, newXTimelineFilterPatch)

        newXSettings {
            category(Categories.CONTENT) {
                group(Groups.VERIFIED_ACCOUNT_FILTERING) {
                    toggle(
                        id = "newx.content.verified_account_filtering.timeline",
                        strings = settingStrings("piko_newx_verified_account_timeline_filter_title", summary = "piko_newx_verified_account_timeline_filter_summary"),
                        order = 100,
                        defaultValue = false,
                    )
                    toggle(
                        id = "newx.content.verified_account_filtering.thread",
                        strings = settingStrings("piko_newx_verified_account_thread_filter_title", summary = "piko_newx_verified_account_thread_filter_summary"),
                        order = 200,
                        defaultValue = false,
                    )
                    toggle(
                        id = "newx.content.verified_account_filtering.include_quotes",
                        strings = settingStrings("piko_newx_verified_account_include_quotes_title", summary = "piko_newx_verified_account_include_quotes_summary"),
                        order = 225,
                        defaultValue = false,
                    )
                    toggle(
                        id = "newx.content.verified_account_filtering.filtered_replies_menu",
                        strings = settingStrings("piko_newx_verified_account_filtered_replies_menu_title", summary = "piko_newx_verified_account_filtered_replies_menu_summary"),
                        order = 250,
                        defaultValue = true,
                    )
                    multiChoice(
                        id = "newx.content.hide_verified_account_types",
                        strings = settingStrings("piko_newx_hide_verified_account_types_title", summary = "piko_newx_hide_verified_account_types_summary"),
                        order = 300,
                        defaultValue = emptySet(),
                        options =
                            listOf(
                                choice("Business", "piko_newx_hide_verified_account_types_business"),
                                choice("Government", "piko_newx_hide_verified_account_types_government"),
                                choice("User", "piko_newx_hide_verified_account_types_user"),
                                choice("Unknown", "piko_newx_hide_verified_account_types_unknown"),
                            ),
                    )
                    customScreen(
                        id = "newx.content.verified_account_whitelist",
                        strings = settingStrings("piko_newx_verified_account_whitelist_title", summary = "piko_newx_verified_account_whitelist_summary"),
                        order = 400,
                        fragmentClassDescriptor =
                            "Lapp/morphe/extension/newx/postfilter/VerifiedAccountWhitelistFragment;",
                    )
                }
            }
        }

        newXPostOption(
            handlerDescriptor = FILTERED_REPLIES_HANDLER,
            actionName = FILTERED_REPLIES_ACTION,
            iconResourceName = "ic_vector_filter",
            order = 270,
        )
    }
