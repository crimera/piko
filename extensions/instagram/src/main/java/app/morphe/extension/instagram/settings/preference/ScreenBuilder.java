/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.settings.preference;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.content.Context;
import android.preference.PreferenceScreen;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.view.View;
import android.view.ViewGroup;
import java.util.TreeMap;
import java.util.Map;
import java.util.List;
import app.morphe.extension.instagram.patches.devFlags.Flag;
import app.morphe.extension.instagram.patches.devFlags.RecommendedFlags;
import app.morphe.extension.instagram.patches.navigation.LiquidGlassDock;


import app.morphe.extension.crimera.legacydownloader.StorageUtils;
import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.patches.Links;
import app.morphe.extension.instagram.patches.customise.font.FontStorage;
import app.morphe.extension.instagram.patches.focusLock.FocusLock;
import app.morphe.extension.instagram.patches.focusLock.FocusLockTargets;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.settings.BooleanSetting;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsRestart;
import app.morphe.extension.instagram.settings.preference.fragments.FragmentHook;
import app.morphe.extension.instagram.settings.preference.widgets.*;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.theme.MaterialYouTheme;

public class ScreenBuilder {
    private final Context context;
    private final PreferenceScreen screen;
    private final Helper helper;

    public ScreenBuilder(Context context, PreferenceScreen screen, Helper helper) {
        this.context = context;
        this.screen = screen;
        this.helper = helper;
    }

    public void buildFragment(String fragmentName) {
        if (Constants.PIKO_FRAGMENT_SETTINGS.equals(fragmentName)) {
            buildSettingsPage();
        } else if (Constants.PIKO_FRAGMENT_ADS.equals(fragmentName)) {
            buildAdsSection();
        } else if (Constants.PIKO_FRAGMENT_GHOST.equals(fragmentName)) {
            ghostSection();
        } else if (Constants.PIKO_FRAGMENT_STORY.equals(fragmentName)) {
            storySection();
        } else if (Constants.PIKO_FRAGMENT_LINKS.equals(fragmentName)) {
            linksSection();
        } else if (Constants.PIKO_FRAGMENT_DISTRACTION_FREE.equals(fragmentName)) {
            distractionFreeSection();
        } else if (Constants.PIKO_FRAGMENT_APPEARANCE.equals(fragmentName)) {
            buildAppearanceSection();
        } else if (Constants.PIKO_FRAGMENT_PROFILE.equals(fragmentName)) {
            buildProfileSection();
        } else if (Constants.PIKO_FRAGMENT_POSTS.equals(fragmentName)) {
            buildPostsSection();
        } else if (Constants.PIKO_FRAGMENT_REELS.equals(fragmentName)) {
            buildReelsSection();
        } else if (Constants.PIKO_FRAGMENT_DOWNLOAD_MEDIA.equals(fragmentName)) {
            buildDownloadSection();
        } else if (Constants.PIKO_FRAGMENT_NAV_BTNS.equals(fragmentName)) {
            buildNavigationSection();
        } else if (Constants.PIKO_FRAGMENT_DEV_OPTIONS.equals(fragmentName)) {
            buildDeveloperSection();
        } else if (Constants.PIKO_FRAGMENT_ABOUT.equals(fragmentName)) {
            aboutSection(SettingsStatus.FLAGS);
        } else if (Constants.PIKO_FRAGMENT_ACTION_BAR.equals(fragmentName)) {
            buildActionBarSection();
        } else if (Constants.PIKO_FRAGMENT_DM.equals(fragmentName)) {
            dmSection();
        } else if (Constants.PIKO_FRAGMENT_FILTER_CONTENT.equals(fragmentName)) {
            filterContentSection();
        } else if (RecommendedFlagsScreen.isFlagsScreen(fragmentName)) {
            RecommendedFlagsScreen.build(context, screen, fragmentName, false, RecommendedFlags.getFlags(false));
        } else if (Constants.PIKO_FRAGMENT_FOCUS_LOCK.equals(fragmentName)) {
            buildFocusLockSection();
        } else if (Constants.PIKO_FRAGMENT_INSTANTS.equals(fragmentName)) {
            buildInstantsSection();
        } else if (Constants.PIKO_FRAGMENT_FONT.equals(fragmentName)) {
            buildFontSection();
        }
    }

    public void buildFragmentForSearch(String fragmentName, List<Flag> flags) {
        if (RecommendedFlagsScreen.isFlagsScreen(fragmentName)) {
            RecommendedFlagsScreen.build(context, screen, fragmentName, true, flags);
        } else {
            buildFragment(fragmentName);
        }
    }

    private void addPreference(Preference pref) {
        addPreference(null, pref);
    }

    private void addPreference(PreferenceCategory category, Preference pref) {
        if (category != null) {
            category.addPreference(pref);
        } else {
            screen.addPreference(pref);
        }
    }

    private PreferenceCategory addCategory(String title) {
        CategoryPref preferenceCategory = new CategoryPref(context);
        preferenceCategory.setFirstCategory(screen.getPreferenceCount() == 0);
        preferenceCategory.setTitle(title);
        screen.addPreference(preferenceCategory);
        return preferenceCategory;
    }

    public void buildAdsSection() {
        if (!(SettingsStatus.adsSection())) return;

        if (SettingsStatus.disableAds) {
            addPreference(
                    helper.switchPreference(
                            str("piko_disable_ads"),
                            "",
                            Settings.DISABLE_ADS
                    )
            );
        }
        if (SettingsStatus.hideSuggestedContent) {
            addPreference(
                    helper.switchPreference(
                            str("piko_hide_suggested_content"),
                            str("piko_hide_suggested_content_desc"),
                            Settings.HIDE_SUGGESTED_CONTENT
                    )
            );
        }
    }

