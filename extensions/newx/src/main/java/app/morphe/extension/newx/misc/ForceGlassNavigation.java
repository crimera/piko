package app.morphe.extension.newx.misc;

import app.morphe.extension.crimera.settings.SettingsRegistry;

/** Applies the restart-stable preference at the bottom-bar split, not to global glass switches. */
public final class ForceGlassNavigation {
    private static final String SETTING = "newx.navigation.force_glass_navigation";

    private ForceGlassNavigation() {}

    private static class ProcessChoice {
        static final boolean ENABLED = SettingsRegistry.getBooleanOrDefault(SETTING, true);
    }

    public static boolean choose(boolean nativeDecision) {
        return SettingsRegistry.isLoaded() ? ProcessChoice.ENABLED : nativeDecision;
    }
}
