package app.crimera.patches.newx.settings

import app.crimera.patches.settings.SettingsCategory
import app.crimera.patches.settings.SettingsGroupMetadata

internal object Categories {
    val TIMELINE =
        SettingsCategory(
            id = "newx.timeline",
            titleResourceName = "piko_newx_category_timeline_title",
            summaryResourceName = "piko_newx_category_timeline_summary",
            iconResourceName = "ic_vector_home_stroke",
            order = 100,
        )

    val CONTENT =
        SettingsCategory(
            id = "newx.content",
            titleResourceName = "piko_newx_category_content_title",
            summaryResourceName = "piko_newx_category_content_summary",
            iconResourceName = "ic_vector_bulleted_list",
            order = 200,
        )

    val APPEARANCE =
        SettingsCategory(
            id = "newx.appearance",
            titleResourceName = "piko_newx_category_appearance_title",
            summaryResourceName = "piko_newx_category_appearance_summary",
            iconResourceName = "ic_vector_paintbrush_box",
            order = 300,
        )

    val POST_ACTIONS_MEDIA =
        SettingsCategory(
            id = "newx.post_actions_media",
            titleResourceName = "piko_newx_category_post_actions_media_title",
            summaryResourceName = "piko_newx_category_post_actions_media_summary",
            iconResourceName = "ic_vector_post_with_media",
            order = 400,
        )

    val LINKS =
        SettingsCategory(
            id = "newx.links",
            titleResourceName = "piko_newx_category_links_title",
            summaryResourceName = "piko_newx_category_links_summary",
            iconResourceName = "ic_vector_globe_stroke",
            order = 450,
        )

    val NAVIGATION =
        SettingsCategory(
            id = "newx.navigation",
            titleResourceName = "piko_newx_category_navigation_title",
            summaryResourceName = "piko_newx_category_navigation_summary",
            iconResourceName = "ic_vector_menu",
            order = 500,
        )

    val ADVANCED =
        SettingsCategory(
            id = "newx.advanced",
            titleResourceName = "piko_newx_category_advanced_title",
            summaryResourceName = "piko_newx_category_advanced_summary",
            iconResourceName = "ic_vector_wrench",
            order = 600,
        )
}

internal object Groups {
    val TIMELINE_TABS =
        SettingsGroupMetadata(
            id = "newx.timeline.tabs",
            titleResourceName = "piko_newx_group_timeline_tabs_title",
            summaryResourceName = "piko_newx_group_timeline_tabs_summary",
            iconResourceName = "ic_vector_bulleted_list",
            order = 160,
        )

    val FOR_YOU_FILTERING =
        SettingsGroupMetadata(
            id = "newx.timeline.for_you_filtering",
            titleResourceName = "piko_newx_group_for_you_filtering_title",
            summaryResourceName = "piko_newx_group_for_you_filtering_summary",
            iconResourceName = "ic_vector_filter",
            order = 200,
        )

    val FEATURE_SWITCHES =
        SettingsGroupMetadata(
            id = "newx.advanced.feature_switches",
            titleResourceName = "piko_newx_feature_switches_title",
            summaryResourceName = "piko_newx_feature_switches_summary",
            iconResourceName = "ic_vector_flask_stroke",
            order = 100,
        )

    val VERIFIED_ACCOUNT_FILTERING =
        SettingsGroupMetadata(
            id = "newx.content.verified_account_filtering",
            titleResourceName = "piko_newx_group_verified_account_filtering_title",
            summaryResourceName = "piko_newx_group_verified_account_filtering_summary",
            iconResourceName = "ic_vector_verified_blue",
            order = 200,
        )

    val THEME =
        SettingsGroupMetadata(
            id = "newx.appearance.theme",
            titleResourceName = "piko_newx_group_theme_title",
            summaryResourceName = "piko_newx_group_theme_summary",
            iconResourceName = "ic_vector_paintbrush_box",
            order = 100,
        )

    val INLINE_DOWNLOAD =
        SettingsGroupMetadata(
            id = "newx.post_actions_media.inline_download",
            titleResourceName = "piko_newx_group_inline_download_title",
            summaryResourceName = "piko_newx_group_inline_download_summary",
            iconResourceName = "ic_vector_arrow_down_circle_stroke",
            order = 250,
        )

    val BOOKMARK_FOLDERS =
        SettingsGroupMetadata(
            id = "newx.post_actions_media.bookmark_folders",
            titleResourceName = "piko_newx_group_bookmark_folders_title",
            summaryResourceName = "piko_newx_group_bookmark_folders_summary",
            iconResourceName = "ic_vector_bookmark_collections_stroke",
            order = 275,
        )

    val REPLY_SORTING =
        SettingsGroupMetadata(
            id = "newx.post_actions_media.reply_sorting",
            titleResourceName = "piko_newx_group_reply_sorting_title",
            summaryResourceName = "piko_newx_group_reply_sorting_summary",
            iconResourceName = "ic_vector_sort_arrows",
            order = 300,
        )

    val TRANSLATION =
        SettingsGroupMetadata(
            id = "newx.content.translation",
            titleResourceName = "piko_newx_group_translation_title",
            summaryResourceName = "piko_newx_group_translation_summary",
            iconResourceName = "ic_vector_globe_stroke",
            order = 350,
        )

    val DEBUG_TOOLS =
        SettingsGroupMetadata(
            id = "newx.advanced.debug_tools",
            titleResourceName = "piko_newx_group_debug_tools_title",
            summaryResourceName = "piko_newx_group_debug_tools_summary",
            iconResourceName = "ic_vector_bug_stroke",
            order = 300,
        )

    val WITHHELD_BYPASS =
        SettingsGroupMetadata(
            id = "newx.content.withheld_bypass",
            titleResourceName = "piko_newx_group_withheld_bypass_title",
            summaryResourceName = "piko_newx_group_withheld_bypass_summary",
            iconResourceName = "ic_vector_globe_stroke",
            order = 500,
        )
}
