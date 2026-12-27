/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.loader.AssetsProvider;
import android.content.res.loader.ResourcesLoader;
import android.content.res.loader.ResourcesProvider;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.preference.PreferenceFragment;
import android.preference.PreferenceManager;
import android.preference.PreferenceScreen;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.preference.widgets.SeedColorPreference;
import app.morphe.extension.instagram.theme.MaterialYouState.Seeds;
import app.morphe.extension.instagram.theme.MaterialYouTheme.ColorTarget;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class MaterialYouSeedRetryTest {
    private static final int SEED = 0xff4285f4;
    private Activity activity;

    public static class TestActivity extends Activity {
        int recreations;

        @Override
        public void recreate() {
            recreations++;
        }
    }

    @Before
    public void setUp() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        Utils.setContext(activity.getApplicationContext());
        // Robolectric replaces the Application between tests. Drop the store cached by the previous one.
        ReflectionHelpers.setField(ReflectionHelpers.getStaticField(SharedPref.class, "INSTANCE"), "sp", null);
        SharedPref.setStringPref(Settings.MATERIAL_YOU_SEED_COLOR.key, "4285f4");
    }

    @After
    public void tearDown() {
        for (ResourcesLoader loader : loaders().values()) {
            List<ResourcesProvider> providers = loader.getProviders();
            loader.clearProviders();
            providers.forEach(ResourcesProvider::close);
        }
        loaders().clear();
        ReflectionHelpers.setStaticField(MaterialYouThemeAPI31.class, "applicationContext", null);
        TestTables.failAt = 0;
    }

    private static Map<?, ResourcesLoader> loaders() {
        return ReflectionHelpers.getStaticField(MaterialYouThemeAPI31.class, "LOADERS");
    }

    @Implements(ResourcesProvider.class)
    public static class TestTables {
        static int failAt;

        @Implementation
        protected static ResourcesProvider loadFromTable(ParcelFileDescriptor fd, AssetsProvider assets) {
            if (failAt > 0 && --failAt == 0) throw new IllegalStateException("Table unavailable");
            return ResourcesProvider.empty(new AssetsProvider() {});
        }
    }

    private static Seeds both(Integer seed) {
        return new Seeds(seed, seed, false);
    }

    private void initializeOverlays(Integer seed) throws Exception {
        // Only the provider factory is stubbed. The loaders still track real provider references.
        File apk = new File(activity.getCacheDir(), "themes.apk");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(apk))) {
            for (String name : List.of("material_you_light", "material_you_dark", "amoled",
                    "amoled_material_you", "material_you_light_seed", "material_you_dark_seed",
                    "amoled_material_you_seed", "material_you_light_white", "material_you_light_white_seed")) {
                zip.putNextEntry(new ZipEntry("assets/piko/" + name + ".arsc"));
                zip.write(new byte[]{8, 0, 0, 0x1c, 8, 0, 0x5a, 1});
                zip.closeEntry();
            }
        }
        ReflectionHelpers.callInstanceMethod(activity.getApplicationContext().getAssets(),
                "addAssetPath", ReflectionHelpers.ClassParameter.from(String.class, apk.getPath()));
        MaterialYouThemeAPI31.initialize(activity, both(seed));
        assertEquals(4, loaders().size());
    }

    private static void assertDetachedTableStillValid(ResourcesProvider provider) {
        assertEquals(0, (int) ReflectionHelpers.getField(provider, "mOpenCount"));
        // Robolectric uses empty tables. A fresh loader rejects a provider closed too early.
        ResourcesLoader reader = new ResourcesLoader();
        reader.addProvider(provider);
        reader.clearProviders();
    }

    @Test
    @Config(shadows = TestTables.class)
    public void changingAndClearingColorsReusesLoadersWithoutInvalidatingOldTables() throws Exception {
        initializeOverlays(null);
        List<ResourcesLoader> original = new ArrayList<>(loaders().values());
        for (Integer seed : new Integer[]{0xff808080, null, SEED, 0xff4caf50, null}) {
            List<ResourcesProvider> previous = new ArrayList<>();
            for (ResourcesLoader loader : original) previous.add(loader.getProviders().get(0));
            assertTrue(MaterialYouThemeAPI31.setSeedColor(both(seed)));
            assertEquals(original, new ArrayList<>(loaders().values()));
            int changed = 0;
            for (int i = 0; i < original.size(); i++) {
                List<ResourcesProvider> current = original.get(i).getProviders();
                assertEquals(1, current.size());
                if (current.get(0) != previous.get(i)) {
                    assertDetachedTableStillValid(previous.get(i));
                    changed++;
                }
            }
            assertEquals(3, changed);
        }
    }

    @Test
    @Config(shadows = TestTables.class)
    public void failedSecondSwapRestoresBothModesAndCustomColor() throws Exception {
        initializeOverlays(null);
        SharedPreferences settings = activity.getSharedPreferences(Constants.PIKO_SETTINGS, 0);
        settings.edit().putString(Settings.MATERIAL_YOU_SEED_COLOR.key, "")
                .putString(Settings.MATERIAL_YOU_LIGHT_COLOR.key, "common")
                .putString(Settings.MATERIAL_YOU_DARK_COLOR.key, "common").commit();
        List<ResourcesProvider> published = new ArrayList<>();
        ResourcesLoader failing = new ResourcesLoader() {
            @Override
            public void setProviders(List<ResourcesProvider> providers) {
                super.setProviders(providers);
                if (published.isEmpty()) {
                    published.addAll(providers);
                    throw new IllegalStateException("Notification failed after provider swap");
                }
            }
        };
        loaders().replaceAll((mode, loader) -> {
            if (!mode.toString().equals("MATERIAL_YOU_DARK")) return loader;
            failing.addProvider(loader.getProviders().get(0));
            loader.clearProviders();
            return failing;
        });
        List<ResourcesProvider> original = new ArrayList<>();
        for (ResourcesLoader loader : loaders().values()) original.addAll(loader.getProviders());
        assertFalse(ColorTarget.COMMON.save(activity, "#4285F4", true));
        assertEquals("common", settings.getString(Settings.MATERIAL_YOU_LIGHT_COLOR.key, null));
        assertEquals("common", settings.getString(Settings.MATERIAL_YOU_DARK_COLOR.key, null));
        assertFalse(settings.contains("material_you_seed_color_custom"));
        assertEquals("", settings.getString(Settings.MATERIAL_YOU_SEED_COLOR.key, null));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(both(null)));
        List<ResourcesProvider> restored = new ArrayList<>();
        for (ResourcesLoader loader : loaders().values()) restored.addAll(loader.getProviders());
        assertEquals(original, restored);
        assertEquals(1, published.size());
        assertDetachedTableStillValid(published.get(0));
        assertTrue(MaterialYouThemeAPI31.setSeedColor(both(SEED)));
    }

    @Test
    @Config(shadows = TestTables.class)
    public void seedIsAppliedOnlyWithoutFallback() throws Exception {
        assertFalse(MaterialYouThemeAPI31.isSeedApplied(both(null)));
        initializeOverlays(SEED);
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(both(SEED)));
        assertFalse(MaterialYouThemeAPI31.isSeedApplied(both(null)));
        assertFalse(MaterialYouThemeAPI31.isSeedApplied(both(0xffff0000)));

        assertTrue(MaterialYouThemeAPI31.setSeedColor(both(null)));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(both(null)));
    }

    @Test
    @Config(shadows = TestTables.class)
    public void openingColorSettingsKeepsSystemDefaultsUntilAColorIsSaved() throws Exception {
        initializeOverlays(null);
        PreferenceFragment fragment = new PreferenceFragment() {};
        activity.getFragmentManager().beginTransaction().add(fragment, "settings").commitNow();
        PreferenceManager manager = fragment.getPreferenceManager();
        manager.setSharedPreferencesName(Constants.PIKO_SETTINGS);
        String key = Settings.MATERIAL_YOU_SEED_COLOR.key;
        SharedPref.setStringPref(key, null);

        SeedColorPreference picker = new SeedColorPreference(activity, "Material You color");
        manager.createPreferenceScreen(activity).addPreference(picker);
        assertEquals("", picker.getText());
        assertFalse(SharedPref.hasKey(key));
        assertEquals("common", ColorTarget.LIGHT.selection(activity));
        assertEquals("common", ColorTarget.DARK.selection(activity));
        assertEquals("", MaterialYouTheme.activeSeedColor(activity));

        assertTrue(ColorTarget.COMMON.save(activity, "#4285F4", true));
        assertEquals("4285f4", new SeedColorPreference(activity, "Material You color").getText());
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(both(SEED)));
        assertTrue(ColorTarget.LIGHT.save(activity, "", false));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(new Seeds(null, SEED, false)));
        assertTrue(ColorTarget.LIGHT.save(activity, "common", false));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(both(SEED)));
    }

    @Test
    public void invalidModeColorInheritsCommonAndInvalidCommonUsesSystem() {
        SharedPreferences settings = activity.getSharedPreferences(Constants.PIKO_SETTINGS, 0);
        settings.edit().putString(Settings.MATERIAL_YOU_LIGHT_COLOR.key, "broken")
                .putString(Settings.MATERIAL_YOU_SEED_COLOR.key, "#A1B2C3").commit();
        assertEquals("common", ColorTarget.LIGHT.selection(activity));
        assertEquals("a1b2c3", MaterialYouTheme.activeSeedColor(activity));
        settings.edit().putInt(Settings.MATERIAL_YOU_SEED_COLOR.key, 1).commit();
        assertEquals("", MaterialYouTheme.activeSeedColor(activity));
    }

    @Implements(value = MaterialYouTheme.class, isInAndroidSdk = false)
    public static class TestCompose {
        // The patch supplies this method only in the Instagram APK.
        @Implementation
        protected static void applyComposePrismColor(int argb, boolean refresh, int[] shades) {}
    }

    private static void select(String option) {
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog.isShowing());
        ListView list = dialog.getListView();
        for (int i = 0; i < list.getCount(); i++) {
            TextView row = (TextView) list.getAdapter().getView(i, null, list);
            if (str("piko_material_you_seed_" + option).contentEquals(row.getText())) {
                list.performItemClick(row, i, list.getItemIdAtPosition(i));
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                return;
            }
        }
        throw new AssertionError("Missing option: " + option);
    }

    @Test
    @Config(shadows = {TestTables.class, TestCompose.class})
    public void modeEditsApplyTogetherOnlyOnConfirmation() throws Exception {
        initializeOverlays(SEED);
        TestActivity settings = Robolectric.buildActivity(TestActivity.class).setup().get();
        SharedPref.setBooleanPref(Settings.MATERIAL_YOU_THEME.key, true);
        PreferenceFragment fragment = new PreferenceFragment() {};
        settings.getFragmentManager().beginTransaction().add(fragment, "settings").commitNow();
        PreferenceScreen screen = fragment.getPreferenceManager().createPreferenceScreen(settings);
        SeedColorPreference picker = new SeedColorPreference(settings, "Material You color");
        screen.addPreference(picker);
        screen.onItemClick(null, null, 0, 0);
        select("modes");
        select("light");
        select("green");
        AlertDialog modes = ShadowAlertDialog.getLatestAlertDialog();
        select("white");
        assertTrue(modes.isShowing());
        select("dark");
        select("custom");
        picker.getEditText().setText("#123456");
        ((AlertDialog) picker.getDialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, settings.recreations);
        assertEquals("common", ColorTarget.LIGHT.selection(settings));
        assertEquals("common", ColorTarget.DARK.selection(settings));
        assertFalse(MaterialYouTheme.whiteBackground(settings));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(both(SEED)));

        modes = ShadowAlertDialog.getLatestAlertDialog();
        TestTables.failAt = 2;
        modes.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(modes.isShowing());
        assertEquals(0, settings.recreations);
        assertEquals("common", ColorTarget.LIGHT.selection(settings));
        assertEquals("common", ColorTarget.DARK.selection(settings));
        assertNull(ColorTarget.DARK.lastCustom(settings));
        assertFalse(MaterialYouTheme.whiteBackground(settings));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(both(SEED)));

        modes.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(modes.isShowing());
        assertEquals(1, settings.recreations);
        assertEquals("4285f4", ColorTarget.COMMON.selection(settings));
        assertEquals("4caf50", ColorTarget.LIGHT.selection(settings));
        assertEquals("123456", ColorTarget.DARK.selection(settings));
        assertEquals("123456", ColorTarget.DARK.lastCustom(settings));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(new Seeds(0xff4caf50, 0xff123456, true)));
    }

    @Test
    @Config(shadows = {TestTables.class, TestCompose.class})
    public void confirmingTheActivePaletteSavesTheChoiceWithoutRecreating() throws Exception {
        initializeOverlays(null);
        TestActivity settings = Robolectric.buildActivity(TestActivity.class).setup().get();
        SharedPref.setBooleanPref(Settings.MATERIAL_YOU_THEME.key, true);
        String key = Settings.MATERIAL_YOU_SEED_COLOR.key;
        SharedPref.setStringPref(key, null);

        assertTrue(ColorTarget.COMMON.save(settings, "", false));
        assertTrue(SharedPref.hasKey(key));
        assertEquals("", MaterialYouTheme.activeSeedColor(settings));
        assertEquals(0, settings.recreations);

        assertTrue(ColorTarget.COMMON.save(settings, "#4285F4", true));
        assertEquals(1, settings.recreations);
        SharedPref.setStringPref(key, null);
        assertTrue(ColorTarget.COMMON.save(settings, "4285f4", true));
        assertEquals("4285f4", MaterialYouTheme.activeSeedColor(settings));
        assertEquals(1, settings.recreations);
    }

    @Test
    public void failedChangeDoesNotTurnAnUnsetColorIntoASavedChoice() {
        String key = Settings.MATERIAL_YOU_SEED_COLOR.key;
        SharedPref.setStringPref(key, null);
        assertFalse(ColorTarget.COMMON.save(activity, "#808080", false));
        assertFalse(ColorTarget.COMMON.save(activity, "", false));
        assertFalse(SharedPref.hasKey(key));
    }

    @Test
    @Config(shadows = TestTables.class)
    public void commonColorAndSystemPreserveModeOverridesAndAmoledFollowsDark() throws Exception {
        initializeOverlays(null);
        SharedPreferences settings = activity.getSharedPreferences(Constants.PIKO_SETTINGS, 0);
        settings.edit().putString("material_you_seed_color_dark", "9c27b0")
                .putBoolean("material_you_white_background", true).commit();
        assertTrue(ColorTarget.COMMON.save(activity, "2196f3", false));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(new Seeds(0xff2196f3, 0xff9c27b0, true)));
        File cache = activity.getCodeCacheDir();
        assertTrue(new File(cache, "piko-material-you-light-white-seed-2196f3.arsc").isFile());
        assertTrue(new File(cache, "piko-material-you-dark-seed-9c27b0.arsc").isFile());
        assertTrue(new File(cache, "piko-amoled-material-you-seed-9c27b0.arsc").isFile());
        assertTrue(new File(cache, "piko-amoled.arsc").isFile());
        assertTrue(ColorTarget.LIGHT.save(activity, "00bcd4", false));
        assertTrue(ColorTarget.COMMON.save(activity, "", false));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(new Seeds(0xff00bcd4, 0xff9c27b0, true)));
        assertTrue(ColorTarget.LIGHT.save(activity, "common", false));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(new Seeds(null, 0xff9c27b0, true)));
    }

    @Test
    @Config(shadows = {TestTables.class, TestCompose.class})
    public void retryingDarkFallbackDoesNotRefreshLight() throws Exception {
        TestTables.failAt = 2;
        initializeOverlays(SEED);
        assertFalse(MaterialYouThemeAPI31.isSeedApplied(both(SEED)));
        TestActivity settings = Robolectric.buildActivity(TestActivity.class).setup().get();
        SharedPref.setBooleanPref(Settings.MATERIAL_YOU_THEME.key, true);
        assertTrue(ColorTarget.DARK.save(settings, "4285f4", true));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(both(SEED)));
        assertEquals(0, settings.recreations);
    }

    @Test
    @Config(shadows = {TestTables.class, TestCompose.class})
    public void onlyActiveColorChangesRecreateTheScreen() throws Exception {
        initializeOverlays(SEED);
        TestActivity settings = Robolectric.buildActivity(TestActivity.class).setup().get();
        SharedPref.setBooleanPref(Settings.MATERIAL_YOU_THEME.key, true);
        ResourcesProvider light = loaders().values().iterator().next().getProviders().get(0);
        assertTrue(ColorTarget.DARK.save(settings, "9c27b0", false));
        assertEquals(0, settings.recreations);
        assertEquals(light, loaders().values().iterator().next().getProviders().get(0));
        assertTrue(ColorTarget.COMMON.save(settings, "00bcd4", false));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(new Seeds(0xff00bcd4, 0xff9c27b0, false)));
        assertTrue(ColorTarget.DARK.save(settings, "common", false));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(both(0xff00bcd4)));
        assertEquals(1, settings.recreations);
        assertTrue(MaterialYouTheme.resetColors(settings));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(both(null)));
        assertEquals(2, settings.recreations);
    }

    @Test
    @Config(shadows = {TestTables.class, TestCompose.class})
    public void whiteBackgroundTogglesWithoutReplacingEitherModeColor() throws Exception {
        initializeOverlays(SEED);
        TestActivity settings = Robolectric.buildActivity(TestActivity.class).setup().get();
        SharedPref.setBooleanPref(Settings.MATERIAL_YOU_THEME.key, true);
        SharedPref.setBooleanPref(Settings.AMOLED_THEME.key, true);
        assertTrue(ColorTarget.DARK.save(settings, "9c27b0", false));
        assertFalse(MaterialYouTheme.whiteBackground(settings));
        MaterialYouTheme.ColorEdits edits = new MaterialYouTheme.ColorEdits();
        edits.setWhiteBackground(true);
        assertTrue(edits.save(settings));
        assertTrue(MaterialYouTheme.whiteBackground(settings));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(new Seeds(SEED, 0xff9c27b0, true)));
        edits.setWhiteBackground(false);
        assertTrue(edits.save(settings));
        assertFalse(MaterialYouTheme.whiteBackground(settings));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(new Seeds(SEED, 0xff9c27b0, false)));
        assertTrue(SharedPref.getBooleanPref(Settings.AMOLED_THEME));
        assertEquals(2, settings.recreations);
    }

    @Test
    @Config(shadows = {TestTables.class, TestCompose.class})
    public void resetOnlyClearsColorChoices() throws Exception {
        initializeOverlays(SEED);
        TestActivity settings = Robolectric.buildActivity(TestActivity.class).setup().get();
        SharedPref.setBooleanPref(Settings.MATERIAL_YOU_THEME.key, true);
        SharedPref.setBooleanPref(Settings.AMOLED_THEME.key, true);
        SharedPref.setBooleanPref("unrelated", true);
        assertTrue(ColorTarget.COMMON.save(settings, "#2196f3", true));
        assertTrue(ColorTarget.COMMON.save(settings, "", false));
        assertEquals("2196f3", ColorTarget.COMMON.lastCustom(settings));
        assertTrue(ColorTarget.DARK.save(settings, "#795548", true));
        assertTrue(ColorTarget.DARK.save(settings, "", false));
        assertEquals("", ColorTarget.DARK.selection(settings));
        assertEquals("795548", ColorTarget.DARK.lastCustom(settings));
        MaterialYouTheme.ColorEdits edits = new MaterialYouTheme.ColorEdits();
        edits.setWhiteBackground(true);
        assertTrue(edits.save(settings));
        assertTrue(MaterialYouTheme.resetColors(settings));
        assertTrue(SharedPref.getBooleanPref(Settings.MATERIAL_YOU_THEME));
        assertTrue(SharedPref.getBooleanPref(Settings.AMOLED_THEME));
        assertTrue(SharedPref.hasKey("unrelated"));
        assertFalse(SharedPref.hasKey("material_you_seed_color_dark_custom"));
        assertFalse(SharedPref.hasKey("material_you_seed_color_custom"));
        assertFalse(SharedPref.hasKey(Settings.MATERIAL_YOU_SEED_COLOR.key));
        assertFalse(SharedPref.hasKey(Settings.MATERIAL_YOU_DARK_COLOR.key));
        assertFalse(SharedPref.hasKey(Settings.MATERIAL_YOU_WHITE_BACKGROUND.key));
        assertEquals("", ColorTarget.COMMON.selection(settings));
        assertEquals("common", ColorTarget.LIGHT.selection(settings));
        assertEquals("common", ColorTarget.DARK.selection(settings));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(both(null)));
    }

    @Test
    @Config(shadows = TestTables.class)
    public void sameColorIsAcceptedWhenApplied() throws Exception {
        initializeOverlays(SEED);
        assertTrue(ColorTarget.COMMON.save(activity, "#4285F4", true));
    }

    @Test
    @Config(shadows = TestTables.class)
    public void sameColorIsRebuiltAfterFallback() throws Exception {
        TestTables.failAt = 1;
        initializeOverlays(SEED);
        assertFalse(MaterialYouThemeAPI31.isSeedApplied(both(SEED)));
        assertEquals(activity.getColor(android.R.color.system_accent1_600),
                MaterialYouThemeAPI31.resolveAccentShades(activity, ThemeMode.MATERIAL_YOU, false)[8]);
        assertTrue(ColorTarget.COMMON.save(activity, "#4285F4", true));
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(both(SEED)));
        assertEquals(new SeedPalette(SEED).color(0, 8),
                MaterialYouThemeAPI31.resolveAccentShades(activity, ThemeMode.MATERIAL_YOU, false)[8]);
        assertEquals("4285f4", SharedPref.getStringPref(Settings.MATERIAL_YOU_SEED_COLOR));
    }

    @Test
    @Config(shadows = TestTables.class)
    public void darkFallbackDoesNotDiscardTheAmoledAccent() throws Exception {
        TestTables.failAt = 2;
        initializeOverlays(SEED);
        assertEquals(activity.getColor(android.R.color.system_accent1_600),
                MaterialYouThemeAPI31.resolveAccentShades(activity, ThemeMode.MATERIAL_YOU, true)[8]);
        assertEquals(new SeedPalette(SEED).color(0, 8),
                MaterialYouThemeAPI31.resolveAccentShades(activity, ThemeMode.AMOLED_MATERIAL_YOU, true)[8]);
    }
}
