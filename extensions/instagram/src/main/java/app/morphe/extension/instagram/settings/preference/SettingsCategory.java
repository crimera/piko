/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference;

import android.content.Context;

import java.util.function.Predicate;

import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.ui.InstagramUi;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.settings.preference.screens.AppearanceScreen;
import app.morphe.extension.instagram.settings.preference.screens.DeveloperScreen;
import app.morphe.extension.instagram.settings.preference.screens.DistractionFreeScreen;
import app.morphe.extension.instagram.settings.preference.screens.DmScreen;
import app.morphe.extension.instagram.settings.preference.screens.DownloadScreen;

/** Declaration order is the home screen order. Resolve labels and availability for the current screen. */
public enum SettingsCategory {
    ADS(Constants.PIKO_FRAGMENT_ADS, "piko_category_ads", InstagramUi.DRAWABLE_ADS_ICON,
            context -> SettingsStatus.adsSection()),
    FILTER_CONTENT(Constants.PIKO_FRAGMENT_FILTER_CONTENT, "piko_category_filter_content", InstagramUi.DRAWABLE_FILTER_ICON,
            context -> SettingsStatus.filterContentSection()),
    DISTRACTION_FREE(Constants.PIKO_FRAGMENT_DISTRACTION_FREE, "piko_category_distraction_free", InstagramUi.DRAWABLE_TARGET_ICON,
            context -> DistractionFreeScreen.isAvailable()),
    GHOST_MODE(Constants.PIKO_FRAGMENT_GHOST, "piko_category_ghost", InstagramUi.DRAWABLE_GHOST_ICON,
            context -> SettingsStatus.hasGhostModeFeatures()),
    DM(Constants.PIKO_FRAGMENT_DM, "piko_category_dm", InstagramUi.DRAWABLE_DM_ICON,
            context -> DmScreen.isAvailable()),
    PROFILE(Constants.PIKO_FRAGMENT_PROFILE, "piko_navigation_tab_profile", InstagramUi.DRAWABLE_PROFILE_ICON,
            context -> SettingsStatus.profileSection()),
    POSTS(Constants.PIKO_FRAGMENT_POSTS, "piko_category_posts", InstagramUi.DRAWABLE_POSTS_ICON,
            context -> SettingsStatus.postsSection()),
    REELS(Constants.PIKO_FRAGMENT_REELS, "piko_navigation_tab_reels", InstagramUi.DRAWABLE_REELS_ICON,
            context -> SettingsStatus.resumeReelsAfterScrolling || SettingsStatus.hideReelsCommentBar),
    STORY(Constants.PIKO_FRAGMENT_STORY, "piko_category_story", InstagramUi.DRAWABLE_STORY_ICON,
            context -> SettingsStatus.storySection()),
    INSTANTS(Constants.PIKO_FRAGMENT_INSTANTS, "piko_instants_title", InstagramUi.DRAWABLE_INSTANTS_ICON,
            context -> SettingsStatus.instantsDownload),
    LINKS(Constants.PIKO_FRAGMENT_LINKS, "piko_category_links", InstagramUi.DRAWABLE_LINK_ICON,
            context -> SettingsStatus.linksSection()),
    DOWNLOADS(Constants.PIKO_FRAGMENT_DOWNLOAD_MEDIA, "piko_category_downloads", InstagramUi.DRAWABLE_DOWNLOAD_ICON,
            context -> DownloadScreen.isAvailable()),
    APPEARANCE(Constants.PIKO_FRAGMENT_APPEARANCE, "piko_category_appearance", InstagramUi.DRAWABLE_APPEARANCE_ICON,
            AppearanceScreen::isAvailable),
    ACTION_BAR(Constants.PIKO_FRAGMENT_ACTION_BAR, "piko_category_action_bar", InstagramUi.DRAWABLE_COLLECTIONS_ICON,
            context -> true),
    NAVIGATION(Constants.PIKO_FRAGMENT_NAV_BTNS, "piko_category_navigation_tabs", InstagramUi.DRAWABLE_NAVIGATION_ICON,
            context -> SettingsStatus.customizeNavigationBar),
    DEVELOPER(Constants.PIKO_FRAGMENT_DEV_OPTIONS, "piko_category_dev_options", InstagramUi.DRAWABLE_GEAR_ICON,
            context -> DeveloperScreen.isAvailable()),
    ABOUT(Constants.PIKO_FRAGMENT_ABOUT, "piko_category_about", InstagramUi.DRAWABLE_DEBUG_ICON,
            context -> true);

    final String key;
    public final String titleKey;
    private final String iconResourceName;
    private final Predicate<Context> available;

    SettingsCategory(String key, String titleKey, String iconResourceName, Predicate<Context> available) {
        this.key = key;
        this.titleKey = titleKey;
        this.iconResourceName = iconResourceName;
        this.available = available;
    }

    boolean isAvailable(Context context) {
        return available.test(context);
    }

    public static SettingsCategory forKey(String key) {
        for (SettingsCategory category : values()) {
            if (category.key.equals(key)) return category;
        }
        return null;
    }

    public static String iconResourceNameForKey(String key) {
        SettingsCategory category = forKey(key);
        return category == null ? null : category.iconResourceName;
    }
}
