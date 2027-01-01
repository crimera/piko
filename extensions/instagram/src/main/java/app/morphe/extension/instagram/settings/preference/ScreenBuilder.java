/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.content.Context;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;

import java.util.Map;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.patches.Links;
import app.morphe.extension.instagram.patches.devFlags.RecommendedFlags;
import app.morphe.extension.instagram.patches.story.StoryTrayOrder;
import app.morphe.extension.instagram.settings.BooleanSetting;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.settings.preference.screens.AppearanceScreen;
import app.morphe.extension.instagram.settings.preference.screens.DeveloperScreen;
import app.morphe.extension.instagram.settings.preference.screens.DistractionFreeScreen;
import app.morphe.extension.instagram.settings.preference.screens.DmScreen;
import app.morphe.extension.instagram.settings.preference.screens.DownloadScreen;
import app.morphe.extension.instagram.settings.preference.screens.RecommendedFlagsScreen;
import app.morphe.extension.instagram.settings.preference.widgets.StoryItemCountPreference;
import app.morphe.extension.instagram.settings.preference.widgets.StoryRingSizePreference;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Utils;

public class ScreenBuilder {
    private final Context context;
    private final PreferenceScreen screen;
    private final PreferenceHelper helper;

    public ScreenBuilder(Context context, PreferenceScreen screen, PreferenceHelper helper) {
        this.context = context;
        this.screen = screen;
        this.helper = helper;
    }

    public void buildFragment(String fragmentName) {
        if (Constants.PIKO_FRAGMENT_SETTINGS.equals(fragmentName)) {
            buildHomeScreen();
        } else if (Constants.PIKO_FRAGMENT_ADS.equals(fragmentName)) {
            buildAdsSection();
        } else if (Constants.PIKO_FRAGMENT_GHOST.equals(fragmentName)) {
            buildGhostModeSection();
        } else if (Constants.PIKO_FRAGMENT_STORY.equals(fragmentName)) {
            buildStorySection();
        } else if (Constants.PIKO_FRAGMENT_LINKS.equals(fragmentName)) {
            buildLinksSection();
        } else if (Constants.PIKO_FRAGMENT_DISTRACTION_FREE.equals(fragmentName)) {
            new DistractionFreeScreen(context, screen, helper).build();
        } else if (Constants.PIKO_FRAGMENT_APPEARANCE.equals(fragmentName)) {
            AppearanceScreen.build(context, screen, helper);
        } else if (Constants.PIKO_FRAGMENT_PROFILE.equals(fragmentName)) {
            buildProfileSection();
        } else if (Constants.PIKO_FRAGMENT_POSTS.equals(fragmentName)) {
            buildPostsSection();
        } else if (Constants.PIKO_FRAGMENT_REELS.equals(fragmentName)) {
            buildReelsSection();
        } else if (Constants.PIKO_FRAGMENT_DOWNLOAD_MEDIA.equals(fragmentName)) {
            new DownloadScreen(context, screen, helper).build();
        } else if (Constants.PIKO_FRAGMENT_NAV_BTNS.equals(fragmentName)) {
            buildNavigationSection();
        } else if (Constants.PIKO_FRAGMENT_DEV_OPTIONS.equals(fragmentName)) {
            DeveloperScreen.build(screen, helper);
        } else if (Constants.PIKO_FRAGMENT_ABOUT.equals(fragmentName)) {
            buildAboutSection();
        } else if (Constants.PIKO_FRAGMENT_ACTION_BAR.equals(fragmentName)) {
            buildActionBarSection();
        } else if (Constants.PIKO_FRAGMENT_DM.equals(fragmentName)) {
            DmScreen.build(screen, helper);
        } else if (Constants.PIKO_FRAGMENT_FILTER_CONTENT.equals(fragmentName)) {
            buildFilterContentSection();
        } else if (RecommendedFlagsScreen.isFlagsScreen(fragmentName)) {
            RecommendedFlagsScreen.build(context, screen, fragmentName, false, RecommendedFlags.getSnapshot(false));
        } else if (Constants.PIKO_FRAGMENT_FOCUS_LOCK.equals(fragmentName)) {
            new DistractionFreeScreen(context, screen, helper).buildFocusLock();
        } else if (Constants.PIKO_FRAGMENT_INSTANTS.equals(fragmentName)) {
            buildInstantsSection();
        } else if (Constants.PIKO_FRAGMENT_FONT.equals(fragmentName)) {
            AppearanceScreen.buildFont(context, screen, helper);
        }
    }

    public void buildFragmentForSearch(String fragmentName, RecommendedFlags.Snapshot snapshot) {
        if (RecommendedFlagsScreen.isFlagsScreen(fragmentName)) {
            RecommendedFlagsScreen.build(context, screen, fragmentName, true, snapshot);
        } else {
            buildFragment(fragmentName);
        }
    }

