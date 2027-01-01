/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.utils;

import java.util.Set;
import java.util.HashSet;
import android.app.Activity;
import android.content.Context;
import android.content.res.Resources;
import android.view.View;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.instagram.settings.BooleanSetting;
import app.morphe.extension.instagram.settings.StringSetting;

import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsBackup;
import static app.morphe.extension.instagram.settings.RestartPolicy.NOT_REQUIRED;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.patches.focusLock.FocusLock;
import app.morphe.extension.instagram.patches.download.ReelDownload;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.shared.MarkChatAsReadScope;

@SuppressWarnings("unused")
public class Pref {
    // Instagram picks the variant closest to the target plus 5%, so a target this large always
    // selects the widest; half of MAX_VALUE keeps that 5% from overflowing.
    private static final int WIDEST_VARIANT_TARGET = Integer.MAX_VALUE / 2;
    // Instagram's full-screen views cap the width they request an image variant for at this.
    private static final int FULL_SCREEN_WIDTH_CAP = 1080;
    // Instagram sizes image variants by the User-Agent's shorter screen side. At 2560 posts get
    // their originals and grid tiles 750 px variants; from 2880 grid tiles get 1080 px.
    private static final int USER_AGENT_SCREEN_SIZE = 2560;

    private static String removeLineBreaks(String value) {
        return value.replace("\r", "").replace("\n", "");
    }

    public static boolean clearAllPreferences() {
        // Resetting settings would silently drop an active Focus Lock.
        if (FocusLock.isActive()) return false;
        try {
            SettingsBackup.reset(Utils.getContext());
            return true;
        } catch (Exception e) {
            Logger.printException(() -> "Could not reset Piko settings", e);
            return false;
        }
    }
    
    public static boolean pikoDebug() {
        return SharedPref.getBooleanPref(Settings.PIKO_DEBUG);
    }

    public static boolean firstTimePiko() {
        return SharedPref.getBooleanPref(Settings.FIRST_TIME_PIKO);
    }
    public static boolean setFirstTimePiko(boolean bool) {
        return SharedPref.setBooleanPref(Settings.FIRST_TIME_PIKO.key,bool);
    }

    public static boolean disableAds() {
        return SharedPref.getBooleanPref(Settings.DISABLE_ADS);
    }

    public static boolean hideSuggestedContent() {
        return SharedPref.getBooleanPref(Settings.HIDE_SUGGESTED_CONTENT);
    }

    public static boolean saveDeletedMessages() {
        return SharedPref.getBooleanPref(Settings.SAVE_DELETED_MESSAGES);
    }

    public static boolean openLinksExternally() {
        return SharedPref.getBooleanPref(Settings.OPEN_LINKS_EXTERNALLY);
    }

    public static boolean sanitizeShareLinks() {
        return SharedPref.getBooleanPref(Settings.SANITIZE_SHARE_LINKS);
    }

    public static String customSharingDomain() {
        return removeLineBreaks(SharedPref.getStringPref(Settings.CUSTOM_SHARING_DOMAIN));
    }

    public static boolean getTurnOnAllGhostModes() {
        return SharedPref.getBooleanPref(Settings.TURN_ON_ALL_GHOST_MODES);
    }

    public static boolean setTurnOnAllGhostModes(boolean bool) {
        return SharedPref.setBooleanPref(Settings.TURN_ON_ALL_GHOST_MODES.key,bool);
    }

    public static boolean isMoreOptionsOnProfilePatched(){
        return SettingsStatus.moreOptionsOnProfile;
    }

    public static boolean viewStoriesAnonymously() {
        return SettingsStatus.viewStoriesAnonymously
                && (SharedPref.getBooleanPref(Settings.VIEW_STORIES_ANONYMOUSLY) || getTurnOnAllGhostModes());
    }

    public static boolean markStorySeenAfterInteraction() {
        return SettingsStatus.markStorySeenAfterInteraction
                && (SharedPref.getBooleanPref(Settings.MARK_STORY_SEEN_AFTER_INTERACTION) || getTurnOnAllGhostModes())
                && viewStoriesAnonymously();
    }

    public static boolean viewLiveAnonymously() {
        return SettingsStatus.viewLiveAnonymously
                && (SharedPref.getBooleanPref(Settings.VIEW_LIVE_ANONYMOUSLY) || getTurnOnAllGhostModes());
    }

