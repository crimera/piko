/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference;

import static app.morphe.extension.instagram.utils.IgStr.str;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.os.Looper;
import android.preference.MultiSelectListPreference;
import android.preference.Preference;
import android.preference.PreferenceActivity;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.patches.focusLock.FocusLock;
import app.morphe.extension.instagram.patches.story.StoryButton;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsRestart;
import app.morphe.extension.instagram.settings.SettingsSearchIndex;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class SettingsScreenTest {
    public static class Host extends PreferenceActivity {}

    private Host host;

    @Before
    public void setUp() {
        host = Robolectric.buildActivity(Host.class).create().get();
        Utils.setContext(host.getApplicationContext());
        resetStore();
        host.getPreferenceManager().setSharedPreferencesName(Constants.PIKO_SETTINGS);
    }

    @After
    public void tearDown() {
        setOptionalPatches(false);
        resetStore();
    }

    private static void resetStore() {
        ReflectionHelpers.setField(ReflectionHelpers.getStaticField(SharedPref.class, "INSTANCE"), "sp", null);
    }

    private static void setOptionalPatches(boolean installed) {
        SettingsStatus.disableAds = installed;
        SettingsStatus.storyFilters = installed;
        SettingsStatus.disableExplore = installed;
        SettingsStatus.hideFollowButton = installed;
        SettingsStatus.disableFeedAutoRefresh = installed;
        SettingsStatus.disableTypingStatus = installed;
        SettingsStatus.viewStoriesAnonymously = installed;
        SettingsStatus.markStorySeenAfterInteraction = installed;
        SettingsStatus.pauseReelsWatchHistory = installed;
        SettingsStatus.viewLiveAnonymously = installed;
        SettingsStatus.disableScreenshotDetection = installed;
        SettingsStatus.viewDmAnonymously = installed;
        SettingsStatus.markAsReadAfterReply = installed;
        SettingsStatus.hiddenChats = installed;
        SettingsStatus.followBackIndicator = installed;
        SettingsStatus.moreOptionsOnPost = installed;
        SettingsStatus.openReelsOnFollowing = installed;
        SettingsStatus.disableSpeedLock = installed;
        SettingsStatus.hideReelsCommentBar = installed;
        SettingsStatus.loopStory = installed;
        SettingsStatus.instantsDownload = installed;
        SettingsStatus.openLinksExternally = installed;
        SettingsStatus.downloadVoiceMessage = installed;
        SettingsStatus.customFont = installed;
        SettingsStatus.customizeNavigationBar = installed;
        SettingsStatus.enableDeveloperOptions = installed;
    }

    private PreferenceScreen open(String key) {
        PreferenceScreen screen = host.getPreferenceManager().createPreferenceScreen(host);
        new ScreenBuilder(host, screen, new PreferenceHelper(host)).buildFragment(key);
        return screen;
    }

    @Test
    public void homeListsInstalledCategoriesOnceInDisplayOrder() {
        setOptionalPatches(true);
        assertHome(Constants.PIKO_FRAGMENT_ADS, Constants.PIKO_FRAGMENT_FILTER_CONTENT,
                Constants.PIKO_FRAGMENT_DISTRACTION_FREE, Constants.PIKO_FRAGMENT_GHOST,
                Constants.PIKO_FRAGMENT_DM, Constants.PIKO_FRAGMENT_PROFILE, Constants.PIKO_FRAGMENT_POSTS,
                Constants.PIKO_FRAGMENT_REELS, Constants.PIKO_FRAGMENT_STORY, Constants.PIKO_FRAGMENT_INSTANTS,
                Constants.PIKO_FRAGMENT_LINKS, Constants.PIKO_FRAGMENT_DOWNLOAD_MEDIA,
                Constants.PIKO_FRAGMENT_APPEARANCE, Constants.PIKO_FRAGMENT_ACTION_BAR,
                Constants.PIKO_FRAGMENT_NAV_BTNS, Constants.PIKO_FRAGMENT_DEV_OPTIONS, Constants.PIKO_FRAGMENT_ABOUT);

        setOptionalPatches(false);
        assertHome(Constants.PIKO_FRAGMENT_ACTION_BAR, Constants.PIKO_FRAGMENT_ABOUT);
    }

    private void assertHome(String... keys) {
        PreferenceScreen home = open(Constants.PIKO_FRAGMENT_SETTINGS);
        List<String> actual = new ArrayList<>();
        for (int i = 0; i < home.getPreferenceCount(); i++) {
            actual.add(home.getPreference(i).getKey());
        }
        assertEquals(Arrays.asList(keys), actual);
    }

    private MultiSelectListPreference openFollowButtonPicker() {
        PreferenceScreen screen = open(Constants.PIKO_FRAGMENT_DISTRACTION_FREE);
        return (MultiSelectListPreference) screen.findPreference(Settings.HIDE_FOLLOW_BUTTON_SURFACES.key);
    }

    private static void confirmSelection(MultiSelectListPreference picker, Set<String> selection) {
        assertTrue(picker.getOnPreferenceChangeListener().onPreferenceChange(picker, selection));
        picker.setValues(selection);
    }

    @Test
    public void followButtonLocationsPreserveSeparateLegacyChoicesUntilSaved() {
        SettingsStatus.hideFollowButton();
        assertTrue(Pref.showFeedFollowButton(true));
        assertTrue(Pref.showReelsFollowButton(true));
        assertEquals(2, Pref.storyFollowButtonState(2));

        SharedPref.setBooleanPref("hide_story_follow_button", true);
        assertEquals(0, Pref.storyFollowButtonState(2));
        assertTrue(Pref.showReelsFollowButton(true));

        SharedPref.setBooleanPref("hide_reels_follow_button", true);
        assertFalse(Pref.showReelsFollowButton(true));
        assertTrue(Pref.showFeedFollowButton(true));

        MultiSelectListPreference picker = openFollowButtonPicker();
        assertEquals(Set.of("stories", "reels"), picker.getValues());

        confirmSelection(picker, Set.of());
        assertTrue(openFollowButtonPicker().getValues().isEmpty());
        assertTrue(Pref.showReelsFollowButton(true));
        assertEquals(2, Pref.storyFollowButtonState(2));

        assertFalse(Pref.showReelsFollowButton(false));
        assertFalse(Pref.showFeedFollowButton(false));
        assertEquals(0, Pref.storyFollowButtonState(0));
    }

    @Test
    public void followButtonHasOnePickerAndOnlyHidesSelectedLocations() {
        SettingsStatus.hideFollowButton();
        String category = Constants.PIKO_FRAGMENT_DISTRACTION_FREE;
        assertHome(category, Constants.PIKO_FRAGMENT_ACTION_BAR, Constants.PIKO_FRAGMENT_ABOUT);

        MultiSelectListPreference picker = openFollowButtonPicker();
        assertEquals(str("piko_hide_follow_button"), picker.getTitle());

        SettingsSearchIndex index = SettingsSearchIndex.create(open(Constants.PIKO_FRAGMENT_SETTINGS), this::open);
        long matches = index.search(picker.getTitle().toString()).stream()
                .filter(result -> picker.getKey().equals(result.preferenceKey))
                .filter(result -> category.equals(result.fragmentName))
                .count();
        assertEquals(1, matches);

        confirmSelection(picker, Set.of("posts", "stories"));
        assertFalse(Pref.showFeedFollowButton(true));
        assertTrue(Pref.showReelsFollowButton(true));
        assertEquals(0, Pref.storyFollowButtonState(1));

        SettingsStatus.hideFollowButton = false;
        assertNull(openFollowButtonPicker());
        assertTrue(Pref.showFeedFollowButton(true));
        assertEquals(1, Pref.storyFollowButtonState(1));
    }

    @Test
    public void lockingReelsKeepsItsSavedChoiceWhileOtherFollowButtonsCanChange() {
        SettingsStatus.hideFollowButton();
        SharedPref.setBooleanPref(FocusLock.SELECTION_PREFIX + "hide_reels_follow_button", true);

        for (boolean reelsSelected : new boolean[]{false, true}) {
            Set<String> beforeLock = reelsSelected ? Set.of("reels") : Set.of();
            SharedPref.setSetPref(Settings.HIDE_FOLLOW_BUTTON_SURFACES.key, beforeLock);

            assertTrue(FocusLock.lock());
            assertTrue(FocusLock.isActive());
            assertFalse(Pref.showReelsFollowButton(true));
            assertTrue(Pref.showFeedFollowButton(true));
            assertEquals(1, Pref.storyFollowButtonState(1));

            PreferenceScreen screen = open(Constants.PIKO_FRAGMENT_DISTRACTION_FREE);
            MultiSelectListPreference picker = (MultiSelectListPreference) screen.getPreference(0);
            assertEquals(List.of("posts", "stories"), Arrays.asList(picker.getEntryValues()));

            screen.onItemClick(null, null, 0, 0);
            AlertDialog dialog = (AlertDialog) picker.getDialog();
            dialog.getListView().performItemClick(null, 0, 0);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            shadowOf(Looper.getMainLooper()).idle();

            assertFalse(Pref.showFeedFollowButton(true));
            assertFalse(Pref.showReelsFollowButton(true));

            Pref.setFocusLockUntil("0");
            assertEquals(!reelsSelected, Pref.showReelsFollowButton(true));
        }
    }

    @Test
    public void feedAutoRefreshSwitchWorksIndependentlyAndOnlyWhenPatched() {
        String key = Settings.DISABLE_FEED_AUTO_REFRESH.key;
        String title = str("piko_disable_feed_auto_refresh");
        String category = Constants.PIKO_FRAGMENT_DISTRACTION_FREE;
        SettingsStatus.disableFeedAutoRefresh();
        assertNotNull(open(Constants.PIKO_FRAGMENT_SETTINGS).findPreference(category));
        PreferenceScreen screen = open(category);
        SwitchPreference toggle = (SwitchPreference) screen.findPreference(key);
        assertNotNull(toggle);
        assertEquals(title, toggle.getTitle());
        assertFalse(toggle.isChecked());
        assertFalse(Pref.disableFeedAutoRefresh());
        assertTrue(SettingsSearchIndex.create(open(Constants.PIKO_FRAGMENT_SETTINGS), this::open)
                .search(title).stream().anyMatch(result -> key.equals(result.preferenceKey)
                        && category.equals(result.fragmentName)));

        screen.onItemClick(null, null, 0, 0);
        assertTrue(Pref.disableFeedAutoRefresh());
        assertTrue(((SwitchPreference) open(category).findPreference(key)).isChecked());
        SettingsStatus.disableFeedAutoRefresh = false;
        assertFalse(Pref.disableFeedAutoRefresh());
        assertNull(open(category).findPreference(key));
        assertTrue(SettingsSearchIndex.create(open(Constants.PIKO_FRAGMENT_SETTINGS), this::open)
                .search(title).stream().noneMatch(result -> key.equals(result.preferenceKey)));

        SettingsStatus.disableFeedAutoRefresh();
        assertTrue(Pref.disableFeedAutoRefresh());
        open(category).onItemClick(null, null, 0, 0);
        assertFalse(Pref.disableFeedAutoRefresh());
    }

    @Test
    public void storyMenuFollowsThePostOptionsSwitchWithoutDownloadOrMentionPatches() {
        String label = str("piko_more_options");
        assertFalse(StoryButton.addButtons(new ArrayList<>()).contains(label));

        SettingsStatus.moreOptionsOnPost();
        PreferenceScreen posts = open(Constants.PIKO_FRAGMENT_POSTS);
        assertNotNull(posts.findPreference(Settings.ENABLE_MORE_OPTIONS_ON_POST.key));
        assertTrue(StoryButton.addButtons(new ArrayList<>()).contains(label));

        posts.onItemClick(null, null, 0, 0);
        assertFalse(StoryButton.addButtons(new ArrayList<>()).contains(label));
        posts.onItemClick(null, null, 0, 0);
        assertTrue(StoryButton.addButtons(new ArrayList<>()).contains(label));
    }

    @Test
    public void openReelsOnFollowingSavesTheSelectionAndRequiresItsPatch() {
        String category = Constants.PIKO_FRAGMENT_REELS;
        String key = Settings.OPEN_REELS_ON_FOLLOWING.key;
        SettingsStatus.openReelsOnFollowing();
        assertHome(category, Constants.PIKO_FRAGMENT_ACTION_BAR, Constants.PIKO_FRAGMENT_ABOUT);

        PreferenceScreen reels = open(category);
        SwitchPreference toggle = (SwitchPreference) reels.findPreference(key);
        assertNotNull(toggle);
        assertFalse(toggle.isChecked());
        assertFalse(Pref.openReelsOnFollowing());
        String title = str("piko_open_reels_on_following");
        assertEquals(title, toggle.getTitle());
        assertTrue(SettingsSearchIndex.create(open(Constants.PIKO_FRAGMENT_SETTINGS), this::open)
                .search(title).stream().anyMatch(result -> key.equals(result.preferenceKey)
                        && category.equals(result.fragmentName)));

        reels.onItemClick(null, null, 0, 0);
        assertTrue(SettingsRestart.promptRestartIfPending(host));
        resetStore();
        assertTrue(Pref.openReelsOnFollowing());
        assertTrue(((SwitchPreference) open(category).findPreference(key)).isChecked());

        SettingsStatus.openReelsOnFollowing = false;
        SettingsStatus.hideReelsCommentBar();
        assertNull(open(category).findPreference(key));
        assertFalse(Pref.openReelsOnFollowing());
        assertTrue(SettingsSearchIndex.create(open(Constants.PIKO_FRAGMENT_SETTINGS), this::open)
                .search(title).stream().noneMatch(result -> key.equals(result.preferenceKey)));

        SettingsStatus.openReelsOnFollowing();
        assertTrue(Pref.openReelsOnFollowing());
        open(category).onItemClick(null, null, 0, 0);
        assertFalse(Pref.openReelsOnFollowing());
    }

    @Test
    public void storyInteractionSwitchFollowsAnonymousViewingInGhostSettingsAndSearch() {
        SettingsStatus.viewStoriesAnonymously = true;
        String key = Settings.MARK_STORY_SEEN_AFTER_INTERACTION.key;
        String title = str("piko_mark_story_seen_after_interaction");
        assertNull(open(Constants.PIKO_FRAGMENT_GHOST).findPreference(key));
        assertTrue(SettingsSearchIndex.create(open(Constants.PIKO_FRAGMENT_SETTINGS), this::open)
                .search(title).stream().noneMatch(result -> key.equals(result.preferenceKey)));

        SettingsStatus.markStorySeenAfterInteraction = true;
        PreferenceScreen screen = host.getPreferenceManager().createPreferenceScreen(host);
        PreferenceHelper helper = new PreferenceHelper(host);
        new ScreenBuilder(host, screen, helper).buildFragment(Constants.PIKO_FRAGMENT_GHOST);
        Preference child = screen.findPreference(key);
        assertEquals(child, screen.getPreference(2));
        assertEquals(title, child.getTitle());
        assertTrue(SettingsSearchIndex.create(open(Constants.PIKO_FRAGMENT_SETTINGS), this::open)
                .search(title).stream().anyMatch(result -> key.equals(result.preferenceKey)
                        && Constants.PIKO_FRAGMENT_GHOST.equals(result.fragmentName)));

        screen.onItemClick(null, null, 2, 0);
        assertFalse(SharedPref.getBooleanPref(Settings.MARK_STORY_SEEN_AFTER_INTERACTION));
        screen.onItemClick(null, null, 1, 0);
        helper.updateDependencies(screen);
        screen.onItemClick(null, null, 2, 0);
        assertTrue(Pref.markStorySeenAfterInteraction());
        screen.onItemClick(null, null, 1, 0);
        helper.updateDependencies(screen);
        screen.onItemClick(null, null, 2, 0);
        assertTrue(SharedPref.getBooleanPref(Settings.MARK_STORY_SEEN_AFTER_INTERACTION));
    }

    @Test
    public void masterShowsEveryGhostOptionAsOnWithoutOverwritingIndividualChoices() {
        setOptionalPatches(true);
        SharedPref.setBooleanPref(Settings.VIEW_LIVE_ANONYMOUSLY.key, true);
        PreferenceScreen screen = host.getPreferenceManager().createPreferenceScreen(host);
        PreferenceHelper helper = new PreferenceHelper(host);
        new ScreenBuilder(host, screen, helper).buildFragment(Constants.PIKO_FRAGMENT_GHOST);
        assertEquals(9, screen.getPreferenceCount());

        screen.onItemClick(null, null, 0, 0);
        helper.updateDependencies(screen);
        PreferenceScreen reopened = open(Constants.PIKO_FRAGMENT_GHOST);
        for (int i = 1; i < screen.getPreferenceCount(); i++) {
            SwitchPreference child = (SwitchPreference) screen.getPreference(i);
            assertTrue(child.getKey(), child.isChecked());
            assertTrue(((SwitchPreference) reopened.findPreference(child.getKey())).isChecked());
            screen.onItemClick(null, null, i, 0);
            assertTrue(child.isChecked());
        }
        assertTrue(Pref.markStorySeenAfterInteraction());
        assertTrue(Pref.markAsReadAfterReply());
        assertFalse(SharedPref.getBooleanPref(Settings.MARK_AS_READ_AFTER_REPLY));
        assertFalse(SharedPref.getBooleanPref(Settings.MARK_STORY_SEEN_AFTER_INTERACTION));

        screen.onItemClick(null, null, 0, 0);
        helper.updateDependencies(screen);
        for (int i = 1; i < screen.getPreferenceCount(); i++) {
            SwitchPreference child = (SwitchPreference) screen.getPreference(i);
            assertEquals(child.getKey(), Settings.VIEW_LIVE_ANONYMOUSLY.key.equals(child.getKey()), child.isChecked());
        }
    }

    @Test
    public void fontSearchOpensTheChildScreenWithTheAppearanceIcon() {
        SettingsStatus.customFont = true;
        SettingsSearchIndex index = SettingsSearchIndex.create(open(Constants.PIKO_FRAGMENT_SETTINGS), this::open);
        SettingsSearchIndex.Result result = index.search(str("piko_pref_add_font")).stream()
                .filter(item -> "piko_pref_add_font".equals(item.preferenceKey))
                .findFirst().orElseThrow();
        assertEquals(Constants.PIKO_FRAGMENT_FONT, result.fragmentName);
        assertEquals(str("piko_category_font"), result.parentTitle);
        assertEquals("instagram_palette_outline_24", result.categoryIconResourceName);
        assertNotNull(open(result.fragmentName).findPreference(result.preferenceKey));
    }

    @Test
    public void resetRequiresConfirmationAndIsBlockedWhileFocusLockIsActive() {
        SettingsStatus.disableExplore = true;
        SharedPref.setBooleanPref(FocusLock.SELECTION_PREFIX + Settings.DISABLE_EXPLORE.key, true);
        assertTrue(FocusLock.lock());
        Preference reset = open(Constants.PIKO_FRAGMENT_ABOUT).findPreference("piko_reset_pref");
        reset.getOnPreferenceClickListener().onPreferenceClick(reset);
        assertNull(ShadowAlertDialog.getLatestAlertDialog());
        assertTrue(FocusLock.isActive());

        Pref.setFocusLockUntil("0");
        reset.getOnPreferenceClickListener().onPreferenceClick(reset);
        AlertDialog confirmation = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(confirmation.isShowing());
        confirmation.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(confirmation.isShowing());
        assertTrue(Pref.focusLockSelected(Settings.DISABLE_EXPLORE.key));
    }

    @Test
    public void hiddenChatsActionFollowsChangesOnTheOpenDmScreen() {
        SettingsStatus.hiddenChats = true;
        SharedPref.setBooleanPref(Settings.HIDDEN_CHATS.key, false);
        PreferenceHelper helper = new PreferenceHelper(host);
        PreferenceScreen dm = host.getPreferenceManager().createPreferenceScreen(host);
        new ScreenBuilder(host, dm, helper).buildFragment(Constants.PIKO_FRAGMENT_DM);
        Preference action = dm.findPreference("view_hidden_chats");
        assertFalse(action.isEnabled());

        SharedPref.setBooleanPref(Settings.HIDDEN_CHATS.key, true);
        helper.updateDependencies(dm);
        assertTrue(action.isEnabled());
        SharedPref.setBooleanPref(Settings.HIDDEN_CHATS.key, false);
        helper.updateDependencies(dm);
        assertFalse(action.isEnabled());
    }
}
