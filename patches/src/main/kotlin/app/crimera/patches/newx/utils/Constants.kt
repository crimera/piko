package app.crimera.patches.newx.utils

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

internal object Constants {
    val COMPATIBILITY_NEW_X =
        Compatibility(
            name = "NewX",
            packageName = "com.twitter.android",
            apkFileType = ApkFileType.APKM,
            appIconColor = 0x000000,
            targets = listOf(
                AppTarget(version = "12.48.1-prod.01", minSdk = 29),
                AppTarget(version = "12.49.0-prod.01", minSdk = 29),
                AppTarget(version = "12.50.0-prod.01", minSdk = 29),
                AppTarget(version = "12.53.0-prod.01", minSdk = 29),
                AppTarget(version = "12.54.2-prod.01", minSdk = 29),
                AppTarget(version = "12.54.3-prod.01", minSdk = 29),
                AppTarget(version = "12.54.4-prod.01", minSdk = 29),
                AppTarget(version = "12.57.0-alpha.02", isExperimental = true, minSdk = 32),
                AppTarget(version = "12.58.0-alpha.01", isExperimental = true, minSdk = 32),
            ),
        )

    const val EXTENSION_PACKAGE = "Lapp/morphe/extension/newx"
    const val SETTINGS_PACKAGE = "$EXTENSION_PACKAGE/settings"
    const val FEATURE_SWITCH_STORE_DESCRIPTOR = "$EXTENSION_PACKAGE/featureswitches/FeatureSwitchStore;"

    /**
     * The registry, renderer and widgets come from piko-extension-library (dexed into the shared
     * bundle), not from the NewX extension. NewX keeps only its own host binding and built-ins.
     */
    const val SETTINGS_REGISTRY_DESCRIPTOR = app.crimera.patches.settings.SETTINGS_REGISTRY_DESCRIPTOR
    const val SETTINGS_HOST_DESCRIPTOR = "$SETTINGS_PACKAGE/NewXSettingsHost;"
    const val COMPOSE_SETTINGS_HOOK_DESCRIPTOR = "$SETTINGS_PACKAGE/ComposeSettingsHook;"
    const val PIKO_SETTINGS_ICON_DESCRIPTOR = "$SETTINGS_PACKAGE/PikoSettingsIcon;"
    const val TIMELINE_FILTER_DESCRIPTOR = "$EXTENSION_PACKAGE/timeline/NewXTimelineFilter;"
    const val FOR_YOU_TOPIC_FILTER_DESCRIPTOR = "$EXTENSION_PACKAGE/timeline/ForYouTopicFilter;"
    const val TIMELINE_TAB_FILTER_DESCRIPTOR = "$EXTENSION_PACKAGE/timeline/TimelineTabFilter;"
    const val FOR_YOU_TOPIC_FILTER_FRAGMENT_DESCRIPTOR = "$EXTENSION_PACKAGE/timeline/ForYouTopicFilterFragment;"
    const val INLINE_ACTION_FILTER_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/InlineActionFilter;"
    const val MEDIA_THUMBNAIL_LOADER_DESCRIPTOR = "Lapp/morphe/extension/crimera/sheet/MediaThumbnailLoader;"
    const val DOWNLOAD_OPTIONS_FRAGMENT_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/DownloadOptionsFragment;"
    const val NAV_BAR_FILTER_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/NavBarFilter;"
    const val PROFILE_TABS_FILTER_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/ProfileTabFilter;"
    const val PROFILE_TABS_CATALOG_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/ProfileTabsCatalog;"
    const val PROFILE_TABS_EDITOR_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/ProfileTabsEditorFragment;"
    const val DRAWER_ITEM_FILTER_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/DrawerItemFilter;"
    const val DRAWER_TAB_OPENER_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/DrawerTabOpener;"
    const val DRAWER_CATALOG_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/DrawerCatalog;"
    const val DRAWER_EDITOR_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/DrawerEditorFragment;"
    const val POST_OPTIONS_FILTER_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/PostOptionsFilter;"
    const val MEDIA_SHEET_FILTER_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/MediaSheetFilter;"
    const val REPLY_SORTING_RESOLVER_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/ReplySortingResolver;"
    const val MEDIA_TAB_RESOLVER_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/MediaTabResolver;"
    const val PROFILE_POST_SORTING_RESOLVER_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/ProfilePostSortingResolver;"
    const val PROFILE_DEFAULT_TAB_RESOLVER_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/ProfileDefaultTabResolver;"
    const val POLL_RESULTS_FORMATTER_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/PollResultsFormatter;"
    const val FONT_CLASS = "$EXTENSION_PACKAGE/misc/UpdateFont"
    const val FONT_UPDATE_DESCRIPTOR = "$FONT_CLASS;"
    const val BOOKMARK_FOLDERS_DESCRIPTOR = "$EXTENSION_PACKAGE/bookmarks/BookmarkFolders;"
    const val OPEN_BOOKMARK_FOLDERS_ACTION_DESCRIPTOR =
        "$EXTENSION_PACKAGE/bookmarks/OpenBookmarkFoldersAction;"
    const val EXPORT_BOOKMARK_FOLDERS_ACTION_DESCRIPTOR =
        "$EXTENSION_PACKAGE/bookmarks/ExportBookmarkFoldersAction;"
    const val IMPORT_BOOKMARK_FOLDERS_ACTION_DESCRIPTOR =
        "$EXTENSION_PACKAGE/bookmarks/ImportBookmarkFoldersAction;"
    const val NATIVE_TEXT_SELECTION_MENU_DESCRIPTOR = "$EXTENSION_PACKAGE/misc/NativeTextSelectionMenu;"
}