    public void buildFontSection() {
        if (SettingsStatus.customFont) {
            // Written here rather than left to the preference framework, which persists only after
            // this listener has run - FontStorage.useSystemFont() has to read the new value straight
            // away, from load() on the next start up.
            SwitchPref useSystemFont = new SwitchPref(context);
            useSystemFont.setTitle(str("piko_use_system_font"));
            useSystemFont.setSummary(str("piko_use_system_font_desc"));
            useSystemFont.setKey(Settings.USE_SYSTEM_FONT.key);
            useSystemFont.setPersistent(false);
            useSystemFont.setChecked(FontStorage.useSystemFont());
            useSystemFont.setOnPreferenceChangeListener((preference, newValue) -> {
                FontStorage.setUseSystemFont(Boolean.TRUE.equals(newValue));
                return true;
            });
            addPreference(useSystemFont);

            addPreference(helper.buttonPreference(
                    str("piko_pref_add_font"),
                    str("piko_pref_add_font_desc"),
                    "piko_pref_add_font"
            ));

            addPreference(helper.buttonPreference(
                    str("piko_pref_delete_font"),
                    "",
                    "piko_pref_delete_font"
            ));
        }
        if (SettingsStatus.customEmojiFont) {
            addPreference(helper.buttonPreference(
                    str("piko_pref_add_emoji"),
                    str("piko_pref_add_font_desc"),
                    "piko_pref_add_emoji"
            ));
            addPreference(helper.buttonPreference(
                    str("piko_pref_delete_emoji"),
                    "",
                    "piko_pref_delete_emoji"
            ));
        }
    }

    public void buildDeveloperSection() {
        if (!(SettingsStatus.developerOptionsSection())) return;

        if (SettingsStatus.recommendedFlags) {
            addPreference(
                    helper.buttonPreference(
                            str("piko_category_rec_flags"),
                            str("piko_category_rec_flags_desc"),
                            Constants.PIKO_FRAGMENT_REC_FLAGS
                    )
            );
        }

        if (SettingsStatus.enableDeveloperOptions) {
            addPreference(
                    helper.switchPreference(
                            str("piko_enable_dev_options"),
                            str("piko_enable_dev_options_desc"),
                            Settings.DEVELOPER_OPTIONS
                    )
            );
            addPreference(
                    helper.availableWhen(
                            helper.switchPreference(
                                    str("piko_directly_open_metaconfig"),
                                    str("piko_directly_open_metaconfig_desc"),
                                    Settings.DIRECTLY_OPEN_METACONFIG
                            ),
                            () -> SharedPref.getBooleanPref(Settings.DEVELOPER_OPTIONS)
                    )
            );
            addPreference(
                    helper.buttonPreference(
                            str("piko_export_dev_overrides"),
                            "",
                            "piko_export_dev_overrides"
                    )
            );
            addPreference(
                    helper.buttonPreference(
                            str("piko_import_dev_overrides"),
                            "",
                            "piko_import_dev_overrides"
                    )
            );
            addPreference(
                    helper.buttonPreference(
                            str("piko_import_id_mapping"),
                            "",
                            "piko_import_id_mapping"
                    )
            );
            addPreference(
                    helper.buttonPreference(
                            str("piko_download_id_mapping"),
                            "",
                            "piko_download_id_mapping"
                    )
            );

            if(Pref.pikoDebug()) {
                addPreference(
                        helper.buttonPreference(
                                str("piko_export_experiment_list"),
                                "",
                                "piko_export_experiment_list"
                        )
                );

                addPreference(
                        helper.buttonPreference(
                                str("piko_export_experiment_mappings"),
                                "",
                                "piko_export_experiment_mappings"
                        )
                );
            }
        }
    }

    public void dmSection() {
        if (!(SettingsStatus.dmSection())) return;

        if (SettingsStatus.disableDisappearingMessagesGesture) {
            addPreference(
                    helper.switchPreference(
                            str("piko_disable_disappearing_messages_gesture"),
                            str("piko_disable_disappearing_messages_gesture_desc"),
                            Settings.DISABLE_DISAPPEARING_MESSAGES_GESTURE
                    )
            );
        }

        if (SettingsStatus.sendKeyboardGifs) {
            addPreference(
                    helper.switchPreference(
                            str("piko_send_keyboard_gifs"),
                            str("piko_send_keyboard_gifs_desc"),
                            Settings.SEND_KEYBOARD_GIFS
                    )
            );
        }

        if (SettingsStatus.unlimitedReplaysOnEphemeralMedia) {
            addPreference(
                    helper.switchPreference(
                            str("piko_unlimited_replays"),
                            str("piko_unlimited_replays_desc"),
                            Settings.UNLIMITED_REPLAYS
                    )
            );
            addPreference(
                    helper.switchPreference(
                            str("piko_ephemeral_caption"),
                            str("piko_ephemeral_caption_desc"),
                            Settings.EPHEMERAL_MEDIA_CAPTION
                    )
            );
        }

        if (SettingsStatus.markChatAsRead) {
            addPreference(
                    helper.switchPreference(
                            str("piko_enable_mark_chat_as_read"),
                            str("piko_enable_mark_chat_as_read_desc"),
                            Settings.ENABLE_MARK_CHAT_AS_READ
                    )
            );
        }

        if (SettingsStatus.inboxLock) {
            addPreference(
                    helper.switchPreference(
                            str("piko_inbox_lock"),
                            str("piko_inbox_lock_desc"),
                            Settings.INBOX_LOCK
                    )
            );
            addPreference(
                    helper.availableWhen(
                            helper.switchPreference(
                                    str("piko_inbox_lock_notifications"),
                                    str("piko_inbox_lock_notifications_desc"),
                                    Settings.INBOX_LOCK_NOTIFICATIONS
                            ),
                            () -> SharedPref.getBooleanPref(Settings.INBOX_LOCK)
                    )
            );
        }

        if (SettingsStatus.hiddenChats) {
            addPreference(
                    helper.switchPreference(
                            str("piko_hidden_chats"),
                            str("piko_hidden_chats_desc"),
                            Settings.HIDDEN_CHATS
                    )
            );
            addPreference(
                    helper.availableWhen(
                            helper.buttonPreference(
                                    str("piko_view_hidden_chats"),
                                    "",
                                    "view_hidden_chats"
                            ),
                            () -> SharedPref.getBooleanPref(Settings.HIDDEN_CHATS)
                    )
            );
            addPreference(
                    helper.availableWhen(
                            helper.switchPreference(
                                    str("piko_hidden_chats_mute"),
                                    str("piko_hidden_chats_mute_desc"),
                                    Settings.HIDDEN_CHATS_MUTE
                            ),
                            () -> SharedPref.getBooleanPref(Settings.HIDDEN_CHATS)
                    )
            );
        }

        if (SettingsStatus.saveDeletedMessages) {
            addPreference(
                    helper.switchPreference(
                            str("piko_save_deleted_messages"),
                            str("piko_save_deleted_messages_desc"),
                            Settings.SAVE_DELETED_MESSAGES
                    )
            );
            addPreference(
                    helper.buttonPreference(
                            str("piko_view_deleted_messages"),
                            "",
                            "view_deleted_messages"
                    )
            );
        }
    }

