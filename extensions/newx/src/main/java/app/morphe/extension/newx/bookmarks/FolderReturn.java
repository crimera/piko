package app.morphe.extension.newx.bookmarks;

import androidx.annotation.Nullable;

/**
 * Remembers the folder view to go back to while X opens a screen from it. X creates the screen's
 * component shortly after navigation, so a view that is not claimed in time is dropped.
 */
final class FolderReturn<S> {
    static final long WINDOW_MS = 3000L;
    /** X may close the screen only after its back animation. */
    static final long BACK_WINDOW_MS = 1000L;

    @Nullable private S armed;
    private long armedAtMs;

    synchronized void arm(@Nullable S state, long nowMs) {
        armed = state;
        armedAtMs = nowMs;
    }

    synchronized void clear() {
        armed = null;
    }

    /** Hands the armed view to the first screen created within the window. */
    @Nullable
    synchronized S consume(long nowMs) {
        S state = armed;
        armed = null;
        return isWithin(armedAtMs, nowMs, WINDOW_MS) ? state : null;
    }

    /** Whether a screen destroyed at {@code nowMs} was closed by the last back. */
    static boolean isBack(long lastBackMs, long nowMs) {
        return lastBackMs > 0L && isWithin(lastBackMs, nowMs, BACK_WINDOW_MS);
    }

    private static boolean isWithin(long startMs, long nowMs, long windowMs) {
        long ageMs = nowMs - startMs;
        return ageMs >= 0L && ageMs <= windowMs;
    }
}
