/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
*/

package app.morphe.extension.instagram.settings;

import static app.morphe.extension.instagram.utils.IgStr.str;

import java.util.TreeMap;

import app.morphe.extension.instagram.patches.comment.CopyMediaImage;
import app.morphe.extension.instagram.patches.dm.HiddenChats;
import app.morphe.extension.instagram.patches.navigation.NavigationBarPatch;

public class SettingsStatus {
    public static final TreeMap<String, Boolean> PATCH_STATUS_BY_TITLE = new TreeMap<>();

    public static boolean theme = false;
    public static void theme() { theme = true; }
    public static boolean addSettings = false;
    public static void addSettings() { addSettings = true; }

    //Ads section.
    public static boolean disableAds = false;
    public static void disableAds() {
        disableAds = true;
    }

    public static boolean hideSuggestedContent = false;
    public static void hideSuggestedContent() {
        hideSuggestedContent = true;
    }
    public static boolean adsSection() {
        return (disableAds || hideSuggestedContent);
    }

    //Filter content
    public static boolean storyFilters = false;
    public static void storyFilters(){storyFilters = true;}
    public static boolean filterContentSection(){return storyFilters; }

    //Ghost section.
    public static boolean viewStoriesAnonymously = false;
    public static void viewStoriesAnonymously() {
        viewStoriesAnonymously = true;
    }
    public static boolean markStorySeenAfterInteraction = false;
    public static void markStorySeenAfterInteraction() {
        markStorySeenAfterInteraction = true;
    }
    public static boolean pauseReelsWatchHistory = false;
    public static void pauseReelsWatchHistory() {
        pauseReelsWatchHistory = true;
    }
    public static boolean viewLiveAnonymously = false;
    public static void viewLiveAnonymously() {
        viewLiveAnonymously = true;
    }
    public static boolean disableScreenshotDetection = false;
    public static void disableScreenshotDetection() {
        disableScreenshotDetection = true;
    }
    public static boolean disableTypingStatus = false;
    public static void disableTypingStatus() {
        disableTypingStatus = true;
    }
    public static boolean viewDmAnonymously = false;
    public static void viewDmAnonymously() {
        viewDmAnonymously = true;
    }
    public static boolean markAsReadAfterReply = false;
    public static void markAsReadAfterReply() {
        markAsReadAfterReply = true;
    }
    public static boolean saveDeletedMessages = false;
    public static void saveDeletedMessages() {
        saveDeletedMessages = true;
    }
    public static boolean hasGhostModeFeatures() {
        return (viewStoriesAnonymously || pauseReelsWatchHistory || viewLiveAnonymously || disableScreenshotDetection || disableTypingStatus || viewDmAnonymously || markAsReadAfterReply);
    }

    //DM section
    public static boolean disableDisappearingMessagesGesture = false;
    public static void disableDisappearingMessagesGesture() { disableDisappearingMessagesGesture = true; }
    public static boolean unlimitedReplaysOnEphemeralMedia = false;
    public static void unlimitedReplaysOnEphemeralMedia() {unlimitedReplaysOnEphemeralMedia = true;}
    public static boolean markChatAsRead = false;
    public static void markChatAsRead() { markChatAsRead = true; }
    public static boolean inboxLock = false;
    public static void inboxLock() { inboxLock = true; }
    public static boolean hiddenChats = false;
    public static void hiddenChats() {
        hiddenChats = true;
        HiddenChats.init();
    }
    public static boolean sendKeyboardGifs = false;
    public static void sendKeyboardGifs() { sendKeyboardGifs = true; }

    //Story section
    public static boolean customiseStoryTimestamp = false;
    public static void customiseStoryTimestamp() {
        customiseStoryTimestamp = true;
    }
    public static boolean viewStoryMentions = false;
    public static void viewStoryMentions() {
        viewStoryMentions = true;
    }
    public static boolean disableStoryFlipping = false;
    public static void disableStoryFlipping() {
        disableStoryFlipping = true;
    }
    public static boolean disableStorySwipeUpReply = false;
    public static void disableStorySwipeUpReply() {
        disableStorySwipeUpReply = true;
    }
    public static boolean loopStory = false;
    public static void loopStory() {
        loopStory = true;
    }
    public static boolean customiseStoryRingSize = false;
    public static void customiseStoryRingSize() { customiseStoryRingSize = true; }

