package app.morphe.extension.newx.misc;

import app.morphe.extension.crimera.settings.SettingsRegistry;

/** Applies the glass bottom bar preference at the one place the app picks its bottom bar. */
public final class ForceGlassNavigation {
    private static final String SETTING = "newx.experimental.force_glass_navigation";

    private ForceGlassNavigation() {}

    /** Read once, so the two bars are not swapped while the app is running. */
    private static class ProcessChoice {
        static final boolean ENABLED = SettingsRegistry.getBooleanOrDefault(SETTING, true);
    }

    public static boolean choose(boolean nativeDecision) {
        return SettingsRegistry.isLoaded() ? ProcessChoice.ENABLED : nativeDecision;
    }
}
