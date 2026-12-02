/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.devFlags;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Parcel;
import android.preference.MultiSelectListPreference;
import android.preference.PreferenceActivity;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.settings.preference.Helper;
import app.morphe.extension.instagram.settings.preference.ScreenBuilder;
import app.morphe.extension.shared.Utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class FeatureFlagsTest {
    private final SharedPreferences settings = RuntimeEnvironment.getApplication().getSharedPreferences(Constants.PIKO_SETTINGS, 0);

    @Test
    public void hidingSuggestionsDisablesOnlyTheSearchAndProfileVisibilityFlags() {
        settings.edit().putBoolean("show_search_suggested_accounts", true)
                .putBoolean("show_profile_suggested_accounts", true).apply();
        Map<String, Boolean> previous = new HashMap<>(Map.of(
                "130063::0", true, "130063::4", true, "130063::3", true, "130063::2", true,
                "63806::0", true, "33903::2", true, "111509::3", true));
        Map<String, Boolean> overrides = new HashMap<>();
        HookFlags.applyFeatureFlags(settings, previous, overrides, true);
        assertEquals(Map.of("130063::0", false, "63806::0", false, "33903::2", false), overrides);
        assertEquals(Map.of("111509::3", true), previous);
    }

    @Test
    public void priorChoicesMoveWithoutOverridingUntouchedButtonsOrSearchAI() {
        Map<String, Boolean> previous = new HashMap<>(Map.of(
                "76757::0", false, "58467::20", false, "111509::3", true));
        Map<String, Boolean> overrides = new HashMap<>();
        HookFlags.applyFeatureFlags(settings, previous, overrides, false);
        assertEquals(Map.of("76757::0", false, "58467::20", false), overrides);
        assertEquals(Map.of("111509::3", true), previous);
        assertTrue(HookFlags.ownsCatalogEntry("58467::20"));
    }

    @Test
    public void changingThreadsPreservesTheSeparateMuseChoice() {
        settings.edit().putBoolean("show_profile_threads", false).apply();
        Map<String, Boolean> previous = new HashMap<>(Map.of("58467::20", true, "140592::0", true));
        Map<String, Boolean> overrides = new HashMap<>();
        HookFlags.applyFeatureFlags(settings, previous, overrides, false);
        assertEquals(Map.of("58467::20", false, "140592::0", true), overrides);
        assertTrue(previous.isEmpty());
    }

    @Test
    public void turningHidingOffUsesInstagramDefaultsDespiteOldLocationChoices() {
        settings.edit().putBoolean("show_search_suggested_accounts", false)
                .putBoolean("show_profile_suggested_accounts", false).apply();
        Map<String, Boolean> previous = new HashMap<>(Map.of(
                "130063::0", false, "130063::4", false, "130063::3", false, "130063::2", false,
                "63806::0", true, "33903::2", false));
        Map<String, Boolean> overrides = new HashMap<>();
        HookFlags.applyFeatureFlags(settings, previous, overrides, false);
        assertTrue(overrides.isEmpty());
        assertTrue(previous.isEmpty());
        assertTrue(HookFlags.ownsCatalogEntry("63806::0"));
        assertTrue(HookFlags.ownsCatalogEntry("33903::2"));
        assertTrue(HookFlags.ownsCatalogEntry("130063::0,130063::4,130063::3,130063::2"));
        assertFalse(HookFlags.ownsCatalogEntry("111509::3"));
    }

    @Test
    public void hideSwitchControlsInboxSuggestionsEvenWithAnOldRecommendedDelay() {
        createHost();
        FlagsSharedPref.setStringPref("75196::8", "3000");
        FlagsSharedPref.setStringPref("111509::17", "25");
        SettingsStatus.recommendedFlags = true;
        assertTrue(HookFlags.ownsCatalogEntry("75196::8"));
        assertEquals(Map.of("75196::8", 9_000_000_000L, "111509::17", 25L), HookFlags.loadLongFlags(true));
        assertEquals(Map.of("111509::17", 25L), HookFlags.loadLongFlags(false));

        SettingsStatus.recommendedFlags = false;
        assertEquals(Map.of("75196::8", 9_000_000_000L), HookFlags.loadLongFlags(true));
        assertTrue(HookFlags.loadLongFlags(false).isEmpty());
    }

    public static class Host extends PreferenceActivity {}

    private static Host createHost() {
        Host host = Robolectric.buildActivity(Host.class).create().get();
        Utils.setContext(host.getApplicationContext());
        // Robolectric replaces the Application between tests. Drop the stores cached by the previous one.
        ReflectionHelpers.setField(ReflectionHelpers.getStaticField(SharedPref.class, "INSTANCE"), "sp", null);
        ReflectionHelpers.setField(ReflectionHelpers.getStaticField(FlagsSharedPref.class, "INSTANCE"), "sp", null);
        host.getPreferenceManager().setSharedPreferencesName(Constants.PIKO_SETTINGS);
        return host;
    }

    private static PreferenceScreen open(Host host, String fragmentName) {
        PreferenceScreen screen = host.getPreferenceManager().createPreferenceScreen(host);
        new ScreenBuilder(host, screen, new Helper(host)).buildFragment(fragmentName);
        return screen;
    }

    @Test
    public void actionBarChoicesSurviveScreenRestoreWithoutSavingFlagsInTheLayout() {
        Host host = createHost();
        String profileKey = Settings.ACTION_BAR_USER_PROFILE.key;
        String chatKey = Settings.ACTION_BAR_CHAT.key;
        PreferenceScreen original = open(host, Constants.PIKO_FRAGMENT_ACTION_BAR);
        // Confirming either dialog calls the change listener before Android calls setValues.
        Set<String> profileChoice = Set.of(Constants.AB_SETTINGS_ICON, "THREADS");
        Set<String> chatChoice = Set.of(Constants.AB_SETTINGS_ICON, "BLENDS");
        confirmSelection(original, profileKey, profileChoice);
        confirmSelection(original, chatKey, chatChoice);

        Bundle state = new Bundle();
        original.saveHierarchyState(state);
        PreferenceScreen reopened = open(host, Constants.PIKO_FRAGMENT_ACTION_BAR);
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeBundle(state);
            parcel.setDataPosition(0);
            reopened.restoreHierarchyState(parcel.readBundle(host.getClassLoader()));
        } finally {
            parcel.recycle();
        }

        assertEquals(profileChoice, ((MultiSelectListPreference) reopened.findPreference(profileKey)).getValues());
        assertEquals(chatChoice, ((MultiSelectListPreference) reopened.findPreference(chatKey)).getValues());
        assertEquals(Set.of(Constants.AB_SETTINGS_ICON), settings.getStringSet(profileKey, null));
        assertEquals(Set.of(Constants.AB_SETTINGS_ICON), settings.getStringSet(chatKey, null));
        assertEquals(false, settings.getAll().get("show_profile_muse"));
        assertFalse(settings.contains("show_profile_threads"));
        assertFalse(settings.contains("show_chat_blends"));
    }

    private static void confirmSelection(PreferenceScreen screen, String key, Set<String> selected) {
        MultiSelectListPreference preference = (MultiSelectListPreference) screen.findPreference(key);
        assertTrue(preference.getOnPreferenceChangeListener().onPreferenceChange(preference, selected));
        preference.setValues(selected);
    }

    @Test
    public void flagPatchAloneSavesTheHideSwitchOnlyAfterAClick() {
        checkHideSwitch(false);
    }

    @Test
    public void dedicatedPatchSavesTheHideSwitchOnlyAfterAClick() {
        checkHideSwitch(true);
    }

    private void checkHideSwitch(boolean dedicatedPatch) {
        Host host = createHost();
        SettingsStatus.recommendedFlags = true;
        SettingsStatus.disableDiscoverPeople = dedicatedPatch;
        String key = Settings.hideSuggestedAccounts().key;
        PreferenceScreen screen = open(host, Constants.PIKO_FRAGMENT_DISTRACTION_FREE);
        assertEquals(dedicatedPatch, ((SwitchPreference) screen.findPreference(key)).isChecked());
        assertFalse(settings.contains(key));

        SettingsStatus.disableDiscoverPeople = !dedicatedPatch;
        screen = open(host, Constants.PIKO_FRAGMENT_DISTRACTION_FREE);
        SwitchPreference toggle = (SwitchPreference) screen.findPreference(key);
        assertEquals(!dedicatedPatch, toggle.isChecked());
        assertFalse(settings.contains(key));
        assertSame(toggle, screen.getRootAdapter().getItem(0));
        screen.onItemClick(null, null, 0, 0);
        assertEquals(dedicatedPatch, settings.getAll().get(key));
        assertEquals(dedicatedPatch, ((SwitchPreference) open(host, Constants.PIKO_FRAGMENT_DISTRACTION_FREE)
                .findPreference(key)).isChecked());
    }
}
