package app.morphe.extension.instagram.patches.customise.appicon;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPackageManager;

import java.lang.reflect.Method;
import java.util.List;
import java.util.stream.Collectors;

import app.morphe.extension.instagram.constants.Constants;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {30, 35}, manifest = Config.NONE)
public class AppIconsTest {
    private static final String STOCK = "com.instagram.android.activity.MainTabActivity";
    private static final String STOCK_CATEGORY = "app.morphe.extension.instagram.category.STOCK_ICON";
    private static final String PIKO = "app.morphe.extension.instagram.launcher.";
    private static final String MAIN = "com.instagram.mainactivity.InstagramMainActivity";
    private final Application app = RuntimeEnvironment.getApplication();
    private final PackageManager pm = app.getPackageManager();
    private ActivityInfo initial;
    private ActivityInfo original;
    private ActivityInfo floral;
    private ActivityInfo custom;

    private void installPatchedLaunchers() {
        ActivityInfo stock = addActivity(STOCK, STOCK_CATEGORY, true);
        stock.targetActivity = MAIN;
        shadowOf(pm).addOrUpdateActivity(stock);
        addActivity(STOCK + ".floral", STOCK_CATEGORY, false);
        initial = addActivity(PIKO + "original", Intent.CATEGORY_LAUNCHER, true);
        original = addActivity(PIKO + "stock", Intent.CATEGORY_LAUNCHER, false);
        floral = addActivity(PIKO + "floral", Intent.CATEGORY_LAUNCHER, false);
        custom = addActivity(PIKO + "custom", Intent.CATEGORY_LAUNCHER, false);
        restart();
    }

    @Test
    public void skipsIconChangesWithoutPikoLaunchers() {
        addActivity(STOCK, Intent.CATEGORY_LAUNCHER, true);
        AppIcons.initialize(app, task -> fail("Unexpected icon change without Piko launchers"));
        AppIcons.onAppReady();
        stockChanged(STOCK);
        assertEquals(List.of(STOCK), active(Intent.CATEGORY_LAUNCHER));
    }

    @Test
    public void keepsSavedIconWithoutPikoLaunchers() {
        addActivity(STOCK, Intent.CATEGORY_LAUNCHER, true);
        SharedPreferences settings = app.getSharedPreferences(Constants.PIKO_SETTINGS, 0);
        SharedPreferences installation = app.getSharedPreferences("piko_app_icon_installation", 0);
        settings.edit().putString("piko_app_icon", PIKO + "floral").apply();
        installation.edit().putString("piko_custom_icon_hash", "sha256:image").apply();

        restart();

        assertEquals(PIKO + "floral", settings.getString("piko_app_icon", null));
        assertEquals("sha256:image", installation.getString("piko_custom_icon_hash", null));
    }