    private void buildAdsSection() {
        if (!SettingsStatus.adsSection()) return;

        if (SettingsStatus.disableAds) {
            screen.addPreference(helper.switchPreference(
                    str("piko_disable_ads"), "", Settings.DISABLE_ADS));
        }
        if (SettingsStatus.hideSuggestedContent) {
            screen.addPreference(helper.switchPreference(
                    str("piko_hide_suggested_content"),
                    str("piko_hide_suggested_content_desc"),
                    Settings.HIDE_SUGGESTED_CONTENT));
        }
    }

    private void buildGhostModeSection() {
        if (!SettingsStatus.hasGhostModeFeatures()) return;

        screen.addPreference(helper.switchPreference(
                str("piko_turn_on_all_ghost_modes"), "", Settings.TURN_ON_ALL_GHOST_MODES));

        if (SettingsStatus.viewStoriesAnonymously) {
            addGhostSwitch(str("piko_view_stories_anonymously"), "", Settings.VIEW_STORIES_ANONYMOUSLY);
            if (SettingsStatus.markStorySeenAfterInteraction) {
                screen.addPreference(helper.forcedSwitchPreference(
                        str("piko_mark_story_seen_after_interaction"), "",
                        Settings.MARK_STORY_SEEN_AFTER_INTERACTION,
                        Pref::getTurnOnAllGhostModes, Pref::viewStoriesAnonymously));
            }
        }
        if (SettingsStatus.pauseReelsWatchHistory) {
            addGhostSwitch(str("piko_pause_reels_watch_history"), "", Settings.PAUSE_REELS_WATCH_HISTORY);
        }
        if (SettingsStatus.viewLiveAnonymously) {
            addGhostSwitch(str("piko_view_live_anonymously"), "", Settings.VIEW_LIVE_ANONYMOUSLY);
        }
        if (SettingsStatus.disableTypingStatus) {
            addGhostSwitch(str("piko_disable_typing_status"), "", Settings.DISABLE_TYPING_STATUS);
        }
        if (SettingsStatus.disableScreenshotDetection) {
            addGhostSwitch(str("piko_disable_screenshot_detection"), "", Settings.DISABLE_SCREENSHOT_DETECTION);
        }
        if (SettingsStatus.viewDmAnonymously) {
            addGhostSwitch(str("piko_view_dm_anonymously"), str("piko_view_dm_anonymously_desc"),
                    Settings.VIEW_DM_ANONYMOUSLY);
        }
        if (SettingsStatus.markAsReadAfterReply) {
            screen.addPreference(helper.forcedSwitchPreference(
                    str("piko_mark_as_read_after_reply"), str("piko_mark_as_read_after_reply_desc"),
                    Settings.MARK_AS_READ_AFTER_REPLY, Pref::getTurnOnAllGhostModes,
                    () -> SharedPref.getBooleanPref(Settings.VIEW_DM_ANONYMOUSLY)));
        }
    }

    private void addGhostSwitch(String title, String summary, BooleanSetting setting) {
        screen.addPreference(helper.forcedSwitchPreference(
                title, summary, setting, Pref::getTurnOnAllGhostModes, () -> true));
    }

    private void buildLinksSection() {
        if (!SettingsStatus.linksSection()) return;

        if (SettingsStatus.openLinksExternally) {
            screen.addPreference(helper.switchPreference(
                    str("piko_open_links_externally"),
                    str("piko_open_links_externally_desc"),
                    Settings.OPEN_LINKS_EXTERNALLY));
        }
        if (SettingsStatus.sanitizeShareLinks) {
            screen.addPreference(helper.switchPreference(
                    str("piko_sanitize_share_links"), "", Settings.SANITIZE_SHARE_LINKS));
        }
        if (SettingsStatus.customSharingDomain) {
            screen.addPreference(helper.editTextPreference(
                    str("piko_custom_sharing_domain"),
                    Links.customSharingDomainSummary(Pref.customSharingDomain()),
                    Settings.CUSTOM_SHARING_DOMAIN));
        }
    }