    public static boolean storySection() {
        return customiseStoryTimestamp || viewStoryMentions
                || disableStoryFlipping || disableStorySwipeUpReply
                || loopStory || customiseStoryRingSize;
    }

    //Links section.
    public static boolean openLinksExternally = false;
    public static void openLinksExternally() {
        openLinksExternally = true;
    }
    public static boolean sanitizeShareLinks = false;
    public static void sanitizeShareLinks() {sanitizeShareLinks = true;}
    public static boolean customSharingDomain = false;
    public static void customSharingDomain() {customSharingDomain = true;}
    public static boolean linksSection() {
        return (openLinksExternally || sanitizeShareLinks || customSharingDomain);
    }

    //Distraction-Free section.
    public static boolean disableStories = false;
    public static void disableStories() {
        disableStories = true;
    }
    public static boolean disableHighlights = false;
    public static void disableHighlights() {
        disableHighlights = true;
    }
    public static boolean disableExplore = false;
    public static void disableExplore() {
        disableExplore = true;
    }
    public static boolean disableComments = false;
    public static void disableComments() {
        disableComments = true;
    }
    public static boolean hideStoriesTray = false;
    public static void hideStoriesTray() {
        hideStoriesTray = true;
    }
    public static boolean hideHiddenRequests = false;
    public static void hideHiddenRequests() {
        hideHiddenRequests = true;
    }
    public static boolean hideNotesTray = false;
    public static void hideNotesTray() {
        hideNotesTray = true;
    }
    public static boolean limitFollowingFeed = false;
    public static void limitFollowingFeed() {
        limitFollowingFeed = true;
    }
    public static boolean hideFeedPosts = false;
    public static void hideFeedPosts() {
        hideFeedPosts = true;
    }
    public static boolean disableFeedAutoRefresh = false;
    public static void disableFeedAutoRefresh() {
        disableFeedAutoRefresh = true;
    }
    public static boolean hideGroupCreationOnSharesheet = false;
    public static void hideGroupCreationOnSharesheet() {
        hideGroupCreationOnSharesheet = true;
    }
    public static boolean disableReelsScrolling = false;
    public static void disableReelsScrolling() {
        disableReelsScrolling = true;
    }
    public static boolean disableSwipeToCreate = false;
    public static void disableSwipeToCreate() {
        disableSwipeToCreate = true;
    }
    public static boolean focusLock = false;
    public static void focusLock() {
        focusLock = true;
    }
    public static boolean disableVideoAutoplay = false;
    public static void disableVideoAutoplay() { disableVideoAutoplay = true;
    }
    public static boolean disableDoubleTapLike = false;
    public static void disableDoubleTapLike() {
        disableDoubleTapLike = true;
    }

    public static boolean hideFollowButton = false;
    public static void hideFollowButton() {
        hideFollowButton = true;
    }

    public static boolean disableDiscoverPeople = false;
    public static void disableDiscoverPeople() {
        disableDiscoverPeople = true;
    }
    public static boolean hideLikes = false;
    public static void hideLikes() {
        hideLikes = true;
    }
    public static boolean hideShareButton = false;
    public static void hideShareButton() {
        hideShareButton = true;
    }
    public static boolean hideSaveButtons = false;
    public static void hideSaveButtons() {
        hideSaveButtons = true;
    }
    public static boolean hideReshareButton = false;
    public static void hideReshareButton() {
        hideReshareButton = true;
    }

