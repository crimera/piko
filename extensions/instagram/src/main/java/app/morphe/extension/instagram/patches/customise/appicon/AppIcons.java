/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.customise.appicon;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PatternMatcher;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.utils.IgStr;
import app.morphe.extension.shared.Logger;

import static android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
import static android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
import static android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
import static android.content.pm.PackageManager.DONT_KILL_APP;

public final class AppIcons {
    private static final String STOCK = "com.instagram.android.activity.MainTabActivity";
    private static final String STOCK_CATEGORY = "app.morphe.extension.instagram.category.STOCK_ICON";
    private static final String LAUNCHER = "app.morphe.extension.instagram.launcher.";
    private static final String INITIAL = LAUNCHER + "original";
    private static final String ORIGINAL = LAUNCHER + "stock";
    private static final String CUSTOM = LAUNCHER + "custom";
    private static final String SELECTION = "piko_app_icon";
    private static final String IMAGE_HASH = "piko_custom_icon_hash";
    private static final String PATCH_ICON = "piko_patched_app_icon";
    private static final String SHORTCUTS_UPDATED_AT = "shortcuts_updated_at";
    private static final Executor worker = Executors.newSingleThreadExecutor();
    private static Runnable pendingStartup;

    private AppIcons() {}

    public static boolean isLauncherStateWrite(Method method, Object[] arguments) {
        return "setComponentEnabledSetting".equals(method.getName()) && arguments != null && arguments.length > 0
                && arguments[0] instanceof ComponentName component && component.getClassName().startsWith(LAUNCHER);
    }

    // Instagram resets manifest component defaults after an update, including unknown launcher aliases.
    public static void setInstagramComponentState(PackageManager manager, ComponentName component, int state, int flags) {
        if (!component.getClassName().startsWith(LAUNCHER)) {
            manager.setComponentEnabledSetting(component, state, flags);
        }
    }

    public static void initialize(Application app) {
        initialize(app, worker);
    }