    public void ghostSection() {
        if (!(SettingsStatus.ghostSection())) return;

        addPreference(
                helper.switchPreference(
                        str("piko_turn_on_all_ghost_modes"),
                        "",
                        Settings.TURN_ON_ALL_GHOST_MODES
                )
        );

        if (SettingsStatus.viewStoriesAnonymously) {
            addPreference(
                    helper.switchPreference(
                            str("piko_view_stories_anonymously"),
                            "",
                            Settings.VIEW_STORIES_ANONYMOUSLY
                    )
            );
        }
        if (SettingsStatus.pauseReelsWatchHistory) {
            addPreference(
                    helper.switchPreference(
                            str("piko_pause_reels_watch_history"),
                            "",
                            Settings.PAUSE_REELS_WATCH_HISTORY
                    )
            );
        }
        if (SettingsStatus.viewLiveAnonymously) {
            addPreference(
                    helper.switchPreference(
                            str("piko_view_live_anonymously"),
                            "",
                            Settings.VIEW_LIVE_ANONYMOUSLY
                    )
            );
        }
        if (SettingsStatus.disableTypingStatus) {
            addPreference(
                    helper.switchPreference(
                            str("piko_disable_typing_status"),
                            "",
                            Settings.DISABLE_TYPING_STATUS
                    )
            );
        }
        if (SettingsStatus.disableScreenshotDetection) {
            addPreference(
                    helper.switchPreference(
                            str("piko_disable_screenshot_detection"),
                            "",
                            Settings.DISABLE_SCREENSHOT_DETECTION
                    )
            );
        }
        if (SettingsStatus.viewDmAnonymously) {
            addPreference(
                    helper.switchPreference(
                            str("piko_view_dm_anonymously"),
                            str("piko_view_dm_anonymously_desc"),
                            Settings.VIEW_DM_ANONYMOUSLY
                    )
            );
        }
        if (SettingsStatus.markAsReadAfterReply) {
            addPreference(
                    helper.availableWhen(
                            helper.switchPreference(
                                    str("piko_mark_as_read_after_reply"),
                                    str("piko_mark_as_read_after_reply_desc"),
                                    Settings.MARK_AS_READ_AFTER_REPLY
                            ),
                            () -> SharedPref.getBooleanPref(Settings.VIEW_DM_ANONYMOUSLY)
                                    || SharedPref.getBooleanPref(Settings.TURN_ON_ALL_GHOST_MODES)
                    )
            );
        }

    }

    public void linksSection() {
        if (!(SettingsStatus.linksSection())) return;

        if (SettingsStatus.openLinksExternally) {
            addPreference(
                    helper.switchPreference(
                            str("piko_open_links_externally"),
                            str("piko_open_links_externally_desc"),
                            Settings.OPEN_LINKS_EXTERNALLY
                    )
            );
        }
        if (SettingsStatus.sanitizeShareLinks) {
            addPreference(
                    helper.switchPreference(
                            str("piko_sanitize_share_links"),
                            "",
                            Settings.SANITIZE_SHARE_LINKS
                    )
            );
        }
        if (SettingsStatus.customSharingDomain) {
            addPreference(
                    helper.editTextPreference(
                            str("piko_custom_sharing_domain"),
                            Links.customSharingDomainSummary(Pref.customSharingDomain()),
                            Settings.CUSTOM_SHARING_DOMAIN
                    )
            );
        }
    }