    public static boolean changeLikeAnimation = false;
    public static void changeLikeAnimation() { changeLikeAnimation = true; }
    public static boolean changeAppIcon = false;
    public static void changeAppIcon() { changeAppIcon = true; }
    public static boolean followBackIndicator = false;
    public static void followBackIndicator() { followBackIndicator = true; }
    public static boolean followListNonFollowerBadge = false;
    public static void followListNonFollowerBadge() { followListNonFollowerBadge = true; }
    public static boolean followListDiffTabs = false;
    public static void followListDiffTabs() { followListDiffTabs = true; }
    public static boolean openReelsOnFollowing = false;
    public static void openReelsOnFollowing() { openReelsOnFollowing = true; }
    public static boolean resumeReelsAfterScrolling = false;
    public static void resumeReelsAfterScrolling() { resumeReelsAfterScrolling = true; }
    public static boolean hideReelsCommentBar = false;
    public static void hideReelsCommentBar() {
        hideReelsCommentBar = true;
    }
    public static boolean improveImageViewing = false;
    public static void improveImageViewing() {
        improveImageViewing = true;
    }
    public static boolean copyCommentButton = false;
    public static void copyCommentButton() {
        copyCommentButton = true;
    }
    public static boolean copyMediaCommentButton = false;
    public static void copyMediaCommentButton() {
        copyMediaCommentButton = true;
        CopyMediaImage.cleanupOnStartup();
    }
    public static boolean saveMediaCommentButton = false;
    public static void saveMediaCommentButton() {
        saveMediaCommentButton = true;
    }
    public static boolean removeEmptyBottomSpace = false;
    public static void removeEmptyBottomSpace() {
        removeEmptyBottomSpace = true;
    }
    public static boolean moreOptionsOnPost = false;
    public static void moreOptionsOnPost() { moreOptionsOnPost = true; }
    public static boolean moreOptionsOnProfile = false;
    public static void moreOptionsOnProfile() { moreOptionsOnProfile = true; }
    public static boolean profileSection() {
        return followBackIndicator || followListNonFollowerBadge || followListDiffTabs;
    }
    public static boolean postsSection() {
        return moreOptionsOnPost || improveImageViewing || copyCommentButton
                || copyMediaCommentButton || saveMediaCommentButton;
    }
    public static boolean reelsSection() {
        return openReelsOnFollowing || resumeReelsAfterScrolling || hideReelsCommentBar;
    }

    //Font section.
    public static boolean customFont = false;
    public static void customFont() { customFont = true; }
    public static boolean customEmojiFont = false;
    public static void customEmojiFont() { customEmojiFont = true; }

    //Download section.
    public static boolean downloadMedia = false;
    public static void downloadMedia() {downloadMedia = true;}
    public static boolean feedDownloadButton = false;
    public static void feedDownloadButton() {feedDownloadButton = true;}
    public static boolean reelDownloadButton = false;
    public static void reelDownloadButton() {reelDownloadButton = true;}
    public static boolean storyDownloadButton = false;
    public static void storyDownloadButton() {storyDownloadButton = true;}
    public static boolean downloadVoiceMessage = false;
    public static void downloadVoiceMessage() { downloadVoiceMessage = true; }
    public static boolean downloadWithExternalDownloader = false;
    public static void downloadWithExternalDownloader() { downloadWithExternalDownloader = true; }

    //Instants Section
    public static boolean instantsDownload = false;
    public static void instantsDownload() {
        instantsDownload = true;
    }

    //Navigation Section
    public static boolean customizeNavigationBar = false;
    public static void customizeNavigationBar() {
        // Registering the callback during navigation patch initialization avoids an extra Instagram startup hook.
        if (!customizeNavigationBar) NavigationBarPatch.registerStartupFeed();
        customizeNavigationBar = true;
    }

    // Developer section.
    public static boolean enableDeveloperOptions = false;
    public static void enableDeveloperOptions() {
        enableDeveloperOptions = true;
    }
    public static boolean recommendedFlags = false;
    public static void recommendedFlags() {recommendedFlags = true;}

