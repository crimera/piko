/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
*/

package app.morphe.extension.instagram.settings;

import android.content.Context;

import app.morphe.extension.instagram.patches.comment.CopyMediaImage;
import app.morphe.extension.instagram.patches.customise.appicon.AppIcons;
import app.morphe.extension.instagram.patches.dm.HiddenChats;
import app.morphe.extension.instagram.patches.navigation.NavigationBarPatch;
import app.morphe.extension.instagram.theme.MaterialYouTheme;
import java.util.TreeMap;
import static app.morphe.extension.instagram.utils.IgStr.str;

public class SettingsStatus {
    public static TreeMap<String,Boolean> FLAGS = new TreeMap();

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
    public static boolean ghostSection() {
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
    public static boolean dmSection(){ return markChatAsRead || unlimitedReplaysOnEphemeralMedia || saveDeletedMessages || inboxLock || hiddenChats || disableDisappearingMessagesGesture || sendKeyboardGifs ;}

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
    public static boolean hideStoryFollowButton = false;
    public static void hideStoryFollowButton() {
        hideStoryFollowButton = true;
    }
    public static boolean storySection() {
        return (customiseStoryTimestamp || viewStoryMentions || disableStoryFlipping || disableStorySwipeUpReply || loopStory || customiseStoryRingSize || hideStoryFollowButton);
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
    public static boolean hideReelsFollowButton = false;
    public static void hideReelsFollowButton() {
        hideReelsFollowButton = true;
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
    public static boolean distractionFreeSection() {
        return (hideReelsFollowButton || disableDoubleTapLike || hideHiddenRequests || hideNotesTray || disableHighlights || disableStories || disableExplore || disableComments || hideStoriesTray || limitFollowingFeed || hideFeedPosts || disableVideoAutoplay || disableDiscoverPeople || recommendedFlags || hideGroupCreationOnSharesheet || hideReshareButton || hideSaveButtons || hideLikes || hideShareButton || disableReelsScrolling || disableSwipeToCreate || focusLock);
    }

    public static boolean changeLikeAnimation = false;
    public static void changeLikeAnimation() { changeLikeAnimation = true; }
    public static boolean changeAppIcon = false;
    public static void changeAppIcon() { changeAppIcon = true; }
    public static boolean canChangeAppIcon(Context context) {
        return changeAppIcon && AppIcons.isSupported(context);
    }
    public static boolean followBackIndicator = false;
    public static void followBackIndicator() { followBackIndicator = true; }
    public static boolean followListNonFollowerBadge = false;
    public static void followListNonFollowerBadge() { followListNonFollowerBadge = true; }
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
    public static boolean appearanceSection(Context context) {
        return changeLikeAnimation || removeEmptyBottomSpace || fontSection()
                || MaterialYouTheme.isAmoledAvailable() || MaterialYouTheme.isMaterialYouAvailable()
                || canChangeAppIcon(context);
    }
    public static boolean profileSection() {
        return followBackIndicator || followListNonFollowerBadge;
    }
    public static boolean postsSection() {
        return moreOptionsOnPost || improveImageViewing || copyCommentButton
                || copyMediaCommentButton || saveMediaCommentButton;
    }

    //Font section.
    public static boolean customFont = false;
    public static void customFont() { customFont = true; }
    public static boolean customEmojiFont = false;
    public static void customEmojiFont() { customEmojiFont = true; }
    public static boolean fontSection(){ return customFont || customEmojiFont; }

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
    public static boolean downloadSection() {
        return downloadMedia || saveMediaCommentButton || downloadVoiceMessage || downloadWithExternalDownloader;
    }

    //Instants Section
    public static boolean instantsDownload = false;
    public static void instantsDownload() {
        instantsDownload = true;
    }

    //Navigation Section
    public static boolean hideNavigationButtons = false;
    public static void hideNavigationButtons() {
        // Registering the callback during navigation patch initialization avoids an extra Instagram startup hook.
        if (!hideNavigationButtons) NavigationBarPatch.registerStartupFeed();
        hideNavigationButtons = true;
    }
    public static boolean navigationSavedShortcut = false;
    public static void navigationSavedShortcut() {
        navigationSavedShortcut = true;
    }

    // Developer section.
    public static boolean enableDeveloperOptions = false;
    public static void enableDeveloperOptions() {
        enableDeveloperOptions = true;
    }
    public static boolean recommendedFlags = false;
    public static void recommendedFlags() {recommendedFlags = true;}
    public static boolean developerOptionsSection() {
        return (enableDeveloperOptions || recommendedFlags);
    }



        public static void loadStatusMap(){
        FLAGS.put(str("piko_patch_theme"), SettingsStatus.theme);
        FLAGS.put(str("piko_patch_settings"), SettingsStatus.addSettings);
        FLAGS.put(str("piko_disable_reels_scrolling"), SettingsStatus.disableReelsScrolling);
        FLAGS.put(str("piko_disable_ads"),SettingsStatus.disableAds);
        FLAGS.put(str("piko_hide_suggested_content"),SettingsStatus.hideSuggestedContent);

        FLAGS.put(str("piko_category_hide_navigation_buttons"),SettingsStatus.hideNavigationButtons);
        FLAGS.put(str("piko_navigation_saved_shortcut"), SettingsStatus.navigationSavedShortcut);

        FLAGS.put(str("piko_category_downloads"),SettingsStatus.downloadMedia);
        FLAGS.put(str("piko_download_voice_media"),SettingsStatus.downloadVoiceMessage);
        FLAGS.put(str("piko_download_with_external_downloader"),SettingsStatus.downloadWithExternalDownloader);
        FLAGS.put(str("piko_more_profile_options"),SettingsStatus.moreOptionsOnProfile);
        FLAGS.put(str("piko_enable_more_options_on_post"),SettingsStatus.moreOptionsOnPost);
        FLAGS.put(str("piko_disable_video_autoplay"),SettingsStatus.disableVideoAutoplay);
        FLAGS.put(str("piko_remove_empty_bottom_space"),SettingsStatus.removeEmptyBottomSpace);
        FLAGS.put(str("piko_save_media_comment"),SettingsStatus.saveMediaCommentButton);
        FLAGS.put(str("piko_copy_media_comment"), SettingsStatus.copyMediaCommentButton);
        FLAGS.put(str("piko_copy_comment"),SettingsStatus.copyCommentButton);
        FLAGS.put(str("piko_hide_reshare_button"),SettingsStatus.hideReshareButton);
        FLAGS.put(str("piko_hide_save_buttons"), SettingsStatus.hideSaveButtons);
        FLAGS.put(str("piko_hide_likes"), SettingsStatus.hideLikes);
        FLAGS.put(str("piko_hide_share_button"), SettingsStatus.hideShareButton);
        FLAGS.put(str("piko_improve_image_viewing"),SettingsStatus.improveImageViewing);
        FLAGS.put(str("piko_resume_reels_after_scrolling"), SettingsStatus.resumeReelsAfterScrolling);
        FLAGS.put(str("piko_hide_reels_comment_bar"), SettingsStatus.hideReelsCommentBar);
        FLAGS.put(str("piko_unlimited_replays"),SettingsStatus.unlimitedReplaysOnEphemeralMedia);
        FLAGS.put(str("piko_disable_disappearing_messages_gesture"), SettingsStatus.disableDisappearingMessagesGesture);
        FLAGS.put(str("piko_send_keyboard_gifs"), SettingsStatus.sendKeyboardGifs);

        FLAGS.put(str("piko_customise_story_timestamp"),SettingsStatus.customiseStoryTimestamp);
        FLAGS.put(str("piko_disable_story_flipping"),SettingsStatus.disableStoryFlipping);
        FLAGS.put(str("piko_disable_story_swipe_up_reply"), SettingsStatus.disableStorySwipeUpReply);
        FLAGS.put(str("piko_loop_story"),SettingsStatus.loopStory);
        FLAGS.put(str("piko_hide_story_follow_button"),SettingsStatus.hideStoryFollowButton);
        FLAGS.put(str("piko_view_story_mentions"),SettingsStatus.viewStoryMentions);
        FLAGS.put(str("piko_follow_back_indicator"),SettingsStatus.followBackIndicator);
        FLAGS.put(str("piko_disable_discover_people"),SettingsStatus.disableDiscoverPeople);
        FLAGS.put(str("piko_customise_story_ring_size"),SettingsStatus.customiseStoryRingSize);

        FLAGS.put(str("piko_app_icon"), SettingsStatus.changeAppIcon);
        FLAGS.put(str("piko_change_like_animation"),SettingsStatus.changeLikeAnimation);
        FLAGS.put(str("piko_inbox_lock"),SettingsStatus.inboxLock);
        FLAGS.put(str("piko_hidden_chats"),SettingsStatus.hiddenChats);

        FLAGS.put(str("piko_disable_double_tap_to_like"),SettingsStatus.disableDoubleTapLike);
        FLAGS.put(str("piko_hide_group_creation_button_on_sharesheet"),SettingsStatus.hideGroupCreationOnSharesheet);
        FLAGS.put(str("piko_hide_reels_follow_button"),SettingsStatus.hideReelsFollowButton);
        FLAGS.put(str("piko_limit_following_feed"),SettingsStatus.limitFollowingFeed);
        FLAGS.put(str("piko_hide_feed_posts"),SettingsStatus.hideFeedPosts);
        FLAGS.put(str("piko_hide_notes_tray"),SettingsStatus.hideNotesTray);
        FLAGS.put(str("piko_hide_stories_tray"),SettingsStatus.hideStoriesTray);
        FLAGS.put(str("piko_hide_hidden_requests"),SettingsStatus.hideHiddenRequests);
        FLAGS.put(str("piko_disable_comments"),SettingsStatus.disableComments);
        FLAGS.put(str("piko_disable_explore"),SettingsStatus.disableExplore);
        FLAGS.put(str("piko_disable_highlights"),SettingsStatus.disableHighlights);
        FLAGS.put(str("piko_disable_stories"),SettingsStatus.disableStories);
        FLAGS.put(str("piko_disable_swipe_to_create"), SettingsStatus.disableSwipeToCreate);
        FLAGS.put(str("piko_focus_lock"), SettingsStatus.focusLock);

        FLAGS.put(str("piko_view_dm_anonymously"),SettingsStatus.viewDmAnonymously);
        FLAGS.put(str("piko_mark_as_read_after_reply"), SettingsStatus.markAsReadAfterReply);
        FLAGS.put(str("piko_save_deleted_messages"),SettingsStatus.saveDeletedMessages);
        FLAGS.put(str("piko_disable_screenshot_detection"),SettingsStatus.disableScreenshotDetection);
        FLAGS.put(str("piko_disable_typing_status"),SettingsStatus.disableTypingStatus);
        FLAGS.put(str("piko_view_live_anonymously"),SettingsStatus.viewLiveAnonymously);
        FLAGS.put(str("piko_view_stories_anonymously"),SettingsStatus.viewStoriesAnonymously);
        FLAGS.put(str("piko_pause_reels_watch_history"), SettingsStatus.pauseReelsWatchHistory);
        FLAGS.put(str("piko_instants_title"),SettingsStatus.instantsDownload);

        FLAGS.put(str("piko_sanitize_share_links"),SettingsStatus.sanitizeShareLinks);
        FLAGS.put(str("piko_custom_sharing_domain"),SettingsStatus.customSharingDomain);
        FLAGS.put(str("piko_open_links_externally"),SettingsStatus.openLinksExternally);
        FLAGS.put(str("piko_enable_dev_options"),SettingsStatus.enableDeveloperOptions);

        FLAGS.put(str("piko_enable_mark_chat_as_read"),SettingsStatus.markChatAsRead);
        FLAGS.put(str("piko_category_filter_content"),SettingsStatus.storyFilters);
        FLAGS.put(str("piko_category_rec_flags"),SettingsStatus.recommendedFlags);
        FLAGS.put(str("piko_custom_font"),SettingsStatus.customFont);
        FLAGS.put(str("piko_emoji_font"),SettingsStatus.customEmojiFont);

    }

    public static void load() {
        loadStatusMap();
    }
}
