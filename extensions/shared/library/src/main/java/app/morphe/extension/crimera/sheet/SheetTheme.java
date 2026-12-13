package app.morphe.extension.crimera.sheet;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.util.TypedValue;

import androidx.annotation.Nullable;

import app.morphe.extension.shared.Logger;

/**
 * Theme, typeface, and logging hooks for the shared bottom-sheet views. The host app supplies them
 * through a {@link Provider}, discovered as {@code AppSheetTheme} or installed with
 * {@link #install(Provider)}. Without a host provider, a neutral built-in palette is used.
 */
public final class SheetTheme {
    private static final String APP_PROVIDER_CLASS = "app.morphe.extension.crimera.sheet.AppSheetTheme";

    private static volatile Provider provider;

    private SheetTheme() {
    }

    /** Color tokens read by the sheet views, resolved per context at draw time. */
    public interface Palette {
        boolean isDark(Context context);

        int surface(Context context);

        int surfaceContainer(Context context);

        int surfaceContainerHigh(Context context);

        int surfaceVariant(Context context);

        int primaryText(Context context);

        int secondaryText(Context context);

        int primaryAccent(Context context);

        int onPrimaryAccent(Context context);

        int primaryContainer(Context context);

        int onPrimaryContainer(Context context);

        int dividerColor(Context context);

        int rippleColor(Context context);

        int checkboxChecked(Context context);

        boolean usesDynamicColors();
    }

    /** Host hook supplying the palette, typeface, and logging for the sheet views. */
    public interface Provider {
        Palette palette();

        default Typeface typeface(Typeface fallback) {
            return fallback;
        }

        default boolean loggingEnabled() {
            return false;
        }

        default void log(Logger.LogMessage message) {
            Logger.printDebug(message);
        }

        default void logException(Logger.LogMessage message, @Nullable Throwable throwable) {
            if (throwable == null) {
                Logger.printException(message);
            } else {
                Logger.printException(message, throwable);
            }
        }
    }

    /** Replaces the discovered provider, for hosts that wire the hook without the reflective lookup. */
    public static synchronized void install(Provider newProvider) {
        provider = newProvider != null ? newProvider : new DefaultProvider();
    }

    public static Palette palette() {
        return provider().palette();
    }

    public static Typeface typeface(Typeface fallback) {
        return provider().typeface(fallback);
    }

    public static boolean isLoggingEnabled() {
        return provider().loggingEnabled();
    }

    public static void log(Logger.LogMessage message) {
        provider().log(message);
    }

    public static void logException(Logger.LogMessage message, @Nullable Throwable throwable) {
        provider().logException(message, throwable);
    }

    public static int dpToPx(Context context, float dp) {
        if (context == null) return Math.round(dp);
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                dp,
                context.getResources().getDisplayMetrics()
        ));
    }

    public static int spToPx(Context context, float sp) {
        if (context == null) return Math.round(sp);
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                sp,
                context.getResources().getDisplayMetrics()
        ));
    }

    public static boolean isDark(Context context) {
        return palette().isDark(context);
    }

    public static int surface(Context context) {
        return palette().surface(context);
    }

    public static int surfaceContainer(Context context) {
        return palette().surfaceContainer(context);
    }

    public static int surfaceContainerHigh(Context context) {
        return palette().surfaceContainerHigh(context);
    }

    public static int surfaceVariant(Context context) {
        return palette().surfaceVariant(context);
    }

    public static int primaryText(Context context) {
        return palette().primaryText(context);
    }

    public static int secondaryText(Context context) {
        return palette().secondaryText(context);
    }

    public static int primaryAccent(Context context) {
        return palette().primaryAccent(context);
    }

    public static int onPrimaryAccent(Context context) {
        return palette().onPrimaryAccent(context);
    }

    public static int primaryContainer(Context context) {
        return palette().primaryContainer(context);
    }

    public static int onPrimaryContainer(Context context) {
        return palette().onPrimaryContainer(context);
    }

    public static int dividerColor(Context context) {
        return palette().dividerColor(context);
    }

    public static int rippleColor(Context context) {
        return palette().rippleColor(context);
    }

    public static int checkboxChecked(Context context) {
        return palette().checkboxChecked(context);
    }

    private static Provider provider() {
        Provider current = provider;
        if (current != null) return current;
        synchronized (SheetTheme.class) {
            if (provider == null) {
                provider = discoverProvider();
            }
            return provider;
        }
    }

    private static Provider discoverProvider() {
        try {
            Class<?> type = Class.forName(APP_PROVIDER_CLASS);
            return (Provider) type.getConstructor().newInstance();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return new DefaultProvider();
        }
    }

    private static final class DefaultProvider implements Provider {
        private final DefaultPalette palette = new DefaultPalette();

        @Override
        public Palette palette() {
            return palette;
        }
    }

    private static final class DefaultPalette implements Palette {
        @Override
        public boolean isDark(Context context) {
            if (context == null) return false;
            return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
        }

        @Override
        public int surface(Context context) {
            return isDark(context) ? 0xFF101010 : 0xFFFFFFFF;
        }

        @Override
        public int surfaceContainer(Context context) {
            return isDark(context) ? 0xFF181818 : 0xFFF5F5F5;
        }

        @Override
        public int surfaceContainerHigh(Context context) {
            return isDark(context) ? 0xFF202020 : 0xFFEDEDED;
        }

        @Override
        public int surfaceVariant(Context context) {
            return isDark(context) ? 0xFF262626 : 0xFFE6E6E6;
        }

        @Override
        public int primaryText(Context context) {
            return isDark(context) ? 0xFFF3F5F7 : 0xFF101010;
        }

        @Override
        public int secondaryText(Context context) {
            return isDark(context) ? 0xFF999999 : 0xFF777777;
        }

        @Override
        public int primaryAccent(Context context) {
            return isDark(context) ? 0xFFF3F5F7 : 0xFF101010;
        }

        @Override
        public int onPrimaryAccent(Context context) {
            return isDark(context) ? 0xFF101010 : 0xFFFFFFFF;
        }

        @Override
        public int primaryContainer(Context context) {
            return isDark(context) ? 0xFF2A2A2A : 0xFFEDEDED;
        }

        @Override
        public int onPrimaryContainer(Context context) {
            return isDark(context) ? 0xFFF3F5F7 : 0xFF101010;
        }

        @Override
        public int dividerColor(Context context) {
            return isDark(context) ? 0x26FFFFFF : 0x1F000000;
        }

        @Override
        public int rippleColor(Context context) {
            return isDark(context) ? 0x33FFFFFF : 0x1F000000;
        }

        @Override
        public int checkboxChecked(Context context) {
            return isDark(context) ? 0xFFF3F5F7 : 0xFF101010;
        }

        @Override
        public boolean usesDynamicColors() {
            return false;
        }
    }
}
