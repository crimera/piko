/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.net.URI;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.MarkChatAsReadScope;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class GhostModeTest {
    @Before
    public void setUp() {
        Utils.setContext(RuntimeEnvironment.getApplication());
        resetStore();
        setPatchesInstalled(true);
        SharedPref.setBooleanPref(Settings.ENABLE_MARK_CHAT_AS_READ.key, false);
    }

    @After
    public void tearDown() {
        setPatchesInstalled(false);
        resetStore();
    }

    private static void resetStore() {
        // Robolectric replaces the application between tests, but SharedPref caches its store.
        ReflectionHelpers.setField(ReflectionHelpers.getStaticField(SharedPref.class, "INSTANCE"), "sp", null);
    }

    private static void setPatchesInstalled(boolean installed) {
        SettingsStatus.viewStoriesAnonymously = installed;
        SettingsStatus.markStorySeenAfterInteraction = installed;
        SettingsStatus.viewLiveAnonymously = installed;
        SettingsStatus.viewDmAnonymously = installed;
        SettingsStatus.pauseReelsWatchHistory = installed;
        SettingsStatus.disableTypingStatus = installed;
        SettingsStatus.disableScreenshotDetection = installed;
        SettingsStatus.markChatAsRead = installed;
        SettingsStatus.markAsReadAfterReply = installed;
    }

    @Test
    public void masterSwitchPreservesIndividualChoices() {
        SharedPref.setBooleanPref(Settings.VIEW_STORIES_ANONYMOUSLY.key, true);
        Pref.setTurnOnAllGhostModes(true);
        assertTrue(Pref.viewStoriesAnonymously());
        assertTrue(Pref.viewLiveAnonymously());
        assertTrue(Pref.viewDmAnonymously());
        assertTrue(Pref.pauseReelsWatchHistory());
        assertTrue(Pref.disableTypingStatus());
        assertTrue(Pref.disableScreenshotDetection());
        assertTrue(Pref.markStorySeenAfterInteraction());
        assertTrue(Pref.markAsReadAfterReply());

        Pref.setTurnOnAllGhostModes(false);
        assertTrue(Pref.viewStoriesAnonymously());
        assertFalse(Pref.viewLiveAnonymously());
        assertFalse(Pref.viewDmAnonymously());
        assertFalse(Pref.pauseReelsWatchHistory());
        assertFalse(Pref.disableTypingStatus());
        assertFalse(Pref.disableScreenshotDetection());
        assertFalse(Pref.markStorySeenAfterInteraction());
        assertFalse(Pref.markAsReadAfterReply());
    }

    @Test
    public void individualStoryNotificationsAreIndependentFromDmsAndRequireAnonymousViewing() {
        SharedPref.setBooleanPref(Settings.MARK_AS_READ_AFTER_REPLY.key, true);
        SharedPref.setBooleanPref(Settings.VIEW_STORIES_ANONYMOUSLY.key, true);
        assertFalse(Pref.markStorySeenAfterInteraction());

        SharedPref.setBooleanPref(Settings.MARK_STORY_SEEN_AFTER_INTERACTION.key, true);
        assertTrue(Pref.markStorySeenAfterInteraction());
        SharedPref.setBooleanPref(Settings.VIEW_STORIES_ANONYMOUSLY.key, false);
        assertFalse(Pref.markStorySeenAfterInteraction());

        SharedPref.setBooleanPref(Settings.VIEW_STORIES_ANONYMOUSLY.key, true);
        SettingsStatus.markAsReadAfterReply = false;
        assertTrue(Pref.markStorySeenAfterInteraction());
        SettingsStatus.markStorySeenAfterInteraction = false;
        Pref.setTurnOnAllGhostModes(true);
        assertFalse(Pref.markAsReadAfterReply());
        assertFalse(Pref.markStorySeenAfterInteraction());
        assertTrue(Pref.viewStoriesAnonymously());
    }

    @Test
    public void storyAndLiveAreIndependent() throws IOException {
        URI story = URI.create("https://example.invalid/api/v2/media/seen/");
        URI live = URI.create("https://example.invalid/live/123/heartbeat_and_get_viewer_count/");
        Links.interceptUri(story);
        Links.interceptUri(live);

        SharedPref.setBooleanPref(Settings.VIEW_STORIES_ANONYMOUSLY.key, true);
        assertThrows(IOException.class, () -> Links.interceptUri(story));
        Links.interceptUri(live);

        SharedPref.setBooleanPref(Settings.VIEW_LIVE_ANONYMOUSLY.key, true);
        assertThrows(IOException.class, () -> Links.interceptUri(story));
        assertThrows(IOException.class, () -> Links.interceptUri(live));
        Links.interceptUri(URI.create("https://example.invalid/api/v2/media/info/"));

        SharedPref.setBooleanPref(Settings.VIEW_STORIES_ANONYMOUSLY.key, false);
        Links.interceptUri(story);
        assertThrows(IOException.class, () -> Links.interceptUri(live));

        Pref.setTurnOnAllGhostModes(true);
        assertThrows(IOException.class, () -> Links.interceptUri(story));
        SettingsStatus.viewStoriesAnonymously = false;
        SettingsStatus.viewLiveAnonymously = false;
        Links.interceptUri(story);
        Links.interceptUri(live);
    }

    @Test
    public void explicitReadEndsEvenOnFailure() throws Exception {
        SharedPref.setBooleanPref(Settings.VIEW_DM_ANONYMOUSLY.key, true);
        MarkChatAsReadScope.run(() -> assertTrue(Pref.viewDmAnonymously()));

        SharedPref.setBooleanPref(Settings.ENABLE_MARK_CHAT_AS_READ.key, true);
        assertTrue(Pref.viewDmAnonymously());
        MarkChatAsReadScope.run(() -> assertFalse(Pref.viewDmAnonymously()));
        assertTrue(Pref.viewDmAnonymously());

        SharedPref.setBooleanPref(Settings.ENABLE_MARK_CHAT_AS_READ.key, false);
        SharedPref.setBooleanPref(Settings.MARK_AS_READ_AFTER_REPLY.key, true);
        assertThrows(IOException.class, () -> MarkChatAsReadScope.run(() -> {
            assertFalse(Pref.viewDmAnonymously());
            throw new IOException("Reply failed");
        }));
        assertTrue(Pref.viewDmAnonymously());
    }
}