    public static boolean pauseReelsWatchHistory() {
        return SharedPref.getBooleanPref(Settings.PAUSE_REELS_WATCH_HISTORY) || getTurnOnAllGhostModes();
    }

    public static boolean disableScreenshotDetection() {
        return SharedPref.getBooleanPref(Settings.DISABLE_SCREENSHOT_DETECTION) || Pref.getTurnOnAllGhostModes();
    }

    public static boolean disableTypingStatus() {
        return SharedPref.getBooleanPref(Settings.DISABLE_TYPING_STATUS) || Pref.getTurnOnAllGhostModes();
    }

    public static boolean enableMarkChatAsReadOption() {
        return SharedPref.getBooleanPref(Settings.ENABLE_MARK_CHAT_AS_READ) && SettingsStatus.markChatAsRead;
    }

    public static boolean markAsReadAfterReply() {
        return SettingsStatus.markAsReadAfterReply
                && (SharedPref.getBooleanPref(Settings.MARK_AS_READ_AFTER_REPLY) || getTurnOnAllGhostModes());
    }

    // Return false = call the message seen api.
    // Return true = blocks the message seen api.
    public static boolean viewDmAnonymously() {
        return shouldBlockDmSeen(
                SharedPref.getBooleanPref(Settings.VIEW_DM_ANONYMOUSLY),
                Pref.getTurnOnAllGhostModes(),
                enableMarkChatAsReadOption() || markAsReadAfterReply()
        );
    }

    static boolean shouldBlockDmSeen(
            boolean viewDmAnonymously,
            boolean allGhostModes,
            boolean explicitReadEnabled
    ) {
        if (explicitReadEnabled && MarkChatAsReadScope.isActive()) {
            return false;
        }
        return viewDmAnonymously || allGhostModes;
    }

    public static boolean openReelsOnFollowing() {
        return SettingsStatus.openReelsOnFollowing && SharedPref.getBooleanPref(Settings.OPEN_REELS_ON_FOLLOWING);
    }

    public static boolean resumeReelsAfterScrolling() {
        return SharedPref.getBooleanPref(Settings.RESUME_REELS_AFTER_SCROLLING);
    }

    public static boolean disableVideoAutoplay() {
        return SharedPref.getBooleanPref(Settings.DISABLE_VIDEO_AUTOPLAY);
    }

    public static boolean disableStories() {
        return lockable(Settings.DISABLE_STORIES);
    }

    public static boolean disableHighlights() {
        return SharedPref.getBooleanPref(Settings.DISABLE_HIGHLIGHTS);
    }

    public static boolean disableExplore() {
        return SettingsStatus.disableExplore && lockable(Settings.DISABLE_EXPLORE);
    }

    public static boolean disableExplorePath(String path) {
        return "discover/topical_explore/".equals(path) && disableExplore();
    }

    public static boolean disableComments() {
        return SharedPref.getBooleanPref(Settings.DISABLE_COMMENTS);
    }

    public static boolean hideCommentButtons() {
        return lockable(Settings.DISABLE_COMMENTS) && SettingsStatus.disableComments;
    }

    public static boolean limitFollowingFeed() {
        return SharedPref.getBooleanPref(Settings.LIMIT_FOLLOWING_FEED);
    }

    public static boolean hideFeedPosts() {
        return SharedPref.getBooleanPref(Settings.HIDE_FEED_POSTS) && SettingsStatus.hideFeedPosts;
    }

    public static boolean disableFeedAutoRefresh() {
        return SettingsStatus.disableFeedAutoRefresh && SharedPref.getBooleanPref(Settings.DISABLE_FEED_AUTO_REFRESH);
    }

    public static boolean hideStoriesTray() {
        return lockable(Settings.HIDE_STORIES_TRAY) && SettingsStatus.hideStoriesTray;
    }

    public static boolean hideHiddenRequests() {
        return lockable(Settings.HIDE_HIDDEN_REQUESTS) && SettingsStatus.hideHiddenRequests;
    }

    public static boolean hideNotesTray() {
        return lockable(Settings.HIDE_NOTES_TRAY) && SettingsStatus.hideNotesTray;
    }

    public static boolean disableReelsScrolling() {
        return lockable(Settings.DISABLE_REELS_SCROLLING) && SettingsStatus.disableReelsScrolling;
    }

