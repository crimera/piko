package app.morphe.extension.newx.timeline;

import android.content.Context;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.shared.Utils;

/** Swaps the floating Compose drawable without changing X's native wrapper, tint or action. */
public final class ClassicComposeIcon {
    private static final String SETTING = "newx.appearance.classic_compose_quill";
    private static final String DRAWABLE = "piko_ic_vector_classic_compose";
    private static final ConcurrentMap<Class<?>, Object> QUILL_BY_WRAPPER = new ConcurrentHashMap<>();

    /** Cached for a wrapper class whose quill cannot be built, so it is not retried on every recomposition. */
    private static final Object UNAVAILABLE = new Object();

    private ClassicComposeIcon() {}

    public static Object select(Object original) {
        if (original == null || !SettingsRegistry.getBooleanOrDefault(SETTING)) return original;
        Class<?> wrapper = original.getClass();
        Object cached = QUILL_BY_WRAPPER.get(wrapper);
        if (cached != null) return cached == UNAVAILABLE ? original : cached;
        try {
            Context context = Utils.getContext();
            if (context == null) return original;
            int id = context.getResources().getIdentifier(DRAWABLE, "drawable", context.getPackageName());
            if (id == 0) throw new IllegalStateException("Missing drawable " + DRAWABLE);
            Object quill = wrapper.getConstructor(int.class).newInstance(id);
            Object concurrent = QUILL_BY_WRAPPER.putIfAbsent(wrapper, quill);
            return concurrent == null ? quill : concurrent;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            // Keep the stock icon and do not retry on every recomposition.
            NewXLogger.printException(() -> "Classic quill icon unavailable for " + wrapper.getName(), ex);
            QUILL_BY_WRAPPER.putIfAbsent(wrapper, UNAVAILABLE);
            return original;
        }
    }
}
