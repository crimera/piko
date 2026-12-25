package app.morphe.extension.newx.timeline;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

import kotlin.jvm.functions.Function0;

/** A scoped input to the mounted native glass visibility animation, not its scroll latch. */
public final class GlassPostChrome {
    private static final ThreadLocal<Scope> PENDING = new ThreadLocal<>();
    private static final WeakHashMap<Object, Entry> STATES = new WeakHashMap<>();
    // Read and written under STATES. Neither side pins a discarded composition.
    private static final WeakHashMap<Object, WeakReference<Object>> MOUNTED = new WeakHashMap<>();
    private static volatile Access access;

    private GlassPostChrome() {}

    public static void begin(Object active, Object composer) {
        if (!PostBottomBarPolicy.glassEnabled()) {
            PENDING.remove();
            return;
        }
        PENDING.set(new Scope(composer, PostBottomBarPolicy.requestGlassHide(active)));
    }

    public static void bind(Object behavior, Object composer) {
        Scope scope = PENDING.get();
        if (scope == null || scope.composer != composer || behavior == null) return;
        try {
            Access a = access;
            if (a == null) access = a = new Access(behavior.getClass().getClassLoader());
            synchronized (STATES) {
                Entry entry = STATES.get(behavior);
                if (entry == null) {
                    entry = new Entry(a.newState.invoke(null, Boolean.FALSE));
                    STATES.put(behavior, entry);
                }
                scope.bound = behavior;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            synchronized (STATES) { STATES.remove(behavior); }
        }
    }

    public static void end() {
        Scope scope = PENDING.get();
        PENDING.remove();
        Access a = access;
        if (scope == null || scope.composer == null || a == null) return;
        try {
            // This is the caller's successful return, including a legitimate native skip.
            // A route-only change can update the existing mounted owner after commit without
            // forcing the child to run or modifying its Compose input masks.
            a.sideEffect.invoke(null, scope.composer, (Function0<Object>) () -> {
                synchronized (STATES) {
                    Object behavior = scope.bound;
                    if (behavior != null) {
                        MOUNTED.put(scope.composer, new WeakReference<>(behavior));
                    } else {
                        WeakReference<Object> previous = MOUNTED.get(scope.composer);
                        behavior = previous == null ? null : previous.get();
                    }
                    Entry entry = behavior == null ? null : STATES.get(behavior);
                    if (entry != null) {
                        try {
                            a.write.invoke(entry.state, scope.hidden);
                        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                            STATES.remove(behavior);
                        }
                    }
                }
                return a.unit;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // Native Compose already returned successfully. Don't alter its result.
        }
    }

    public static boolean forcedHidden(Object behavior) {
        try {
            Entry entry;
            synchronized (STATES) { entry = STATES.get(behavior); }
            // This native snapshot stays observable across entry/back, without editing the
            // stock visibility latch. Once released the native function runs as written.
            return entry != null && Boolean.TRUE.equals(access.read.invoke(entry.state));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    public static void captureProgress(Object behavior, Object progress) {
        synchronized (STATES) {
            Entry entry = STATES.get(behavior);
            if (entry != null) entry.progress = progress;
        }
    }

    public static boolean removeAtRest(Object behavior) { return hideAtRest(false, behavior); }

    public static Boolean boxHardHide(Boolean stockHidden, Object behavior) {
        return hideAtRest(Boolean.TRUE.equals(stockHidden), behavior);
    }

    private static boolean hideAtRest(boolean stockHidden, Object behavior) {
        Entry entry;
        synchronized (STATES) { entry = STATES.get(behavior); }
        if (entry == null) return stockHidden;
        boolean requested = false;
        boolean removed = stockHidden;
        try {
            requested = Boolean.TRUE.equals(access.read.invoke(entry.state));
            Object progress = entry.progress;
            if (!removed && requested && progress != null) {
                Object state = access.progressValue.get(progress);
                removed = ((Number) access.read.invoke(state)).floatValue() <= 0f;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // Keep the original hard policy if the animated endpoint cannot be read.
        }
        return removed;
    }

    private static final class Entry {
        final Object state;
        volatile Object progress;
        Entry(Object state) { this.state = state; }
    }

    private static final class Scope {
        final Object composer;
        final boolean hidden;
        Object bound;
        Scope(Object composer, boolean hidden) { this.composer = composer; this.hidden = hidden; }
    }

    private static final class Access {
        final Method newState, read, write, sideEffect;
        final Object unit;
        final Field progressValue;
        Access(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> composer = Class.forName("androidx.compose.runtime.Composer", false, loader);
            Class<?> runtime = Class.forName("androidx.compose.runtime.i", false, loader);
            Class<?> effects = Class.forName("androidx.compose.runtime.l0", false, loader);
            newState = runtime.getMethod("y", Object.class);
            Class<?> state = newState.getReturnType();
            read = state.getMethod("getValue");
            write = state.getMethod("setValue", Object.class);
            sideEffect = effects.getMethod("m", composer, Function0.class);
            Class<?> progress = Class.forName("androidx.compose.animation.core.p", false, loader);
            progressValue = progress.getDeclaredField("b");
            if (progressValue.getType() != state) throw new NoSuchFieldException("Glass animation progress");
            progressValue.setAccessible(true);
            Class<?> unitType = Class.forName("kotlin.Unit", false, loader);
            Field singleton;
            try { singleton = unitType.getDeclaredField("a"); }
            catch (NoSuchFieldException ignored) { singleton = unitType.getDeclaredField("INSTANCE"); }
            singleton.setAccessible(true);
            unit = unitType.cast(singleton.get(null));
        }
    }
}
