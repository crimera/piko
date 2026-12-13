package app.morphe.extension.instagram.patches.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import androidx.fragment.app.Fragment;

import com.instagram.mainactivity.InstagramMainActivity;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class StartupFeedTest {
    private static final String TAB = "MainActivityAccountHelper.STARTUP_TAB";

    private static Intent launcher() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
    }

    @Test
    public void freshLauncherSelectsEitherFeedOnceAndKeepsNativeRestore() {
        Utils.setContext(RuntimeEnvironment.getApplication());
        NavigationBarPatch.registerStartupFeed();
        for (NavigationBarPatch.HomeFeed feed : NavigationBarPatch.HomeFeed.values()) {
            Pref.setNavigationTabs("v2|home:1,messages:1|" + feed.key());
            Activity activity = Robolectric.buildActivity(InstagramMainActivity.class, launcher()).create().get();
            assertEquals("FEED", activity.getIntent().getStringExtra(TAB));
            Bundle original = new Bundle();
            original.putString("caller", "home");
            Bundle args = NavigationBarPatch.startupFeedArguments(activity, original);
            assertEquals("home", args.getString("caller"));
            assertEquals("FOLLOWING", args.getString("main_feed_feed_switcher_feed_type"));
            assertFalse(original.containsKey("piko_startup_feed"));
            Fragment fragment = new Fragment();
            fragment.setArguments(args);
            assertEquals(feed.name(), NavigationBarPatch.initialFollowingFeed(null, fragment, null));
            assertEquals("FOLLOWING", NavigationBarPatch.initialFollowingFeed("FOLLOWING", fragment, new Bundle()));
            assertNull(NavigationBarPatch.startupFeedArguments(activity, null));
        }
    }

    @Test
    public void restoredActivitiesAndExplicitDestinationsKeepTheirOwnFeed() {
        Utils.setContext(RuntimeEnvironment.getApplication());
        NavigationBarPatch.registerStartupFeed();
        Pref.setNavigationTabs("v2|home:1,messages:1|favorites");
        Activity restored = Robolectric.buildActivity(InstagramMainActivity.class, launcher()).create(new Bundle()).get();
        assertFalse(restored.getIntent().hasExtra(TAB));
        assertNull(NavigationBarPatch.startupFeedArguments(restored, null));
        for (Intent intent : new Intent[]{
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/p/post/")),
                launcher().putExtra("from_notification_category", "direct"),
                launcher().putExtra("entry_point_push", true),
                launcher().putExtra("MainActivityAccountHelper.ACCOUNT_SWITCH_EVENT", true),
                launcher().putExtra(TAB, "DIRECT")
        }) {
            String explicitTab = intent.getStringExtra(TAB);
            Activity activity = Robolectric.buildActivity(InstagramMainActivity.class, intent).create().get();
            assertEquals(explicitTab, activity.getIntent().getStringExtra(TAB));
            assertNull(NavigationBarPatch.startupFeedArguments(activity, null));
        }
        Activity other = Robolectric.buildActivity(Activity.class, launcher()).create().get();
        assertFalse(other.getIntent().hasExtra(TAB));
        assertNull(NavigationBarPatch.startupFeedArguments(other, null));
    }

    @Test
    public void homeFeedsRoundTripAsStartupChoicesOnly() {
        Utils.setContext(RuntimeEnvironment.getApplication());
        for (String choice : new String[]{"following", "favorites", "messages"}) {
            Pref.setNavigationTabs("v2|home:1,messages:1|" + choice);
            NavigationBarPatch.Config config = NavigationBarPatch.loadConfig();
            assertEquals(choice, config.startup().key());
            assertEquals(NavigationBarPatch.defaultConfig().order().size(), config.order().size());
            assertEquals(choice, NavigationBarPatch.loadConfig().startup().key());
        }

        Pref.setNavigationTabs("v2|home:0,messages:1|favorites");
        assertEquals("messages", NavigationBarPatch.loadConfig().startup().key());
    }
}
