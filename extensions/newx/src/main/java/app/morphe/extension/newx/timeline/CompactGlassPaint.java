package app.morphe.extension.newx.timeline;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import kotlin.jvm.functions.Function1;

/** Keeps the existing interactive transform and shrinks the remaining amount at draw time. */
public final class CompactGlassPaint {
    private static final String SETTING = "newx.navigation.compact_navigation_bar";
    static final float SCALE = 0.88f;
    public static final float PAINT_X = 0.82f;
    public static final float PAINT_Y = 44f / 62f;
    public static final float INNER_DP = 36f;
    private static final float STOCK_INNER_DP = 54f;
    private static Function1<Object, Object> layer;
    private static Function1<Object, Object> drawLayer, glyphLayer;

    public static boolean paintsCompact() { return drawLayer != null; }

    public static float innerHeight(float original) {
        return original * (INNER_DP / PAINT_Y / STOCK_INNER_DP);
    }

    public static int cornerXBits(float width, float height, float original) {
        return Float.floatToRawIntBits(paintsCompact() ? Math.min(width, height * PAINT_Y / PAINT_X) / 2f : original);
    }

    public static int cornerYBits(float width, float height, float original) {
        return Float.floatToRawIntBits(paintsCompact() ? Math.min(height, width * PAINT_X / PAINT_Y) / 2f : original);
    }

    private CompactGlassPaint() {}

    // One composition shape per process; don't latch a false value before settings are loaded.
    private static class Choice {
        static final boolean ENABLED = SettingsRegistry.getBooleanOrDefault(SETTING, false);
    }

