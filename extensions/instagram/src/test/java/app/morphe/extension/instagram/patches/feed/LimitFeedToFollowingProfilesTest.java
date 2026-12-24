package app.morphe.extension.instagram.patches.feed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.HashMap;
import java.util.Map;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.patches.focusLock.FocusLock;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class LimitFeedToFollowingProfilesTest {
    private static final String SOURCE = "pagination_source";

    @Test
    public void enabledFilterPreservesFavoritesAndFiltersDefaultHome() {
        Utils.setContext(RuntimeEnvironment.getApplication());
        SettingsStatus.limitFollowingFeed = true;
        SharedPref.setBooleanPref(Settings.LIMIT_FOLLOWING_FEED.key, true);

        assertFalse(LimitFeedToFollowingProfiles.allowHomeFeedCache(true));
        assertFalse(LimitFeedToFollowingProfiles.allowHomeFeedCache(false));
        assertEquals("favorites", sentSource(Map.of(SOURCE, "favorites"), Map.of()));
        assertEquals("favorites", sentSource(Map.of(), Map.of(SOURCE, "favorites")));
        assertEquals("following", sentSource(Map.of(), Map.of()));
        assertEquals("following", sentSource(Map.of(SOURCE, "homecoming_all"), Map.of()));
        assertEquals("following", sentSource(Map.of(), Map.of(SOURCE, "feed_recs")));
        assertEquals("following", sentSource(Map.of(SOURCE, "following"), Map.of()));
    }

    @Test
    // A separate Robolectric sandbox models a process started with the regular setting off.
    @Config(sdk = 35)
    public void cacheAndRequestFollowTheActiveLockUntilItExpires() {
        Utils.setContext(RuntimeEnvironment.getApplication());
        SettingsStatus.limitFollowingFeed = true;
        SharedPref.setBooleanPref(Settings.LIMIT_FOLLOWING_FEED.key, false);
        Pref.setFocusLockFormat("2");
        SharedPref.setBooleanPref(FocusLock.SELECTION_PREFIX + Settings.LIMIT_FOLLOWING_FEED.key, true);
        Pref.setFocusLockUntil(String.valueOf(System.currentTimeMillis() + 60_000));
        assertFalse(LimitFeedToFollowingProfiles.allowHomeFeedCache(true));
        assertEquals("following", sentSource(Map.of(), Map.of()));
        assertEquals("favorites", sentSource(Map.of(SOURCE, "favorites"), Map.of()));

        Pref.setFocusLockUntil(String.valueOf(System.currentTimeMillis() - 1));
        assertTrue(LimitFeedToFollowingProfiles.allowHomeFeedCache(true));
        assertFalse(LimitFeedToFollowingProfiles.allowHomeFeedCache(false));
        assertEquals("feed_recs", sentSource(Map.of(SOURCE, "feed_recs"), Map.of()));
    }

    @After
    public void resetFilter() {
        SharedPref.setBooleanPref(Settings.LIMIT_FOLLOWING_FEED.key, false);
        SettingsStatus.limitFollowingFeed = false;
    }

    private static String sentSource(Map<String, String> feedParameters, Map<String, String> requestParameters) {
        Map<String, String> sent = new HashMap<>(feedParameters);
        sent.putAll(LimitFeedToFollowingProfiles.filterRequestParameters(feedParameters.get(SOURCE), requestParameters));
        return sent.get(SOURCE);
    }
}
