/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference.screens;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.content.Context;
import android.preference.MultiSelectListPreference;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;

import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.patches.focusLock.FocusLock;
import app.morphe.extension.instagram.patches.focusLock.FocusLockTargets;
import app.morphe.extension.instagram.settings.BooleanSetting;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.settings.preference.PreferenceHelper;
import app.morphe.extension.instagram.settings.preference.widgets.FocusLockDurationPreference;
import app.morphe.extension.instagram.settings.preference.widgets.SwitchPref;
import app.morphe.extension.instagram.utils.Pref;

public final class DistractionFreeScreen {
    private final Context context;
    private final PreferenceScreen screen;
    private final PreferenceHelper helper;

    public DistractionFreeScreen(Context context, PreferenceScreen screen, PreferenceHelper helper) {
        this.context = context;
        this.screen = screen;
        this.helper = helper;
    }

    public static boolean isAvailable() {
        return SettingsStatus.hideFollowButton || SettingsStatus.disableDoubleTapLike
                || SettingsStatus.hideHiddenRequests || SettingsStatus.hideNotesTray
                || SettingsStatus.disableHighlights || SettingsStatus.disableStories
                || SettingsStatus.disableExplore || SettingsStatus.disableComments
                || SettingsStatus.hideStoriesTray || SettingsStatus.limitFollowingFeed
                || SettingsStatus.hideFeedPosts || SettingsStatus.disableFeedAutoRefresh
                || SettingsStatus.disableVideoAutoplay
                || SettingsStatus.disableDiscoverPeople || SettingsStatus.recommendedFlags
                || SettingsStatus.hideGroupCreationOnSharesheet || SettingsStatus.hideReshareButton
                || SettingsStatus.hideSaveButtons || SettingsStatus.hideLikes
                || SettingsStatus.hideShareButton || SettingsStatus.disableReelsScrolling
                || SettingsStatus.disableSwipeToCreate || SettingsStatus.focusLock;
    }

    public void build() {
        if (!isAvailable()) return;

        if (SettingsStatus.focusLock) {
            screen.addPreference(helper.buttonPreference(
                    str("piko_focus_lock"), FocusLock.statusSummary(), Constants.PIKO_FRAGMENT_FOCUS_LOCK));
        }

        if (SettingsStatus.disableStories) {
            addLockableSwitch(str("piko_disable_stories"), "", Settings.DISABLE_STORIES);
        }
        if (SettingsStatus.hideStoriesTray) {
            addLockableSwitch(str("piko_hide_stories_tray"),
                    str("piko_hide_stories_tray_desc"), Settings.HIDE_STORIES_TRAY);
        }
        if (SettingsStatus.hideHiddenRequests) {
            addLockableSwitch(str("piko_hide_hidden_requests"),
                    str("piko_hide_hidden_requests_desc"), Settings.HIDE_HIDDEN_REQUESTS);
        }
        if (SettingsStatus.disableHighlights) {
            addLockableSwitch(str("piko_disable_highlights"), "", Settings.DISABLE_HIGHLIGHTS);
        }
        if (SettingsStatus.hideNotesTray) {
            addLockableSwitch(str("piko_hide_notes_tray"),
                    str("piko_hide_notes_tray_desc"), Settings.HIDE_NOTES_TRAY);
        }
        if (SettingsStatus.disableExplore) {
            addLockableSwitch(str("piko_disable_explore"), "", Settings.DISABLE_EXPLORE);
        }
        if (SettingsStatus.disableComments) {
            addLockableSwitch(str("piko_disable_comments"), "", Settings.DISABLE_COMMENTS);
        }
        if (SettingsStatus.hideFeedPosts) {
            screen.addPreference(helper.switchPreference(
                    str("piko_hide_feed_posts"), str("piko_hide_feed_posts_desc"), Settings.HIDE_FEED_POSTS));
        }
        if (SettingsStatus.disableFeedAutoRefresh) {
            screen.addPreference(helper.switchPreference(
                    str("piko_disable_feed_auto_refresh"), "", Settings.DISABLE_FEED_AUTO_REFRESH));
        }
        if (SettingsStatus.limitFollowingFeed) {
            addLockableSwitch(str("piko_limit_following_feed"),
                    str("piko_limit_following_feed_desc"), Settings.LIMIT_FOLLOWING_FEED);
        }
        if (SettingsStatus.disableDiscoverPeople || SettingsStatus.recommendedFlags) {
            BooleanSetting setting = Settings.hideSuggestedAccounts();
            SwitchPref hideSuggested = new SwitchPref(context);
            hideSuggested.setKey(setting.key);
            hideSuggested.setTitle(str("piko_disable_discover_people"));
            // A framework default would be saved on first display and outlive this patch configuration.
            hideSuggested.setChecked(setting.defaultValue);
            screen.addPreference(hideSuggested);
        }
        if (SettingsStatus.disableReelsScrolling) {
            addLockableSwitch(str("piko_disable_reels_scrolling"),
                    str("piko_disable_reels_scrolling_desc"), Settings.DISABLE_REELS_SCROLLING);
        }
        if (SettingsStatus.disableSwipeToCreate) {
            addLockableSwitch(str("piko_disable_swipe_to_create"),
                    str("piko_disable_swipe_to_create_desc"), Settings.DISABLE_SWIPE_TO_CREATE);
        }
        if (SettingsStatus.hideGroupCreationOnSharesheet) {
            addLockableSwitch(str("piko_hide_group_creation_button_on_sharesheet"),
                    "", Settings.HIDE_GROUP_CREATION_BUTTON_ON_SHARESHEET);
        }

        if (SettingsStatus.hideFollowButton) {
            addFollowButtonPreference();
        }
        if (SettingsStatus.hideLikes) {
            screen.addPreference(helper.multiSelectListPref(
                    str("piko_hide_likes"), "", Settings.HIDE_LIKE_BUTTON_SURFACES));
        }
        if (SettingsStatus.hideShareButton) {
            screen.addPreference(helper.multiSelectListPref(
                    str("piko_hide_share_button"), "", Settings.HIDE_SHARE_BUTTON_SURFACES));
        }
        if (SettingsStatus.hideSaveButtons) {
            screen.addPreference(helper.multiSelectListPref(
                    str("piko_hide_save_buttons"), "", Settings.HIDE_SAVE_BUTTON_SURFACES));
        }
        if (SettingsStatus.hideReshareButton) {
            screen.addPreference(helper.multiSelectListPref(
                    str("piko_hide_reshare_button"), "", Settings.HIDE_RESHARE_BUTTON_SURFACES));
        }
        if (SettingsStatus.disableVideoAutoplay) {
            screen.addPreference(helper.switchPreference(
                    str("piko_disable_video_autoplay"), "", Settings.DISABLE_VIDEO_AUTOPLAY));
        }
        if (SettingsStatus.disableDoubleTapLike) {
            addLockableSwitch(str("piko_disable_double_tap_like_post"),
                    "", Settings.DISABLE_DOUBLE_TAP_LIKE_POST);

            addLockableSwitch(str("piko_disable_double_tap_like_reel"),
                    "", Settings.DISABLE_DOUBLE_TAP_LIKE_REEL);

            addLockableSwitch(str("piko_disable_double_tap_like_comment"),
                    "", Settings.DISABLE_DOUBLE_TAP_LIKE_COMMENT);

            addLockableSwitch(str("piko_disable_double_tap_like_message"),
                    "", Settings.DISABLE_DOUBLE_TAP_LIKE_MESSAGE);
        }
    }