    public void distractionFreeSection() {
        if (!(SettingsStatus.distractionFreeSection())) return;

        if (SettingsStatus.focusLock) {
            addPreference(
                    helper.buttonPreference(
                            str("piko_focus_lock"),
                            FocusLock.statusSummary(),
                            Constants.PIKO_FRAGMENT_FOCUS_LOCK
                    )
            );
        }

        if (SettingsStatus.disableStories) {
            addLockableSwitch(
                    str("piko_disable_stories"),
                    "",
                    Settings.DISABLE_STORIES
            );
        }
        if (SettingsStatus.hideStoriesTray) {
            addLockableSwitch(
                    str("piko_hide_stories_tray"),
                    str("piko_hide_stories_tray_desc"),
                    Settings.HIDE_STORIES_TRAY
            );
        }
        if (SettingsStatus.hideHiddenRequests) {
            addLockableSwitch(
                    str("piko_hide_hidden_requests"),
                    str("piko_hide_hidden_requests_desc"),
                    Settings.HIDE_HIDDEN_REQUESTS
            );
        }
        if (SettingsStatus.disableHighlights) {
            addLockableSwitch(
                    str("piko_disable_highlights"),
                    "",
                    Settings.DISABLE_HIGHLIGHTS
            );
        }
        if (SettingsStatus.hideNotesTray) {
            addLockableSwitch(
                    str("piko_hide_notes_tray"),
                    str("piko_hide_notes_tray_desc"),
                    Settings.HIDE_NOTES_TRAY
            );
        }
        if (SettingsStatus.disableExplore) {
            addLockableSwitch(
                    str("piko_disable_explore"),
                    "",
                    Settings.DISABLE_EXPLORE
            );
        }
        if (SettingsStatus.disableComments) {
            addLockableSwitch(
                    str("piko_disable_comments"),
                    "",
                    Settings.DISABLE_COMMENTS
            );
        }
        if (SettingsStatus.hideFeedPosts) {
            addPreference(
                    helper.switchPreference(
                            str("piko_hide_feed_posts"),
                            str("piko_hide_feed_posts_desc"),
                            Settings.HIDE_FEED_POSTS
                    )
            );
        }
        if (SettingsStatus.limitFollowingFeed) {
            addLockableSwitch(
                    str("piko_limit_following_feed"),
                    str("piko_limit_following_feed_desc"),
                    Settings.LIMIT_FOLLOWING_FEED
            );
        }
        if (SettingsStatus.disableDiscoverPeople || SettingsStatus.recommendedFlags) {
            BooleanSetting setting = Settings.hideSuggestedAccounts();
            SwitchPref hideSuggested = new SwitchPref(context);
            hideSuggested.setKey(setting.key);
            hideSuggested.setTitle(str("piko_disable_discover_people"));
            // A framework default would be saved on first display and outlive this patch configuration.
            hideSuggested.setChecked(setting.defaultValue);
            addPreference(hideSuggested);
        }
        if (SettingsStatus.disableReelsScrolling) {
            addLockableSwitch(
                    str("piko_disable_reels_scrolling"),
                    str("piko_disable_reels_scrolling_desc"),
                    Settings.DISABLE_REELS_SCROLLING
            );
        }
        if (SettingsStatus.disableSwipeToCreate) {
            addLockableSwitch(
                    str("piko_disable_swipe_to_create"),
                    str("piko_disable_swipe_to_create_desc"),
                    Settings.DISABLE_SWIPE_TO_CREATE
            );
        }
        if (SettingsStatus.hideGroupCreationOnSharesheet) {
            addLockableSwitch(
                    str("piko_hide_group_creation_button_on_sharesheet"),
                    "",
                    Settings.HIDE_GROUP_CREATION_BUTTON_ON_SHARESHEET
            );
        }
        if (SettingsStatus.hideReelsFollowButton) {
            addLockableSwitch(
                    str("piko_hide_reels_follow_button"),
                    str("piko_hide_reels_follow_button_desc"),
                    Settings.HIDE_REELS_FOLLOW_BUTTON
            );
        }
        if (SettingsStatus.hideLikes) {
            addPreference(
                    helper.multiSelectListPref(
                            str("piko_hide_likes"),
                            "",
                            Settings.HIDE_LIKE_BUTTON_SURFACES
                    )
            );
        }
        if (SettingsStatus.hideShareButton) {
            addPreference(
                    helper.multiSelectListPref(
                            str("piko_hide_share_button"),
                            "",
                            Settings.HIDE_SHARE_BUTTON_SURFACES
                    )
            );
        }
        if (SettingsStatus.hideSaveButtons) {
            addPreference(
                    helper.multiSelectListPref(
                            str("piko_hide_save_buttons"),
                            "",
                            Settings.HIDE_SAVE_BUTTON_SURFACES
                    )
            );
        }
        if (SettingsStatus.hideReshareButton) {
            addPreference(
                    helper.multiSelectListPref(
                            str("piko_hide_reshare_button"),
                            "",
                            Settings.HIDE_RESHARE_BUTTON_SURFACES
                    )
            );
        }
        if (SettingsStatus.disableVideoAutoplay) {
            addPreference(
                    helper.switchPreference(
                            str("piko_disable_video_autoplay"),
                            "",
                            Settings.DISABLE_VIDEO_AUTOPLAY
                    )
            );
        }
        if (SettingsStatus.disableDoubleTapLike) {
            addLockableSwitch(
                    str("piko_disable_double_tap_like_post"),
                    "",
                    Settings.DISABLE_DOUBLE_TAP_LIKE_POST
            );

            addLockableSwitch(
                    str("piko_disable_double_tap_like_reel"),
                    "",
                    Settings.DISABLE_DOUBLE_TAP_LIKE_REEL
            );

            addLockableSwitch(
                    str("piko_disable_double_tap_like_comment"),
                    "",
                    Settings.DISABLE_DOUBLE_TAP_LIKE_COMMENT
            );

            addLockableSwitch(
                    str("piko_disable_double_tap_like_message"),
                    "",
                    Settings.DISABLE_DOUBLE_TAP_LIKE_MESSAGE
            );
        }
    }

    /** Adds a Distraction free switch, shown forced on while Focus Lock holds it. */
    private void addLockableSwitch(String title, String summary, BooleanSetting setting) {
        addPreference(
                helper.forcedSwitchPreference(
                        title,
                        summary,
                        setting,
                        FocusLock.isForced(setting),
                        str("piko_focus_lock_enforced")
                )
        );
    }

    /**
     * The picker offers only targets this build can lock. While a lock is active, its duration
     * and selected targets stay fixed so the lock cannot be weakened from this screen.
     */
    public void buildFocusLockSection() {
        if (!SettingsStatus.focusLock) return;

        boolean locked = FocusLock.isActive();

        addPreference(
                helper.buttonPreference(
                        FocusLock.buttonTitle(),
                        FocusLock.statusSummary(),
                        "piko_focus_lock_action"
                )
        );

        FocusLockDurationPreference duration = new FocusLockDurationPreference(context);
        duration.setTitle(str("piko_focus_lock_duration"));
        duration.setEnabled(!locked);
        addPreference(duration);

        PreferenceCategory targets = addCategory(str("piko_focus_lock_targets"));
        for (FocusLockTargets.Target target : FocusLockTargets.available()) {
            Preference pref = helper.switchPreference(
                    str(target.titleKey),
                    target.summaryKey == null ? "" : str(target.summaryKey),
                    Pref.focusLockSelection(target.key)
            );
            if (locked && pref instanceof SwitchPref) {
                ((SwitchPref) pref).setSwitchInteractionEnabled(false);
            }
            addPreference(targets, pref);
        }
    }

    private void buildAppearanceSection() {
        if (SettingsStatus.changeAppIcon) {
            addPreference(new AppIconPreference(context));
        }
        if (MaterialYouTheme.isAmoledAvailable()) {
            addPreference(
                    helper.availableWhen(
                            helper.switchPreference(
                                    str("piko_amoled_title"),
                                    "",
                                    Settings.AMOLED_THEME
                            ),
                            () -> MaterialYouTheme.canEnableAmoled(context)
                    )
            );
        }
        if (MaterialYouTheme.isMaterialYouAvailable()) {
            addPreference(
                    helper.switchPreference(
                            str("piko_material_you_title"),
                            "",
                            Settings.MATERIAL_YOU_THEME
                    )
            );
        }
        if (SettingsStatus.fontSection()) {
            addPreference(
                    helper.buttonPreference(
                            str("piko_category_font"),
                            "",
                            Constants.PIKO_FRAGMENT_FONT
                    )
            );
        }
        if (SettingsStatus.changeLikeAnimation) {
            addPreference(
                    helper.listPreference(
                            str("piko_change_like_animation"),
                            str("piko_change_like_animation_desc"),
                            Settings.CHANGE_LIKE_ANIMATION
                    )
            );
        }
        if (SettingsStatus.removeEmptyBottomSpace) {
            addPreference(
                    helper.switchPreference(
                            str("piko_remove_empty_bottom_space"),
                            "",
                            Settings.REMOVE_EMPTY_BOTTOM_SPACE
                    )
            );
        }
    }

