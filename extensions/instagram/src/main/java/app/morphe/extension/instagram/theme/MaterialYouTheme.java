/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.widget.RadioGroup;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.StringSetting;
import app.morphe.extension.instagram.theme.MaterialYouState.Seeds;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import kotlin.Unit;
import kotlin.jvm.functions.Function1;

public final class MaterialYouTheme {
    private static final String PIKO_SETTINGS_ACTIVITY_PACKAGE =
            "app.morphe.extension.instagram.settings.";
    private static boolean initializationFailureLogged;
    private static boolean lifecycleCallbacksRegistered;
    private static Boolean observedInstagramDark;
    private static final ActivityThemeGeneration ACTIVITY_GENERATIONS =
            new ActivityThemeGeneration();
    private static int themeTransitionDepth;
    private static Activity themeTransitionActivity;
    private static boolean themeTransitionOverlayChanged;
    private static boolean themeTransitionPikoRecreate;
    private static int lastComposePrismOverrideArgb = Integer.MIN_VALUE;
    private static int[] lastComposePrismAccentShades;
    private static int lastComposeSearchRowOverrideArgb = Integer.MIN_VALUE;
    private static final String[] SPLASH_VARIANTS = {
            "Default", "PulseGradient", "PulseMonochrome", "ViewFinderMonochrome"
    };
    private static int splashVariant = -1;
    private static Context appContext;
    private static int lastSplashThemeId = Integer.MIN_VALUE;

    private static final Application.ActivityLifecycleCallbacks ACTIVITY_CALLBACKS =
            new Application.ActivityLifecycleCallbacks() {
        @Override
        public void onActivityPreCreated(Activity activity, Bundle savedInstanceState) {
            applyToActivity(activity);
        }

        @Override
        public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
        }

        @Override
        public void onActivityStarted(Activity activity) {
        }

        @Override
        public void onActivityResumed(Activity activity) {
            boolean stale = ACTIVITY_GENERATIONS.claimStale(activity);
            if (stale) {
                activity.recreate();
                return;
            }
        }

        @Override
        public void onActivityPaused(Activity activity) {
        }

        @Override
        public void onActivityStopped(Activity activity) {
        }

