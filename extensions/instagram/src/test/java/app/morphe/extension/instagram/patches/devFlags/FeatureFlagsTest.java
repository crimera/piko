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
                "130063::0", true, // ig_su_in_search_null_state_fbid::is_enabled
                "130063::4", true, // ig_su_in_search_null_state_fbid::should_read_params_from_fbid_mc
                "130063::3", true, // ig_su_in_search_null_state_fbid::is_blue_follow_button_enabled
                "130063::2", true, // ig_su_in_search_null_state_fbid::new_see_all_label_enabled
                "63806::0", true, // ig_su_in_search_null_state::is_enabled
                "33903::2", true, // ig_account_discovery_launcher::self_profile_chaining_enabled
                "111509::3", true)); // ig_search_ta_nullstate_suggestions::is_android_enabled
        Map<String, Boolean> overrides = new HashMap<>();
        HookFlags.applyFeatureFlags(settings, previous, overrides, true);
        assertEquals(Map.of(
                "130063::0", false, // ig_su_in_search_null_state_fbid::is_enabled
                "63806::0", false, // ig_su_in_search_null_state::is_enabled
                "33903::2", false), overrides); // ig_account_discovery_launcher::self_profile_chaining_enabled
        assertEquals(Map.of("111509::3", true), previous); // ig_search_ta_nullstate_suggestions::is_android_enabled
    }

    @Test
    public void priorChoicesMoveWithoutOverridingUntouchedButtonsOrSearchAI() {
        Map<String, Boolean> previous = new HashMap<>(Map.of(
                "76757::0", false, // ig_android_blends_fbid::enable_thread_header_entrypoint
                "58467::20", false, // ig_spain_growth::is_ig_to_p92_app_switcher_enabled_android
                "111509::3", true)); // ig_search_ta_nullstate_suggestions::is_android_enabled
        Map<String, Boolean> overrides = new HashMap<>();
        HookFlags.applyFeatureFlags(settings, previous, overrides, false);
        assertEquals(Map.of(
                "76757::0", false, // ig_android_blends_fbid::enable_thread_header_entrypoint
                "58467::20", false), overrides); // ig_spain_growth::is_ig_to_p92_app_switcher_enabled_android
        assertEquals(Map.of("111509::3", true), previous); // ig_search_ta_nullstate_suggestions::is_android_enabled
        assertTrue(HookFlags.ownsCatalogEntry("58467::20")); // ig_spain_growth::is_ig_to_p92_app_switcher_enabled_android
    }

    @Test
    public void changingThreadsPreservesTheSeparateMuseChoice() {
        settings.edit().putBoolean("show_profile_threads", false).apply();
        Map<String, Boolean> previous = new HashMap<>(Map.of(
                "58467::20", true, // ig_spain_growth::is_ig_to_p92_app_switcher_enabled_android
                "140592::0", true)); // ig_profile_hatch_nav_bar_upsell::is_hatch_icon_in_self_nav_bar_enabled
        Map<String, Boolean> overrides = new HashMap<>();
        HookFlags.applyFeatureFlags(settings, previous, overrides, false);
        assertEquals(Map.of(
                "58467::20", false, // ig_spain_growth::is_ig_to_p92_app_switcher_enabled_android
                "140592::0", true), overrides); // ig_profile_hatch_nav_bar_upsell::is_hatch_icon_in_self_nav_bar_enabled
        assertTrue(previous.isEmpty());
    }

    @Test
    public void turningHidingOffUsesInstagramDefaultsDespiteOldLocationChoices() {
        settings.edit().putBoolean("show_search_suggested_accounts", false)
                .putBoolean("show_profile_suggested_accounts", false).apply();
        Map<String, Boolean> previous = new HashMap<>(Map.of(
                "130063::0", false, // ig_su_in_search_null_state_fbid::is_enabled
                "130063::4", false, // ig_su_in_search_null_state_fbid::should_read_params_from_fbid_mc
                "130063::3", false, // ig_su_in_search_null_state_fbid::is_blue_follow_button_enabled
                "130063::2", false, // ig_su_in_search_null_state_fbid::new_see_all_label_enabled
                "63806::0", true, // ig_su_in_search_null_state::is_enabled
                "33903::2", false)); // ig_account_discovery_launcher::self_profile_chaining_enabled
        Map<String, Boolean> overrides = new HashMap<>();
        HookFlags.applyFeatureFlags(settings, previous, overrides, false);
        assertTrue(overrides.isEmpty());
        assertTrue(previous.isEmpty());
        assertTrue(HookFlags.ownsCatalogEntry("63806::0")); // ig_su_in_search_null_state::is_enabled
        assertTrue(HookFlags.ownsCatalogEntry("33903::2")); // ig_account_discovery_launcher::self_profile_chaining_enabled
        // 130063::0 = ig_su_in_search_null_state_fbid::is_enabled
        // 130063::4 = ig_su_in_search_null_state_fbid::should_read_params_from_fbid_mc
        // 130063::3 = ig_su_in_search_null_state_fbid::is_blue_follow_button_enabled
        // 130063::2 = ig_su_in_search_null_state_fbid::new_see_all_label_enabled
        assertTrue(HookFlags.ownsCatalogEntry("130063::0,130063::4,130063::3,130063::2"));
        assertFalse(HookFlags.ownsCatalogEntry("111509::3")); // ig_search_ta_nullstate_suggestions::is_android_enabled
    }

    @Test
    public void hideSwitchControlsInboxSuggestionsEvenWithAnOldRecommendedDelay() {
        createHost();
        FlagsSharedPref.setStringPref("75196::8", "3000"); // igd_inbox_fetch_optimizations::null_state_suggestions_queries_delay_ms
        FlagsSharedPref.setStringPref("111509::17", "25"); // ig_search_ta_nullstate_suggestions::android_max_recent_count
        SettingsStatus.recommendedFlags = true;
        assertTrue(HookFlags.ownsCatalogEntry("75196::8")); // igd_inbox_fetch_optimizations::null_state_suggestions_queries_delay_ms
        assertEquals(Map.of(
                "75196::8", 9_000_000_000L, // igd_inbox_fetch_optimizations::null_state_suggestions_queries_delay_ms
                "111509::17", 25L), HookFlags.loadLongFlags(true)); // ig_search_ta_nullstate_suggestions::android_max_recent_count
        assertEquals(Map.of("111509::17", 25L), HookFlags.loadLongFlags(false)); // ig_search_ta_nullstate_suggestions::android_max_recent_count

        SettingsStatus.recommendedFlags = false;
        assertEquals(Map.of("75196::8", 9_000_000_000L), HookFlags.loadLongFlags(true)); // igd_inbox_fetch_optimizations::null_state_suggestions_queries_delay_ms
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