    public static Function1<?, ?> centeredLayer(Object composer) {
        if (!SettingsRegistry.isLoaded() || !Choice.ENABLED || composer == null) return null;
        if (layer != null) return layer;
        try {
            ClassLoader host = composer.getClass().getClassLoader();
            Class<?> scope = Class.forName("androidx.compose.ui.graphics.e1", false, host);
            Method scaleX = scope.getMethod("p", float.class);
            Method scaleY = scope.getMethod("q", float.class);
            Class<?> unitType = Class.forName("kotlin.Unit", false, host);
            Field singleton;
            try { singleton = unitType.getDeclaredField("a"); }
            catch (NoSuchFieldException ignored) { singleton = unitType.getDeclaredField("INSTANCE"); }
            singleton.setAccessible(true);
            Object unit = unitType.cast(singleton.get(null));
            if (unit == null) return null;
            return layer = target -> {
                try {
                    scaleX.invoke(target, SCALE);
                    scaleY.invoke(target, SCALE);
                }
                catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                    // Neither axis should stay compact if applying the pair fails. Roll
                    // both back independently so one unavailable axis cannot block the other.
                    restore(scaleX, target);
                    restore(scaleY, target);
                }
                return unit;
            };
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    public static Function1<?, ?> smallerPaint(Object composer) {
        if (composer == null || !SettingsRegistry.isLoaded() || !Choice.ENABLED) return null;
        if (drawLayer != null) return drawLayer;
        Function1<Object, Object> shell = paint(composer, 0, null);
        Function1<Object, Object> glyph = paint(composer, 1, null);
        if (shell == null || glyph == null) return null;
        glyphLayer = glyph;
        return drawLayer = shell;
    }

    public static Function1<?, ?> glyphPaint(Object item) { return glyphLayer; }

    public static float[] indicatorInsets(float height) {
        return paintsCompact() ? new float[]{0f, (height - innerHeight(height)) / 2f} : null;
    }

    /** Non-null for the entire compact composition, independent of the selected tab. */
    public static Function1<?, ?> splitBackdropPaint(Object composer, Object transition, Object selected) {
        if (composer == null || transition == null || !paintsCompact()) return null;
        try {
            return paint(composer, 2, new Backdrop(transition,
                    selected instanceof Enum<?> tab && "HOME".equals(tab.name())));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private record Backdrop(Object transition, boolean home, Field progress, Method value) {
        Backdrop(Object transition, boolean home) throws ReflectiveOperationException {
            this(transition, home, transition.getClass().getField("b"));
        }

        private Backdrop(Object transition, boolean home, Field progress) throws ReflectiveOperationException {
            this(transition, home, progress, progress.getType().getMethod("getValue"));
        }

        float scaleX() {
            if (!home) return 1f;
            try {
                float current = ((Number) value.invoke(progress.get(transition))).floatValue();
                if (Float.isFinite(current)) {
                    float weight = Math.max(0f, Math.min(1f, current / 0.20f));
                    return (PAINT_Y / PAINT_X) + (1f - PAINT_Y / PAINT_X) * weight;
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // Preserve the existing shape if the native snapshot read is unavailable.
            }
            return 1f;
        }
    }

    // kind 0: Compact outer canvas; 1: glyph compensation; 2: independent backdrop.
    private static Function1<Object, Object> paint(Object composer, int kind, Backdrop backdrop) {
        try {
            ClassLoader loader = composer.getClass().getClassLoader();
            Class<?> scope = Class.forName("androidx.compose.ui.node.k0", false, loader);
            Method drawContent = scope.getMethod("a");
            Method size = scope.getMethod("b");
            Method context = scope.getMethod("j0");
            Method canvas = context.getReturnType().getMethod("L");
            Class<?> canvasType = canvas.getReturnType();
            Method save = canvasType.getMethod("m");
            Method restore = canvasType.getMethod("j");
            Method translate = canvasType.getMethod("b", float.class, float.class);
            Method scale = canvasType.getMethod("h", float.class, float.class);
            return target -> {
                Object nativeCanvas = null;
                boolean saved = false;
                try {
                    long bounds = (Long) size.invoke(target);
                    float x = Float.intBitsToFloat((int) (bounds >>> 32)) * .5f;
                    float y = Float.intBitsToFloat((int) bounds) * .5f;
                    float backdropX = backdrop == null ? 1f : backdrop.scaleX();
                    if (Float.isFinite(x) && Float.isFinite(y) && x > 0 && y > 0
                            && (kind != 2 || backdropX != 1f)) {
                        nativeCanvas = canvas.invoke(context.invoke(target));
                        save.invoke(nativeCanvas);
                        saved = true;
                        if (kind == 2) {
                            // This draw pass owns fill, rim and shadow only. Its native clip
                            // travels with the backdrop; the original Column stays unscaled.
                            translate.invoke(nativeCanvas, x, y);
                            scale.invoke(nativeCanvas, backdropX, 1f);
                            translate.invoke(nativeCanvas, -x, -y);
                        } else if (kind == 1) {
                            translate.invoke(nativeCanvas, x, y);
                            scale.invoke(nativeCanvas, 1f, PAINT_X / PAINT_Y);
                            translate.invoke(nativeCanvas, -x, -y);
                        } else {
                            // Existing 0.88 hit layer is centered. Compensate its bottom edge,
                            // then compress visible height toward the original unscaled bottom.
                            translate.invoke(nativeCanvas, x, y * (2f + (1f - SCALE) / SCALE));
                            scale.invoke(nativeCanvas, PAINT_X / SCALE, PAINT_Y / SCALE);
                            translate.invoke(nativeCanvas, -x, -2f * y);
                        }
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                    if (saved) {
                        restoreCanvas(restore, nativeCanvas);
                        saved = false;
                    }
                }
                try {
                    return drawContent.invoke(target);
                } catch (InvocationTargetException thrown) {
                    Throwable cause = thrown.getCause();
                    if (cause instanceof Error) throw (Error) cause;
                    if (cause instanceof RuntimeException) throw (RuntimeException) cause;
                    throw new IllegalStateException("Native glass content draw failed", cause);
                } catch (IllegalAccessException impossible) {
                    throw new IllegalStateException("Unable to draw native glass content", impossible);
                } finally {
                    if (saved) restoreCanvas(restore, nativeCanvas);
                }
            };
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static void restoreCanvas(Method restore, Object canvas) {
        try { restore.invoke(canvas); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
    }

    private static void restore(Method setter, Object target) {
        try { setter.invoke(target, 1f); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // A scope that rejects its own native setter cannot be repaired here.
        }
    }
}
