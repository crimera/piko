package app.morphe.extension.crimera.sheet;

import android.graphics.Typeface;

import app.morphe.extension.newx.misc.UpdateFont;
import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.newx.ui.Theme;
import app.morphe.extension.shared.Logger;

/**
 * NewX binding of the shared bottom-sheet hooks. {@link SheetTheme} discovers it by class name, so
 * the public no-arg constructor is required.
 */
public final class AppSheetTheme implements SheetTheme.Provider {
    public AppSheetTheme() {
    }

    @Override
    public SheetTheme.Palette palette() {
        return Theme.snapshot();
    }

    @Override
    public Typeface typeface(Typeface fallback) {
        return UpdateFont.customTypefaceOr(fallback);
    }

    @Override
    public boolean loggingEnabled() {
        return NewXLogger.isLoggingEnabled();
    }

    @Override
    public void log(Logger.LogMessage message) {
        NewXLogger.printInfo(message);
    }

    @Override
    public void logException(Logger.LogMessage message, Throwable throwable) {
        if (throwable == null) {
            NewXLogger.printException(message);
        } else {
            NewXLogger.printException(message, throwable);
        }
    }
}
