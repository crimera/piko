/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public class MaterialYouSeedRetryTest {
    private static final int SEED = 0xff4285f4;
    private Activity activity;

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
        overlayState(null, false);
    }

    /** Sets the seed the overlays were built from and whether they fell back to the system palette. */
    private static void overlayState(Integer activeSeed, boolean seedFallback) {
        ReflectionHelpers.setStaticField(MaterialYouThemeAPI31.class, "activeSeed", activeSeed);
        ReflectionHelpers.setStaticField(MaterialYouThemeAPI31.class, "seedFallback", seedFallback);
    }

    @Test
    public void seedIsAppliedOnlyWithoutFallback() {
        overlayState(SEED, false);
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(SEED));
        assertFalse(MaterialYouThemeAPI31.isSeedApplied(null));
        assertFalse(MaterialYouThemeAPI31.isSeedApplied(0xffff0000));

        overlayState(SEED, true);
        assertFalse(MaterialYouThemeAPI31.isSeedApplied(SEED));

        overlayState(null, false);
        assertTrue(MaterialYouThemeAPI31.isSeedApplied(null));
    }

    @Test
    public void sameColorIsAcceptedWhenApplied() {
        overlayState(SEED, false);
        assertTrue(MaterialYouTheme.requestSeedColorChange(activity, "#4285F4"));
    }

    @Test
    public void sameColorIsRebuiltAfterFallback() {
        overlayState(SEED, true);
        // No overlays are prepared in this test, so the rebuild runs and fails. Returning early
        // for an unchanged value would report success and keep the system palette.
        assertFalse(MaterialYouTheme.requestSeedColorChange(activity, "#4285F4"));
        assertEquals("4285f4", SharedPref.getStringPref(Settings.MATERIAL_YOU_SEED_COLOR));
    }
}