    private void buildProfileSection() {
        if (SettingsStatus.followBackIndicator) {
            addPreference(
                    helper.switchPreference(
                            str("piko_follow_back_indicator"),
                            str("piko_follow_back_indicator_desc"),
                            Settings.FOLLOW_BACK_INDICATOR
                    )
            );
        }
        if (SettingsStatus.followBackIndicator || SettingsStatus.followListNonFollowerBadge) {
            addPreference(
                    helper.availableWhen(
                            helper.switchPreference(
                                    str("piko_fbi_color_indicator"),
                                    "",
                                    Settings.FOLLOW_BACK_COLOR_INDICATOR
                            ),
                            () -> (SettingsStatus.followBackIndicator
                                    && SharedPref.getBooleanPref(Settings.FOLLOW_BACK_INDICATOR))
                                    || (SettingsStatus.followListNonFollowerBadge
                                    && SharedPref.getBooleanPref(Settings.FOLLOW_LIST_NON_FOLLOWER_BADGE))
                    )
            );
        }
        if (SettingsStatus.followListNonFollowerBadge) {
            addPreference(
                    helper.switchPreference(
                            str("piko_follow_list_non_follower_badge"),
                            str("piko_follow_list_non_follower_badge_desc"),
                            Settings.FOLLOW_LIST_NON_FOLLOWER_BADGE
                    )
            );
        }
    }

    private void buildPostsSection() {
        if (SettingsStatus.moreOptionsOnPost) {
            addPreference(
                    helper.switchPreference(
                            str("piko_enable_more_options_on_post"),
                            str("piko_enable_more_options_on_post_desc"),
                            Settings.ENABLE_MORE_OPTIONS_ON_POST
                    )
            );
        }
        if (SettingsStatus.improveImageViewing) {
            addPreference(
                    helper.switchPreference(
                            str("piko_improve_image_viewing"),
                            str("piko_improve_image_viewing_desc"),
                            Settings.IMPROVE_IMAGE_VIEWING
                    )
            );
        }
        if (SettingsStatus.copyCommentButton) {
            addPreference(
                    helper.switchPreference(
                            str("piko_copy_comment"),
                            str("piko_copy_comment_desc"),
                            Settings.COMMENT_COPY_BUTTON
                    )
            );
        }
    }

    private void buildReelsSection() {
        if (SettingsStatus.resumeReelsAfterScrolling) {
            addPreference(helper.switchPreference(
                    str("piko_resume_reels_after_scrolling"),
                    str("piko_resume_reels_after_scrolling_desc"),
                    Settings.RESUME_REELS_AFTER_SCROLLING
            ));
        }
        if (SettingsStatus.hideReelsCommentBar) {
            addPreference(helper.switchPreference(
                    str("piko_hide_reels_comment_bar"),
                    str("piko_hide_reels_comment_bar_desc"),
                    Settings.HIDE_REELS_COMMENT_BAR
            ));
        }
    }

    public void buildInstantsSection() {
        if (SettingsStatus.instantsDownload) {
            addPreference(
                    helper.switchPreference(
                            str("piko_instants_download"),
                            str("piko_instants_download_desc"),
                            Settings.INSTANTS_DOWNLOAD
                    )
            );
            addPreference(
                    helper.buttonPreference(
                            str("piko_view_saved_instants"),
                            "",
                            "piko_view_saved_instants"
                    )
            );
        }
    }

    public void buildDownloadSection() {
        boolean mediaDownloads = SettingsStatus.downloadMedia || SettingsStatus.saveMediaCommentButton;
        if (mediaDownloads) {
            addInternalDownloadPreferences();
        }
        if (mediaDownloads || SettingsStatus.downloadVoiceMessage) {
            addDownloadFilePreferences(mediaDownloads);
        }
        if (!SettingsStatus.downloadWithExternalDownloader) return;

        addPreference(
                helper.switchPreference(
                        str("piko_download_with_external_downloader"),
                        "",
                        Settings.DOWNLOAD_WITH_EXTERNAL_DOWNLOADER
                )
        );
        addPreference(
                helper.availableWhen(
                        helper.editTextPreference(
                                str("piko_external_downloader_package_name"),
                                Pref.externalDownloaderPackageName(),
                                Settings.EXTERNAL_DOWNLOADER_PACKAGE_NAME
                        ),
                        () -> SharedPref.getBooleanPref(Settings.DOWNLOAD_WITH_EXTERNAL_DOWNLOADER)
                )
        );
    }

    private void addInternalDownloadPreferences() {
        addPreference(
                helper.switchPreference(
                        str("piko_enable_download"),
                        "",
                        Settings.ENABLE_DOWNLOAD
                )
        );

        if (SettingsStatus.feedDownloadButton || SettingsStatus.reelDownloadButton
                || SettingsStatus.storyDownloadButton) {
            addPreference(
                    helper.availableWhen(
                            new DownloadButtonPreference(context),
                            () -> SharedPref.getBooleanPref(Settings.ENABLE_DOWNLOAD)
                    )
            );
        }
        if (SettingsStatus.saveMediaCommentButton) {
            addPreference(
                    helper.switchPreference(
                            str("piko_save_media_comment"),
                            str("piko_save_media_comment_desc"),
                            Settings.COMMENT_SAVE_MEDIA_BUTTON
                    )
            );
        }

        if (SettingsStatus.downloadMedia) {
            addPreference(
                    helper.switchPreference(
                            str("piko_enable_direct_download"),
                            str("piko_enable_direct_download_desc"),
                            Settings.ENABLE_DIRECT_DOWNLOAD
                    )
            );
        }

        addPreference(
                helper.switchPreference(
                        str("piko_download_username_folder"),
                        str("piko_download_username_folder_desc"),
                        Settings.DOWNLOAD_USERNAME_FOLDER
                )
        );

        addPreference(
                helper.switchPreference(
                        str("piko_prefer_dash_format"),
                        str("piko_prefer_dash_format_desc"),
                        Settings.PREFER_DASH_FORMAT
                )
        );

        addPreference(
                helper.availableWhen(
                        helper.switchPreference(
                                str("piko_dash_audio_aac_lc"),
                                str("piko_dash_audio_aac_lc_desc"),
                                Settings.DASH_AUDIO_AAC_LC
                        ),
                        () -> SharedPref.getBooleanPref(Settings.PREFER_DASH_FORMAT)
                )
        );

        addPreference(
                helper.switchPreference(
                        str("piko_embed_download_metadata"),
                        str("piko_embed_download_metadata_desc"),
                        Settings.EMBED_DOWNLOAD_METADATA
                )
        );
    }

