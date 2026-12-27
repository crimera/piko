/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.focusLock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowContextImpl;
import org.robolectric.shadows.ShadowQueuedWork;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.patches.navigation.NavigationBarPatch;
import app.morphe.extension.instagram.patches.navigation.NavigationBarPatch.Tab;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class FocusLockTest {
    @Before
    public void setUp() {
        Utils.setContext(RuntimeEnvironment.getApplication());
        resetStore();
        SettingsStatus.customizeNavigationBar = true;
        SettingsStatus.disableExplore = true;
        SharedPref.setBooleanPref(FocusLock.SELECTION_PREFIX + FocusLockTargets.REELS_TAB_KEY, true);
        SharedPref.setBooleanPref(FocusLock.SELECTION_PREFIX + Settings.DISABLE_EXPLORE.key, true);
    }

    @After
    public void tearDown() {
        SettingsStatus.customizeNavigationBar = false;
        SettingsStatus.disableExplore = false;
        resetStore();
    }

    private static void resetStore() {
        ReflectionHelpers.setField(ReflectionHelpers.getStaticField(SharedPref.class, "INSTANCE"), "sp", null);
    }

    // Robolectric's default editor waits for disk on apply(), masking writes lost at process exit.
    @Implements(className = "android.app.SharedPreferencesImpl$EditorImpl", isInAndroidSdk = false)
    public static class AsyncEditor {}

    private static void restartImmediately() {
        ShadowQueuedWork.reset();
        ShadowContextImpl.reset();
        resetStore();
    }

    @Test
    @Config(shadows = AsyncEditor.class)
    public void lockSurvivesImmediateRestart() {
        assertTrue(SharedPref.flush());
        assertTrue(FocusLock.lock());
        long until = FocusLock.lockedUntil();

        restartImmediately();

        assertTrue(FocusLock.isActive());
        assertTrue(FocusLock.blocksReels());
        assertTrue(Pref.disableExplore());
        assertEquals(until, FocusLock.lockedUntil());
    }

    @Test
    @Config(shadows = AsyncEditor.class)
    public void unlockSurvivesImmediateRestart() {
        long now = System.currentTimeMillis();
        Pref.setFocusLockFormat("2");
        Pref.setFocusLockUntil(String.valueOf(now + TimeUnit.HOURS.toMillis(1)));
        Pref.setFocusLockUnlockRequestedAt(String.valueOf(now - FocusLock.COOLING_OFF_MS));
        assertTrue(SharedPref.flush());
        assertTrue(FocusLock.unlock());

        restartImmediately();

        assertFalse(FocusLock.isActive());
        assertFalse(FocusLock.blocksReels());
        assertFalse(Pref.disableExplore());
        assertEquals(0L, FocusLock.unlockRequestedAt());
    }

    @Test
    public void unlockRespectsExpiry() {
        NavigationBarPatch.Config defaults = NavigationBarPatch.defaultConfig();
        List<Tab> order = new ArrayList<>(defaults.order());
        order.remove(Tab.REELS);
        order.add(0, Tab.REELS);
        assertTrue(NavigationBarPatch.saveConfig(order, defaults.visible(), Tab.REELS));

        long now = System.currentTimeMillis();
        long hour = TimeUnit.HOURS.toMillis(1);
        Pref.setFocusLockFormat("2");
        Pref.setFocusLockUntil(String.valueOf(now + 48 * hour));
        Pref.setFocusLockUnlockRequestedAt(String.valueOf(now));
        assertTrue(FocusLock.blocksReels());
        assertTrue(FocusLock.isUnlockPending());
        assertEquals(now + 24 * hour, FocusLock.unlockAvailableAt());
        assertFalse(FocusLock.unlock());

        Pref.setFocusLockUntil(String.valueOf(now + hour));
        assertEquals(now + hour, FocusLock.unlockAvailableAt());
        assertTrue(NavigationBarPatch.loadConfig().visible().contains(Tab.REELS));

        Pref.setFocusLockUntil(String.valueOf(now - hour));
        assertFalse(FocusLock.blocksReels());
        assertFalse(FocusLock.isUnlockPending());
        NavigationBarPatch.Config saved = NavigationBarPatch.loadConfig();
        assertEquals(order, saved.order());
        assertEquals(Tab.REELS, saved.startup());
    }

    @Test
    public void legacyLockUsesItsOriginalSelection() {
        Pref.setFocusLockFormat("1");
        Pref.setFocusLockUntil(String.valueOf(System.currentTimeMillis() + TimeUnit.HOURS.toMillis(1)));
        SharedPref.setBooleanPref("focus_lock_block_reels", false);
        assertFalse(FocusLock.blocksReels());
        SharedPref.setBooleanPref("focus_lock_block_reels", true);
        assertTrue(FocusLock.blocksReels());
    }
}