        @Override
        public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
        }

        @Override
        public void onActivityDestroyed(Activity activity) {
            ACTIVITY_GENERATIONS.remove(activity);
        }
    };

    private MaterialYouTheme() {
    }

    public static void initialize(Context context) {
        if (Build.VERSION.SDK_INT < 31) {
            return;
        }

        try {
            Context applicationContext = context.getApplicationContext();
            if (applicationContext == null) {
                applicationContext = context;
            }
            appContext = applicationContext;
            MaterialYouThemeAPI31.initialize(
                    applicationContext,
                    seeds(colorPreferences(applicationContext).getAll())
            );
            ThemeMode mode = currentMode();
            // The first activity must refresh colors after attaching its overlay.
            lastComposePrismOverrideArgb = Integer.MIN_VALUE;
            lastComposeSearchRowOverrideArgb =
                    MaterialYouState.composeSearchRowOverrideArgb(mode, 0);
            registerActivityCallbacks(applicationContext);
        } catch (Exception exception) {
            logInitializationFailureOnce(exception);
        }
    }

    public static void applyToActivity(Activity activity) {
        if (Build.VERSION.SDK_INT < 31
                || activity == null
                || Looper.myLooper() != Looper.getMainLooper()) {
            return;
        }

        ThemeMode persistedMode = currentMode();
        boolean instagramDark = resolveInstagramDark(activity);
        ThemeMode requestedMode = availableRequestedModeOrFallback(
                persistedMode,
                instagramDark
        );
        ThemeMode previousEffectiveMode = MaterialYouState.modeForEffectiveTheme(
                persistedMode,
                instagramDark
        );
        ThemeMode requestedEffectiveMode = MaterialYouState.modeForEffectiveTheme(
                requestedMode,
                instagramDark
        );
        boolean resourcesChanged = previousEffectiveMode != requestedEffectiveMode;
        if (!MaterialYouThemeAPI31.setResourcesMode(
                activity,
                requestedEffectiveMode,
                instagramDark
        )) {
            if (resourcesChanged) {
                MaterialYouThemeAPI31.setResourcesMode(
                        activity,
                        previousEffectiveMode,
                        instagramDark
                );
            }
            return;
        }
        if (requestedMode != persistedMode && !persistMode(requestedMode)) {
            if (resourcesChanged) {
                MaterialYouThemeAPI31.setResourcesMode(
                        activity,
                        previousEffectiveMode,
                        instagramDark
                );
            }
            persistMode(persistedMode);
            return;
        }
        applyComposePrismMode(activity, requestedEffectiveMode, instagramDark);
        applySplashScreenTheme(activity, requestedMode, instagramDark);
        ACTIVITY_GENERATIONS.recordCreated(activity);
    }

    public static int resolveSplashThemeId(int originalThemeId, int variant) {
        if (Build.VERSION.SDK_INT < 31 || variant < 0 || variant >= SPLASH_VARIANTS.length) {
            return originalThemeId;
        }

        splashVariant = variant;
        try {
            Context context = appContext;
            if (context == null) {
                return originalThemeId;
            }
            boolean dark = resolveSplashDark(context);
            int styleId = findSplashStyle(context, availableRequestedModeOrFallback(currentMode(), dark), dark);
            if (styleId != 0) {
                lastSplashThemeId = styleId;
                return styleId;
            }
        } catch (Exception exception) {
            Logger.printException(() -> "Failed to resolve splash theme: ", exception);
        }
        return originalThemeId;
    }

    private static void applySplashScreenTheme(Activity activity, ThemeMode requestedMode, boolean instagramDark) {
        try {
            if (appContext == null) {
                appContext = activity.getApplicationContext();
            }
            int styleId = findSplashStyle(activity, requestedMode, instagramDark);
            if (styleId == 0 || styleId == lastSplashThemeId) {
                return;
            }
            activity.getSplashScreen().setSplashScreenTheme(styleId);
            lastSplashThemeId = styleId;
        } catch (Exception exception) {
            Logger.printException(() -> "Failed to apply splash theme: ", exception);
        }
    }

    // The patch supplies Instagram's own preference reader. The animation is not a Piko setting.
    private static int readSplashVariant(Context context) {
        return 0;
    }

    private static int findSplashStyle(Context context, ThemeMode requestedMode, boolean instagramDark) {
        if (splashVariant < 0) {
            splashVariant = Build.VERSION.SDK_INT >= 34 ? readSplashVariant(context) : 0;
        }
        if (splashVariant < 0 || splashVariant >= SPLASH_VARIANTS.length) {
            return 0;
        }
        boolean followSystem = currentInstagramThemeMode() == -1
                && (isInstagramThemeModeSynchronized()
                    || instagramDark == MaterialYouState.isEffectiveDark(-1, getSystemUiMode()));
        String mode = splashModeKey(requestedMode, followSystem, instagramDark,
                MaterialYouState.hasMaterialYou(requestedMode) && whiteBackground(context));
        String name = "Piko.Theme.Splash." + mode + "." + SPLASH_VARIANTS[splashVariant];
        return context.getResources().getIdentifier(name, "style", context.getPackageName());
    }

    static String splashModeKey(ThemeMode requestedMode, boolean followSystem, boolean dark, boolean white) {
        boolean materialYou = MaterialYouState.hasMaterialYou(requestedMode);
        boolean amoled = MaterialYouState.hasAmoled(requestedMode);
        if (followSystem) {
            String day = materialYou ? (white ? "MaterialYouWhite" : "MaterialYou") : "";
            return "System" + day + (amoled ? "Amoled" : "");
        }
        if (dark) {
            return amoled ? "Amoled" : (materialYou ? "MaterialYouDark" : "Dark");
        }
        return materialYou && !white ? "MaterialYouLight" : "Light";
    }

    public static void applyToSplashScreenView(View splashView) {
        if (Build.VERSION.SDK_INT < 31 || splashView == null) {
            return;
        }

        try {
            Context context = splashView.getContext();
            boolean instagramDark = resolveSplashDark(context);
            ThemeMode effectiveMode = resolveSplashMode(instagramDark);
            splashView.setBackgroundColor(
                    resolveSplashBackgroundColor(context, effectiveMode, instagramDark)
            );
        } catch (Exception exception) {
            Logger.printException(() -> "Failed to apply splash theme: ", exception);
        }
    }

    private static ThemeMode resolveSplashMode(boolean instagramDark) {
        ThemeMode requestedMode = availableRequestedModeOrFallback(
                currentMode(),
                instagramDark
        );
        return MaterialYouState.modeForEffectiveTheme(requestedMode, instagramDark);
    }

    private static boolean resolveSplashDark(Context context) {
        Activity activity = getActivity(context);
        if (activity != null) {
            return resolveInstagramDark(activity);
        }
        return MaterialYouState.resolveInstagramDark(
                observedInstagramDark,
                currentInstagramThemeMode(),
                isInstagramThemeModeSynchronized(),
                getSystemUiMode()
        );
    }

    private static int resolveSplashBackgroundColor(
            Context context,
            ThemeMode effectiveMode,
            boolean instagramDark
    ) {
        if (MaterialYouState.hasAmoled(effectiveMode)) {
            return 0xff000000;
        }
        if (MaterialYouState.hasMaterialYou(effectiveMode)) {
            int backgroundResourceId = ResourceUtils.getIdentifier(
                    context,
                    ResourceType.COLOR,
                    "igds_secondary_background"
            );
            if (backgroundResourceId != 0) {
                try {
                    return context.getColor(backgroundResourceId);
                } catch (Resources.NotFoundException ignored) {
                }
            }
            if (!instagramDark && whiteBackground(context)) {
                return 0xffffffff;
            }
            int dynamicColorId = instagramDark
                    ? android.R.color.system_neutral1_900
                    : android.R.color.system_accent1_50;
            try {
                return context.getColor(dynamicColorId);
            } catch (Resources.NotFoundException ignored) {
                return instagramDark ? 0xff121316 : 0xffeef1f8;
            }
        }
        // Stock Instagram splash colors: day bds_white, night #1a1a1a.
        return instagramDark ? 0xff1a1a1a : 0xffffffff;
    }

    public static int getSystemUiMode() {
        return Build.VERSION.SDK_INT >= 31
                ? MaterialYouThemeAPI31.getSystemNightMask()
                : Configuration.UI_MODE_NIGHT_UNDEFINED;
    }

    public static int resolveSystemUiModeCache(int cachedNightMask) {
        int liveSystemNightMask = getSystemUiMode();
        return MaterialYouState.resolveCachedSystemNightMask(
                Build.VERSION.SDK_INT,
                cachedNightMask,
                liveSystemNightMask
        );
    }

    public static boolean isMaterialYouAvailable() {
        return Build.VERSION.SDK_INT >= 31 && MaterialYouThemeAPI31.isReady(ThemeMode.MATERIAL_YOU);
    }

    public static boolean isAmoledAvailable() {
        return Build.VERSION.SDK_INT >= 31 && MaterialYouThemeAPI31.isReady(ThemeMode.AMOLED);
    }

    public static boolean canEnableAmoled(Context context) {
        Activity activity = getActivity(context);
        boolean available = isAmoledAvailable();
        boolean instagramDark = resolveInstagramDark(activity);
        return available && instagramDark;
    }

    public static boolean isMaterialYouEnabled() {
        return isMaterialYouAvailable()
                && MaterialYouState.hasMaterialYou(currentMode());
    }

    public static boolean isAmoledEnabled() {
        return isAmoledAvailable()
                && MaterialYouState.hasAmoled(currentMode());
    }

    public static Function1<Integer, Unit> wrapNativeThemeCallback(
            Function1<Integer, Unit> callback
    ) {
        if (Build.VERSION.SDK_INT < 31
                || callback == null
                || callback instanceof NativeThemeCallback) {
            return callback;
        }
        return new NativeThemeCallback(callback);
    }

    public static void observeComposeNativeThemeMode(int nativeMode) {
        int observedMode = MaterialYouState.sanitizeNativeThemeMode(nativeMode);
        if (MaterialYouState.shouldPersistObservedNativeMode(
                currentInstagramThemeMode(),
                observedMode,
                isInstagramThemeModeSynchronized()
        ) && persistInstagramThemeMode(observedMode) && Build.VERSION.SDK_INT >= 31) {
            Activity activity = Utils.getActivity();
            if (activity != null && Looper.myLooper() == Looper.getMainLooper()) {
                boolean dark = resolveInstagramDark(activity);
                applySplashScreenTheme(activity, availableRequestedModeOrFallback(currentMode(), dark), dark);
            }
        }
    }

    public static RadioGroup.OnCheckedChangeListener wrapLegacyNativeThemeListener(
            RadioGroup.OnCheckedChangeListener listener,
            int packedIds
    ) {
        if (Build.VERSION.SDK_INT < 31
                || listener == null
                || listener instanceof LegacyNativeThemeController) {
            return listener;
        }
        return new LegacyNativeThemeController(
                listener,
                MaterialYouState.unpackLegacyRadioId(packedIds, 0),
                MaterialYouState.unpackLegacyRadioId(packedIds, 1),
                MaterialYouState.unpackLegacyRadioId(packedIds, 2)
        );
    }

    public static String getLegacySelectedRadioId(String nativeId, int packedIds) {
        Integer observedNativeMode =
                MaterialYouState.nativeModeForLegacySelectionId(nativeId, packedIds);
        if (observedNativeMode != null) {
            int currentNativeMode = currentInstagramThemeMode();
            if (!MaterialYouState.shouldPersistObservedNativeMode(
                    currentNativeMode,
                    observedNativeMode,
                    isInstagramThemeModeSynchronized()
            )) {
                return nativeId;
            }
            if (currentNativeMode == observedNativeMode) {
                persistInstagramThemeMode(observedNativeMode);
                return nativeId;
            }
            Activity activity = Utils.getActivity();
            if (Build.VERSION.SDK_INT >= 31
                    && activity != null
                    && Looper.myLooper() == Looper.getMainLooper()) {
                requestNativeThemeChange(
                        activity,
                        currentModeForRequest(),
                        observedNativeMode,
                        null
                );
            } else {
                persistInstagramThemeMode(observedNativeMode);
            }
        }
        return nativeId;
    }

    public static boolean requestMaterialYouChange(Context context, boolean enabled) {
        return requestMaterialYouChange(getActivity(context), enabled);
    }

    public static boolean requestAmoledChange(Context context, boolean enabled) {
        return requestAmoledChange(getActivity(context), enabled);
    }

    /**
     * Returns the stored form of a seed color input (six lowercase hex digits, or "" for the
     * system palette), or null when the input is not a color.
     */
    public static String normalizeSeedColor(String input) {
        return MaterialYouState.storedSeedColor(input);
    }

    public enum ColorTarget {
        COMMON(Settings.MATERIAL_YOU_SEED_COLOR),
        LIGHT(Settings.MATERIAL_YOU_LIGHT_COLOR),
        DARK(Settings.MATERIAL_YOU_DARK_COLOR);

        private final StringSetting setting;
        private final String customKey;

        ColorTarget(StringSetting setting) {
            this.setting = setting;
            this.customKey = setting.key + "_custom";
        }

        private static String readColor(Map<String, ?> values, String key) {
            Object value = values.get(key);
            return value instanceof String ? normalizeSeedColor((String) value) : null;
        }

        private String selection(Map<String, ?> values) {
            // An empty string explicitly selects System, even if a common color is saved.
            String seed = readColor(values, setting.key);
            return seed == null ? setting.defaultValue : seed;
        }

        private String resolve(Map<String, ?> values) {
            String seed = selection(values);
            return "common".equals(seed) ? COMMON.selection(values) : seed;
        }

        public String selection(Context context) {
            return selection(colorPreferences(context).getAll());
        }

        public String lastCustom(Context context) {
            String seed = readColor(colorPreferences(context).getAll(), customKey);
            return seed == null || seed.isEmpty() ? null : seed;
        }

        public boolean save(Context context, String input, boolean custom) {
            ColorEdits edits = new ColorEdits();
            return edits.select(this, input, custom) && edits.save(context);
        }
    }

    public static final class ColorEdits {
        private final Bundle pending = new Bundle();

        public String selection(Context context, ColorTarget target) {
            return pending.getString(target.setting.key, target.selection(context));
        }

        public String lastCustom(Context context, ColorTarget target) {
            String seed = pending.getString(target.customKey);
            return seed != null ? seed : target.lastCustom(context);
        }

        public boolean select(ColorTarget target, String input, boolean custom) {
            String seed = target != ColorTarget.COMMON && "common".equals(input) ? input : normalizeSeedColor(input);
            if (seed == null) return false;
            pending.putString(target.setting.key, seed);
            if (custom && !seed.isEmpty() && !"common".equals(seed)) pending.putString(target.customKey, seed);
            return true;
        }

        public boolean whiteBackground(Context context) {
            return pending.getBoolean(Settings.MATERIAL_YOU_WHITE_BACKGROUND.key,
                    MaterialYouTheme.whiteBackground(context));
        }

        public void setWhiteBackground(boolean white) {
            pending.putBoolean(Settings.MATERIAL_YOU_WHITE_BACKGROUND.key, white);
        }

        public Bundle snapshot() {
            return new Bundle(pending);
        }

        public void restore(Bundle saved) {
            if (saved != null) pending.putAll(saved);
        }

        public boolean save(Context context) {
            if (pending.isEmpty()) return true;
            Map<String, Object> changes = new HashMap<>();
            for (ColorTarget target : ColorTarget.values()) {
                String key = target.setting.key;
                if (pending.containsKey(key)) changes.put(key, pending.getString(key));
                if (pending.containsKey(target.customKey)) changes.put(target.customKey, pending.getString(target.customKey));
            }
            String white = Settings.MATERIAL_YOU_WHITE_BACKGROUND.key;
            if (pending.containsKey(white)) changes.put(white, pending.getBoolean(white));
            return editColors(context, changes);
        }
    }

    private static SharedPreferences colorPreferences(Context context) {
        return context.getSharedPreferences(Constants.PIKO_SETTINGS, Context.MODE_PRIVATE);
    }

    private static Seeds seeds(Map<String, ?> values) {
        return new Seeds(
                MaterialYouState.parseSeedColor(ColorTarget.LIGHT.resolve(values)),
                MaterialYouState.parseSeedColor(ColorTarget.DARK.resolve(values)),
                Boolean.TRUE.equals(values.get(Settings.MATERIAL_YOU_WHITE_BACKGROUND.key)));
    }

    public static String activeSeedColor(Context context) {
        ColorTarget target = resolveInstagramDark(getActivity(context)) ? ColorTarget.DARK : ColorTarget.LIGHT;
        return target.resolve(colorPreferences(context).getAll());
    }

    public static boolean whiteBackground(Context context) {
        return seeds(colorPreferences(context).getAll()).whiteBackground;
    }

    public static boolean resetColors(Context context) {
        Map<String, Object> changes = new HashMap<>();
        for (ColorTarget target : ColorTarget.values()) {
            changes.put(target.setting.key, null);
            changes.put(target.customKey, null);
        }
        changes.put(Settings.MATERIAL_YOU_WHITE_BACKGROUND.key, null);
        return editColors(context, changes);
    }

    @SuppressWarnings("unchecked")
    private static boolean writeColors(SharedPreferences preferences, Set<String> keys, Map<String, ?> values) {
        SharedPreferences.Editor editor = preferences.edit();
        for (String key : keys) {
            // Restore the original type even when a malformed backup supplied a non-color.
            Object value = values.get(key);
            if (value == null) editor.remove(key);
            else if (value instanceof String) editor.putString(key, (String) value);
            else if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
            else if (value instanceof Integer) editor.putInt(key, (Integer) value);
            else if (value instanceof Float) editor.putFloat(key, (Float) value);
            else if (value instanceof Long) editor.putLong(key, (Long) value);
            else if (value instanceof Set) editor.putStringSet(key, (Set<String>) value);
        }
        return editor.commit();
    }

    private static boolean editColors(Context context, Map<String, Object> changes) {
        Activity activity = getActivity(context);
        if (Build.VERSION.SDK_INT < 31 || activity == null || Looper.myLooper() != Looper.getMainLooper()) {
            return false;
        }

        SharedPreferences preferences = colorPreferences(context);
        Map<String, ?> previous = preferences.getAll();
        boolean instagramDark = resolveInstagramDark(activity);
        ThemeMode requestedMode = availableRequestedModeOrFallback(currentMode(), instagramDark);
        ThemeMode effectiveMode = MaterialYouState.modeForEffectiveTheme(requestedMode, instagramDark);
        boolean applied = false;
        boolean refresh;
        try {
            if (!writeColors(preferences, changes.keySet(), changes)) return false;
            Seeds requested = seeds(preferences.getAll());
            refresh = !MaterialYouThemeAPI31.isModeApplied(requested, effectiveMode, instagramDark);
            applied = MaterialYouThemeAPI31.setSeedColor(requested);
        } finally {
            if (!applied && !writeColors(preferences, changes.keySet(), previous)) {
                Logger.printException(() -> "Unable to restore Material You colors");
            }
        }
        if (!applied) return false;
        if (changes.containsKey(Settings.MATERIAL_YOU_WHITE_BACKGROUND.key)) {
            applySplashScreenTheme(activity, requestedMode, instagramDark);
        }
        if (!refresh) return true;

        applyComposePrismMode(activity, effectiveMode, instagramDark);
        // Views in the back stack may have cached colors from the previous palette.
        runThemeTransition(activity, null, true, true);
        return true;
    }

    private static boolean requestAmoledChange(Activity activity, boolean enabled) {
        if (enabled && !canEnableAmoled(activity)) {
            return false;
        }
        return requestNativeThemeChange(
                activity,
                MaterialYouState.modeForAmoledToggle(
                        enabled,
                        currentModeForRequest()
                ),
                null,
                null
        );
    }

    private static boolean isActivityDark(Activity activity) {
        return activity != null && MaterialYouState.isActivityUiModeDark(
                activity.getResources().getConfiguration().uiMode
        );
    }

    private static boolean resolveInstagramDark(Activity activity) {
        boolean activityDark = isActivityDark(activity);
        boolean pikoSettingsActivity = activity == null
                || activity.getClass().getName().startsWith(PIKO_SETTINGS_ACTIVITY_PACKAGE);
        observedInstagramDark = MaterialYouState.updateObservedInstagramDark(
                observedInstagramDark,
                pikoSettingsActivity,
                activityDark
        );
        return MaterialYouState.resolveInstagramDark(
                observedInstagramDark,
                currentInstagramThemeMode(),
                isInstagramThemeModeSynchronized(),
                getSystemUiMode()
        );
    }

    private static boolean requestMaterialYouChange(Activity activity, boolean enabled) {
        return requestNativeThemeChange(
                activity,
                MaterialYouState.modeForMaterialYouToggle(
                        enabled,
                        currentModeForRequest()
                ),
                null,
                null
        );
    }

    private static boolean requestNativeThemeChange(
            Activity activity,
            ThemeMode mode,
            Integer nativeMode,
            Runnable nativeAction
    ) {
        if (Build.VERSION.SDK_INT < 31
                || activity == null
                || Looper.myLooper() != Looper.getMainLooper()) {
            return false;
        }

        return applyMode(
                activity,
                mode,
                nativeMode,
                nativeAction
        );
    }

    private static ThemeMode availableRequestedModeOrFallback(
            ThemeMode mode,
            boolean instagramDark
    ) {
        return MaterialYouState.availableRequestedModeOrFallback(
                mode,
                instagramDark,
                isMaterialYouAvailable(),
                isAmoledAvailable(),
                MaterialYouThemeAPI31.isReady(ThemeMode.AMOLED_MATERIAL_YOU)
        );
    }

    private static boolean applyMode(
            Activity activity,
            ThemeMode requestedMode,
            Integer nativeMode,
            Runnable nativeAction
    ) {
        ThemeMode persistedPreviousMode = currentMode();
        int previousNativeMode = currentInstagramThemeMode();
        int requestedNativeMode = nativeMode == null
                ? previousNativeMode
                : MaterialYouState.sanitizeNativeThemeMode(nativeMode);
        int systemNightMask = getSystemUiMode();
        int currentNightMask = activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        boolean previousInstagramDark = resolveInstagramDark(activity);
        boolean requestedInstagramDark = nativeMode == null
                ? previousInstagramDark
                : MaterialYouState.isEffectiveDark(
                        requestedNativeMode,
                        systemNightMask
                );
        ThemeMode previousRequestedMode = availableRequestedModeOrFallback(
                persistedPreviousMode,
                previousInstagramDark
        );
        requestedMode = availableRequestedModeOrFallback(
                requestedMode,
                requestedInstagramDark
        );
        ThemeMode previousEffectiveMode = MaterialYouState.modeForEffectiveTheme(
                previousRequestedMode,
                previousInstagramDark
        );
        ThemeMode requestedEffectiveMode = MaterialYouState.modeForEffectiveTheme(
                requestedMode,
                requestedInstagramDark
        );
        int targetNightMask = MaterialYouState.targetNightMask(
                requestedNativeMode,
                systemNightMask
        );
        boolean overlayChanged = previousEffectiveMode != requestedEffectiveMode
                || previousInstagramDark != requestedInstagramDark;
        boolean pikoRecreate = MaterialYouState.shouldPikoRecreate(
                previousEffectiveMode,
                requestedEffectiveMode,
                nativeAction != null,
                currentNightMask,
                targetNightMask
        );
        if (!MaterialYouThemeAPI31.setResourcesMode(
                activity,
                requestedEffectiveMode,
                requestedInstagramDark
        )) {
            if (overlayChanged) {
                MaterialYouThemeAPI31.setResourcesMode(
                        activity,
                        previousEffectiveMode,
                        previousInstagramDark
                );
            }
            return false;
        }
        boolean requestedStateCommitted =
                (previousRequestedMode == requestedMode || persistMode(requestedMode))
                        && (!MaterialYouState.shouldPersistNativeThemeBeforeAction(
                                nativeMode != null,
                                nativeAction != null
                        ) || persistInstagramThemeMode(requestedNativeMode));
        if (!requestedStateCommitted) {
            if (overlayChanged) {
                MaterialYouThemeAPI31.setResourcesMode(
                        activity,
                        previousEffectiveMode,
                        previousInstagramDark
                );
            }
            persistMode(persistedPreviousMode);
            if (nativeMode != null) {
                persistInstagramThemeMode(previousNativeMode);
            }
            return false;
        }
        applyComposePrismMode(activity, requestedEffectiveMode, requestedInstagramDark);
        runThemeTransition(
                activity,
                nativeAction,
                pikoRecreate,
                overlayChanged
        );
        observedInstagramDark =
                MaterialYouState.updateObservedInstagramDarkForNativeMode(
                        observedInstagramDark,
                        nativeMode,
                        requestedInstagramDark
                );
        if (MaterialYouState.shouldPersistNativeThemeAfterAction(
                nativeMode != null,
                nativeAction != null
        ) && !persistInstagramThemeMode(requestedNativeMode)) {
            return false;
        }
        // A change between fixed and system mode can leave the current colors unchanged.
        applySplashScreenTheme(activity, requestedMode, requestedInstagramDark);
        return true;
    }

    private static void applyComposePrismMode(
            Context context,
            ThemeMode mode,
            boolean instagramDark
    ) {
        int materialYouBackgroundArgb = 0;
        if (MaterialYouState.hasMaterialYou(mode)) {
            int backgroundResourceId = ResourceUtils.getIdentifier(
                    context,
                    ResourceType.COLOR,
                    "igds_secondary_background"
            );
            if (backgroundResourceId != 0) {
                try {
                    materialYouBackgroundArgb = context.getColor(backgroundResourceId);
                } catch (Resources.NotFoundException ignored) {
                }
            }
        }

        int overrideArgb = MaterialYouState.composePrismOverrideArgb(
                mode,
                materialYouBackgroundArgb
        );
        int[] accentShades = null;
        if (MaterialYouState.hasMaterialYou(mode)) {
            accentShades = MaterialYouThemeAPI31.resolveAccentShades(context, mode, instagramDark);
        }
        boolean changed = overrideArgb != lastComposePrismOverrideArgb
                || !Arrays.equals(accentShades, lastComposePrismAccentShades);
        applyComposePrismColor(overrideArgb, changed, accentShades);
        lastComposePrismOverrideArgb = overrideArgb;
        lastComposePrismAccentShades = accentShades;
        lastComposeSearchRowOverrideArgb =
                MaterialYouState.composeSearchRowOverrideArgb(
                        mode,
                        materialYouBackgroundArgb
                );
    }

    private static native void applyComposePrismColor(
            int overrideArgb,
            boolean refreshPalettes,
            int[] accentShades
    );

    public static long resolveComposeSearchRowBackground(long nativePackedColor) {
        return MaterialYouState.composeSearchRowBackground(
                nativePackedColor,
                lastComposeSearchRowOverrideArgb
        );
    }

    private static void runThemeTransition(
            Activity activity,
            Runnable nativeAction,
            boolean pikoRecreate,
            boolean overlayChanged
    ) {
        boolean rootTransition = themeTransitionDepth == 0;
        if (rootTransition) {
            themeTransitionActivity = activity;
            themeTransitionOverlayChanged = false;
            themeTransitionPikoRecreate = false;
        }
        themeTransitionOverlayChanged |= overlayChanged;
        themeTransitionPikoRecreate |= pikoRecreate;
        themeTransitionDepth++;
        try {
            if (nativeAction != null) {
                nativeAction.run();
            }
        } finally {
            themeTransitionDepth--;
            if (themeTransitionDepth == 0) {
                Activity refreshActivity = themeTransitionActivity;
                themeTransitionActivity = null;
                boolean changedOverlay = themeTransitionOverlayChanged;
                boolean recreateWithPiko = themeTransitionPikoRecreate;
                themeTransitionOverlayChanged = false;
                themeTransitionPikoRecreate = false;
                if (refreshActivity != null && changedOverlay) {
                    ACTIVITY_GENERATIONS.advance();
                    ACTIVITY_GENERATIONS.recordCreated(refreshActivity);
                }
                if (refreshActivity != null && recreateWithPiko) {
                    refreshActivity.recreate();
                }
            }
        }
    }

    private static ThemeMode currentMode() {
        return MaterialYouState.resolveMode(
                Boolean.TRUE.equals(SharedPref.getBooleanPref(Settings.MATERIAL_YOU_THEME)),
                Boolean.TRUE.equals(SharedPref.getBooleanPref(Settings.AMOLED_THEME))
        );
    }

    private static ThemeMode currentModeForRequest() {
        return currentMode();
    }

    private static boolean persistMode(ThemeMode mode) {
        boolean materialYouEnabled = MaterialYouState.hasMaterialYou(mode);
        boolean amoledEnabled = MaterialYouState.hasAmoled(mode);
        boolean materialYouWritten = Boolean.TRUE.equals(
                SharedPref.setBooleanPref(Settings.MATERIAL_YOU_THEME.key, materialYouEnabled)
        );
        boolean amoledWritten = Boolean.TRUE.equals(
                SharedPref.setBooleanPref(Settings.AMOLED_THEME.key, amoledEnabled)
        );
        return materialYouWritten && amoledWritten;
    }

    private static int currentInstagramThemeMode() {
        try {
            return MaterialYouState.sanitizeNativeThemeMode(
                    Integer.parseInt(SharedPref.getStringPref(Settings.INSTAGRAM_THEME_MODE))
            );
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static boolean isInstagramThemeModeSynchronized() {
        return Boolean.TRUE.equals(
                SharedPref.getBooleanPref(Settings.INSTAGRAM_THEME_MODE_SYNCHRONIZED)
        );
    }

    private static boolean persistInstagramThemeMode(int nativeMode) {
        int sanitizedMode = MaterialYouState.sanitizeNativeThemeMode(nativeMode);
        boolean modeWritten = Boolean.TRUE.equals(
                SharedPref.setStringPref(
                        Settings.INSTAGRAM_THEME_MODE.key,
                        Integer.toString(sanitizedMode)
                )
        );
        if (!modeWritten) {
            return false;
        }
        return Boolean.TRUE.equals(
                SharedPref.setBooleanPref(
                        Settings.INSTAGRAM_THEME_MODE_SYNCHRONIZED.key,
                        true
                )
        );
    }

    private static Activity getActivity(Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) {
                return (Activity) current;
            }

            Context baseContext = ((ContextWrapper) current).getBaseContext();
            if (baseContext == current) {
                return null;
            }
            current = baseContext;
        }
        return current instanceof Activity ? (Activity) current : null;
    }

    private static synchronized void registerActivityCallbacks(Context context) {
        if (lifecycleCallbacksRegistered || !(context instanceof Application)) {
            return;
        }
        ((Application) context).registerActivityLifecycleCallbacks(ACTIVITY_CALLBACKS);
        lifecycleCallbacksRegistered = true;
    }

    private static synchronized void logInitializationFailureOnce(Exception exception) {
        if (initializationFailureLogged) {
            return;
        }
        initializationFailureLogged = true;
        Logger.printException(
                () -> "Failed to initialize theme resources: ",
                exception
        );
    }

    private static final class ActivityThemeGeneration {
        private final Map<Activity, Long> generations = new WeakHashMap<>();
        private long currentGeneration;

        private synchronized void recordCreated(Activity activity) {
            generations.put(activity, currentGeneration);
        }

        private synchronized void advance() {
            currentGeneration++;
        }

        private synchronized boolean claimStale(Activity activity) {
            Long activityGeneration = generations.get(activity);
            if (activityGeneration == null) {
                recordCreated(activity);
                return false;
            }
            if (activityGeneration == currentGeneration) {
                return false;
            }

            generations.put(activity, currentGeneration);
            return true;
        }

        private synchronized void remove(Activity activity) {
            generations.remove(activity);
        }
    }

    private static final class NativeThemeCallback implements Function1<Integer, Unit> {
        private final Function1<Integer, Unit> delegate;

        private NativeThemeCallback(Function1<Integer, Unit> delegate) {
            this.delegate = delegate;
        }

        @Override
        public Unit invoke(Integer nativeMode) {
            ThemeMode currentMode = currentModeForRequest();
            requestNativeThemeChange(
                    Utils.getActivity(),
                    MaterialYouState.modeForNativeThemeSelection(currentMode),
                    nativeMode,
                    () -> delegate.invoke(nativeMode)
            );
            return Unit.INSTANCE;
        }
    }

    private static final class LegacyNativeThemeController
            implements RadioGroup.OnCheckedChangeListener {
        private final RadioGroup.OnCheckedChangeListener delegate;
        private final int lightId;
        private final int darkId;
        private final int systemId;

        private LegacyNativeThemeController(
                RadioGroup.OnCheckedChangeListener delegate,
                int lightId,
                int darkId,
                int systemId
        ) {
            this.delegate = delegate;
            this.lightId = lightId;
            this.darkId = darkId;
            this.systemId = systemId;
        }

        @Override
        public void onCheckedChanged(RadioGroup group, int checkedId) {
            ThemeMode currentMode = currentModeForRequest();
            Integer nativeMode = MaterialYouState.nativeModeForLegacySelection(
                    checkedId,
                    lightId,
                    darkId,
                    systemId
            );
            if (nativeMode == null) {
                delegate.onCheckedChanged(group, checkedId);
                return;
            }
            requestNativeThemeChange(
                    getActivity(group.getContext()),
                    MaterialYouState.modeForNativeThemeSelection(currentMode),
                    nativeMode,
                    () -> delegate.onCheckedChanged(group, checkedId)
            );
        }
    }

}