    private void addDownloadFilePreferences(boolean showNameTemplate) {
        addPreference(
                helper.listPreference(
                        str("piko_download_conflict_policy"),
                        str("piko_download_conflict_policy_desc"),
                        Settings.DOWNLOAD_CONFLICT_POLICY
                )
        );

        if (showNameTemplate) {
            addPreference(
                    helper.downloadFileNameTemplatePreference(
                            str("piko_download_file_name_template"),
                            Pref.downloadFileNameTemplate(),
                            Settings.DOWNLOAD_FILE_NAME_TEMPLATE
                    )
            );
        }

        addPreference(
                helper.buttonPreference(
                        str("piko_download_set_path"),
                        StorageUtils.getCustomPathForDisplay(),
                        "piko_download_set_path"
                )
        );

    }

    public void buildActionBarSection() {

        addPreference(
                helper.multiSelectListPref(
                        str("piko_action_bar_main_feed"),
                        "",
                        Settings.ACTION_BAR_MAIN_FEED
                )
        );

        addPreference(
                helper.multiSelectListPref(
                        str("piko_action_bar_user_profile"),
                        "",
                        Settings.ACTION_BAR_USER_PROFILE
                )
        );

        addPreference(
                helper.multiSelectListPref(
                        str("piko_action_bar_inbox"),
                        "",
                        Settings.ACTION_BAR_INBOX
                )
        );

        addPreference(
                helper.multiSelectListPref(
                        str("piko_action_bar_chat"),
                        str("piko_action_bar_chat_desc"),
                        Settings.ACTION_BAR_CHAT
                )
        );
    }

    public void filterContentSection() {
        if(!SettingsStatus.filterContentSection()) return;

        if(SettingsStatus.storyFilters) {
            PreferenceCategory category = addCategory(str("piko_filter_story"));

            addPreference(
                    category,
                    helper.multiSelectListPref(
                            str("piko_filter_story_types_to_hide"),
                            "",
                            Settings.FILTER_STORY_BY_TYPE
                    )
            );

            addPreference(
                    category,
                    helper.multiSelectListPref(
                            str("piko_filter_story_user_types_to_hide"),
                            "",
                            Settings.FILTER_STORY_BY_USER_TYPE
                    )
            );

            addPreference(category, new StoryItemCountPreference(context, Settings.FILTER_STORY_MIN_STORY_ITEMS,
                    str("piko_filter_story_minimum_item_count"), str("piko_filter_story_minimum_item_count_desc")));
            addPreference(category, new StoryItemCountPreference(context, Settings.FILTER_STORY_MAX_STORY_ITEMS,
                    str("piko_filter_story_maximum_item_count"), str("piko_filter_story_maximum_item_count_desc")));
        }
    }