    public static boolean disableSwipeToCreate() {
        return lockable(Settings.DISABLE_SWIPE_TO_CREATE) && SettingsStatus.disableSwipeToCreate;
    }

    /**
     * A switch that Focus Lock can hold on: the stored value, or true while the lock forces it.
     *
     * Read per call rather than cached, so a lock that expires releases the setting without
     * needing a restart.
     */
    private static boolean lockable(BooleanSetting setting) {
        return SharedPref.getBooleanPref(setting) || FocusLock.isForced(setting);
    }

    /** Whether the target behind {@code key} is one of the things Focus Lock holds on. */
    public static boolean focusLockSelected(String key) {
        return SharedPref.getBooleanPref(focusLockSelection(key));
    }

    public static BooleanSetting focusLockSelection(String key) {
        return new BooleanSetting(FocusLock.SELECTION_PREFIX + key, false, NOT_REQUIRED);
    }

    public static String focusLockDurationMinutes() {
        return SharedPref.getStringPref(Settings.FOCUS_LOCK_DURATION_MINUTES);
    }

    public static boolean setFocusLockDurationMinutes(String value) {
        return SharedPref.setStringPref(Settings.FOCUS_LOCK_DURATION_MINUTES.key, value);
    }

    /** Keys of the first released Focus Lock, read so a lock it wrote still counts. */
    public static boolean legacyFocusLockBlockReels() {
        return SharedPref.getBooleanPref(new BooleanSetting("focus_lock_block_reels", false, NOT_REQUIRED));
    }

    public static boolean legacyFocusLockBlockExplore() {
        return SharedPref.getBooleanPref(new BooleanSetting("focus_lock_block_explore", false, NOT_REQUIRED));
    }

    public static String focusLockFormat() {
        return SharedPref.getStringPref(Settings.FOCUS_LOCK_FORMAT);
    }

    public static boolean setFocusLockFormat(String value) {
        return SharedPref.setStringPref(Settings.FOCUS_LOCK_FORMAT.key, value);
    }

    public static String focusLockUntil() {
        return SharedPref.getStringPref(Settings.FOCUS_LOCK_UNTIL);
    }

    public static boolean setFocusLockUntil(String value) {
        return SharedPref.setStringPref(Settings.FOCUS_LOCK_UNTIL.key, value);
    }

    public static String focusLockUnlockRequestedAt() {
        return SharedPref.getStringPref(Settings.FOCUS_LOCK_UNLOCK_REQUESTED_AT);
    }

    public static boolean setFocusLockUnlockRequestedAt(String value) {
        return SharedPref.setStringPref(Settings.FOCUS_LOCK_UNLOCK_REQUESTED_AT.key, value);
    }

    public static boolean ephemeralMediaCaption() {
        return SharedPref.getBooleanPref(Settings.EPHEMERAL_MEDIA_CAPTION);
    }

    public static boolean disableDisappearingMessagesGesture() {
        return SharedPref.getBooleanPref(Settings.DISABLE_DISAPPEARING_MESSAGES_GESTURE) && SettingsStatus.disableDisappearingMessagesGesture;
    }

    public static boolean sendKeyboardGifs() {
        return SharedPref.getBooleanPref(Settings.SEND_KEYBOARD_GIFS) && SettingsStatus.sendKeyboardGifs;
    }

    public static boolean makeEphemeralMediaPermanent() {
        return SharedPref.getBooleanPref(Settings.UNLIMITED_REPLAYS) && SettingsStatus.unlimitedReplaysOnEphemeralMedia;
    }

    public static boolean hideFeedLikes() {
        return SettingsStatus.hideLikes && Settings.HIDE_LIKE_BUTTON_SURFACES.selectedLocations().contains("posts");
    }

    public static boolean hideReelLikes() {
        return SettingsStatus.hideLikes && Settings.HIDE_LIKE_BUTTON_SURFACES.selectedLocations().contains("reels");
    }

    private static boolean hideStoryLikes() {
        return SettingsStatus.hideLikes && Settings.HIDE_LIKE_BUTTON_SURFACES.selectedLocations().contains("stories");
    }

    public static boolean showStoryLikeButton(boolean visible) {
        return visible && !hideStoryLikes();
    }

    public static void hideStoryLikeContainer(View container) {
        if (hideStoryLikes()) container.setVisibility(View.GONE);
    }

