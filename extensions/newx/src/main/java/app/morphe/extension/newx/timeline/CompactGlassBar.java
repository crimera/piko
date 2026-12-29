package app.morphe.extension.newx.timeline;

import app.morphe.extension.crimera.settings.SettingsRegistry;

/** Draws X's glass pill smaller as a whole, so nothing here depends on how X sizes its parts. */
public final class CompactGlassBar {
    private static final String SETTING = "newx.experimental.compact_navigation_bar";
    private static final float SCALE = 0.8f;

    private CompactGlassBar() {}

    // Latched on first use so one process never mixes both sizes. Not latched before settings load.
    private static class Choice {
        static final boolean ENABLED = SettingsRegistry.getBooleanOrDefault(SETTING, false);
    }

    /** Takes and returns the Compose Modifier that X builds for its glass pill. */
    public static Object compact(Object modifier) {
        if (modifier == null || !SettingsRegistry.isLoaded() || !Choice.ENABLED) return modifier;
        return scale(modifier, SCALE, SCALE);
    }

    /** The patch replaces this body with a call to Compose's Modifier.scale. */
    private static Object scale(Object modifier, float x, float y) {
        return modifier;
    }
}