    private void buildProfileSection() {
        if (SettingsStatus.followBackIndicator) {
            screen.addPreference(helper.switchPreference(
                    str("piko_follow_back_indicator"),
                    str("piko_follow_back_indicator_desc"),
                    Settings.FOLLOW_BACK_INDICATOR));
        }
        if (SettingsStatus.followBackIndicator || SettingsStatus.followListNonFollowerBadge) {
            screen.addPreference(helper.availableWhen(
                    helper.switchPreference(
                            str("piko_fbi_color_indicator"),
                            "",
                            Settings.FOLLOW_BACK_COLOR_INDICATOR),
                    () -> (SettingsStatus.followBackIndicator
                            && SharedPref.getBooleanPref(Settings.FOLLOW_BACK_INDICATOR))
                            || (SettingsStatus.followListNonFollowerBadge
                            && SharedPref.getBooleanPref(Settings.FOLLOW_LIST_NON_FOLLOWER_BADGE))));
        }
        if (SettingsStatus.followListNonFollowerBadge) {
            screen.addPreference(helper.switchPreference(
                    str("piko_follow_list_non_follower_badge"),
                    str("piko_follow_list_non_follower_badge_desc"),
                    Settings.FOLLOW_LIST_NON_FOLLOWER_BADGE));
        }
    }

    private void buildPostsSection() {
        if (SettingsStatus.moreOptionsOnPost) {
            screen.addPreference(helper.switchPreference(
                    str("piko_enable_more_options_on_post"),
                    str("piko_enable_more_options_on_post_desc"),
                    Settings.ENABLE_MORE_OPTIONS_ON_POST));
        }
        if (SettingsStatus.improveImageViewing) {
            screen.addPreference(helper.switchPreference(
                    str("piko_improve_image_viewing"),
                    str("piko_improve_image_viewing_desc"),
                    Settings.IMPROVE_IMAGE_VIEWING));
        }
        if (SettingsStatus.copyCommentButton) {
            screen.addPreference(helper.switchPreference(
                    str("piko_copy_comment"), str("piko_copy_comment_desc"), Settings.COMMENT_COPY_BUTTON));
        }
        if (SettingsStatus.copyMediaCommentButton) {
            screen.addPreference(helper.switchPreference(
                    str("piko_copy_media_comment"),
                    str("piko_copy_media_comment_desc"),
                    Settings.COMMENT_COPY_MEDIA_BUTTON));
        }
        if (SettingsStatus.saveMediaCommentButton) {
            screen.addPreference(helper.switchPreference(
                    str("piko_save_media_comment"),
                    str("piko_save_media_comment_desc"),
                    Settings.COMMENT_SAVE_MEDIA_BUTTON));
        }
    }

    private void buildReelsSection() {
        if (SettingsStatus.openReelsOnFollowing) {
            screen.addPreference(helper.switchPreference(
                    str("piko_open_reels_on_following"), "", Settings.OPEN_REELS_ON_FOLLOWING));
        }
        if (SettingsStatus.resumeReelsAfterScrolling) {
            screen.addPreference(helper.switchPreference(
                    str("piko_resume_reels_after_scrolling"),
                    str("piko_resume_reels_after_scrolling_desc"),
                    Settings.RESUME_REELS_AFTER_SCROLLING
            ));
        }
        if (SettingsStatus.hideReelsCommentBar) {
            screen.addPreference(helper.switchPreference(
                    str("piko_hide_reels_comment_bar"),
                    str("piko_hide_reels_comment_bar_desc"),
                    Settings.HIDE_REELS_COMMENT_BAR
            ));
        }
    }

    private void buildInstantsSection() {
        if (SettingsStatus.instantsDownload) {
            screen.addPreference(helper.switchPreference(
                    str("piko_instants_download"),
                    str("piko_instants_download_desc"),
                    Settings.INSTANTS_DOWNLOAD));
            screen.addPreference(helper.buttonPreference(
                    str("piko_view_saved_instants"), "", "piko_view_saved_instants"));
        }
    }

    private void buildActionBarSection() {
        screen.addPreference(helper.multiSelectListPref(
                str("piko_action_bar_main_feed"), "", Settings.ACTION_BAR_MAIN_FEED));

        screen.addPreference(helper.multiSelectListPref(
                str("piko_action_bar_user_profile"), "", Settings.ACTION_BAR_USER_PROFILE));

        screen.addPreference(helper.multiSelectListPref(
                str("piko_action_bar_inbox"), "", Settings.ACTION_BAR_INBOX));

        screen.addPreference(helper.multiSelectListPref(
                str("piko_action_bar_chat"), str("piko_action_bar_chat_desc"), Settings.ACTION_BAR_CHAT));
    }

    private void buildFilterContentSection() {
        if (!SettingsStatus.filterContentSection()) return;

        if (SettingsStatus.storyFilters) {
            PreferenceCategory category = helper.addCategory(screen, str("piko_filter_story"));

            category.addPreference(helper.multiSelectListPref(
                    str("piko_filter_story_types_to_hide"), "", Settings.FILTER_STORY_BY_TYPE));

            category.addPreference(helper.multiSelectListPref(
                    str("piko_filter_story_user_types_to_hide"), "", Settings.FILTER_STORY_BY_USER_TYPE));

            category.addPreference(new StoryItemCountPreference(context, Settings.FILTER_STORY_MIN_STORY_ITEMS,
                    str("piko_filter_story_minimum_item_count"),
                    str("piko_filter_story_minimum_item_count_desc")));
            category.addPreference(new StoryItemCountPreference(context, Settings.FILTER_STORY_MAX_STORY_ITEMS,
                    str("piko_filter_story_maximum_item_count"),
                    str("piko_filter_story_maximum_item_count_desc")));
        }
    }

