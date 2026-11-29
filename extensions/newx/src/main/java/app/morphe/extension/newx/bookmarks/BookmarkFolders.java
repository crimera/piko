package app.morphe.extension.newx.bookmarks;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;

import kotlin.jvm.functions.Function0;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.newx.settings.NewXSettingsActivity;
import app.morphe.extension.newx.utils.NewXUtils;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;

/**
 * Runtime entry points and patch-time bridge stubs for client-side NewX bookmark folders.
 * All release-specific model reads, bookmark dispatches, and native post navigations are
 * injected directly into the bridge stubs at patch time without runtime reflection.
 */
public final class BookmarkFolders {
    static final String SETTING_ENABLED = "newx.bookmarks.enabled";
    static final String SETTING_AUTO_BOOKMARK = "newx.bookmarks.auto_bookmark";
    static final String SETTING_SHOW_IN_DRAWER = "newx.bookmarks.show_in_drawer";

    private static volatile WeakReference<Object> activeNavigator = new WeakReference<>(null);

    private static final Function0<Object> DRAWER_CLICK_HANDLER = new Function0<Object>() {
        @Override
        public Object invoke() {
            openFolders();
            return null;
        }
    };

    private BookmarkFolders() {
    }

    /** Injection point: registers activity lifecycle tracking if not already initialized. */
    public static void init(@Nullable Context context) {
        NewXUtils.initialize(context);
    }

    /** Injection point: captures X's live root navigator from the inline action presenter. */
    public static void trackNavigator(@Nullable Object navigator) {
        if (navigator != null) {
            activeNavigator = new WeakReference<>(navigator);
        }
    }

    /**
     * Injection point: returns the localized drawer label when bookmark folders are enabled, or
     * {@code null} when disabled so the injected drawer row skips itself cleanly.
     */
    @Nullable
    public static String getDrawerTitle() {
        if (!isEnabled() || !isShowInDrawerEnabled()) return null;
        return ResourceUtils.getStringOrThrow("piko_newx_bookmark_folders_title");
    }

    /** Injection point: click handler for the injected navigation drawer row. */
    public static Function0<?> getDrawerClickHandler() {
        return DRAWER_CLICK_HANDLER;
    }

    /**
     * Injection point: handles a long-press on the inline bookmark button. Returns {@code true}
     * when handled so X skips its native Premium folder tray check.
     */
    public static boolean onLongPress(
            @Nullable Object post,
            @Nullable Object actionRepo,
            boolean alreadyBookmarked
    ) {
        if (!isEnabled() || post == null) return false;
        Activity activity = NewXUtils.findUsableActivity(null);
        if (activity == null) return false;
        BookmarkFolderStore.SavedPost snapshot = snapshotOf(post);
        if (snapshot == null) return false;

        final boolean[] bookmarkedOnX = new boolean[]{alreadyBookmarked};
        NewXUtils.runOnUiThread(() -> BookmarkFolderSheet.show(
                activity,
                snapshot,
                activity.getWindow(),
                true,
                () -> {
                    if (!bookmarkedOnX[0] && isAutoBookmarkEnabled() && actionRepo != null) {
                        bookmarkedOnX[0] = true;
                        try {
                            performBookmark(actionRepo, post);
                        } catch (Throwable throwable) {
                            NewXLogger.printException(
                                    () -> "Auto-bookmark failed for post " + snapshot.getId(),
                                    throwable
                            );
                        }
                    }
                },
                null
        ));
        return true;
    }

    public static void openFolders() {
        openFoldersIn(NewXUtils.findUsableActivity(null));
    }

    public static void openFoldersIn(@Nullable Activity activity) {
        Activity host = activity != null ? activity : NewXUtils.findUsableActivity(null);
        if (host == null || host.isFinishing() || host.isDestroyed()) return;
        NewXUtils.runOnUiThread(() -> {
            try {
                BookmarkFoldersScreen.show(host);
            } catch (Throwable throwable) {
                NewXLogger.printException(() -> "Failed to open bookmark folders screen", throwable);
                Utils.showToastShort(ResourceUtils.getStringOrThrow("piko_newx_bookmark_folders_open_failed"));
            }
        });
    }

    static void openPostNatively(Activity activity, String postId) {
        if (activity instanceof NewXSettingsActivity) {
            activity.finish();
        }
        Long numericId = parseLongOrNull(postId);
        Object navigator = activeNavigator.get();
        if (numericId != null && navigator != null) {
            try {
                navigateToPost(navigator, numericId);
                return;
            } catch (Throwable throwable) {
                NewXLogger.printException(
                        () -> "Native post detail navigation failed for " + postId,
                        throwable
                );
            }
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://x.com/i/status/" + postId));
            intent.setPackage(activity.getPackageName());
            intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            activity.startActivity(intent);
        } catch (Throwable throwable) {
            NewXLogger.printException(() -> "Fallback post open failed for " + postId, throwable);
        }
    }