    public static void hideFeedLikeView(View view) {
        if (hideFeedLikes()) view.setVisibility(View.GONE);
    }

    public static boolean hideFeedShareButton() {
        return SettingsStatus.hideShareButton && Settings.HIDE_SHARE_BUTTON_SURFACES.selectedLocations().contains("posts");
    }

    public static boolean hideReelShareButton() {
        return SettingsStatus.hideShareButton && Settings.HIDE_SHARE_BUTTON_SURFACES.selectedLocations().contains("reels");
    }

    public static boolean hideStoryShareButton() {
        return SettingsStatus.hideShareButton && Settings.HIDE_SHARE_BUTTON_SURFACES.selectedLocations().contains("stories");
    }

    public static boolean hideSaveButtons() {
        return SettingsStatus.hideSaveButtons && Settings.HIDE_SAVE_BUTTON_SURFACES.selectedLocations().contains("posts");
    }

    public static boolean hideSaveButtonReels() {
        return SettingsStatus.hideSaveButtons && Settings.HIDE_SAVE_BUTTON_SURFACES.selectedLocations().contains("reels");
    }

    public static boolean showSaveButton(boolean original) {
        return original && !hideSaveButtons();
    }

    // Reels need the native save state to build the download component even when save is hidden.
    public static boolean showReelSaveButton(boolean original) {
        return original && (!hideSaveButtonReels() || ReelDownload.isEnabled());
    }

    public static boolean showReelSaveIcon(boolean original) {
        return original && !hideSaveButtonReels();
    }

    public static boolean hideFeedReshareButton() {
        return SettingsStatus.hideReshareButton && Settings.HIDE_RESHARE_BUTTON_SURFACES.selectedLocations().contains("posts");
    }

    public static boolean hideReelReshareButton() {
        return SettingsStatus.hideReshareButton && Settings.HIDE_RESHARE_BUTTON_SURFACES.selectedLocations().contains("reels");
    }

    public static boolean hideReshareOnAllSurfaces() {
        if (!SettingsStatus.hideReshareButton) return false;
        Set<String> locations = Settings.HIDE_RESHARE_BUTTON_SURFACES.selectedLocations();
        return locations.contains("posts") && locations.contains("reels");
    }

    public static boolean hideGroupCreationOnSharesheet() {
        return lockable(Settings.HIDE_GROUP_CREATION_BUTTON_ON_SHARESHEET);
    }

    private static boolean isFollowButtonHidden(String location) {
        if (!SettingsStatus.hideFollowButton) return false;

        if ("reels".equals(location) && FocusLock.isForced(Settings.HIDE_REELS_FOLLOW_BUTTON)) {
            return true;
        }

        return Settings.HIDE_FOLLOW_BUTTON_SURFACES.selectedLocations().contains(location);
    }

    public static boolean showFeedFollowButton(boolean original) {
        return original && !isFollowButtonHidden("posts");
    }

    public static boolean showReelsFollowButton(boolean original) {
        return original && !isFollowButtonHidden("reels");
    }

    public static int storyFollowButtonState(int original) {
        return isFollowButtonHidden("stories") ? 0 : original;
    }

    public static boolean enableDevOptions() {
        return SharedPref.getBooleanPref(Settings.DEVELOPER_OPTIONS);
    }
    public static boolean directlyOpenMetaConfig() {
        return SharedPref.getBooleanPref(Settings.DIRECTLY_OPEN_METACONFIG);
    }
    public static boolean disableDiscoverPeople() {
        return SharedPref.getBooleanPref(Settings.hideSuggestedAccounts());
    }

    public static boolean followBackIndicator() {
        return SharedPref.getBooleanPref(Settings.FOLLOW_BACK_INDICATOR);
    }
    public static boolean followBackColorIndicator() {
        return SharedPref.getBooleanPref(Settings.FOLLOW_BACK_COLOR_INDICATOR);
    }

    public static boolean followListNonFollowerBadge() {
        return SharedPref.getBooleanPref(Settings.FOLLOW_LIST_NON_FOLLOWER_BADGE);
    }

    public static boolean disableStoryFlipping() {
        return SharedPref.getBooleanPref(Settings.DISABLE_STORY_FLIPPING);
    }

