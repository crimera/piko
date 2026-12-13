/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference.widgets;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.preference.Preference;
import android.preference.PreferenceActivity;
import android.preference.PreferenceScreen;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.Set;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.patches.navigation.NavigationBarPatch;
import app.morphe.extension.instagram.patches.navigation.NavigationBarPatch.Tab;
import app.morphe.extension.instagram.patches.navigation.SavedShortcut;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.settings.preference.Helper;
import app.morphe.extension.instagram.settings.preference.ScreenBuilder;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class NavigationBarSettingsTest {
    public static class Host extends PreferenceActivity {}

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        Utils.setContext(context);
        Pref.setNavigationTabs("");
        SharedPref.setBooleanPref(Settings.NAVIGATION_SAVED_SHORTCUT.key, false);
    }

    @After
    public void clearNavigationPatches() {
        SettingsStatus.hideNavigationButtons = false;
        SettingsStatus.FLAGS.clear();
    }

    private static NavigationBarEditorState messagesFirst() {
        NavigationBarEditorState editor = NavigationBarEditorState.from(NavigationBarPatch.defaultConfig());
        editor.move(Tab.MESSAGES, 0);
        editor.setVisible(Tab.REELS, false);
        return editor;
    }

    private static void save(NavigationBarEditorState editor) {
        assertTrue(NavigationBarPatch.saveConfig(editor.order(), editor.visible(), editor.selectedStartup()));
    }

    private static boolean choose(NavigationStartupPreference preference, String key) {
        return preference.getOnPreferenceChangeListener().onPreferenceChange(preference, key);
    }

    private static PreferenceScreen open(Host host, String fragment) {
        PreferenceScreen screen = host.getPreferenceManager().createPreferenceScreen(host);
        new ScreenBuilder(host, screen, new Helper(host)).buildFragment(fragment);
        return screen;
    }

    @Test
    public void navigationPatchIncludesSavedInTheEditorOnly() {
        Host host = Robolectric.buildActivity(Host.class).create().get();
        host.getPreferenceManager().setSharedPreferencesName(Constants.PIKO_SETTINGS);
        assertNull(open(host, Constants.PIKO_FRAGMENT_SETTINGS).findPreference(Constants.PIKO_FRAGMENT_NAV_BTNS));

        SettingsStatus.hideNavigationButtons = true;
        SettingsStatus.load();

        PreferenceScreen home = open(host, Constants.PIKO_FRAGMENT_SETTINGS);
        assertNotNull(home.findPreference(Constants.PIKO_FRAGMENT_NAV_BTNS));
        PreferenceScreen navigation = open(host, Constants.PIKO_FRAGMENT_NAV_BTNS);
        assertNotNull(navigation.findPreference("piko_navigation_tabs"));
        assertNotNull(navigation.findPreference("piko_navigation_startup_tab"));
        assertNull(navigation.findPreference(Settings.NAVIGATION_SAVED_SHORTCUT.key));
        NavigationBarAdapter adapter = new NavigationBarAdapter(host);
        assertEquals(Tab.SAVED, adapter.getItem(adapter.getCount() - 1));
        assertFalse(NavigationBarPatch.loadConfig().visible().contains(Tab.SAVED));

        PreferenceScreen about = open(host, Constants.PIKO_FRAGMENT_ABOUT);
        Preference status = about.findPreference("piko_category_hide_navigation_buttons");
        assertNotNull(status);
        assertEquals("piko_patch_enabled", status.getSummary());
        assertNull(about.findPreference("piko_navigation_saved_shortcut"));
    }

    @Test
    public void standaloneSwitchMigratesOnceAndResetHidesSaved() {
        SharedPref.setBooleanPref(Settings.NAVIGATION_SAVED_SHORTCUT.key, true);
        Pref.setNavigationTabs("v2|profile:1,home:1,reels:0,messages:0,search:0,create:0,notifications:0|profile");
        NavigationBarAdapter editor = new NavigationBarAdapter(context);
        assertEquals(Tab.SAVED, editor.getItem(editor.getCount() - 1));
        assertTrue(NavigationBarPatch.loadConfig().visible().contains(Tab.SAVED));
        assertEquals(Tab.PROFILE, NavigationBarPatch.loadConfig().startup());
        editor.toggle(editor.getCount() - 1);
        assertTrue(editor.save());
        assertFalse(NavigationBarPatch.loadConfig().visible().contains(Tab.SAVED));
        editor.toggle(editor.getCount() - 1);
        assertTrue(editor.save());
        editor.reset();
        assertTrue(editor.save());
        assertFalse(NavigationBarPatch.loadConfig().visible().contains(Tab.SAVED));
        assertEquals(Tab.PROFILE, NavigationBarPatch.loadConfig().startup());
    }

    @Test
    public void selectedBackgroundFitsEachButtonWithSavedAndNativeExtras() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        LinearLayout bar = new LinearLayout(host);
        bar.setId(android.R.id.tabs);
        ReflectionHelpers.setStaticField(SavedShortcut.class, "tabBarId", android.R.id.tabs);
        NavigationBarEditorState editor = NavigationBarEditorState.from(NavigationBarPatch.defaultConfig());
        for (int count = 5; count <= 7; count++) {
            editor.setVisible(Tab.NOTIFICATIONS, count >= 6);
            editor.setVisible(Tab.CREATE, count >= 7);
            for (boolean saved : new boolean[]{false, true}) {
                editor.setVisible(Tab.SAVED, saved);
                save(editor);
                int widthCount = SavedShortcut.buttonCountForWidth(count);
                bar.removeAllViews();
                for (int i = 0; i < count; i++) {
                    bar.addView(new FrameLayout(host), new LinearLayout.LayoutParams(0, 144, 1));
                }
                SavedShortcut.onTabBarLaidOut(host, bar);
                assertEquals(count + (saved ? 1 : 0), bar.getChildCount());
                assertEquals(bar.getChildCount(), widthCount);
                int width = 936;
                bar.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(144, View.MeasureSpec.EXACTLY));
                bar.layout(0, 0, width, 144);
                for (int i = 0; i < bar.getChildCount(); i++) {
                    assertTrue(width / widthCount <= bar.getChildAt(i).getWidth());
                }
            }
        }
    }

    @Test
    public void savedMovesAcrossVisibleTabsAndNeverBecomesAStartupPage() {
        NavigationBarEditorState editor = messagesFirst();
        editor.setVisible(Tab.SAVED, true);
        editor.move(Tab.SAVED, 3);
        save(editor);
        NavigationStartupPreference startup = new NavigationStartupPreference(context);
        assertArrayEquals(new String[]{"messages", "home", "following", "favorites", "search", "profile"},
                startup.getEntryValues());
        assertFalse(choose(startup, "saved"));
        assertTrue(choose(startup, "profile"));
        assertEquals(3, NavigationBarPatch.loadConfig().order().indexOf(Tab.SAVED));

        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        LinearLayout bar = new LinearLayout(host);
        host.setContentView(bar);
        bar.setId(android.R.id.tabs);
        ReflectionHelpers.setStaticField(SavedShortcut.class, "tabBarId", android.R.id.tabs);
        for (int i = 0; i < 4; i++) bar.addView(new FrameLayout(host));
        SavedShortcut.onTabBarLaidOut(host, bar);
        assertEquals(5, bar.getChildCount());
        ImageView shortcut = (ImageView) bar.getChildAt(2);
        editor = NavigationBarEditorState.from(NavigationBarPatch.loadConfig());
        editor.move(Tab.SAVED, 0);
        save(editor);
        SavedShortcut.onTabBarLaidOut(host, bar);
        SavedShortcut.onTabBarLaidOut(host, bar);
        assertEquals(5, bar.getChildCount());
        assertSame(shortcut, bar.getChildAt(0));
        assertEquals(Tab.PROFILE, NavigationBarPatch.loadConfig().startup());
        editor.setVisible(Tab.SAVED, false);
        save(editor);
        SavedShortcut.onTabBarLaidOut(host, bar);
        assertEquals(4, bar.getChildCount());
        assertNull(shortcut.getParent());
    }

    @Test
    public void savedKeepsItsPositionWhenInstagramAddsTabsOutsideTheEditor() {
        NavigationBarEditorState editor = NavigationBarEditorState.from(NavigationBarPatch.defaultConfig());
        editor.setVisible(Tab.SAVED, true);
        save(editor);

        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        LinearLayout bar = new LinearLayout(host);
        bar.setId(android.R.id.tabs);
        ReflectionHelpers.setStaticField(SavedShortcut.class, "tabBarId", android.R.id.tabs);
        FrameLayout switcher = new FrameLayout(host);
        switcher.setId(View.generateViewId());
        ReflectionHelpers.setStaticField(SavedShortcut.class, "feedSwitcherId", switcher.getId());
        bar.addView(switcher);
        for (int i = 0; i < 5; i++) bar.addView(new FrameLayout(host));
        SavedShortcut.onTabBarLaidOut(host, bar);
        View shortcut = bar.getChildAt(6);
        assertTrue(shortcut instanceof ImageView);

        FrameLayout dynamic = new FrameLayout(host);
        dynamic.setId(View.generateViewId());
        ReflectionHelpers.setStaticField(SavedShortcut.class, "dynamicTabId", dynamic.getId());
        bar.addView(dynamic, 2);
        SavedShortcut.onTabBarLaidOut(host, bar);
        assertSame(shortcut, bar.getChildAt(7));

        editor.move(Tab.SAVED, 2);
        save(editor);
        SavedShortcut.onTabBarLaidOut(host, bar);
        assertSame(shortcut, bar.getChildAt(4));
        assertSame(switcher, bar.getChildAt(0));
        assertSame(dynamic, bar.getChildAt(2));

        editor.move(Tab.SAVED, 0);
        save(editor);
        SavedShortcut.onTabBarLaidOut(host, bar);
        assertSame(shortcut, bar.getChildAt(0));
        editor.move(Tab.SAVED, editor.order().size() - 1);
        save(editor);
        SavedShortcut.onTabBarLaidOut(host, bar);
        assertEquals(8, bar.getChildCount());
        assertSame(shortcut, bar.getChildAt(7));
    }

    @Test
    public void savedAloneKeepsHomeAndRetainsItsPositionAfterEditing() {
        NavigationBarEditorState editor = messagesFirst();
        editor.move(Tab.SAVED, 0);
        assertTrue(NavigationBarPatch.saveConfig(editor.order(), Set.of(Tab.SAVED), Tab.SAVED));
        assertEquals(Set.of(Tab.HOME, Tab.SAVED), NavigationBarPatch.loadConfig().visible());
        assertEquals(Tab.HOME, NavigationBarPatch.loadConfig().startup());
        editor = NavigationBarEditorState.from(NavigationBarPatch.loadConfig());
        assertEquals(Tab.SAVED, editor.order().get(0));
        editor.setVisible(Tab.SEARCH, true);
        save(editor);
        assertEquals(Tab.SAVED, NavigationBarPatch.loadConfig().order().get(0));
        assertTrue(NavigationBarPatch.loadConfig().visible().contains(Tab.SAVED));
    }

    @Test
    public void savedShortcutUsesTheDarkThemeWhenOnlyTheProfileIsVisible() {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        host.setTheme(android.R.style.Theme_Material);
        SharedPref.setBooleanPref(Settings.NAVIGATION_SAVED_SHORTCUT.key, true);
        ReflectionHelpers.setStaticField(SavedShortcut.class, "tabBarId", android.R.id.tabs);
        ReflectionHelpers.setStaticField(SavedShortcut.class, "tabIconId", android.R.id.icon);
        ReflectionHelpers.setStaticField(SavedShortcut.class, "iconDrawableId", android.R.drawable.ic_menu_save);

        LinearLayout bar = new LinearLayout(host);
        host.setContentView(bar);
        FrameLayout profile = new FrameLayout(host);
        bar.addView(profile);
        SavedShortcut.onTabBarLaidOut(host, bar);
        assertEquals(1, bar.getChildCount());

        bar.setId(android.R.id.tabs);
        SavedShortcut.onTabBarLaidOut(host, bar);
        SavedShortcut.onTabBarLaidOut(host, bar);
        assertEquals(2, bar.getChildCount());
        ImageView shortcut = (ImageView) bar.getChildAt(1);
        bar.getViewTreeObserver().dispatchOnPreDraw();
        ColorStateList themed = shortcut.getImageTintList();
        assertNotNull(themed);
        assertTrue(Color.luminance(themed.getDefaultColor()) > 0.5);

        FrameLayout home = new FrameLayout(host);
        ImageView icon = new ImageView(host);
        icon.setId(android.R.id.icon);
        icon.setImageTintList(ColorStateList.valueOf(Color.CYAN));
        home.addView(icon);
        bar.addView(home, 0);
        bar.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals(Color.CYAN, shortcut.getImageTintList().getDefaultColor());
        bar.removeView(home);
        bar.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals(themed.getDefaultColor(), shortcut.getImageTintList().getDefaultColor());

        bar.removeAllViews();
        host.setTheme(android.R.style.Theme_Material_Light);
        bar.addView(profile);
        SavedShortcut.onTabBarLaidOut(host, bar);
        bar.getViewTreeObserver().dispatchOnPreDraw();
        assertEquals(2, bar.getChildCount());
        ImageView restored = (ImageView) bar.getChildAt(1);
        assertTrue(Color.luminance(restored.getImageTintList().getDefaultColor()) < 0.5);
    }

    @Test
    public void reorderingDoesNotChangeStartup() {
        save(messagesFirst());
        assertTrue(choose(new NavigationStartupPreference(context), "search"));

        NavigationBarPatch.Config saved = NavigationBarPatch.loadConfig();
        assertEquals(Tab.MESSAGES, saved.order().get(0));
        assertFalse(saved.visible().contains(Tab.REELS));
        assertEquals(Tab.SEARCH, saved.startup());

        NavigationBarEditorState reopened = NavigationBarEditorState.from(saved);
        reopened.move(Tab.PROFILE, 0);
        save(reopened);
        assertEquals(Tab.SEARCH, NavigationBarPatch.loadConfig().startup());
    }

    @Test
    public void hiddenStartupFallsBackInVisibleOrder() {
        save(messagesFirst());
        assertTrue(choose(new NavigationStartupPreference(context), "search"));

        NavigationBarEditorState editor = NavigationBarEditorState.from(NavigationBarPatch.loadConfig());
        assertEquals(Tab.SEARCH, editor.selectedStartup());
        editor.setVisible(Tab.SEARCH, false);
        save(editor);
        assertEquals(Tab.HOME, NavigationBarPatch.loadConfig().startup());

        editor = NavigationBarEditorState.from(NavigationBarPatch.loadConfig());
        editor.setVisible(Tab.HOME, false);
        editor.setVisible(Tab.CREATE, true);
        editor.move(Tab.CREATE, 0);
        save(editor);
        assertEquals(Tab.MESSAGES, NavigationBarPatch.loadConfig().startup());

        editor = NavigationBarEditorState.from(NavigationBarPatch.loadConfig());
        editor.setVisible(Tab.MESSAGES, false);
        editor.setVisible(Tab.SEARCH, true);
        editor.move(Tab.PROFILE, 1);
        save(editor);
        assertEquals(Tab.PROFILE, NavigationBarPatch.loadConfig().startup());

        assertTrue(NavigationBarPatch.saveConfig(editor.order(), Set.of(), Tab.PROFILE));
        NavigationBarPatch.Config saved = NavigationBarPatch.loadConfig();
        assertEquals(Set.of(Tab.HOME), saved.visible());
        assertEquals(Tab.HOME, saved.startup());
    }

    @Test
    public void choicesFollowVisibleTabs() {
        NavigationBarEditorState editor = messagesFirst();
        editor.setVisible(Tab.CREATE, true);
        save(editor);
        NavigationStartupPreference startup = new NavigationStartupPreference(context);
        assertArrayEquals(new String[]{"messages", "home", "following", "favorites", "search", "profile"},
                startup.getEntryValues());
        assertFalse(choose(startup, "create"));

        editor.setVisible(Tab.HOME, false);
        save(editor);
        startup = new NavigationStartupPreference(context);
        assertArrayEquals(new String[]{"messages", "search", "profile"}, startup.getEntryValues());
        assertFalse(choose(startup, "following"));
    }

    @Test
    public void warnsBeforeLosingSettingsAccess() {
        SharedPref.setSetPref(Settings.ACTION_BAR_MAIN_FEED.key, Set.of());
        SharedPref.setSetPref(Settings.ACTION_BAR_USER_PROFILE.key, Set.of());
        SharedPref.setSetPref(Settings.ACTION_BAR_CHAT.key, Set.of());
        SharedPref.setSetPref(Settings.ACTION_BAR_INBOX.key, Set.of(Constants.AB_SETTINGS_ICON));

        int messages = NavigationBarPatch.loadConfig().order().indexOf(Tab.MESSAGES);
        NavigationBarAdapter editor = new NavigationBarAdapter(context);
        assertFalse(editor.needsSettingsLockoutWarning());
        editor.toggle(messages);
        assertTrue(editor.needsSettingsLockoutWarning());

        // Dismissing the editor without saving must leave the inbox accessible.
        assertTrue(NavigationBarPatch.loadConfig().visible().contains(Tab.MESSAGES));
        SharedPref.setSetPref(Settings.ACTION_BAR_MAIN_FEED.key, Set.of(Constants.AB_SETTINGS_ICON));
        NavigationBarAdapter reopened = new NavigationBarAdapter(context);
        reopened.toggle(messages);
        assertFalse(reopened.needsSettingsLockoutWarning());
    }
}
