package app.morphe.extension.newx.misc;

import java.util.List;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;

/** Resolves which posts (All, Posts or Highlights) the first tab of a profile starts on. */
public final class ProfileDefaultTabResolver {
    private static final String DEFAULT_SETTING = "newx.post_actions_media.profile_default_tab";
    private static final String STOCK_TAB = "Posts";

    private ProfileDefaultTabResolver() {
    }

    /**
     * Returns the configured choice, or {@code initial} when this profile does not offer it. Only
     * X's own default is replaced, so a link to a profile's highlights still opens them.
     */
    public static Object resolve(List<?> tabs, Object initial) {
        try {
            return resolve(tabs, initial, SettingsRegistry.getStringOrDefault(DEFAULT_SETTING, STOCK_TAB));
        } catch (RuntimeException exception) {
            NewXLogger.printException(() -> "Failed to choose the default profile tab", exception);
            return initial;
        }
    }

    static Object resolve(List<?> tabs, Object initial, String wanted) {
        if (!(initial instanceof Enum<?> stock) || !STOCK_TAB.equals(stock.name())) return initial;
        for (Object tab : tabs) {
            if (tab instanceof Enum<?> candidate && candidate.name().equals(wanted)) return tab;
        }
        return initial;
    }
}
