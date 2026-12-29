package app.morphe.extension.newx.timeline;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;

/** Draws X's glass pill smaller as a whole, so nothing here depends on how X sizes its parts. */
public final class CompactGlassBar {
    private static final String SETTING = "newx.experimental.compact_navigation_bar";
    private static final float SCALE = 0.8f;

    private static volatile Boolean scaleWorks;

    private CompactGlassBar() {}

    // Latched on first use so one process never mixes both sizes. Not latched before settings load.
    private static class Choice {
        static final boolean ENABLED = SettingsRegistry.getBooleanOrDefault(SETTING, false);
    }

    /** Takes and returns the Compose Modifier that X builds for its glass pill. */
    public static Object compact(Object modifier) {
        if (modifier == null || !SettingsRegistry.isLoaded() || !Choice.ENABLED) return modifier;
        Object scaled = scale(modifier, SCALE, SCALE);
        Boolean checked = scaleWorks;
        if (checked == null) {
            checked = addedScale(String.valueOf(modifier), String.valueOf(scaled));
            scaleWorks = checked;
            if (!checked) NewXLogger.printException(() -> "Compact bar: X's scale call did not scale by " + SCALE);
        }
        return checked ? scaled : modifier;
    }

    /**
     * The patch finds Modifier.scale by shape, so check what it really did: exactly one more
     * graphics layer with this scale on both axes. Otherwise the bar stays stock.
     */
    static boolean addedScale(String before, String after) {
        String layer = "scaleX=" + SCALE + ", scaleY=" + SCALE + ",";
        return count(after, layer) == count(before, layer) + 1;
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) found++;
        return found;
    }

    /** The patch replaces this body with a call to Compose's Modifier.scale. */
    private static Object scale(Object modifier, float x, float y) {
        return modifier;
    }
}
