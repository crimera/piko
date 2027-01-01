package app.morphe.extension.newx.misc;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;

/**
 * Settings bridge for the NewX glass bottom navigation bar.
 *
 * <p>The glass bar ships behind the {@code android_x_lite_glass_bottom_nav_enabled} feature
 * switch. The patch routes that switch, the bar's stock dimensions, its tint alphas and its
 * scroll-collapse state through this class.
 */
@SuppressWarnings("unused")
public final class GlassNavigationBar {
    private static final String ENABLED_SETTING = "newx.navigation.glass_navigation_bar";
    private static final String KEEP_EXPANDED_SETTING = "newx.navigation.glass_navigation_bar_keep_expanded";

    /** Expanded bar height (stock: 62dp). */
    private static final float HEIGHT_DP = 50.0f;
    /** Extra distance between the bar and the bottom edge of the screen. */
    private static final float BOTTOM_OFFSET_DP = 8.0f;
    /** Multiplier for the stock glass tint alphas. */
    private static final float TINT_ALPHA_SCALE = 0.5f;

    private GlassNavigationBar() {
    }

    /** Returns the glass bar feature switch, forced on while the setting is enabled. */
    public static boolean isEnabled(boolean stockEnabled) {
        return getBoolean(ENABLED_SETTING) || stockEnabled;
    }

    /** Expanded bar height in dp. Replaces the stock 62dp. */
    public static float getHeight() {
        return HEIGHT_DP;
    }

    /** Raises the bar above its stock bottom padding. */
    public static float adjustBottomPadding(float stockDp) {
        return stockDp + BOTTOM_OFFSET_DP;
    }

    /** Lightens the stock glass tint while the glass bar is enabled. */
    public static float scaleTintAlpha(float stockAlpha) {
        return getBoolean(ENABLED_SETTING) ? stockAlpha * TINT_ALPHA_SCALE : stockAlpha;
    }

    /** Keeps the bar expanded instead of shrinking to the home button while scrolling. */
    public static boolean isExpanded(boolean stockExpanded) {
        return stockExpanded || getBoolean(KEEP_EXPANDED_SETTING);
    }

    private static boolean getBoolean(String key) {
        try {
            return SettingsRegistry.getBooleanOrDefault(key, true);
        } catch (RuntimeException exception) {
            NewXLogger.printException(() -> "Failed to read glass navigation bar setting " + key, exception);
            return true;
        }
    }
}