    public static boolean disableStorySwipeUpReply() {
        return SharedPref.getBooleanPref(Settings.DISABLE_STORY_SWIPE_UP_REPLY);
    }

    public static boolean loopStory() {
        return SharedPref.getBooleanPref(Settings.LOOP_STORY);
    }

    public static boolean viewStoryMentions() {
        return SharedPref.getBooleanPref(Settings.VIEW_STORY_MENTIONS);
    }

    public static String customiseStoryTimestamp() {
        return SharedPref.getStringPref(Settings.CUSTOMISE_STORY_TIMESTAMP);
    }

    public static String storyTrayOrder() {
        return SharedPref.getStringPref(Settings.STORY_TRAY_ORDER);
    }

    public static String storyTrayPinnedAccounts() {
        return SharedPref.getStringPref(Settings.STORY_TRAY_PINNED_ACCOUNTS);
    }

    public static String storyTrayPinnedAccountIds() {
        return SharedPref.getStringPref(Settings.STORY_TRAY_PINNED_ACCOUNT_IDS);
    }

    // Takes the width Instagram picks an image variant for. Requests at least as wide as a
    // full-screen view get the widest variant; narrower ones, such as grid tiles, stay unchanged.
    public static int imageVariantTargetWidth(int original) {
        if (!SharedPref.getBooleanPref(Settings.IMPROVE_IMAGE_VIEWING)) return original;
        Activity activity = Utils.getActivity();
        Resources resources = activity != null ? activity.getResources() : Resources.getSystem();
        int fullScreenWidth = Math.min(resources.getDisplayMetrics().widthPixels, FULL_SCREEN_WIDTH_CAP);
        return original >= fullScreenWidth ? WIDEST_VARIANT_TARGET : original;
    }

    public static Integer userAgentScreenSize(Integer original) {
        return SharedPref.getBooleanPref(Settings.IMPROVE_IMAGE_VIEWING) ? USER_AGENT_SCREEN_SIZE : original;
    }

    public static boolean enableDownload() {
        return SharedPref.getBooleanPref(Settings.ENABLE_DOWNLOAD) && SettingsStatus.downloadMedia;
    }

    public static boolean enableDirectDownload() {
        return SharedPref.getBooleanPref(Settings.ENABLE_DIRECT_DOWNLOAD);
    }

    public static boolean downloadUsernameFolder() {
        return SharedPref.getBooleanPref(Settings.DOWNLOAD_USERNAME_FOLDER);
    }

    public static boolean embedDownloadMetadata() {
        return SharedPref.getBooleanPref(Settings.EMBED_DOWNLOAD_METADATA);
    }

    public static boolean preferDashFormat() {
        return SharedPref.getBooleanPref(Settings.PREFER_DASH_FORMAT);
    }

    public static boolean dashAudioAacLc() {
        return SharedPref.getBooleanPref(Settings.DASH_AUDIO_AAC_LC);
    }

    public static String downloadFileNameTemplate() {
        return removeLineBreaks(SharedPref.getStringPref(Settings.DOWNLOAD_FILE_NAME_TEMPLATE));
    }

    public static boolean hideNavigationFeed() {
        return SharedPref.getBooleanPref(Settings.HIDE_NAVIGATION_FEED);
    }

    public static boolean getHideHomeCreateButton() {
        return !mainFeedActionBarButtons().contains(Constants.AB_CREATE);
    }

    public static boolean getHideHomeNotificationsButton() {
        return !mainFeedActionBarButtons().contains(Constants.AB_NOTIFICATIONS);
    }

    public static boolean hideNavigationReels() {
        return SharedPref.getBooleanPref(Settings.HIDE_NAVIGATION_REELS);
    }

    public static boolean hideNavigationDirect() {
        return SharedPref.getBooleanPref(Settings.HIDE_NAVIGATION_DIRECT);
    }

    public static boolean hideNavigationSearch() {
        return SharedPref.getBooleanPref(Settings.HIDE_NAVIGATION_SEARCH);
    }

    public static boolean hideNavigationCreate() {
        return SharedPref.getBooleanPref(Settings.HIDE_NAVIGATION_CREATE);
    }

