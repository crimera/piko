package app.morphe.extension.newx.timeline;

import java.lang.reflect.Field;

import app.morphe.extension.crimera.settings.SettingsRegistry;

/** Steers the native bottom visibility only for a typed, active Post destination. */
public final class PostBottomBarPolicy {
    private static final String GLASS_SETTING = "newx.navigation.hide_glass_bar_on_post";
    private static final String ACTIVE_DESTINATION = "com.x.main.api.landing.f1";
    private static volatile Field destinationAccess;
    private static final String POST_DESTINATION = "com.x.navigation.ao";

    private PostBottomBarPolicy() {}

    private static class GlassChoice {
        static final boolean ENABLED = SettingsRegistry.isRegistered(GLASS_SETTING)
                && SettingsRegistry.getBooleanOrDefault(GLASS_SETTING, false);
    }

    static boolean glassEnabled() { return SettingsRegistry.isLoaded() && GlassChoice.ENABLED; }

    static boolean requestGlassHide(Object route) { return isPost(route); }

    private static boolean isPost(Object active) {
        if (active == null || !ACTIVE_DESTINATION.equals(active.getClass().getName())) return false;
        Object route;
        try {
            Field access = destinationAccess;
            if (access == null) {
                access = active.getClass().getDeclaredField("a");
                access.setAccessible(true);
                destinationAccess = access;
            }
            route = access.get(active);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
        for (Class<?> type = route == null ? null : route.getClass(); type != null; type = type.getSuperclass()) {
            if (POST_DESTINATION.equals(type.getName())) return true;
        }
        return false;
    }
}
