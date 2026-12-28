package app.morphe.extension.newx.timeline;

import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

public final class TimelineRefreshGate {
    private static final long PENDING_REFRESH_TIMEOUT_MILLIS = 15_000L;
    private static final String DISABLE_REFRESH_SETTING = "newx.timeline.disable_refresh";

    /** Home tabs whose automatic refresh the setting covers; matches DisableTimelineRefreshPatch. */
    private static final Set<String> SUPPRESSED_TIMELINES = new HashSet<>(Arrays.asList(
            "FOR_YOU", "FOLLOWING", "RANKED_FOLLOWING", "LIST_POSTS", "TOPIC", "COMMUNITY_DETAIL_POSTS"));

    private static final AtomicLong pendingPostDeepLinkDeadline = new AtomicLong();
    private static final AtomicLong pendingForYouFilterRefreshDeadline = new AtomicLong();

    private TimelineRefreshGate() {
    }

    public static void markPostDeepLink(Intent intent) {
        if (!isPostDeepLink(intent)) return;

        pendingPostDeepLinkDeadline.set(
                SystemClock.uptimeMillis() + PENDING_REFRESH_TIMEOUT_MILLIS
        );
    }

    public static boolean isPostDeepLinkPending() {
        return isPending(pendingPostDeepLinkDeadline);
    }

    public static boolean consumePostDeepLink() {
        return consume(pendingPostDeepLinkDeadline);
    }

    public static void markForYouFilterRefresh() {
        pendingForYouFilterRefreshDeadline.set(
                SystemClock.uptimeMillis() + PENDING_REFRESH_TIMEOUT_MILLIS
        );
    }

    public static boolean isForYouFilterRefreshPending() {
        return isPending(pendingForYouFilterRefreshDeadline);
    }

    public static boolean consumeForYouFilterRefresh() {
        return consume(pendingForYouFilterRefreshDeadline);
    }

    /** Viewport-aware refreshes keep the cached timeline; their ClearCache would drop the rows around the restored position. */
    public static boolean shouldIgnoreClearCache(Enum<?> requestType) {
        if (requestType == null || !"VIEWPORT_AWARE_AUTO_REFRESH".equals(requestType.name())) return false;
        if (!SettingsRegistry.getBooleanOrDefault(DISABLE_REFRESH_SETTING, true)) return false;

        if (NewXLogger.isLoggingEnabled()) {
            NewXLogger.logger("NewX refresh ignore-clear-cache requestType=" + requestType.name());
        }
        return true;
    }

    /**
     * Whether to drop the refresh X requests when a timeline is resumed, for example on the way back from a post.
     * After the first page it carries the top cursor and For You asks for a viewport-aware one, so the
     * repository guard for cursorless AUTO_REFRESH requests does not see it.
     */
    public static boolean shouldSuppressResumeRefresh(
            Enum<?> requestType,
            Object cursor,
            Enum<?> timeline,
            List<?> pages
    ) {
        if (requestType == null || timeline == null) return false;
        if (!SettingsRegistry.getBooleanOrDefault(DISABLE_REFRESH_SETTING, true)) return false;
        if (!isResumeRefreshSuppressed(requestType.name(), cursor != null, timeline.name(),
                isTimelineDataEmpty(pages))) return false;

        if (NewXLogger.isLoggingEnabled()) {
            NewXLogger.logger("NewX refresh suppress-on-resume timeline=" + timeline.name()
                    + " requestType=" + requestType.name());
        }
        return true;
    }

    static boolean isResumeRefreshSuppressed(
            String requestType,
            boolean hasCursor,
            String timeline,
            boolean isEmpty
    ) {
        if (isEmpty || !SUPPRESSED_TIMELINES.contains(timeline)) return false;
        // The repository guard owns cursorless AUTO_REFRESH requests: a post injected from a link and
        // the topic filter use them, so neither needs an exemption here.
        return "VIEWPORT_AWARE_AUTO_REFRESH".equals(requestType)
                || ("AUTO_REFRESH".equals(requestType) && hasCursor);
    }

    public static boolean isTimelineDataEmpty(List<?> pages) {
        if (pages == null || pages.isEmpty()) return true;

        // URT exposes timeline data as pages; an empty page is still an empty initial load.
        for (Object page : pages) {
            if (page == null) continue;
            if (!(page instanceof List<?>)) return false;
            if (!((List<?>) page).isEmpty()) return false;
        }
        return true;
    }

    private static boolean isPostDeepLink(Intent intent) {
        if (intent == null) return false;

        Uri data = intent.getData();
        String path = data == null ? null : data.getPath();
        return path != null && path.contains("/status/");
    }

    private static boolean isPending(AtomicLong deadlineHolder) {
        long deadline = deadlineHolder.get();
        if (deadline == 0L) return false;
        if (deadline > SystemClock.uptimeMillis()) return true;

        deadlineHolder.compareAndSet(deadline, 0L);
        return false;
    }

    private static boolean consume(AtomicLong deadlineHolder) {
        while (true) {
            long deadline = deadlineHolder.get();
            if (deadline == 0L) return false;

            if (deadline <= SystemClock.uptimeMillis()) {
                if (deadlineHolder.compareAndSet(deadline, 0L)) {
                    return false;
                }
                continue;
            }

            if (deadlineHolder.compareAndSet(deadline, 0L)) {
                return true;
            }
        }
    }
}