    public static boolean hasLegacyNavigationSettings() {
        return SharedPref.hasKey(Settings.HIDE_NAVIGATION_FEED.key)
                || SharedPref.hasKey(Settings.HIDE_NAVIGATION_REELS.key)
                || SharedPref.hasKey(Settings.HIDE_NAVIGATION_DIRECT.key)
                || SharedPref.hasKey(Settings.HIDE_NAVIGATION_SEARCH.key)
                || SharedPref.hasKey(Settings.HIDE_NAVIGATION_CREATE.key);
    }

    public static String navigationTabs() {
        return SharedPref.getStringPref(Settings.NAVIGATION_TABS);
    }

    public static boolean setNavigationTabs(String value) {
        return SharedPref.setStringPref(Settings.NAVIGATION_TABS.key, value);
    }

    public static boolean removeEmptyBottomSpace() {
        return SharedPref.getBooleanPref(Settings.REMOVE_EMPTY_BOTTOM_SPACE);
    }

    public static boolean commentCopyButton() {
        return SharedPref.getBooleanPref(Settings.COMMENT_COPY_BUTTON) && SettingsStatus.copyCommentButton;
    }

    public static boolean commentSaveMediaButton() {
        return SharedPref.getBooleanPref(Settings.COMMENT_SAVE_MEDIA_BUTTON) && SettingsStatus.saveMediaCommentButton;
    }

    public static boolean commentCopyMediaButton() {
        return SettingsStatus.copyMediaCommentButton && SharedPref.getBooleanPref(Settings.COMMENT_COPY_MEDIA_BUTTON);
    }

    public static String changeLikeAnimation() {
        return SharedPref.getStringPref(Settings.CHANGE_LIKE_ANIMATION);
    }

    public static float customiseStoryRingSize() {
        float size = parseStoryRingSize(SharedPref.getStringPref(Settings.CUSTOMISE_STORY_RING_SIZE));
        return size >= 1 ? size : Float.parseFloat(Settings.CUSTOMISE_STORY_RING_SIZE.defaultValue);
    }