    public void buildNavigationSection() {
        if (!SettingsStatus.navigationSection()) return;

        if (SettingsStatus.hideNavigationButtons) {
            addPreference(
                    helper.navigationBarPreference(
                            str("piko_navigation_tabs_title"),
                            str("piko_navigation_tabs_summary")
                    )
            );

            addPreference(
                    helper.navigationStartupPreference(
                            str("piko_navigation_startup_tab"),
                            str("piko_navigation_startup_tab_summary")
                    )
            );
        }

        if (SettingsStatus.liquidGlassDock) {
            addPreference(
                    helper.switchPreference(
                            str("piko_liquid_glass_dock"),
                            str("piko_liquid_glass_dock_desc"),
                            Settings.LIQUID_GLASS_DOCK
                    )
            );
            SwitchPref edgeToEdgeToggle = (SwitchPref) helper.switchPreference(
                    str("piko_liquid_glass_dock_edge_to_edge"),
                    str("piko_liquid_glass_dock_edge_to_edge_desc"),
                    Settings.LIQUID_GLASS_DOCK_EDGE_TO_EDGE
            );
            addPreference(helper.availableWhen(edgeToEdgeToggle, () -> Pref.liquidGlassDock()));
            SwitchPref reelsLiftToggle = (SwitchPref) helper.switchPreference(
                    str("piko_liquid_glass_dock_reels_lift"),
                    str("piko_liquid_glass_dock_reels_lift_desc"),
                    Settings.LIQUID_GLASS_DOCK_REELS_LIFT
            );
            addPreference(helper.availableWhen(reelsLiftToggle, () -> Pref.liquidGlassDock()));
            GlassSliderPreference heightSlider = new GlassSliderPreference(
                    context,
                    Settings.LIQUID_GLASS_DOCK_HEIGHT,
                    str("piko_liquid_glass_dock_height"),
                    null,
                    80,
                    135,
                    "%",
                    null
            );
            GlassSliderPreference maxWidthSlider = new GlassSliderPreference(
                    context,
                    Settings.LIQUID_GLASS_DOCK_MAX_WIDTH,
                    str("piko_liquid_glass_dock_max_width"),
                    null,
                    65,
                    100,
                    "%",
                    null
            );
            GlassSliderPreference spacingSlider = new GlassSliderPreference(
                    context,
                    Settings.LIQUID_GLASS_DOCK_BUTTON_SPACING,
                    str("piko_liquid_glass_dock_button_spacing"),
                    null,
                    0,
                    24,
                    "dp",
                    null
            );
            GlassSliderPreference frostSlider = new GlassSliderPreference(
                    context,
                    Settings.LIQUID_GLASS_DOCK_FROST,
                    str("piko_liquid_glass_dock_frost"),
                    str("piko_liquid_glass_dock_frost_desc"),
                    0,
                    100,
                    "%",
                    "Clear"
            );
            GlassSliderPreference rimSlider = new GlassSliderPreference(
                    context,
                    Settings.LIQUID_GLASS_DOCK_RIM,
                    str("piko_liquid_glass_dock_rim"),
                    str("piko_liquid_glass_dock_rim_desc"),
                    0,
                    100,
                    "%",
                    null
            );
            addPreference(helper.availableWhen(heightSlider, () -> Pref.liquidGlassDock()));
            addPreference(helper.availableWhen(maxWidthSlider,
                    () -> Pref.liquidGlassDock() && Pref.liquidGlassDockCapsule()));
            addPreference(helper.availableWhen(spacingSlider, () -> Pref.liquidGlassDock()));
            addPreference(helper.availableWhen(frostSlider, () -> Pref.liquidGlassDock()));
            addPreference(helper.availableWhen(rimSlider, () -> Pref.liquidGlassDock()));

            Preference resetPref = new Preference(context) {
                @Override
                protected View onCreateView(ViewGroup parent) {
                    return InstagramPreferenceStyle.createPreferenceView(
                            getContext(), InstagramPreferenceStyle.TRAILING_NONE);
                }

                @Override
                protected void onBindView(View view) {
                    InstagramPreferenceStyle.bindText(this, view);
                }
            };
            resetPref.setPersistent(false);
            resetPref.setTitle(str("piko_liquid_glass_dock_reset"));
            resetPref.setOnPreferenceClickListener(pref -> {
                boolean prevEdgeToEdge = SharedPref.getBooleanPref(Settings.LIQUID_GLASS_DOCK_EDGE_TO_EDGE);
                boolean prevReelsLift = SharedPref.getBooleanPref(Settings.LIQUID_GLASS_DOCK_REELS_LIFT);
                String prevHeight = SharedPref.getStringPref(Settings.LIQUID_GLASS_DOCK_HEIGHT);
                String prevMaxWidth = SharedPref.getStringPref(Settings.LIQUID_GLASS_DOCK_MAX_WIDTH);
                String prevSpacing = SharedPref.getStringPref(Settings.LIQUID_GLASS_DOCK_BUTTON_SPACING);
                String prevFrost = SharedPref.getStringPref(Settings.LIQUID_GLASS_DOCK_FROST);
                String prevRim = SharedPref.getStringPref(Settings.LIQUID_GLASS_DOCK_RIM);

                SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK_EDGE_TO_EDGE.key,
                        Settings.LIQUID_GLASS_DOCK_EDGE_TO_EDGE.defaultValue);
                SharedPref.setBooleanPref(Settings.LIQUID_GLASS_DOCK_REELS_LIFT.key,
                        Settings.LIQUID_GLASS_DOCK_REELS_LIFT.defaultValue);
                SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_HEIGHT.key,
                        Settings.LIQUID_GLASS_DOCK_HEIGHT.defaultValue);
                SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_MAX_WIDTH.key,
                        Settings.LIQUID_GLASS_DOCK_MAX_WIDTH.defaultValue);
                SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_BUTTON_SPACING.key,
                        Settings.LIQUID_GLASS_DOCK_BUTTON_SPACING.defaultValue);
                SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_FROST.key,
                        Settings.LIQUID_GLASS_DOCK_FROST.defaultValue);
                SharedPref.setStringPref(Settings.LIQUID_GLASS_DOCK_RIM.key,
                        Settings.LIQUID_GLASS_DOCK_RIM.defaultValue);

                SettingsRestart.markChanged(Settings.LIQUID_GLASS_DOCK_EDGE_TO_EDGE.key,
                        prevEdgeToEdge, Settings.LIQUID_GLASS_DOCK_EDGE_TO_EDGE.defaultValue);
                SettingsRestart.markChanged(Settings.LIQUID_GLASS_DOCK_REELS_LIFT.key,
                        prevReelsLift, Settings.LIQUID_GLASS_DOCK_REELS_LIFT.defaultValue);
                SettingsRestart.markChanged(Settings.LIQUID_GLASS_DOCK_HEIGHT.key,
                        prevHeight, Settings.LIQUID_GLASS_DOCK_HEIGHT.defaultValue);
                SettingsRestart.markChanged(Settings.LIQUID_GLASS_DOCK_MAX_WIDTH.key,
                        prevMaxWidth, Settings.LIQUID_GLASS_DOCK_MAX_WIDTH.defaultValue);
                SettingsRestart.markChanged(Settings.LIQUID_GLASS_DOCK_BUTTON_SPACING.key,
                        prevSpacing, Settings.LIQUID_GLASS_DOCK_BUTTON_SPACING.defaultValue);
                SettingsRestart.markChanged(Settings.LIQUID_GLASS_DOCK_FROST.key,
                        prevFrost, Settings.LIQUID_GLASS_DOCK_FROST.defaultValue);
                SettingsRestart.markChanged(Settings.LIQUID_GLASS_DOCK_RIM.key,
                        prevRim, Settings.LIQUID_GLASS_DOCK_RIM.defaultValue);

                edgeToEdgeToggle.setChecked(Settings.LIQUID_GLASS_DOCK_EDGE_TO_EDGE.defaultValue);
                reelsLiftToggle.setChecked(Settings.LIQUID_GLASS_DOCK_REELS_LIFT.defaultValue);
                heightSlider.syncFromPrefs();
                maxWidthSlider.syncFromPrefs();
                spacingSlider.syncFromPrefs();
                frostSlider.syncFromPrefs();
                rimSlider.syncFromPrefs();
                if (screen != null) {
                    helper.updateDependencies(screen);
                }
                LiquidGlassDock.refreshAllControllers();
                Utils.showToastShort(str("piko_liquid_glass_dock_reset_done"));
                return true;
            });
            addPreference(helper.availableWhen(resetPref, () -> Pref.liquidGlassDock()));
        }
    }

    public void aboutSection(TreeMap<String, Boolean> flags) {

        String appVersionText = String.format(str("piko_app_version"), Utils.getAppVersionName());
        String patchVersionText = String.format(str("piko_patch_version"), Utils.getPatchesReleaseVersion());

        addPreference(
                helper.buttonPreference(
                        appVersionText,
                        "",
                        Constants.PIKO_APP_VERSION_PREFERENCE
                )
        );

        addPreference(
                helper.buttonPreference(
                        patchVersionText,
                        "",
                        Constants.PIKO_PATCH_VERSION_PREFERENCE
                )
        );

        addPreference(
                helper.buttonPreference(
                        str("piko_export_pref"),
                        "",
                        "piko_export_pref"
                )
        );

        addPreference(
                helper.buttonPreference(
                        str("piko_import_pref"),
                        "",
                        "piko_import_pref"
                )
        );

        addPreference(
                helper.buttonPreference(
                        str("piko_reset_pref"),
                        "",
                        "piko_reset_pref"
                )
        );

        addPreference(
                helper.switchPreference(
                        str("piko_debug"),
                        str("piko_debug_desc"),
                        Settings.PIKO_DEBUG
                )
        );

        PreferenceCategory category = addCategory(str("piko_patch_info_title"));
        category.setKey(Constants.PIKO_PATCH_INFO_PREFERENCE_CATEGORY);
        String enabledStr = str("piko_patch_enabled");
        String disabledStr = str("piko_patch_disabled");

        for (Map.Entry<String, Boolean> entry : flags.entrySet()) {
            String resName = entry.getKey();
            boolean sts = (boolean) entry.getValue();
            String status = sts ? enabledStr : disabledStr;

            addPreference(category,
                    helper.buttonPreference(
                            resName,
                            status,
                            resName
                    )
            );
        }

    }

    public void storySection() {
        if (!SettingsStatus.storySection()) return;

        if (SettingsStatus.hideStoryFollowButton) {
            addPreference(
                    helper.switchPreference(
                            str("piko_hide_story_follow_button"),
                            str("piko_hide_story_follow_button_desc"),
                            Settings.HIDE_STORY_FOLLOW_BUTTON
                    )
            );
        }
        if (SettingsStatus.viewStoryMentions) {
            addPreference(
                    helper.switchPreference(
                            str("piko_view_story_mentions"),
                            "",
                            Settings.VIEW_STORY_MENTIONS
                    )
            );
        }
        if (SettingsStatus.disableStoryFlipping) {
            addPreference(
                    helper.switchPreference(
                            str("piko_disable_story_flipping"),
                            str("piko_disable_story_flipping_desc"),
                            Settings.DISABLE_STORY_FLIPPING
                    )
            );
        }
        if (SettingsStatus.disableStorySwipeUpReply) {
            addPreference(
                    helper.switchPreference(
                            str("piko_disable_story_swipe_up_reply"),
                            "",
                            Settings.DISABLE_STORY_SWIPE_UP_REPLY
                    )
            );
        }
        if (SettingsStatus.loopStory) {
            addPreference(
                    helper.switchPreference(
                            str("piko_loop_story"),
                            str("piko_loop_story_desc"),
                            Settings.LOOP_STORY
                    )
            );
        }
        if (SettingsStatus.customiseStoryTimestamp) {
            addPreference(
                    helper.listPreference(
                            str("piko_customise_story_timestamp"),
                            str("piko_customise_story_timestamp_desc"),
                            Settings.CUSTOMISE_STORY_TIMESTAMP
                    )
            );
        }
        if (SettingsStatus.customiseStoryRingSize) {
            addPreference(
                    new StoryRingSizePreference(context,
                            str("piko_customise_story_ring_size"),
                            str("piko_customise_story_ring_size_desc")
                    )
            );
        }
    }

    private void addHomeCategory(String key) {
        addPreference(helper.categoryPreference(str(FragmentHook.titleKeyForFragment(key)), "", key));
    }

    public void buildSettingsPage() {
        if (SettingsStatus.adsSection()){
            addHomeCategory(Constants.PIKO_FRAGMENT_ADS);
        }

        if (SettingsStatus.filterContentSection()){
            addHomeCategory(Constants.PIKO_FRAGMENT_FILTER_CONTENT);
        }

        if (SettingsStatus.distractionFreeSection()){
            addHomeCategory(Constants.PIKO_FRAGMENT_DISTRACTION_FREE);
        }

        if (SettingsStatus.ghostSection()){
            addHomeCategory(Constants.PIKO_FRAGMENT_GHOST);
        }

        if (SettingsStatus.dmSection()){
            addHomeCategory(Constants.PIKO_FRAGMENT_DM);
        }

        if (SettingsStatus.profileSection()){
            addHomeCategory(Constants.PIKO_FRAGMENT_PROFILE);
        }

        if (SettingsStatus.postsSection()){
            addHomeCategory(Constants.PIKO_FRAGMENT_POSTS);
        }

        if (SettingsStatus.resumeReelsAfterScrolling || SettingsStatus.hideReelsCommentBar) {
            addHomeCategory(Constants.PIKO_FRAGMENT_REELS);
        }

        if (SettingsStatus.storySection()){
            addHomeCategory(Constants.PIKO_FRAGMENT_STORY);
        }

        if (SettingsStatus.instantsDownload){
            addHomeCategory(Constants.PIKO_FRAGMENT_INSTANTS);
        }

        if (SettingsStatus.linksSection()){
            addHomeCategory(Constants.PIKO_FRAGMENT_LINKS);
        }

        if (SettingsStatus.downloadSection()){
            addHomeCategory(Constants.PIKO_FRAGMENT_DOWNLOAD_MEDIA);
        }

        if (SettingsStatus.appearanceSection()){
            addHomeCategory(Constants.PIKO_FRAGMENT_APPEARANCE);
        }

        addHomeCategory(Constants.PIKO_FRAGMENT_ACTION_BAR);

        if (SettingsStatus.navigationSection()){
            addHomeCategory(Constants.PIKO_FRAGMENT_NAV_BTNS);
        }

        if (SettingsStatus.developerOptionsSection()){
            addHomeCategory(Constants.PIKO_FRAGMENT_DEV_OPTIONS);
        }

        addHomeCategory(Constants.PIKO_FRAGMENT_ABOUT);

    }
}