    private static void loadPatchStatusMap() {
        PATCH_STATUS_BY_TITLE.put(str("piko_patch_theme"), SettingsStatus.theme);
        PATCH_STATUS_BY_TITLE.put(str("piko_patch_settings"), SettingsStatus.addSettings);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_reels_scrolling"), SettingsStatus.disableReelsScrolling);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_ads"), SettingsStatus.disableAds);
        PATCH_STATUS_BY_TITLE.put(str("piko_hide_suggested_content"), SettingsStatus.hideSuggestedContent);

        PATCH_STATUS_BY_TITLE.put(str("piko_category_hide_navigation_buttons"), SettingsStatus.customizeNavigationBar);

        PATCH_STATUS_BY_TITLE.put(str("piko_category_downloads"), SettingsStatus.downloadMedia);
        PATCH_STATUS_BY_TITLE.put(str("piko_download_voice_media"), SettingsStatus.downloadVoiceMessage);
        PATCH_STATUS_BY_TITLE.put(str("piko_download_with_external_downloader"), SettingsStatus.downloadWithExternalDownloader);
        PATCH_STATUS_BY_TITLE.put(str("piko_more_profile_options"), SettingsStatus.moreOptionsOnProfile);
        PATCH_STATUS_BY_TITLE.put(str("piko_enable_more_options_on_post"), SettingsStatus.moreOptionsOnPost);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_video_autoplay"), SettingsStatus.disableVideoAutoplay);
        PATCH_STATUS_BY_TITLE.put(str("piko_remove_empty_bottom_space"), SettingsStatus.removeEmptyBottomSpace);
        PATCH_STATUS_BY_TITLE.put(str("piko_save_media_comment"), SettingsStatus.saveMediaCommentButton);
        PATCH_STATUS_BY_TITLE.put(str("piko_copy_media_comment"), SettingsStatus.copyMediaCommentButton);
        PATCH_STATUS_BY_TITLE.put(str("piko_copy_comment"), SettingsStatus.copyCommentButton);
        PATCH_STATUS_BY_TITLE.put(str("piko_hide_reshare_button"), SettingsStatus.hideReshareButton);
        PATCH_STATUS_BY_TITLE.put(str("piko_hide_save_buttons"), SettingsStatus.hideSaveButtons);
        PATCH_STATUS_BY_TITLE.put(str("piko_hide_likes"), SettingsStatus.hideLikes);
        PATCH_STATUS_BY_TITLE.put(str("piko_hide_share_button"), SettingsStatus.hideShareButton);
        PATCH_STATUS_BY_TITLE.put(str("piko_improve_image_viewing"), SettingsStatus.improveImageViewing);
        PATCH_STATUS_BY_TITLE.put(str("piko_open_reels_on_following"), SettingsStatus.openReelsOnFollowing);
        PATCH_STATUS_BY_TITLE.put(str("piko_resume_reels_after_scrolling"), SettingsStatus.resumeReelsAfterScrolling);
        PATCH_STATUS_BY_TITLE.put(str("piko_hide_reels_comment_bar"), SettingsStatus.hideReelsCommentBar);
        PATCH_STATUS_BY_TITLE.put(str("piko_unlimited_replays"), SettingsStatus.unlimitedReplaysOnEphemeralMedia);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_disappearing_messages_gesture"), SettingsStatus.disableDisappearingMessagesGesture);
        PATCH_STATUS_BY_TITLE.put(str("piko_send_keyboard_gifs"), SettingsStatus.sendKeyboardGifs);

        PATCH_STATUS_BY_TITLE.put(str("piko_customise_story_timestamp"), SettingsStatus.customiseStoryTimestamp);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_story_flipping"), SettingsStatus.disableStoryFlipping);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_story_swipe_up_reply"), SettingsStatus.disableStorySwipeUpReply);
        PATCH_STATUS_BY_TITLE.put(str("piko_loop_story"), SettingsStatus.loopStory);
        PATCH_STATUS_BY_TITLE.put(str("piko_view_story_mentions"), SettingsStatus.viewStoryMentions);
        PATCH_STATUS_BY_TITLE.put(str("piko_follow_back_indicator"), SettingsStatus.followBackIndicator);
        PATCH_STATUS_BY_TITLE.put(str("piko_follow_diff_tabs"), SettingsStatus.followListDiffTabs);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_discover_people"), SettingsStatus.disableDiscoverPeople);
        PATCH_STATUS_BY_TITLE.put(str("piko_customise_story_ring_size"), SettingsStatus.customiseStoryRingSize);

        PATCH_STATUS_BY_TITLE.put(str("piko_app_icon"), SettingsStatus.changeAppIcon);
        PATCH_STATUS_BY_TITLE.put(str("piko_change_like_animation"), SettingsStatus.changeLikeAnimation);
        PATCH_STATUS_BY_TITLE.put(str("piko_inbox_lock"), SettingsStatus.inboxLock);
        PATCH_STATUS_BY_TITLE.put(str("piko_hidden_chats"), SettingsStatus.hiddenChats);

        PATCH_STATUS_BY_TITLE.put(str("piko_disable_double_tap_to_like"), SettingsStatus.disableDoubleTapLike);
        PATCH_STATUS_BY_TITLE.put(str("piko_hide_group_creation_button_on_sharesheet"), SettingsStatus.hideGroupCreationOnSharesheet);
        PATCH_STATUS_BY_TITLE.put(str("piko_hide_follow_button"), SettingsStatus.hideFollowButton);
        PATCH_STATUS_BY_TITLE.put(str("piko_limit_following_feed"), SettingsStatus.limitFollowingFeed);
        PATCH_STATUS_BY_TITLE.put(str("piko_hide_feed_posts"), SettingsStatus.hideFeedPosts);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_feed_auto_refresh"), SettingsStatus.disableFeedAutoRefresh);
        PATCH_STATUS_BY_TITLE.put(str("piko_hide_notes_tray"), SettingsStatus.hideNotesTray);
        PATCH_STATUS_BY_TITLE.put(str("piko_hide_stories_tray"), SettingsStatus.hideStoriesTray);
        PATCH_STATUS_BY_TITLE.put(str("piko_hide_hidden_requests"), SettingsStatus.hideHiddenRequests);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_comments"), SettingsStatus.disableComments);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_explore"), SettingsStatus.disableExplore);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_highlights"), SettingsStatus.disableHighlights);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_stories"), SettingsStatus.disableStories);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_swipe_to_create"), SettingsStatus.disableSwipeToCreate);
        PATCH_STATUS_BY_TITLE.put(str("piko_focus_lock"), SettingsStatus.focusLock);

        PATCH_STATUS_BY_TITLE.put(str("piko_view_dm_anonymously"), SettingsStatus.viewDmAnonymously);
        PATCH_STATUS_BY_TITLE.put(str("piko_mark_as_read_after_reply"), SettingsStatus.markAsReadAfterReply);
        PATCH_STATUS_BY_TITLE.put(str("piko_save_deleted_messages"), SettingsStatus.saveDeletedMessages);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_screenshot_detection"), SettingsStatus.disableScreenshotDetection);
        PATCH_STATUS_BY_TITLE.put(str("piko_disable_typing_status"), SettingsStatus.disableTypingStatus);
        PATCH_STATUS_BY_TITLE.put(str("piko_view_live_anonymously"), SettingsStatus.viewLiveAnonymously);
        PATCH_STATUS_BY_TITLE.put(str("piko_view_stories_anonymously"), SettingsStatus.viewStoriesAnonymously);
        PATCH_STATUS_BY_TITLE.put(str("piko_mark_story_seen_after_interaction"), SettingsStatus.markStorySeenAfterInteraction);
        PATCH_STATUS_BY_TITLE.put(str("piko_pause_reels_watch_history"), SettingsStatus.pauseReelsWatchHistory);
        PATCH_STATUS_BY_TITLE.put(str("piko_instants_title"), SettingsStatus.instantsDownload);

        PATCH_STATUS_BY_TITLE.put(str("piko_sanitize_share_links"), SettingsStatus.sanitizeShareLinks);
        PATCH_STATUS_BY_TITLE.put(str("piko_custom_sharing_domain"), SettingsStatus.customSharingDomain);
        PATCH_STATUS_BY_TITLE.put(str("piko_open_links_externally"), SettingsStatus.openLinksExternally);
        PATCH_STATUS_BY_TITLE.put(str("piko_enable_dev_options"), SettingsStatus.enableDeveloperOptions);

        PATCH_STATUS_BY_TITLE.put(str("piko_enable_mark_chat_as_read"), SettingsStatus.markChatAsRead);
        PATCH_STATUS_BY_TITLE.put(str("piko_category_filter_content"), SettingsStatus.storyFilters);
        PATCH_STATUS_BY_TITLE.put(str("piko_category_rec_flags"), SettingsStatus.recommendedFlags);
        PATCH_STATUS_BY_TITLE.put(str("piko_custom_font"), SettingsStatus.customFont);
        PATCH_STATUS_BY_TITLE.put(str("piko_emoji_font"), SettingsStatus.customEmojiFont);

    }

    public static void load() {
        loadPatchStatusMap();
    }
}