    @Test
    public void selectingAnIconLeavesTheRunningLauncherAloneUntilRestart() {
        installPatchedLaunchers();
        AppIcons.select(app, floral);
        stockChanged(STOCK);
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));
        assertEquals(floral.name, AppIcons.current(app));
        restart();
        assertEquals(List.of(floral.name), active(Intent.CATEGORY_LAUNCHER));
    }

    @Test
    public void customSelectionSurvivesNativeRepairAndCanReturnToOriginal() {
        installPatchedLaunchers();
        AppIcons.select(app, floral);
        restart();
        AppIcons.setInstagramComponentState(pm, new ComponentName(app, initial.name),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        AppIcons.setInstagramComponentState(pm, new ComponentName(app, floral.name),
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
        stockChanged(STOCK);
        assertEquals(List.of(floral.name), active(Intent.CATEGORY_LAUNCHER));
        assertEquals(List.of(STOCK), active(STOCK_CATEGORY));

        AppIcons.select(app, original);
        restart();
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));
    }

    @Test
    public void followsNativeIconUntilTheUserOverridesIt() {
        installPatchedLaunchers();
        AppIcons.setInstagramComponentState(pm, new ComponentName(app, STOCK + ".floral"),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        stockChanged(STOCK + ".floral");
        assertEquals(List.of(floral.name), active(Intent.CATEGORY_LAUNCHER));

        AppIcons.select(app, original);
        stockChanged(STOCK + ".floral");
        assertEquals(List.of(floral.name), active(Intent.CATEGORY_LAUNCHER));
        restart();
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));
    }

    @Test
    public void returningFromAnImportedImageToOriginalMovesTheLongPressShortcuts() {
        installPatchedLaunchers();
        installImage("sha256:custom");
        ShortcutManager manager = app.getSystemService(ShortcutManager.class);
        manager.setDynamicShortcuts(List.of(new ShortcutInfo.Builder(app, "camera")
                .setActivity(new ComponentName(app, initial.name)).setShortLabel("Camera")
                .setIntent(new Intent(Intent.ACTION_VIEW, Uri.parse("instagram://story-camera"))).build()));
        AppIcons.select(app, original);
        restart();
        assertEquals(List.of(original.name), active(Intent.CATEGORY_LAUNCHER));
        ShortcutInfo moved = manager.getDynamicShortcuts().get(0);
        assertEquals("camera", moved.getId());
        assertEquals(new ComponentName(app, original.name), moved.getActivity());
    }

    @Test
    public void onlyWritesToPikoLauncherComponentsBypassInstagramsDeferredDispatch() throws Exception {
        installPatchedLaunchers();
        Method write = PackageManager.class.getMethod("setComponentEnabledSetting", ComponentName.class, int.class, int.class);
        Method read = PackageManager.class.getMethod("getComponentEnabledSetting", ComponentName.class);
        for (ActivityInfo icon : List.of(initial, original, custom, floral)) {
            Object[] arguments = {new ComponentName(app, icon.name), PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP};
            assertTrue(AppIcons.isLauncherStateWrite(write, arguments));
            assertFalse(AppIcons.isLauncherStateWrite(read, arguments));
        }
        assertFalse(AppIcons.isLauncherStateWrite(write, new Object[]{new ComponentName(app, STOCK)}));
        assertFalse(AppIcons.isLauncherStateWrite(write, new Object[]{app.getPackageName()}));
        assertFalse(AppIcons.isLauncherStateWrite(write, new Object[0]));
        assertFalse(AppIcons.isLauncherStateWrite(write, null));
    }

    @Test
    public void newImageBecomesTheDefaultAndAnUnchangedImageKeepsAManualSelection() {
        installPatchedLaunchers();
        installImage("sha256:first");
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));
        assertEquals(custom.name, AppIcons.current(app));
        AppIcons.select(app, original);
        restart();
        installImage("sha256:first");
        assertEquals(List.of(original.name), active(Intent.CATEGORY_LAUNCHER));
        installImage("sha256:second");
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));
        assertEquals(custom.name, AppIcons.current(app));
        installImage(null);
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));
        assertEquals(original.name, AppIcons.current(app));
        installImage("sha256:second");
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));
        assertEquals(custom.name, AppIcons.current(app));
    }

    @Test
    public void removingAnAutomaticImageResumesFollowingInstagram() {
        installPatchedLaunchers();
        installImage("sha256:image");
        installImage(null);

        AppIcons.setInstagramComponentState(pm, new ComponentName(app, STOCK + ".floral"),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        stockChanged(STOCK + ".floral");
        assertEquals(List.of(floral.name), active(Intent.CATEGORY_LAUNCHER));
        restart();
        assertEquals(List.of(floral.name), active(Intent.CATEGORY_LAUNCHER));
    }

    @Test
    public void removingAnAutomaticImageKeepsAManuallySelectedIcon() {
        installPatchedLaunchers();
        installImage("sha256:image");
        AppIcons.select(app, floral);
        restart();
        installImage(null);

        assertEquals(List.of(floral.name), active(Intent.CATEGORY_LAUNCHER));
    }

    @Test
    public void patchPresetTakesPriorityOverAnImageAndKeepsOtherChoicesAvailable() {
        installPatchedLaunchers();
        installIcon(floral.name, "sha256:first");
        assertTrue(AppIcons.hasCustomImage(app));
        assertEquals(floral.name, AppIcons.current(app));
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));

        AppIcons.select(app, original);
        restart();
        installIcon(floral.name, "sha256:second");
        assertEquals(original.name, AppIcons.current(app));
        assertEquals(List.of(original.name), active(Intent.CATEGORY_LAUNCHER));

        installIcon(original.name, "sha256:second");
        assertEquals(original.name, AppIcons.current(app));
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));
        AppIcons.select(app, custom);
        restart();
        assertEquals(List.of(custom.name), active(Intent.CATEGORY_LAUNCHER));
        installIcon(original.name, null);
        assertFalse(AppIcons.hasCustomImage(app));
        assertEquals(original.name, AppIcons.current(app));
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));
    }

    @Test
    public void resettingSettingsAndReturningToAutomaticUseTheInstalledDefault() {
        installPatchedLaunchers();
        installIcon(custom.name, "sha256:image");
        AppIcons.select(app, original);
        restart();
        installIcon(custom.name, "sha256:replacement");
        assertEquals(custom.name, AppIcons.current(app));
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));

        installIcon(floral.name, null);
        app.getSharedPreferences(Constants.PIKO_SETTINGS, 0).edit().clear().apply();
        assertEquals(floral.name, AppIcons.current(app));
        restart();
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));

        installIcon(original.name, null);
        AppIcons.setInstagramComponentState(pm, new ComponentName(app, STOCK + ".floral"),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
        restart();
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));
        installIcon(null, null);
        assertEquals(floral.name, AppIcons.current(app));
        assertEquals(List.of(floral.name), active(Intent.CATEGORY_LAUNCHER));
    }

    @Test
    public void bothLauncherAndRestartOpenInstagramThroughItsPermanentActivity() {
        installPatchedLaunchers();
        for (ActivityInfo icon : List.of(initial, original, custom, floral)) {
            Intent launcher = Intent.makeMainActivity(new ComponentName(app, icon.name));
            launcher.putExtra("notification_id", "message");
            launcher.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            Intent main = AppIcons.mainActivityIntent(app, launcher);
            assertEquals(MAIN, main.getComponent().getClassName());
            assertEquals(app.getPackageName(), main.getComponent().getPackageName());
            assertEquals(Intent.ACTION_MAIN, main.getAction());
            assertEquals("message", main.getStringExtra("notification_id"));
            assertEquals(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP,
                    main.getFlags() & (Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, main.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK);
            launcher.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
            assertEquals(Intent.FLAG_ACTIVITY_CLEAR_TASK,
                    AppIcons.mainActivityIntent(app, launcher).getFlags() & Intent.FLAG_ACTIVITY_CLEAR_TASK);
        }
    }

    @Test
    public void oldIconCanOpenTheAppBeforeItIsDisabledOnAColdStart() {
        installPatchedLaunchers();
        AppIcons.select(app, floral);
        AppIcons.initialize(app, Runnable::run);
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));
        assertEquals(MAIN, AppIcons.mainActivityIntent(app, Intent.makeMainActivity(
                new ComponentName(app, initial.name))).getComponent().getClassName());
        AppIcons.select(app, original);
        AppIcons.onAppReady();
        assertEquals(List.of(floral.name), active(Intent.CATEGORY_LAUNCHER));
        AppIcons.onAppReady();
        assertEquals(List.of(floral.name), active(Intent.CATEGORY_LAUNCHER));
        restart();
        assertEquals(List.of(initial.name), active(Intent.CATEGORY_LAUNCHER));
    }

    private void restart() {
        AppIcons.initialize(app, Runnable::run);
        AppIcons.onAppReady();
    }

    private void installImage(String fingerprint) {
        installIcon(null, fingerprint);
    }

    private void installIcon(String patchedIcon, String fingerprint) {
        custom.metaData = new Bundle();
        if (patchedIcon != null) custom.metaData.putString("piko_patched_app_icon", patchedIcon);
        if (fingerprint != null) custom.metaData.putString("piko_custom_icon_hash", fingerprint);
        shadowOf(pm).addOrUpdateActivity(custom);
        assertEquals(1, active(Intent.CATEGORY_LAUNCHER).size());
        restart();
    }

    private ActivityInfo addActivity(String name, String category, boolean enabled) {
        ShadowPackageManager shadow = shadowOf(pm);
        ComponentName component = new ComponentName(app, name);
        ActivityInfo info = shadow.addActivityIfNotPresent(component);
        info.enabled = enabled;
        info.exported = true;
        shadow.addOrUpdateActivity(info);
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(category);
        shadow.addIntentFilterForActivity(component, filter);
        return info;
    }

    private List<String> active(String category) {
        return pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category)
                        .setPackage(app.getPackageName()), 0).stream()
                .map(info -> info.activityInfo.name).collect(Collectors.toList());
    }

    private void stockChanged(String name) {
        app.sendBroadcast(new Intent(Intent.ACTION_PACKAGE_CHANGED, Uri.fromParts("package", app.getPackageName(), null))
                .putExtra(Intent.EXTRA_CHANGED_COMPONENT_NAME_LIST, new String[]{name}));
        shadowOf(Looper.getMainLooper()).idle();
    }
}
