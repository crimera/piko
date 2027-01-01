package app.morphe.extension.newx.misc;

import android.app.Activity;
import android.content.Context;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.Window;

import app.morphe.extension.newx.utils.NewXUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Restores the haptic response for the inline post actions (like, repost and bookmark) that
 * X's new interface no longer triggers natively.
 *
 * The extension is release-neutral: the action entry is read reflectively, so obfuscated enum
 * owners and model names do not need to be known at compile time.
 */
public final class ActionHaptic {
    private static final String ENTRY_PREFIX = "InlineActionEntry(actionType=";
    /**
     * The inline event handler may also receive press-state events that carry the same action
     * entry. A short window merges those into the single haptic a tap should produce.
     */
    private static final long MIN_INTERVAL_MS = 150L;
    private static long lastHapticAt = 0L;

    private ActionHaptic() {
    }

    /** Registers the activity lifecycle callbacks used to find the visible window. */
    public static void initialize(Context context) {
        NewXUtils.initialize(context);
    }

    /**
     * Performs a haptic response for like, repost and bookmark inline actions.
     *
     * @param event     inline action bar event, which wraps the selected action entry
     * @param longPress whether the event is a long press; long press uses the stronger haptic
     */
    public static void perform(Object event, boolean longPress) {
        if (!isHapticAction(actionName(event))) return;

        try {
            Activity activity = NewXUtils.findUsableActivity(null);
            if (activity == null) return;
            Window window = activity.getWindow();
            if (window == null) return;
            long now = SystemClock.uptimeMillis();
            if (now - lastHapticAt < MIN_INTERVAL_MS) return;
            lastHapticAt = now;
            window.getDecorView().performHapticFeedback(
                    longPress ? HapticFeedbackConstants.LONG_PRESS
                            : HapticFeedbackConstants.VIRTUAL_KEY);
        } catch (RuntimeException ignored) {
            // A missing window must never break the native action; it simply skips feedback.
        }
    }

    private static boolean isHapticAction(String actionName) {
        if (actionName == null) return false;
        switch (actionName) {
            // Like / unlike.
            case "Favorite":
            case "Unfavorite":
            case "SoftUserFavorite":
            // Repost / undo repost.
            case "Retweet":
            case "UndoRetweet":
            case "SoftUserRetweet":
            // Bookmark add / remove.
            case "AddToBookmarks":
            case "RemoveFromBookmarks":
            case "AddRemoveBookmarks":
            case "SoftUserBookmark":
                return true;
            default:
                return false;
        }
    }

    private static String actionName(Object event) {
        if (event == null) return null;

        try {
            String directName = entryActionName(event);
            if (directName != null) return directName;

            for (Class<?> type = event.getClass(); type != null; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers())) continue;
                    Object value = read(field, event);
                    String name = entryActionName(value);
                    if (name != null) return name;
                }
            }
        } catch (RuntimeException ignored) {
            // Fall through to the stable toString parser below.
        }

        return parseActionName(event.toString());
    }

    /**
     * Reads the enum-shaped action type from an inline action entry. The entry's toString is
     * the same label the patch side already relies on, so it identifies the entry without
     * guessing which field of the enclosing event holds it.
     */
    private static String entryActionName(Object entry) {
        if (entry == null) return null;

        String value;
        try {
            value = entry.toString();
        } catch (RuntimeException ignored) {
            return null;
        }
        if (value == null || !value.startsWith(ENTRY_PREFIX)) return null;

        for (Class<?> type = entry.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())
                        || !Enum.class.isAssignableFrom(field.getType())) {
                    continue;
                }
                Object valueField = read(field, entry);
                if (valueField instanceof Enum<?>) {
                    return ((Enum<?>) valueField).name();
                }
            }
        }
        return parseActionName(value);
    }

    private static Object read(Field field, Object target) {
        try {
            field.setAccessible(true);
            return field.get(target);
        } catch (IllegalAccessException | RuntimeException ignored) {
            return null;
        }
    }

    private static String parseActionName(String value) {
        if (value == null) return null;
        int prefix = value.indexOf(ENTRY_PREFIX);
        if (prefix < 0) return null;
        int start = prefix + ENTRY_PREFIX.length();
        int end = value.indexOf(',', start);
        if (end < 0) end = value.indexOf(')', start);
        if (end <= start) return null;
        return value.substring(start, end);
    }
}