    private void buildNavigationSection() {
        if (!SettingsStatus.customizeNavigationBar) return;

        screen.addPreference(helper.navigationBarPreference(
                str("piko_navigation_tabs_title"), str("piko_navigation_tabs_summary")));

        screen.addPreference(helper.navigationStartupPreference(
                str("piko_navigation_startup_tab"), str("piko_navigation_startup_tab_summary")));
    }

    private void buildAboutSection() {
        String appVersionText = String.format(str("piko_app_version"), Utils.getAppVersionName());
        String patchVersionText = String.format(str("piko_patch_version"), Utils.getPatchesReleaseVersion());

        screen.addPreference(helper.buttonPreference(
                appVersionText, "", Constants.PIKO_APP_VERSION_PREFERENCE));

        screen.addPreference(helper.buttonPreference(
                patchVersionText, "", Constants.PIKO_PATCH_VERSION_PREFERENCE));

        screen.addPreference(helper.buttonPreference(str("piko_export_pref"), "", "piko_export_pref"));

        screen.addPreference(helper.buttonPreference(str("piko_import_pref"), "", "piko_import_pref"));

        screen.addPreference(helper.buttonPreference(str("piko_reset_pref"), "", "piko_reset_pref"));

        screen.addPreference(helper.switchPreference(
                str("piko_debug"), str("piko_debug_desc"), Settings.PIKO_DEBUG));

        PreferenceCategory category = helper.addCategory(screen, str("piko_patch_info_title"));
        category.setKey(Constants.PIKO_PATCH_INFO_PREFERENCE_CATEGORY);
        String enabledStr = str("piko_patch_enabled");
        String disabledStr = str("piko_patch_disabled");

        for (Map.Entry<String, Boolean> entry : SettingsStatus.PATCH_STATUS_BY_TITLE.entrySet()) {
            String resName = entry.getKey();
            String status = entry.getValue() ? enabledStr : disabledStr;

            category.addPreference(helper.buttonPreference(resName, status, resName));
        }

    }

    private void buildStorySection() {
        if (!SettingsStatus.storySection()) return;

        if (SettingsStatus.storyTrayOrder) {
            screen.addPreference(helper.listPreference(
                    str("piko_story_tray_order"),
                    str("piko_story_tray_order_desc"),
                    Settings.STORY_TRAY_ORDER));
            screen.addPreference(helper.editTextPreference(
                    str("piko_story_tray_pinned_accounts"),
                    StoryTrayOrder.pinnedAccountsSummary(Pref.storyTrayPinnedAccounts()),
                    Settings.STORY_TRAY_PINNED_ACCOUNTS));
        }
        if (SettingsStatus.viewStoryMentions) {
            screen.addPreference(helper.switchPreference(
                    str("piko_view_story_mentions"), "", Settings.VIEW_STORY_MENTIONS));
        }
        if (SettingsStatus.disableStoryFlipping) {
            screen.addPreference(helper.switchPreference(
                    str("piko_disable_story_flipping"),
                    str("piko_disable_story_flipping_desc"),
                    Settings.DISABLE_STORY_FLIPPING));
        }
        if (SettingsStatus.disableStorySwipeUpReply) {
            screen.addPreference(helper.switchPreference(
                    str("piko_disable_story_swipe_up_reply"), "", Settings.DISABLE_STORY_SWIPE_UP_REPLY));
        }
        if (SettingsStatus.loopStory) {
            screen.addPreference(helper.switchPreference(
                    str("piko_loop_story"), str("piko_loop_story_desc"), Settings.LOOP_STORY));
        }
        if (SettingsStatus.customiseStoryTimestamp) {
            screen.addPreference(helper.listPreference(
                    str("piko_customise_story_timestamp"),
                    str("piko_customise_story_timestamp_desc"),
                    Settings.CUSTOMISE_STORY_TIMESTAMP));
        }
        if (SettingsStatus.customiseStoryRingSize) {
            screen.addPreference(
                    new StoryRingSizePreference(context,
                            str("piko_customise_story_ring_size"),
                            str("piko_customise_story_ring_size_desc")
                    )
            );
        }
    }

    private void buildHomeScreen() {
        for (SettingsCategory category : SettingsCategory.values()) {
            if (category.isAvailable(context)) {
                screen.addPreference(helper.categoryPreference(str(category.titleKey), "", category.key));
            }
        }
    }
}