    public static float parseStoryRingSize(String value) {
        if (value == null) return 0;
        try {
            float size = Float.parseFloat(value);
            return Float.isFinite(size) && size >= 1 ? size : 0;
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    public static boolean disableDoubleTapPost() {
        return lockable(Settings.DISABLE_DOUBLE_TAP_LIKE_POST);
    }
    public static boolean disableDoubleTapReel() {
        return lockable(Settings.DISABLE_DOUBLE_TAP_LIKE_REEL);
    }
    public static boolean disableDoubleTapComment() {
        return lockable(Settings.DISABLE_DOUBLE_TAP_LIKE_COMMENT);
    }
    public static boolean disableDoubleTapMessage() {
        return lockable(Settings.DISABLE_DOUBLE_TAP_LIKE_MESSAGE);
    }
    public static boolean moreOptionsOnPost() {
        return SharedPref.getBooleanPref(Settings.ENABLE_MORE_OPTIONS_ON_POST) && SettingsStatus.moreOptionsOnPost;
    }
    public static boolean downloadWithExternalDownloader() {
        return SharedPref.getBooleanPref(Settings.DOWNLOAD_WITH_EXTERNAL_DOWNLOADER) && SettingsStatus.downloadWithExternalDownloader;
    }

    public static String externalDownloaderPackageName() {
        return removeLineBreaks(SharedPref.getStringPref(Settings.EXTERNAL_DOWNLOADER_PACKAGE_NAME));
    }

    public static Set<String> mainFeedActionBarButtons() {
        return availableActionBarButtons(loadAndMigrateActionBarButtons(Settings.ACTION_BAR_MAIN_FEED, true));
    }

    public static Set<String> inboxActionBarButtons() {
        return availableActionBarButtons(SharedPref.getSetPref(Settings.ACTION_BAR_INBOX));
    }

    public static boolean hasCustomActionBarButtons(Set<String> buttons) {
        return buttons.contains(Constants.AB_SETTINGS_ICON)
                || buttons.contains(Constants.AB_SAVED_ICON)
                || (buttons.contains(Constants.AB_GHOST_MODE_ICON) && SettingsStatus.hasGhostModeFeatures());
    }

    private static Set<String> availableActionBarButtons(Set<String> buttons) {
        if (SettingsStatus.customizeNavigationBar || !buttons.contains(Constants.AB_SAVED_ICON)) {
            return buttons;
        }

        // Keep the stored choice without forcing a different header when the navigation patch is absent.
        Set<String> available = new HashSet<>(buttons);
        available.remove(Constants.AB_SAVED_ICON);
        return available;
    }

    public static Set<String> userProfileActionBarButtons() {
        return loadAndMigrateActionBarButtons(Settings.ACTION_BAR_USER_PROFILE, false);
    }

    private static Set<String> loadAndMigrateActionBarButtons(StringSetting setting, boolean home) {
        Set<String> buttons = SharedPref.getSetPref(setting);
        Context context = Utils.getContext();
        var preferences = context == null ? null
                : context.getSharedPreferences(Constants.SHARED_PREF_NAME, Context.MODE_PRIVATE);
        String migratedKey = setting.key + "_visibility_migrated";
        if (preferences != null && preferences.getBoolean(migratedKey, false)) return buttons;

        String createKey = Settings.HIDE_HOME_CREATE_BUTTON.key;
        String notificationsKey = Settings.HIDE_HOME_NOTIFICATIONS_BUTTON.key;
        buttons = new HashSet<>(buttons);
        boolean hideCreate = buttons.remove("HIDE_CREATE");
        if (home && preferences != null) hideCreate |= preferences.getBoolean(createKey, false);
        if (!hideCreate) buttons.add(Constants.AB_CREATE);
        if (home) {
            boolean hideNotifications = buttons.remove("HIDE_NOTIFICATIONS");
            if (preferences != null) hideNotifications |= preferences.getBoolean(notificationsKey, false);
            if (!hideNotifications) buttons.add(Constants.AB_NOTIFICATIONS);
        }
        if (preferences != null) {
            var editor = preferences.edit().putStringSet(setting.key, buttons).putBoolean(migratedKey, true);
            if (home) editor.remove(createKey).remove(notificationsKey);
            editor.apply();
        }
        return buttons;
    }

    public static Set<String> chatActionBarButtons() {
        return SharedPref.getSetPref(Settings.ACTION_BAR_CHAT);
    }

    public static synchronized Set<String> chatActionsWithCallDefaults() {
        Set<String> actions = chatActionBarButtons();
        Context context = Utils.getContext();
        var preferences = context == null ? null
                : context.getSharedPreferences(Constants.SHARED_PREF_NAME, Context.MODE_PRIVATE);
        String initializedKey = "action_bar_chat_call_icons_initialized";
        if (preferences != null && preferences.getBoolean(initializedKey, false)) return actions;

        // Without this marker, an empty call selection could mean either first use or both icons hidden.
        actions = new HashSet<>(actions);
        actions.add(Constants.AB_AUDIO_CALL_ICON);
        actions.add(Constants.AB_VIDEO_CALL_ICON);
        if (preferences != null) {
            preferences.edit().putStringSet(Settings.ACTION_BAR_CHAT.key, actions)
                    .putBoolean(initializedKey, true).apply();
        }
        return actions;
    }

    public static boolean showChatAudioCallButton(boolean available) {
        return available && chatActionsWithCallDefaults().contains(Constants.AB_AUDIO_CALL_ICON);
    }

    public static boolean showChatVideoCallButton(boolean available) {
        return available && chatActionsWithCallDefaults().contains(Constants.AB_VIDEO_CALL_ICON);
    }

    public static Set<String> filterStoryByType() {
        return SharedPref.getSetPref(Settings.FILTER_STORY_BY_TYPE);
    }

    public static Set<String> filterStoryByUserType() {
        return SharedPref.getSetPref(Settings.FILTER_STORY_BY_USER_TYPE);
    }

    public static int parseStoryItemCount(String value, int fallback) {
        try {
            int count = Integer.parseInt(value);
            return count > 0 ? count : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public static int storyItemCount(StringSetting setting) {
        return parseStoryItemCount(SharedPref.getStringPref(setting), Integer.parseInt(setting.defaultValue));
    }

    public static boolean inboxLock() {
        return SharedPref.getBooleanPref(Settings.INBOX_LOCK);
    }

    public static boolean inboxLockNotifications() {
        return SharedPref.getBooleanPref(Settings.INBOX_LOCK_NOTIFICATIONS);
    }

    public static boolean hiddenChats() {
        return SharedPref.getBooleanPref(Settings.HIDDEN_CHATS);
    }

    public static boolean hiddenChatsMute() {
        return SharedPref.getBooleanPref(Settings.HIDDEN_CHATS_MUTE);
    }

}
