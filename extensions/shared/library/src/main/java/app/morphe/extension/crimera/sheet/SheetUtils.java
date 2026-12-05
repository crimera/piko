package app.morphe.extension.crimera.sheet;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;

/**
 * Context and URL helpers for the shared bottom-sheet views.
 */
public final class SheetUtils {
    private SheetUtils() {
    }

    public static Activity findActivity(Context context) {
        Context current = context;
        while (current instanceof ContextWrapper wrapper) {
            if (current instanceof Activity activity) return activity;
            Context baseContext = wrapper.getBaseContext();
            if (baseContext == current) return null;
            current = baseContext;
        }
        return current instanceof Activity activity ? activity : null;
    }

    public static boolean isHttpUrl(String url) {
        return url != null && (url.startsWith("http://") || url.startsWith("https://"));
    }
}
