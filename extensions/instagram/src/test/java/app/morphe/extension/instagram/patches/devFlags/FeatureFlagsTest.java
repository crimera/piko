/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.devFlags;

import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Parcel;
import android.preference.MultiSelectListPreference;
import android.preference.PreferenceActivity;
import android.preference.EditTextPreference;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.entity.DeveloperOptionsItem;
import app.morphe.extension.instagram.patches.focusLock.FocusLock;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsBackup;
import app.morphe.extension.instagram.settings.SettingsRestart;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.settings.preference.PreferenceHelper;
import app.morphe.extension.instagram.settings.preference.ScreenBuilder;
import app.morphe.extension.instagram.settings.preference.widgets.RecommendedFlagPreference;
import app.morphe.extension.instagram.utils.Pref;
import org.json.JSONObject;
import app.morphe.extension.shared.Utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class FeatureFlagsTest {
    private final SharedPreferences settings = RuntimeEnvironment.getApplication().getSharedPreferences(Constants.PIKO_SETTINGS, 0);

    @After
    public void resetPatchStatus() {
        ReflectionHelpers.callStaticMethod(SettingsRestart.class, "clearPendingRestart");
        ReflectionHelpers.setStaticField(DeveloperOptionsItem.class, "universalIdHelperClassCache", null);
        SettingsStatus.recommendedFlags = false;
        SettingsStatus.disableDiscoverPeople = false;
        SettingsStatus.openReelsOnFollowing = false;
        SettingsStatus.disableSpeedLock = false;
        SettingsStatus.customizeNavigationBar = false;
        SettingsStatus.viewStoriesAnonymously = false;
    }

    @Test
    public void bundledCatalogWorksOfflineAndIgnoresLegacyAndOtherVersionDownloads() throws Exception {
        Host host = create456Host();
        Path files = host.getFilesDir().toPath();
        Path legacy = files.resolve("piko_recommended_flags_v3.json");
        String original = "[{\"code\":\"97046::1\"}]";
        Files.write(legacy, original.getBytes(StandardCharsets.UTF_8));
        Files.write(files.resolve("piko_recommended_flags_458.0.0.58.163.json"),
                catalog("458.0.0.58.163", "{\"code\":\"73245\"}").getBytes(StandardCharsets.UTF_8));
        installCatalog(host, catalog("456.0.0.53.78", "{\"code\":\"93316\"}").getBytes(StandardCharsets.UTF_8));

        assertEquals(List.of("93316"), visibleKeys());
        assertEquals(0L, RecommendedFlags.getLastModified());
        assertEquals(original, new String(Files.readAllBytes(legacy), StandardCharsets.UTF_8));
        SettingsStatus.recommendedFlags = false;
        assertTrue(visibleKeys().isEmpty());
    }

    @Test
    public void wrongCacheVersionFallsBackToTheBundleAndUnknownVersionsStayEmpty() throws Exception {
        Host host = createHost("458.0.0.58.163");
        installCatalog(host, catalog("458.0.0.58.163", "{\"code\":\"73245\"}").getBytes(StandardCharsets.UTF_8));
        Path cache = host.getFilesDir().toPath().resolve("piko_recommended_flags_458.0.0.58.163.json");
        Files.write(cache, catalog("456.0.0.53.78", "{\"code\":\"93316\"}").getBytes(StandardCharsets.UTF_8));
        assertEquals(List.of("73245"), visibleKeys());
        assertEquals(0L, RecommendedFlags.getLastModified());
        assertEquals("", refreshSummary(host));

        createHost("999.0.0.0.0");
        assertTrue(visibleKeys().isEmpty());
        assertTrue(RecommendedFlags.readCatalog(false).activeIds.isEmpty());
    }

    @Test
    public void refreshDateFollowsTheCatalogShownOnScreen() throws Exception {
        String version = "458.0.0.58.163";
        Host host = createHost(version);
        Path cache = host.getFilesDir().toPath().resolve("piko_recommended_flags_" + version + ".json");
        installCatalog(host, catalog(version, "{\"code\":\"73245\"}").getBytes(StandardCharsets.UTF_8));
        String download = catalog(version, "{\"code\":\"125004\"}");
        assertTrue(RecommendedFlags.saveCatalog(download));
        RecommendedFlags.Snapshot downloaded = RecommendedFlags.getSnapshot(false);
        assertEquals(Files.getLastModifiedTime(cache).toMillis(), downloaded.lastModified);
        CharSequence date = refreshSummary(host);
        assertFalse(date.toString().isEmpty());
        assertFalse(RecommendedFlags.saveCatalog("["));
        assertEquals(date, refreshSummary(host));

        Files.write(cache, "[".getBytes(StandardCharsets.UTF_8));
        assertEquals(List.of("73245"), visibleKeys());
        assertEquals(0L, RecommendedFlags.getLastModified());
        assertEquals("", refreshSummary(host));

        // Search can finish building from a snapshot taken before the file changed.
        PreferenceScreen search = host.getPreferenceManager().createPreferenceScreen(host);
        new ScreenBuilder(host, search, new PreferenceHelper(host))
                .buildFragmentForSearch(Constants.PIKO_FRAGMENT_REC_FLAGS, downloaded);
        assertEquals(date, search.findPreference("piko_rec_flags_refresh_file").getSummary());

        assertTrue(RecommendedFlags.saveCatalog(download));
        assertEquals(List.of("125004"), visibleKeys());
        assertFalse(refreshSummary(host).toString().isEmpty());
    }

    private static CharSequence refreshSummary(Host host) {
        host.getPreferenceManager().setSharedPreferencesName(Constants.REC_FLAGS);
        return open(host, Constants.PIKO_FRAGMENT_REC_FLAGS).findPreference("piko_rec_flags_refresh_file").getSummary();
    }

    private static String catalog(String version, String entries) {
        return "{\"version\":\"" + version + "\",\"flags\":[" + entries + "]}";
    }

    static void installCatalog(Host host, byte[] data) throws Exception {
        SettingsStatus.recommendedFlags = true;
        Path apk = host.getCacheDir().toPath().resolve("flags.apk");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(apk))) {
            zip.putNextEntry(new ZipEntry("assets/piko/recommended_flags.json"));
            zip.write(data);
        }
        ReflectionHelpers.callInstanceMethod(host.getApplicationContext().getAssets(),
                "addAssetPath", ReflectionHelpers.ClassParameter.from(String.class, apk.toString()));
    }

    private static List<String> visibleKeys() {
        return RecommendedFlags.getFlags(false).stream()
                .map(flag -> flag.getCode().key).collect(Collectors.toList());
    }

    @Test
    public void on458OnlyAvailableFlagsAreShownAndAppliedWithoutLosingSavedChoices() throws Exception {
        Host host = createHost("458.0.0.58.163");
        String group = "122162::2,122162::3";
        installCatalog(host, catalog("458.0.0.58.163",
                "{\"key\":\"" + group + "\",\"code\":\"122162::3\"},"
                        + "{\"code\":\"111509::17\",\"type\":\"long\"},"
                        + "{\"code\":\"64571::4\",\"type\":\"double\"},"
                        + "{\"code\":\"90917::0\",\"type\":\"string\"}").getBytes(StandardCharsets.UTF_8));
        SharedPreferences choices = host.getSharedPreferences(Constants.REC_FLAGS, 0);
        choices.edit().putString(group, "disable").putString("97046::1", "enable")
                .putString("80122::1", "80").putString("111509::17", "25")
                .putString("64571::4", "double:0.5").putString("64571::9", "double:0.1")
                .putString("90917::0", "string:allowed").putString("141766::2", "string:unavailable").commit();

        assertEquals(List.of(group, "111509::17", "64571::4", "90917::0"), visibleKeys());
        assertTrue(RecommendedFlags.getFlags(false).get(0).isModified());
        loadSavedChoices();
        assertEquals(Boolean.FALSE, HookFlags.handleBoolFlags(id(122162, 3)));
        assertNull(HookFlags.handleBoolFlags(id(122162, 2)));
        assertNull(HookFlags.handleBoolFlags(id(97046, 1)));
        assertEquals(Long.valueOf(25), HookFlags.handleLongFlags(id(111509, 17)));
        assertNull(HookFlags.handleLongFlags(id(80122, 1)));
        assertEquals(Double.valueOf(0.5), HookFlags.handleDoubleFlags(id(64571, 4)));
        assertNull(HookFlags.handleDoubleFlags(id(64571, 9)));
        assertEquals("allowed", HookFlags.handleStringFlags(id(90917, 0)));
        assertNull(HookFlags.handleStringFlags(id(141766, 2)));
        assertEquals("disable", choices.getString(group, null));
        assertEquals("80", choices.getString("80122::1", null));
    }

    @Test
    public void groupChoiceSkipsExcludedFieldsWithoutChangingOtherFieldsOrSavedKeys() throws Exception {
        Host host = createHost("458.0.0.58.163");
        String key = "125004::0,125004::2";
        String entries = "{\"code\":\"125004\"},{\"key\":\"" + key + "\",\"code\":\"125004::2\"}";
        String restricted = "{\"version\":\"458.0.0.58.163\",\"flags\":[" + entries + "],"
                + "\"groupFields\":{\"125004\":[\"125004::1\",\"125004::2\"]}}";
        installCatalog(host, restricted.getBytes(StandardCharsets.UTF_8));
        SharedPreferences choices = host.getSharedPreferences(Constants.REC_FLAGS, 0);
        choices.edit().putString("125004", "enable").putString(key, "disable").commit();

        loadSavedChoices();
        assertNull(HookFlags.handleBoolFlags(id(125004, 0)));
        assertEquals(Boolean.TRUE, HookFlags.handleBoolFlags(id(125004, 1)));
        assertEquals(Boolean.TRUE, HookFlags.handleBoolFlags(id(125004, 2)));
        assertEquals("enable", choices.getString("125004", null));
        assertEquals("disable", choices.getString(key, null));

        choices.edit().putString(key, "default").commit();
        assertFalse(RecommendedFlags.saveCatalog(restricted.replace("125004::1", "999::1")));
        assertFalse(SettingsRestart.promptRestartIfPending(host));
        String restored = "{\"code\":\"125004\"},{\"code\":\"" + key + "\"}";
        assertTrue(RecommendedFlags.saveCatalog(catalog("458.0.0.58.163", restored)));
        assertTrue(SettingsRestart.promptRestartIfPending(host));
        loadSavedChoices();
        assertEquals(Boolean.TRUE, HookFlags.handleBoolFlags(id(125004, 0)));
    }

    @Test
    public void refreshRequiresRestartOnlyWhenSavedOverridesChange() throws Exception {
        String version = "458.0.0.58.163";
        Host host = createHost(version);
        String key = "122162::2,122162::3";
        String original = catalog(version, "{\"code\":\"" + key + "\"},{\"code\":\"73245\"}");
        installCatalog(host, original.getBytes(StandardCharsets.UTF_8));
        host.getSharedPreferences(Constants.REC_FLAGS, 0).edit()
                .putString(key, "disable").putString("73245", "default").commit();
        loadSavedChoices();

        assertTrue(RecommendedFlags.saveCatalog(catalog(version, "{\"code\":\"" + key + "\",\"desc\":\"Updated\"}")));
        assertFalse(RecommendedFlags.saveCatalog("invalid"));
        assertFalse(SettingsRestart.promptRestartIfPending(host));

        String partial = catalog(version, "{\"key\":\"" + key + "\",\"code\":\"122162::3\"}");
        assertTrue(RecommendedFlags.saveCatalog(partial));
        assertEquals(Set.of("122162::3"), RecommendedFlags.readCatalog(false).activeIds);
        assertTrue(SettingsRestart.promptRestartIfPending(host));
        assertTrue(RecommendedFlags.saveCatalog(original));
        assertFalse(SettingsRestart.promptRestartIfPending(host));
    }

    @Test
    public void failedReplacementKeepsTheBundleAndDoesNotRequestRestart() throws Exception {
        String version = "458.0.0.58.163";
        Host host = createHost(version);
        String original = catalog(version, "{\"code\":\"111509::17\",\"type\":\"long\"}");
        installCatalog(host, original.getBytes(StandardCharsets.UTF_8));
        host.getSharedPreferences(Constants.REC_FLAGS, 0).edit().putString("111509::17", "25").commit();
        Path cache = host.getFilesDir().toPath().resolve("piko_recommended_flags_" + version + ".json");
        Files.createDirectories(cache.resolve("occupied"));

        assertFalse(RecommendedFlags.saveCatalog(catalog(version, "{\"code\":\"73245\"}")));
        assertEquals(List.of("111509::17"), visibleKeys());
        assertFalse(SettingsRestart.promptRestartIfPending(host));
    }

    @Test
    public void refreshingCatalogChangesCategoriesAndKeepsSavedChoices() throws Exception {
        Host host = create456Host();
        String savedButton = "126311::1,133789::0";
        SharedPreferences choices = host.getSharedPreferences(Constants.REC_FLAGS, 0);
        choices.edit().putString(savedButton, "enable").commit();

        String before = catalog("456.0.0.53.78", "{\"code\":\"" + savedButton + "\",\"category\":\"feed\"},"
                + "{\"code\":\"106214::41\",\"category\":\"quality\"},"
                + "{\"code\":\"159126::7\",\"category\":\"quality\"},"
                + "{\"code\":\"117613::0\",\"category\":\"other\"}");
        installCatalog(host, before.getBytes(StandardCharsets.UTF_8));
        assertEquals(List.of("feed", "quality", "quality", "other"), RecommendedFlags.getFlags(false).stream()
                .map(flag -> flag.getCategory().id).collect(Collectors.toList()));

        String after = before.replace("\"feed\"", "\"search\"").replace("\"quality\"", "\"video_calls\"")
                .replace("\"other\"", "\"navigation\"");
        assertTrue(RecommendedFlags.saveCatalog(after));
        assertTrue(RecommendedFlags.getLastModified() > 0L);
        assertFalse(RecommendedFlags.saveCatalog(before.replace("456.0.0.53.78", "458.0.0.58.163")));
        assertFalse(RecommendedFlags.saveCatalog("["));
        assertFalse(RecommendedFlags.saveCatalog(catalog("456.0.0.53.78", "{\"code\":\"\"}")));
        assertFalse(RecommendedFlags.saveCatalog(catalog("456.0.0.53.78", "{\"code\":\"2\",\"key\":\"1,3\"}")));
        List<Flag> refreshed = RecommendedFlags.getFlags(false);
        assertEquals(List.of("search", "video_calls", "video_calls", "navigation"), refreshed.stream()
                .map(flag -> flag.getCategory().id).collect(Collectors.toList()));
        assertEquals(savedButton, refreshed.get(0).getCode().key);
        assertTrue(refreshed.get(0).isModified());
    }

    @Test
    public void backupKeepsV3GroupKeysWhile456AppliesOnlyAvailableMembers() throws Exception {
        Host host = create456Host();
        SharedPreferences choices = host.getSharedPreferences(Constants.REC_FLAGS, 0);
        String uploads = "23744::0,55416::7,76431::0,116170::0";
        installCatalog(host, catalog("456.0.0.53.78",
                "{\"code\":\"23744::0,55416::7,76431::0\",\"key\":\"" + uploads + "\"}").getBytes(StandardCharsets.UTF_8));
        choices.edit().putString(uploads, "disable").putString("23744::0", "enable")
                .putString("97046::1", "enable").commit();

        ByteArrayOutputStream backup = new ByteArrayOutputStream();
        SettingsBackup.write(host, backup);
        choices.edit().clear().commit();
        SettingsBackup.restore(host, new ByteArrayInputStream(backup.toByteArray()));
        assertEquals("disable", choices.getString(uploads, null));
        assertEquals("enable", choices.getString("97046::1", null));
        assertFalse(choices.contains("23744::0,55416::7,76431::0"));

        loadSavedChoices();
        assertEquals(Boolean.FALSE, HookFlags.handleBoolFlags(id(23744, 0)));
        assertEquals(Boolean.FALSE, HookFlags.handleBoolFlags(id(55416, 7)));
        assertEquals(Boolean.FALSE, HookFlags.handleBoolFlags(id(76431, 0)));
        assertNull(HookFlags.handleBoolFlags(id(116170, 0)));
        assertNull(HookFlags.handleBoolFlags(id(97046, 1)));
        choices.edit().putString(uploads, "default").commit();
        loadSavedChoices();
        assertNull(HookFlags.handleBoolFlags(id(23744, 0)));
    }

    private static long id(long group, long field) {
        return (group << 32) | (field << 16);
    }

    private static void loadSavedChoices() {
        // Simulate a fresh process. Other patches populate BOOL_FLAGS before load() runs.
        ReflectionHelpers.setStaticField(HookFlags.class, "BOOL_FLAGS", new HashMap<String, Boolean>());
        ReflectionHelpers.setStaticField(DeveloperOptionsItem.class, "universalIdHelperClassCache", TestFlagIds.class);
        SettingsStatus.recommendedFlags = true;
        HookFlags.load();
    }

    // Stand in for Instagram's ID lookup, using the high word as the test flag's group ID.
    public static class TestFlagIds {
        public static int A00(long specifier) {
            return (int) (specifier >>> 32);
        }
    }

    @Test
    public void captionCommentSheetsFollowDisableCommentsAndFocusLockExpiry() throws Exception {
        createHost("458.0.0.58.163");
        long feed = 103882L << 32;
        long reels = (99585L << 32) | (1L << 16);
        Map<String, Boolean> original = ReflectionHelpers.getStaticField(HookFlags.class, "BOOL_FLAGS");
        ReflectionHelpers.setStaticField(DeveloperOptionsItem.class, "universalIdHelperClassCache", TestFlagIds.class);
        try {
            ReflectionHelpers.setStaticField(HookFlags.class, "BOOL_FLAGS", new HashMap<String, Boolean>());
            SettingsStatus.disableComments = false;
            SettingsStatus.recommendedFlags = false;
            settings.edit().putBoolean(Settings.DISABLE_COMMENTS.key, true).apply();
            HookFlags.load();
            assertNull(HookFlags.handleBoolFlags(feed));

            SettingsStatus.disableComments = true;
            assertEquals(Boolean.FALSE, HookFlags.handleBoolFlags(feed));
            assertEquals(Boolean.FALSE, HookFlags.handleBoolFlags(reels));
            assertNull(HookFlags.handleBoolFlags(99585L << 32)); // ig4a_reels_caption_learn_more::is_enabled_for_ads
            assertNull(HookFlags.handleBoolFlags(86275L << 32)); // ig_android_reels_watch_and_comment::is_enabled

            settings.edit().putBoolean(Settings.DISABLE_COMMENTS.key, false).apply();
            SettingsStatus.recommendedFlags = true;
            FlagsSharedPref.setStringPref("103882::0", "enable"); // ig_android_feed_caption_post_tap::show_caption_sheet
            HookFlags.load();
            assertEquals(Boolean.TRUE, HookFlags.handleBoolFlags(feed));
            assertNull(HookFlags.handleBoolFlags(reels));

            Pref.setFocusLockFormat("2");
            SharedPref.setBooleanPref(FocusLock.SELECTION_PREFIX + Settings.DISABLE_COMMENTS.key, true);
            Pref.setFocusLockUntil(String.valueOf(System.currentTimeMillis() + 60_000));
            assertEquals(Boolean.FALSE, HookFlags.handleBoolFlags(feed));
            assertEquals(Boolean.FALSE, HookFlags.handleBoolFlags(reels));
            Pref.setFocusLockUntil(String.valueOf(System.currentTimeMillis() - 1));
            assertEquals(Boolean.TRUE, HookFlags.handleBoolFlags(feed));
            assertNull(HookFlags.handleBoolFlags(reels));
        } finally {
            SettingsStatus.disableComments = false;
            SettingsStatus.recommendedFlags = false;
            ReflectionHelpers.setStaticField(DeveloperOptionsItem.class, "universalIdHelperClassCache", null);
            ReflectionHelpers.setStaticField(HookFlags.class, "BOOL_FLAGS", original);
        }
    }

    private Boolean inboxActionBarOverride() {
        Map<String, Boolean> overrides = new HashMap<>();
        HookFlags.applyFeatureFlags(settings, new HashMap<>(), overrides, false);
        return overrides.get("77074::0");
    }

    @Test
    public void inboxKeepsSettingsAfterSavedIsRemoved() {
        createHost();
        SettingsStatus.customizeNavigationBar = true;
        SharedPref.setSetPref(Settings.ACTION_BAR_INBOX.key,
                Set.of(Constants.AB_SETTINGS_ICON, Constants.AB_SAVED_ICON));
        assertEquals(Boolean.TRUE, inboxActionBarOverride());

        SharedPref.setSetPref(Settings.ACTION_BAR_INBOX.key, Set.of(Constants.AB_SETTINGS_ICON));
        assertEquals(Boolean.TRUE, inboxActionBarOverride());

        SettingsStatus.customizeNavigationBar = false;
        assertEquals(Boolean.TRUE, inboxActionBarOverride());
    }

    @Test
    public void inboxOverridesTheNativeHeaderOnlyForAvailableButtons() {
        createHost();
        SettingsStatus.customizeNavigationBar = true;
        SharedPref.setSetPref(Settings.ACTION_BAR_MAIN_FEED.key, Set.of(Constants.AB_SAVED_ICON));
        SharedPref.setSetPref(Settings.ACTION_BAR_INBOX.key, Set.of());
        assertNull(inboxActionBarOverride());

        SharedPref.setSetPref(Settings.ACTION_BAR_INBOX.key, Set.of(Constants.AB_SAVED_ICON));
        SettingsStatus.customizeNavigationBar = false;
        assertNull(inboxActionBarOverride());
        assertTrue(Pref.inboxActionBarButtons().isEmpty());
        SettingsStatus.customizeNavigationBar = true;
        assertEquals(Boolean.TRUE, inboxActionBarOverride());
        assertEquals(Set.of(Constants.AB_SAVED_ICON), Pref.inboxActionBarButtons());

        SharedPref.setSetPref(Settings.ACTION_BAR_INBOX.key, Set.of(Constants.AB_GHOST_MODE_ICON));
        assertNull(inboxActionBarOverride());
        SettingsStatus.viewStoriesAnonymously = true;
        assertEquals(Boolean.TRUE, inboxActionBarOverride());
    }

    @Test
    public void followingStartKeepsBothReelsFeedsAvailableWithoutChangingTheHomeFeed() {
        createHost();
        Map<String, Boolean> overrides = new HashMap<>();
        SettingsStatus.openReelsOnFollowing();
        HookFlags.applyFeatureFlags(settings, new HashMap<>(), overrides, false);
        assertTrue(overrides.isEmpty());

        settings.edit().putBoolean(Settings.OPEN_REELS_ON_FOLLOWING.key, true).apply();
        HookFlags.applyFeatureFlags(settings, new HashMap<>(), overrides, false);
        assertEquals(Map.of("100761::3", true, "100761::11", true), overrides);

        SettingsStatus.openReelsOnFollowing = false;
        overrides.clear();
        HookFlags.applyFeatureFlags(settings, new HashMap<>(), overrides, false);
        assertTrue(overrides.isEmpty());
    }

    @Test
    public void speedLockIsOnlyDisabledWhenThePatchIsIncludedAndTheOptionIsOn() {
        createHost();
        Map<String, Boolean> overrides = new HashMap<>();
        HookFlags.applyFeatureFlags(settings, new HashMap<>(), overrides, false);
        assertTrue(overrides.isEmpty());

        // The option is off by default even when the patch is included.
        SettingsStatus.disableSpeedLock();
        HookFlags.applyFeatureFlags(settings, new HashMap<>(), overrides, false);
        assertTrue(overrides.isEmpty());

        settings.edit().putBoolean(Settings.DISABLE_SPEED_LOCK.key, true).apply();
        HookFlags.applyFeatureFlags(settings, new HashMap<>(), overrides, false);
        assertEquals(Map.of("84259::55", false, "84259::61", false, "127920::92", false), overrides);

        SettingsStatus.disableSpeedLock = false;
        overrides.clear();
        HookFlags.applyFeatureFlags(settings, new HashMap<>(), overrides, false);
        assertTrue(overrides.isEmpty());
    }

    @Test
    public void hidingSuggestionsChangesVisibilityWithoutChangingTheSearchLayout() {
        settings.edit().putBoolean("show_search_suggested_accounts", true)
                .putBoolean("show_profile_suggested_accounts", true).apply();
        Map<String, Boolean> previous = new HashMap<>(Map.of(
                "130063::0", true, // ig_su_in_search_null_state_fbid::is_enabled
                "130063::4", true, // ig_su_in_search_null_state_fbid::should_read_params_from_fbid_mc
                "130063::3", true, // ig_su_in_search_null_state_fbid::is_blue_follow_button_enabled
                "130063::2", true, // ig_su_in_search_null_state_fbid::new_see_all_label_enabled
                "63806::0", true, // ig_su_in_search_null_state::is_enabled
                "33903::2", true, // ig_account_discovery_launcher::self_profile_chaining_enabled
                "110765::0", true, // ig_su_stories_netego_migration::is_enabled
                "119286::4", true, // ig_android_stories_midcard_platform::enable_su_midcard
                "111509::3", true)); // ig_search_ta_nullstate_suggestions::is_android_enabled
        Map<String, Boolean> overrides = new HashMap<>();
        HookFlags.applyFeatureFlags(settings, previous, overrides, true);
        assertEquals(Map.of(
                "130063::0", false, // ig_su_in_search_null_state_fbid::is_enabled
                "63806::0", false, // ig_su_in_search_null_state::is_enabled
                "33903::2", false, // ig_account_discovery_launcher::self_profile_chaining_enabled
                "110765::0", false, // ig_su_stories_netego_migration::is_enabled
                "119286::4", false, // ig_android_stories_midcard_platform::enable_su_midcard
                "80010::0", true), overrides); // ig4a_direct_remove_suggestions::should_remove_suggestions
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
                "110765::0", false, // ig_su_stories_netego_migration::is_enabled
                "119286::4", false, // ig_android_stories_midcard_platform::enable_su_midcard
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
    public void oldInboxDelayDoesNotOverrideTheHideSwitch() {
        createHost();
        FlagsSharedPref.setStringPref("75196::8", "3000"); // igd_inbox_fetch_optimizations::null_state_suggestions_queries_delay_ms
        FlagsSharedPref.setStringPref("111509::17", "25"); // ig_search_ta_nullstate_suggestions::android_max_recent_count
        SettingsStatus.recommendedFlags = true;
        assertTrue(HookFlags.ownsCatalogEntry("75196::8")); // igd_inbox_fetch_optimizations::null_state_suggestions_queries_delay_ms
        assertEquals(Map.of("111509::17", 25L), HookFlags.loadLongFlags()); // ig_search_ta_nullstate_suggestions::android_max_recent_count
        SettingsStatus.recommendedFlags = false;
        assertTrue(HookFlags.loadLongFlags().isEmpty());
    }

    @Test
    public void inboxSuggestionsRespectBothPatchesAndKeepFollowRequests() {
        createHost();
        SettingsStatus.disableDiscoverPeople = true;
        SettingsStatus.recommendedFlags = false;
        HookFlags.load();
        assertTrue(HookFlags.hideInboxSuggestions("suggested_accounts_to_follow"));
        assertTrue(HookFlags.hideInboxSuggestions("people_who_follow_you"));
        assertTrue(HookFlags.hideInboxSuggestions("message_suggestions"));
        assertFalse(HookFlags.hideInboxSuggestions("pending_follow_requests"));
        assertFalse(HookFlags.hideInboxSuggestions("unknown"));
        assertFalse(HookFlags.hideInboxSuggestions(null));

        SettingsStatus.disableDiscoverPeople = false;
        SettingsStatus.recommendedFlags = true;
        HookFlags.load();
        assertFalse(HookFlags.hideInboxSuggestions("message_suggestions"));
        settings.edit().putBoolean(Settings.hideSuggestedAccounts().key, true).commit();
        HookFlags.load();
        assertTrue(HookFlags.hideInboxSuggestions("message_suggestions"));

        SettingsStatus.recommendedFlags = false;
        HookFlags.load();
        assertFalse(HookFlags.hideInboxSuggestions("message_suggestions"));
    }

    public static class Host extends PreferenceActivity {}

    private static Host create456Host() throws PackageManager.NameNotFoundException {
        return createHost("456.0.0.53.78");
    }

    static Host createHost(String versionName) throws PackageManager.NameNotFoundException {
        Host host = createHost();
        PackageInfo info = host.getPackageManager().getPackageInfo(host.getPackageName(), 0);
        info.versionName = versionName;
        shadowOf(host.getPackageManager()).installPackage(info);
        // The shared library caches the first version it reads across Robolectric hosts.
        ReflectionHelpers.setStaticField(Utils.class, "versionName", null);
        return host;
    }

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
        new ScreenBuilder(host, screen, new PreferenceHelper(host)).buildFragment(fragmentName);
        return screen;
    }

    @Test
    public void typedChoicesSurviveEditingWithoutChangingTheirType() throws Exception {
        Host host = createHost();
        host.getPreferenceManager().setSharedPreferencesName(Constants.REC_FLAGS);
        PreferenceScreen screen = host.getPreferenceManager().createPreferenceScreen(host);
        SharedPreferences choices = host.getSharedPreferences(Constants.REC_FLAGS, 0);
        for (String type : new String[]{"double", "string"}) {
            String code = type.equals("double") ? "64571::4" : "90917::0";
            Flag flag = new Flag(new JSONObject().put("type", type).put("code", code).put("name", type));
            EditTextPreference preference = (EditTextPreference) RecommendedFlagPreference.create(host, flag, false);
            screen.addPreference(preference);
            String[] inputs = type.equals("double") ? new String[]{"0.0001"} : new String[]{"default", "42", "A\nB", ""};
            for (String input : inputs) {
                preference.getOnPreferenceChangeListener().onPreferenceChange(preference, input);
                assertEquals(input, flag.getType().inputText(preference.getText()));
                assertTrue(flag.isModified());
                assertEquals(type.equals("double") ? Double.valueOf(input) : input,
                        FlagsSharedPref.extendedOverrides(choices.getAll()).get(code));
                ReflectionHelpers.callInstanceMethod(preference, "showDialog",
                        ReflectionHelpers.ClassParameter.from(Bundle.class, null));
                assertEquals(input, preference.getEditText().getText().toString());
                preference.getDialog().dismiss();
            }
        }
        assertEquals("default", FlagType.DOUBLE.fromInput("64571::4", ""));
        assertThrows(NumberFormatException.class, () -> FlagType.DOUBLE.fromInput("109125::1", "0.5"));
        assertThrows(NumberFormatException.class, () -> FlagType.DOUBLE.fromInput("64571::9", "NaN"));
        assertTrue(FlagsSharedPref.extendedOverrides(Map.of("64571::4", "default", "90917::0", "default")).isEmpty());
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
