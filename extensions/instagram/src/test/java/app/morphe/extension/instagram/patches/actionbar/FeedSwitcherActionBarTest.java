package app.morphe.extension.instagram.patches.actionbar;

import static app.morphe.extension.instagram.utils.IgStr.str;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.util.Set;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class FeedSwitcherActionBarTest {
    private final int rightId = View.generateViewId();
    private Context context;
    private LinearLayout bar;
    private View tabs;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        Utils.setContext(context);
        Pref.mainFeedActionBarButtons();
        Pref.setFirstTimePiko(false);
        bar = new LinearLayout(context);
        Robolectric.buildActivity(Activity.class).setup().get().setContentView(bar);
        FrameLayout title = new FrameLayout(context);
        tabs = new View(context);
        title.addView(tabs);
        bar.addView(title);
        bar.addView(new View(context));
    }

    @After
    public void resetPatchStatus() {
        SettingsStatus.viewStoriesAnonymously = false;
        SettingsStatus.customizeNavigationBar = false;
    }

    @Test
    public void inlineHeaderKeepsChoiceOrderWithSavedButton() {
        SettingsStatus.viewStoriesAnonymously = true;
        SettingsStatus.customizeNavigationBar = true;
        SharedPref.setSetPref(Settings.ACTION_BAR_MAIN_FEED.key,
                Set.of(Constants.AB_GHOST_MODE_ICON, Constants.AB_SETTINGS_ICON, Constants.AB_SAVED_ICON));
        ActionBarPatch.feedSwitcherActionBarButtons(tabs, rightId);
        ViewGroup icons = (ViewGroup) bar.getChildAt(2);
        assertEquals(3, icons.getChildCount());
        assertEquals(str("piko_turn_on_all_ghost_modes"), icons.getChildAt(0).getContentDescription());
        assertEquals(str("piko_title_settings"), icons.getChildAt(1).getContentDescription());
        assertEquals(str("piko_navigation_saved_shortcut_label"), icons.getChildAt(2).getContentDescription());
        assertTrue(icons.getChildAt(2).hasOnClickListeners());

        // Without the navigation patch the Saved bridges are stubs, so the button is left out.
        SettingsStatus.customizeNavigationBar = false;
        SharedPref.setSetPref(Settings.ACTION_BAR_MAIN_FEED.key, Set.of(Constants.AB_SAVED_ICON));
        ActionBarPatch.feedSwitcherActionBarButtons(tabs, rightId);
        assertEquals(2, bar.getChildCount());
    }

    @Test
    public void inlineHeaderHonorsAllFourChoicesAcrossRebinds() {
        SettingsStatus.viewStoriesAnonymously = true;
        SharedPref.setBooleanPref(Settings.VIEW_STORIES_ANONYMOUSLY.key, true);
        Pref.setTurnOnAllGhostModes(false);
        SharedPref.setSetPref(Settings.ACTION_BAR_MAIN_FEED.key, Set.of(Constants.AB_GHOST_MODE_ICON, Constants.AB_SETTINGS_ICON));
        assertNull(ActionBarPatch.filterHomeAction("share"));
        assertNull(ActionBarPatch.filterHomeAction("news"));
        ActionBarPatch.feedSwitcherActionBarButtons(tabs, rightId);
        ActionBarPatch.feedSwitcherActionBarButtons(tabs, rightId);
        assertEquals(3, bar.getChildCount());
        ViewGroup icons = (ViewGroup) bar.getChildAt(2);
        assertEquals(2, icons.getChildCount());
        View ghost = icons.getChildAt(0);
        View settings = icons.getChildAt(1);
        assertEquals(str("piko_title_settings"), settings.getContentDescription());
        assertTrue(settings.hasOnClickListeners());
        assertTrue(Pref.viewStoriesAnonymously());
        assertGhostSwitch(ghost, false);
        assertTrue(ghost.performClick());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(Pref.getTurnOnAllGhostModes());
        assertGhostSwitch(ghost, true);
        assertEquals(str("piko_ghost_modes_on"), ShadowToast.getTextOfLatestToast());
        Pref.setTurnOnAllGhostModes(false);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertGhostSwitch(ghost, false);
        Pref.setTurnOnAllGhostModes(true);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(ghost.performClick());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertGhostSwitch(ghost, false);
        assertTrue(Pref.viewStoriesAnonymously());
        assertEquals(str("piko_ghost_modes_default"), ShadowToast.getTextOfLatestToast());

        SharedPref.setSetPref(Settings.ACTION_BAR_MAIN_FEED.key, Set.of(Constants.AB_CREATE, Constants.AB_NOTIFICATIONS));
        ActionBarPatch.feedSwitcherActionBarButtons(tabs, rightId);
        assertEquals(2, bar.getChildCount());
        assertEquals("share", ActionBarPatch.filterHomeAction("share"));
        assertEquals("news", ActionBarPatch.filterHomeAction("news"));
    }

    @Test
    public void dedicatedRightContainerPreservesNativeButtonsAndUsesSelectedExtras() {
        LinearLayout right = new LinearLayout(context);
        right.setId(rightId);
        bar.addView(right);
        View nativeButton = new View(context);
        right.addView(nativeButton);

        for (String button : new String[]{Constants.AB_SETTINGS_ICON, Constants.AB_GHOST_MODE_ICON}) {
            SettingsStatus.viewStoriesAnonymously = true;
            SharedPref.setSetPref(Settings.ACTION_BAR_MAIN_FEED.key, Set.of(button, Constants.AB_CREATE));
            ActionBarPatch.feedSwitcherActionBarButtons(tabs, rightId);
            assertEquals(2, right.getChildCount());
            assertEquals(1, ((ViewGroup) right.getChildAt(0)).getChildCount());
            assertSame(nativeButton, right.getChildAt(1));
            assertEquals("share", ActionBarPatch.filterHomeAction("share"));
            assertNull(ActionBarPatch.filterHomeAction("news"));
        }
        SettingsStatus.viewStoriesAnonymously = false;
        ActionBarPatch.feedSwitcherActionBarButtons(tabs, rightId);
        assertEquals(1, right.getChildCount());
        assertSame(nativeButton, right.getChildAt(0));
    }

    private static void assertGhostSwitch(View ghost, boolean checked) {
        AccessibilityNodeInfo node = ghost.createAccessibilityNodeInfo();
        assertEquals(str("piko_turn_on_all_ghost_modes"), node.getContentDescription());
        assertEquals(Switch.class.getName(), node.getClassName());
        assertTrue(node.isClickable());
        assertTrue(node.isCheckable());
        assertEquals(checked, node.isChecked());
        AccessibilityEvent event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_CLICKED);
        ghost.onInitializeAccessibilityEvent(event);
        assertEquals(Switch.class.getName(), event.getClassName());
        assertEquals(checked, event.isChecked());
    }
}