    static void initialize(Application app, Executor executor) {
        if (Build.VERSION.SDK_INT >= 28 && !app.getApplicationInfo().processName.equals(Application.getProcessName())) return;
        try {
            if (!isSupported(app)) return;
            IntentFilter filter = new IntentFilter(Intent.ACTION_PACKAGE_CHANGED);
            filter.addDataScheme("package");
            filter.addDataSchemeSpecificPart(app.getPackageName(), PatternMatcher.PATTERN_LITERAL);
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    String[] changed = intent.getStringArrayExtra(Intent.EXTRA_CHANGED_COMPONENT_NAME_LIST);
                    if (changed == null) return;
                    for (String component : changed) {
                        if (isStockLauncher(component)) {
                            if (!preferences(context).contains(SELECTION)) synchronizeSelection(context, executor, false);
                            return;
                        }
                    }
                }
            };
            app.registerReceiver(receiver, filter);
            synchronizeSelection(app, executor, true);
        } catch (RuntimeException e) {
            Logger.printException(() -> "Could not initialize launcher icons", e);
        }
    }

    private static boolean isStockLauncher(String name) {
        return STOCK.equals(name) || name.startsWith(STOCK + ".");
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(Constants.PIKO_SETTINGS, Context.MODE_PRIVATE);
    }

    private static List<ResolveInfo> query(Context context, String category, int flags) {
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(category).setPackage(context.getPackageName());
        return context.getPackageManager().queryIntentActivities(intent, flags);
    }

    private static String stockSelection(Context context) {
        for (ResolveInfo info : query(context, STOCK_CATEGORY, 0)) {
            String name = info.activityInfo.name;
            if (name.startsWith(STOCK + ".")) return LAUNCHER + name.substring(STOCK.length() + 1);
        }
        return ORIGINAL;
    }

    public static synchronized void onAppReady() {
        if (pendingStartup != null) {
            Runnable change = pendingStartup;
            pendingStartup = null;
            change.run();
        }
    }

    private static synchronized void synchronizeSelection(Context context, Executor executor, boolean starting) {
        try {
            SharedPreferences prefs = preferences(context);
            // A settings backup can replace the user's choice independently of the installed APK.
            SharedPreferences installation = context.getSharedPreferences("piko_app_icon_installation", Context.MODE_PRIVATE);
            Bundle options = patchOptions(context);
            String preset = options.getString(PATCH_ICON);
            String image = options.getString(IMAGE_HASH);
            String initialChoice = initialChoice(options);
            boolean presetChanged = !Objects.equals(preset, installation.getString(PATCH_ICON, null));
            boolean imageChanged = !Objects.equals(image, installation.getString(IMAGE_HASH, null));
            boolean followInstagram = preset == null && image == null;
            String saved = prefs.getString(SELECTION, null);
            String selected = saved;
            if (presetChanged || (imageChanged && CUSTOM.equals(initialChoice))) {
                selected = followInstagram ? null : initialChoice;
            } else if (INITIAL.equals(selected)) {
                selected = ORIGINAL;
            } else if (selected != null && (!isAvailable(context, selected) || (CUSTOM.equals(selected) && image == null))) {
                selected = followInstagram ? null : initialChoice;
            }
            String choice = selected;
            if (choice == null) choice = followInstagram ? stockSelection(context) : initialChoice;
            if (!Objects.equals(saved, selected)) prefs.edit().putString(SELECTION, selected).apply();
            if (presetChanged || imageChanged) {
                installation.edit().putString(PATCH_ICON, preset).putString(IMAGE_HASH, image).apply();
            }
            String launcher = choice.equals(initialChoice) ? INITIAL : choice;
            long updatedAt = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).lastUpdateTime;
            // Snapshot the choice before returning to settings. Later selections wait for the next restart.
            Runnable change = () -> executor.execute(() -> {
                try {
                    boolean updated = installation.getLong(SHORTCUTS_UPDATED_AT, -1) != updatedAt;
                    apply(context, launcher, updated);
                    if (updated) installation.edit().putLong(SHORTCUTS_UPDATED_AT, updatedAt).apply();
                } catch (RuntimeException e) {
                    Logger.printException(() -> "Could not apply the launcher icon", e);
                }
            });
            // A cold start can come through the very alias being disabled. Let Instagram open its task first.
            if (starting || pendingStartup != null) pendingStartup = change;
            else change.run();
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            Logger.printException(() -> "Could not restore the launcher icon", e);
        }
    }

    public static boolean isSupported(Context context) {
        // Mount installs can leave Android with only Instagram's original manifest.
        return isAvailable(context, INITIAL);
    }

    private static boolean isAvailable(Context context, String name) {
        if (!name.startsWith(LAUNCHER)) return false;
        try {
            context.getPackageManager().getActivityInfo(new ComponentName(context, name),
                    PackageManager.MATCH_DISABLED_COMPONENTS);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private static Bundle patchOptions(Context context) {
        try {
            ActivityInfo info = context.getPackageManager().getActivityInfo(new ComponentName(context, CUSTOM),
                    PackageManager.GET_META_DATA | PackageManager.MATCH_DISABLED_COMPONENTS);
            return info.metaData == null ? Bundle.EMPTY : info.metaData;
        } catch (PackageManager.NameNotFoundException e) {
            return Bundle.EMPTY;
        }
    }

    private static String initialChoice(Bundle options) {
        return options.getString(PATCH_ICON, options.containsKey(IMAGE_HASH) ? CUSTOM : ORIGINAL);
    }

    public static boolean hasCustomImage(Context context) {
        return patchOptions(context).containsKey(IMAGE_HASH);
    }

    public static List<ActivityInfo> choices(Context context) {
        List<ActivityInfo> result = new ArrayList<>();
        for (ResolveInfo info : query(context, Intent.CATEGORY_LAUNCHER, PackageManager.MATCH_DISABLED_COMPONENTS)) {
            ActivityInfo activity = info.activityInfo;
            if (!activity.name.startsWith(LAUNCHER) || INITIAL.equals(activity.name)
                    || (CUSTOM.equals(activity.name) && !hasCustomImage(context))) continue;
            if (!label(activity).equals(labelKey(activity))) result.add(activity);
        }
        result.sort((left, right) -> {
            if (ORIGINAL.equals(left.name)) return ORIGINAL.equals(right.name) ? 0 : -1;
            if (ORIGINAL.equals(right.name)) return 1;
            return label(left).compareToIgnoreCase(label(right));
        });
        return result;
    }

    private static String labelKey(ActivityInfo info) {
        return "piko_app_icon_" + (ORIGINAL.equals(info.name) ? "original" : info.name.substring(LAUNCHER.length()));
    }

    public static String label(ActivityInfo info) {
        return IgStr.str(labelKey(info));
    }

    public static String current(Context context) {
        String selected = preferences(context).getString(SELECTION, null);
        if (selected != null) return selected;
        for (ResolveInfo info : query(context, Intent.CATEGORY_LAUNCHER, 0)) {
            if (INITIAL.equals(info.activityInfo.name)) return initialChoice(patchOptions(context));
            if (info.activityInfo.name.startsWith(LAUNCHER)) return info.activityInfo.name;
        }
        return ORIGINAL;
    }

    public static synchronized void select(Context context, ActivityInfo icon) {
        preferences(context).edit().putString(SELECTION, icon.name).apply();
    }

    private static void apply(Context context, String selected, boolean migrateShortcuts) {
        PackageManager pm = context.getPackageManager();
        List<ComponentName> previous = new ArrayList<>();
        boolean alreadyEnabled = false;
        for (ResolveInfo info : query(context, Intent.CATEGORY_LAUNCHER, 0)) {
            String name = info.activityInfo.name;
            if (selected.equals(name)) alreadyEnabled = true;
            else if (name.startsWith(LAUNCHER)) previous.add(new ComponentName(context, name));
        }
        ComponentName next = new ComponentName(context, selected);
        if (alreadyEnabled && previous.isEmpty() && !migrateShortcuts) return;
        int previousState = pm.getComponentEnabledSetting(next);
        if (!alreadyEnabled) {
            int state = INITIAL.equals(selected) ? COMPONENT_ENABLED_STATE_DEFAULT : COMPONENT_ENABLED_STATE_ENABLED;
            pm.setComponentEnabledSetting(next, state, DONT_KILL_APP);
        }
        try {
            moveShortcuts(context, next);
        } catch (RuntimeException e) {
            if (!alreadyEnabled && !previous.isEmpty()) {
                pm.setComponentEnabledSetting(next, previousState, DONT_KILL_APP);
            }
            throw e;
        }
        for (ComponentName name : previous) {
            int state = INITIAL.equals(name.getClassName()) ? COMPONENT_ENABLED_STATE_DISABLED : COMPONENT_ENABLED_STATE_DEFAULT;
            pm.setComponentEnabledSetting(name, state, DONT_KILL_APP);
        }
    }

    private static void moveShortcuts(Context context, ComponentName next) {
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        List<ShortcutInfo> shortcuts;
        if (Build.VERSION.SDK_INT >= 30) {
            shortcuts = manager.getShortcuts(ShortcutManager.FLAG_MATCH_DYNAMIC | ShortcutManager.FLAG_MATCH_PINNED);
        } else {
            shortcuts = new ArrayList<>(manager.getDynamicShortcuts());
            shortcuts.addAll(manager.getPinnedShortcuts());
        }
        Set<String> seen = new HashSet<>();
        List<ShortcutInfo> updates = new ArrayList<>();
        for (ShortcutInfo shortcut : shortcuts) {
            ComponentName owner = shortcut.getActivity();
            if (owner == null || owner.equals(next) || !context.getPackageName().equals(owner.getPackageName())
                    || shortcut.isImmutable() || !shortcut.isEnabled() || !seen.add(shortcut.getId())) continue;
            if (isStockLauncher(owner.getClassName()) || owner.getClassName().startsWith(LAUNCHER)) {
                // Update only the owning launcher. Android keeps the shortcut's icon, intent and pinned ID.
                updates.add(new ShortcutInfo.Builder(context, shortcut.getId()).setActivity(next).build());
            }
        }
        if (!updates.isEmpty() && !manager.updateShortcuts(updates)) {
            throw new IllegalStateException("Android rate-limited the launcher shortcut update");
        }
    }

    public static Intent mainActivityIntent(Context context, Intent launcherIntent) {
        ComponentName entry = launcherIntent.getComponent();
        if (entry == null || (!entry.getClassName().startsWith(LAUNCHER)
                && !AppIconLauncherActivity.class.getName().equals(entry.getClassName()))) return launcherIntent;
        try {
            ActivityInfo stock = context.getPackageManager().getActivityInfo(new ComponentName(context, STOCK),
                    PackageManager.MATCH_DISABLED_COMPONENTS);
            // Root Instagram's task at its permanent activity. Android removes tasks rooted at a disabled alias.
            return new Intent(launcherIntent).setComponent(new ComponentName(context, stock.targetActivity))
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | (launcherIntent.getFlags()
                            & (Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED | Intent.FLAG_ACTIVITY_CLEAR_TASK
                            | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException("Instagram launcher target is missing", e);
        }
    }
}