    private void addFollowButtonPreference() {
        MultiSelectListPreference picker = (MultiSelectListPreference) helper.multiSelectListPref(
                str("piko_hide_follow_button"), "", Settings.HIDE_FOLLOW_BUTTON_SURFACES
        );

        if (FocusLock.isForced(Settings.HIDE_REELS_FOLLOW_BUTTON)) {
            // Saving the forced value would keep the Reels follow button hidden after the lock expires.
            picker.setEntries(new String[]{
                    str("piko_download_buttons_feed"),
                    str("piko_download_buttons_stories")
            });
            picker.setEntryValues(new String[]{"posts", "stories"});
            picker.setSummary(str("piko_navigation_tab_reels") + " · " + str("piko_focus_lock_enforced"));
        }

        screen.addPreference(picker);
    }

    /** Adds a Distraction free switch, shown forced on while Focus Lock holds it. */
    private void addLockableSwitch(String title, String summary, BooleanSetting setting) {
        screen.addPreference(helper.forcedSwitchPreference(
                title, summary, setting, FocusLock.isForced(setting), str("piko_focus_lock_enforced")));
    }

    /**
     * The picker offers only targets this build can lock. While a lock is active, its duration
     * and selected targets stay fixed so the lock cannot be weakened from this screen.
     */
    public void buildFocusLock() {
        if (!SettingsStatus.focusLock) return;

        boolean locked = FocusLock.isActive();

        screen.addPreference(helper.buttonPreference(
                FocusLock.buttonTitle(), FocusLock.statusSummary(), "piko_focus_lock_action"));

        FocusLockDurationPreference duration = new FocusLockDurationPreference(context);
        duration.setTitle(str("piko_focus_lock_duration"));
        duration.setEnabled(!locked);
        screen.addPreference(duration);

        PreferenceCategory targets = helper.addCategory(screen, str("piko_focus_lock_targets"));
        for (FocusLockTargets.Target target : FocusLockTargets.available()) {
            Preference pref = helper.switchPreference(
                    str(target.titleKey),
                    target.summaryKey == null ? "" : str(target.summaryKey),
                    Pref.focusLockSelection(target.key)
            );
            if (locked && pref instanceof SwitchPref) {
                ((SwitchPref) pref).setSwitchInteractionEnabled(false);
            }
            targets.addPreference(pref);
        }
    }
}
