/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference.widgets;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Set;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.patches.navigation.NavigationBarPatch;
import app.morphe.extension.instagram.patches.navigation.NavigationBarPatch.Tab;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class NavigationBarSettingsTest {
    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        Utils.setContext(context);
        Pref.setNavigationTabs("");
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
