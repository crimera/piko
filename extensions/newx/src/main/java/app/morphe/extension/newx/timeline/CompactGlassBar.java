package app.morphe.extension.newx.timeline;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/** Draws X's glass pill smaller as a whole, so nothing here depends on how X sizes its parts. */
public final class CompactGlassBar {
    private static final String SETTING = "newx.experimental.compact_navigation_bar";
    private static final float SCALE = 0.8f;

    private static volatile boolean rejected;
    private static volatile Object verifiedLayer;

    private CompactGlassBar() {}

    // Latched on first use so one process never mixes both sizes. Not latched before settings load.
    private static class Choice {
        static final boolean ENABLED = SettingsRegistry.getBooleanOrDefault(SETTING, false);
    }

    /** Takes and returns the Compose Modifier that X builds for its glass pill. */
    public static Object compact(Object modifier) {
        if (modifier == null || !SettingsRegistry.isLoaded() || !Choice.ENABLED) return modifier;
        if (rejected) return modifier;
        try {
            Object scaled = scale(modifier, SCALE, SCALE);
            Object layer = addedElement(modifier, scaled);
            if (layer != null && (layer.equals(verifiedLayer) || isCompactLayer(layer.toString()))) {
                verifiedLayer = layer;
                return scaled;
            }
            NewXLogger.printException(() -> "Compact bar: X's scale call did not add one " + SCALE + " layer");
        } catch (Throwable ex) {
            NewXLogger.printException(() -> "Compact bar: X's scale call failed", ex);
        }
        // Never call it again: the bar stays stock for the rest of the process.
        rejected = true;
        return modifier;
    }

    /** The single element chained after exactly this input, or null when anything else changed. */
    static Object addedElement(Object input, Object chained) throws IllegalAccessException {
        if (chained == null || chained == input) return null;
        Object first = null;
        Object second = null;
        int fields = 0;
        for (Field field : chained.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            field.setAccessible(true);
            if (fields++ == 0) first = field.get(chained);
            else second = field.get(chained);
        }
        if (fields != 2) return null;
        if (first == input && second != input) return second;
        return null;
    }

    static boolean isCompactLayer(String element) {
        return element.startsWith("GraphicsLayerElement(scaleX=" + SCALE + ", scaleY=" + SCALE + ", ");
    }

    /** The patch replaces this body with a call to Compose's Modifier.scale. */
    private static Object scale(Object modifier, float x, float y) {
        return modifier;
    }
}