    /**
     * Patch-time replaced: checks whether {@code entry} is an enabled bookmark inline action,
     * extracts post and actionRepo from {@code presenter}, and delegates to {@link #onLongPress}.
     */
    public static boolean handleLongPressEntry(@Nullable Object presenter, @Nullable Object entry) {
        return false;
    }

    /** Patch-time replaced: dispatches X's native bookmark mutation for {@code post}. */
    public static void performBookmark(Object actionRepo, Object post) {
    }

    /** Patch-time replaced: pushes X's native PostDetailArgs.FromId(postId) route onto {@code navigator}. */
    public static void navigateToPost(Object navigator, long postId) {
    }

    /** Patch-time replaced: reads the effective canonical post ID from a ContextualPost. */
    public static long extractPostId(Object post) {
        return 0L;
    }

    /** Patch-time replaced: reads full NotePost text (if present) or canonical post text. */
    @Nullable
    public static String extractPostText(Object post) {
        return null;
    }

    /** Patch-time replaced: reads author display name from the effective canonical post. */
    @Nullable
    public static String extractAuthorName(Object post) {
        return null;
    }

    /** Patch-time replaced: reads author handle (screenName) from the effective canonical post. */
    @Nullable
    public static String extractAuthorUsername(Object post) {
        return null;
    }

    /** Patch-time replaced: reads posted-at epoch seconds from the effective canonical post. */
    public static long extractPostedAtSeconds(Object post) {
        return 0L;
    }

    /** Patch-time replaced: reads the media Iterable from the effective canonical post. */
    @Nullable
    public static Iterable<?> extractPostMedia(Object post) {
        return null;
    }

    /** Patch-time replaced: reads imageUrl if {@code mediaItem} is an image media model, else null. */
    @Nullable
    public static String extractMediaPhotoUrl(@Nullable Object mediaItem) {
        return null;
    }

    @Nullable
    private static String extractFirstPhotoUrl(Object post) {
        Iterable<?> media = extractPostMedia(post);
        if (media == null) return null;
        for (Object item : media) {
            if (item == null) continue;
            String url = extractMediaPhotoUrl(item);
            if (url != null && !url.trim().isEmpty()) {
                return url;
            }
        }
        return null;
    }

    private static boolean isEnabled() {
        return isToggleEnabled(SETTING_ENABLED, true);
    }

    private static boolean isAutoBookmarkEnabled() {
        return isToggleEnabled(SETTING_AUTO_BOOKMARK, true);
    }

    private static boolean isShowInDrawerEnabled() {
        return isToggleEnabled(SETTING_SHOW_IN_DRAWER, true);
    }

    private static boolean isToggleEnabled(String key, boolean defaultValue) {
        if (!SettingsRegistry.isRegistered(key)) return defaultValue;
        try {
            return SettingsRegistry.getBooleanOrDefault(key, defaultValue);
        } catch (RuntimeException ignored) {
            return defaultValue;
        }
    }

    @Nullable
    private static BookmarkFolderStore.SavedPost snapshotOf(Object post) {
        long id = 0L;
        try {
            id = extractPostId(post);
        } catch (Throwable throwable) {
            NewXLogger.printException(() -> "Failed to extract post ID for bookmark folder", throwable);
        }
        if (id == 0L) return null;

        String text = "";
        try {
            String raw = extractPostText(post);
            if (raw != null) text = raw;
        } catch (Throwable ignored) {
        }

        String authorName = null;
        try {
            authorName = extractAuthorName(post);
        } catch (Throwable ignored) {
        }

        String authorUsername = null;
        try {
            authorUsername = extractAuthorUsername(post);
        } catch (Throwable ignored) {
        }

        Long postedAtMillis = null;
        try {
            long seconds = extractPostedAtSeconds(post);
            if (seconds > 0L) postedAtMillis = seconds * 1000L;
        } catch (Throwable ignored) {
        }

        String photoUrl = null;
        try {
            String rawPhoto = extractFirstPhotoUrl(post);
            if (rawPhoto != null && !rawPhoto.trim().isEmpty()) {
                photoUrl = rawPhoto;
            }
        } catch (Throwable ignored) {
        }

        return new BookmarkFolderStore.SavedPost(
                Long.toString(id),
                text,
                authorName,
                authorUsername,
                postedAtMillis,
                System.currentTimeMillis(),
                photoUrl
        );
    }

    @Nullable
    private static Long parseLongOrNull(@Nullable String value) {
        if (value == null) return null;
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
