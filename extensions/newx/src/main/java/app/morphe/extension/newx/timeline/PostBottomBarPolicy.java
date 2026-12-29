package app.morphe.extension.newx.timeline;

import java.lang.reflect.Field;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;

/** Raises the glass bar's own "hidden" argument while the active screen is a post. */
public final class PostBottomBarPolicy {
    private static final String SETTING = "newx.experimental.hide_glass_bar_on_post";

    // X renames these on every build, so the patch passes them in at startup.
    private static volatile Class<?> activeScreen;
    private static volatile Class<?> postDestination;
    private static volatile Field destination;

    // Noted and consumed back to back on the UI thread.
    private static Object notedScreen;

    private PostBottomBarPolicy() {}

    public static void registerPostRoute(Class<?> active, String destinationField, Class<?> post) {
        try {
            Field field = active.getDeclaredField(destinationField);
            field.setAccessible(true);
            activeScreen = active;
            postDestination = post;
            destination = field;
        } catch (NoSuchFieldException | RuntimeException ex) {
            NewXLogger.printException(() -> "Cannot read the active screen destination", ex);
        }
    }

    public static void noteScreen(Object screen) {
        notedScreen = screen;
    }

    public static boolean hidden(boolean stockHidden) {
        Object screen = notedScreen;
        notedScreen = null;
        return stockHidden || (SettingsRegistry.getBooleanOrDefault(SETTING) && isPost(screen));
    }

    /** Clears Compose's "already compared" bits of the fourth argument, so the new value is read. */
    public static int recheckHidden(int changed) {
        return recheckHidden(changed, SettingsRegistry.getBooleanOrDefault(SETTING));
    }

    /** With the toggle off the app's own bits pass through untouched. */
    static int recheckHidden(int changed, boolean enabled) {
        return enabled ? changed & ~0x1C00 : changed;
    }

    static boolean isPost(Object screen) {
        Field field = destination;
        if (field == null || screen == null || screen.getClass() != activeScreen) return false;
        try {
            return postDestination.isInstance(field.get(screen));
        } catch (IllegalAccessException ex) {
            return false;
        }
    }
}
