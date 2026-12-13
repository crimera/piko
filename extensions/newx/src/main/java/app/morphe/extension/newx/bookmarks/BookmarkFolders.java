package app.morphe.extension.newx.bookmarks;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import kotlin.jvm.functions.Function0;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.misc.InlineDownloadButton;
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
    static final String SETTING_AUTO_DOWNLOAD = "newx.bookmarks.auto_download";
    static final String SETTING_SHOW_IN_DRAWER = "newx.bookmarks.show_in_drawer";

    private static volatile WeakReference<Object> activeNavigator = new WeakReference<>(null);

    private static final int MAX_LIVE_POST_CACHE = 64;
    private static final long MEDIA_GALLERY_RETURN_WINDOW_MS = 3000L;

    private static final class PendingMediaReturn {
        final BookmarkFoldersScreen.SavedViewState state;
        final long armedAtUptimeMs;

        PendingMediaReturn(BookmarkFoldersScreen.SavedViewState state, long armedAtUptimeMs) {
            this.state = state;
            this.armedAtUptimeMs = armedAtUptimeMs;
        }
    }

    private static final Object PENDING_RETURN_LOCK = new Object();
    @Nullable
    private static PendingMediaReturn pendingMediaReturn;

    private static final Map<String, Object> LIVE_POST_CACHE =
            new LinkedHashMap<String, Object>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Object> eldest) {
                    return size() > MAX_LIVE_POST_CACHE;
                }
            };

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
        BookmarkFolderStore.shared().refreshSnapshotIfPresent(activity, snapshot);

        final boolean[] bookmarkedOnX = new boolean[]{alreadyBookmarked};
        final Set<String> initialFolders = BookmarkFolderStore.shared().folderIdsForPost(activity, snapshot.getId());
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
                null,
                () -> {
                    if (!isAutoDownloadEnabled()) return;
                    Set<String> finalFolders =
                            BookmarkFolderStore.shared().folderIdsForPost(activity, snapshot.getId());
                    boolean savedToNewFolder = false;
                    for (String folderId : finalFolders) {
                        if (!initialFolders.contains(folderId)) {
                            savedToNewFolder = true;
                            break;
                        }
                    }
                    if (!savedToNewFolder) return;
                    try {
                        List<Object> nativeMedia = collectNativeMedia(post);
                        if (!nativeMedia.isEmpty()) {
                            InlineDownloadButton.downloadPostMedia(activity, post, nativeMedia);
                        }
                    } catch (Throwable throwable) {
                        NewXLogger.printException(
                                () -> "Auto-download failed for post " + snapshot.getId(),
                                throwable
                        );
                    }
                }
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

    static boolean openMediaGalleryNatively(
            Activity activity,
            BookmarkFolderStore.SavedPost post,
            int tappedMediaIndex,
            @Nullable BookmarkFoldersScreen.SavedViewState returnState
    ) {
        List<BookmarkFolderStore.MediaItem> allMedia = post.getMedia();
        if (tappedMediaIndex < 0 || tappedMediaIndex >= allMedia.size()) {
            clearPendingMediaReturn();
            openPostNatively(activity, post.getId());
            return false;
        }
        Object navigator = activeNavigator.get();
        if (navigator != null) {
            Object contextualPost = resolveContextualPost(post);
            if (contextualPost != null) {
                List<Object> nativeMedia = collectNativeMedia(contextualPost);
                if (!nativeMedia.isEmpty()) {
                    int startIndex = resolveNativeMediaIndex(
                            nativeMedia,
                            allMedia.get(tappedMediaIndex).getUrl(),
                            tappedMediaIndex
                    );
                    if (activity instanceof NewXSettingsActivity) {
                        activity.finish();
                    }
                    armMediaGalleryReturn(returnState);
                    try {
                        navigateToFullMediaGallery(navigator, contextualPost, nativeMedia, startIndex);
                        return true;
                    } catch (Throwable throwable) {
                        clearPendingMediaReturn();
                        NewXLogger.printException(
                                () -> "Full native media gallery navigation failed for " + post.getId(),
                                throwable
                        );
                    }
                }
            }
        }

        BookmarkFolderStore.MediaItem tapped = allMedia.get(tappedMediaIndex);
        if (!tapped.isVideo() && !tapped.isGif() && navigator != null) {
            if (activity instanceof NewXSettingsActivity) {
                activity.finish();
            }
            List<Object> galleryItems = new ArrayList<>();
            int startIndex = 0;
            for (int i = 0; i < allMedia.size(); i++) {
                BookmarkFolderStore.MediaItem item = allMedia.get(i);
                if (item.isVideo() || item.isGif()) continue;
                if (i == tappedMediaIndex) startIndex = galleryItems.size();
                try {
                    Object nativeImage = createImageMedia(post.getId() + "_" + i, item.getUrl());
                    if (nativeImage != null) {
                        galleryItems.add(nativeImage);
                    }
                } catch (Throwable throwable) {
                    NewXLogger.printException(
                            () -> "Failed to build MediaContentImage for " + post.getId(),
                            throwable
                    );
                }
            }
            if (!galleryItems.isEmpty()) {
                armMediaGalleryReturn(returnState);
                try {
                    navigateToMediaGallery(
                            navigator,
                            galleryItems,
                            Math.min(startIndex, galleryItems.size() - 1)
                    );
                    return true;
                } catch (Throwable throwable) {
                    clearPendingMediaReturn();
                    NewXLogger.printException(
                            () -> "Native media gallery navigation failed for " + post.getId(),
                            throwable
                    );
                }
            }
        }
        clearPendingMediaReturn();
        openPostNatively(activity, post.getId());
        return false;
    }

    /**
     * Injection point: called when X instantiates its native MediaGallery component. If this
     * gallery was just opened from {@link BookmarkFoldersScreen}, subscribes to the component's
     * Decompose lifecycle {@code onDestroy} so dismissing the fullscreen viewer returns to the
     * exact bookmark folder view.
     */
    public static void onMediaGalleryCreated(@Nullable Object componentContext) {
        if (componentContext == null) return;
        PendingMediaReturn pending = consumePendingMediaReturn();
        if (pending == null) return;
        final BookmarkFoldersScreen.SavedViewState state = pending.state;
        try {
            subscribeComponentOnDestroy(componentContext, new Function0<Object>() {
                @Override
                public Object invoke() {
                    restoreFolderScreenAfterMediaGallery(state);
                    return null;
                }
            });
        } catch (Throwable throwable) {
            NewXLogger.printException(
                    () -> "Failed to subscribe to MediaGallery onDestroy",
                    throwable
            );
        }
    }

    private static void armMediaGalleryReturn(@Nullable BookmarkFoldersScreen.SavedViewState state) {
        synchronized (PENDING_RETURN_LOCK) {
            pendingMediaReturn = state != null
                    ? new PendingMediaReturn(state, SystemClock.uptimeMillis())
                    : null;
        }
    }

    private static void clearPendingMediaReturn() {
        synchronized (PENDING_RETURN_LOCK) {
            pendingMediaReturn = null;
        }
    }

    @Nullable
    private static PendingMediaReturn consumePendingMediaReturn() {
        synchronized (PENDING_RETURN_LOCK) {
            PendingMediaReturn current = pendingMediaReturn;
            pendingMediaReturn = null;
            if (current == null) return null;
            long ageMs = SystemClock.uptimeMillis() - current.armedAtUptimeMs;
            if (ageMs < 0L || ageMs > MEDIA_GALLERY_RETURN_WINDOW_MS) {
                return null;
            }
            return current;
        }
    }

    private static void restoreFolderScreenAfterMediaGallery(BookmarkFoldersScreen.SavedViewState state) {
        new Handler(Looper.getMainLooper()).post(() -> {
            Activity host = NewXUtils.findUsableActivity(null);
            if (host == null || host.isFinishing() || host.isDestroyed() || host.isChangingConfigurations()) {
                return;
            }
            try {
                BookmarkFoldersScreen.show(host, state);
            } catch (Throwable throwable) {
                NewXLogger.printException(
                        () -> "Failed to restore bookmark folder screen after MediaGallery dismissal",
                        throwable
                );
            }
        });
    }

    @Nullable
    private static Object resolveContextualPost(BookmarkFolderStore.SavedPost post) {
        Object cached = getCachedLivePost(post.getId());
        if (cached != null) return cached;
        String json = post.getNativePostJson();
        if (json == null || json.trim().isEmpty()) return null;
        try {
            Object decoded = deserializePost(json);
            if (decoded != null) {
                cacheLivePost(post.getId(), decoded);
            }
            return decoded;
        } catch (Throwable throwable) {
            NewXLogger.printException(
                    () -> "Failed to deserialize ContextualPost for " + post.getId(),
                    throwable
            );
            return null;
        }
    }

    private static List<Object> collectNativeMedia(Object contextualPost) {
        List<Object> result = new ArrayList<>();
        try {
            Iterable<?> media = extractPostMedia(contextualPost);
            if (media != null) {
                for (Object item : media) {
                    if (item != null) result.add(item);
                }
            }
        } catch (Throwable throwable) {
            NewXLogger.printException(() -> "Failed to collect native media list", throwable);
        }
        return result;
    }

    private static int resolveNativeMediaIndex(
            List<Object> nativeMedia,
            @Nullable String tappedPreviewUrl,
            int fallbackIndex
    ) {
        if (tappedPreviewUrl != null) {
            for (int i = 0; i < nativeMedia.size(); i++) {
                try {
                    String previewUrl = extractMediaPreviewUrl(nativeMedia.get(i));
                    if (previewUrl != null && tappedPreviewUrl.equals(previewUrl.trim())) {
                        return i;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return Math.max(0, Math.min(fallbackIndex, nativeMedia.size() - 1));
    }

    private static void cacheLivePost(String postId, Object post) {
        synchronized (LIVE_POST_CACHE) {
            LIVE_POST_CACHE.put(postId, post);
        }
    }

    @Nullable
    private static Object getCachedLivePost(String postId) {
        synchronized (LIVE_POST_CACHE) {
            return LIVE_POST_CACHE.get(postId);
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

    /** Patch-time replaced: serializes a ContextualPost via X's kotlinx.serialization Json.Default. */
    @Nullable
    public static String serializePost(Object post) {
        return null;
    }

    /** Patch-time replaced: deserializes a ContextualPost via X's kotlinx.serialization Json.Default. */
    @Nullable
    public static Object deserializePost(String json) {
        return null;
    }

    /** Patch-time replaced: constructs X's native MediaContentImage for a saved photo URL. */
    @Nullable
    public static Object createImageMedia(String mediaId, String imageUrl) {
        return null;
    }

    /** Patch-time replaced: pushes X's native MediaGalleryArgs(media, startIndex) onto {@code navigator}. */
    public static void navigateToMediaGallery(Object navigator, List<?> media, int startIndex) {
    }

    /**
     * Patch-time replaced: pushes X's full native MediaGalleryArgs(media, startIndex, Referrer(post))
     * onto {@code navigator} so the viewer renders post chrome and plays native videos/GIFs.
     */
    public static void navigateToFullMediaGallery(
            Object navigator,
            Object contextualPost,
            List<?> media,
            int startIndex
    ) {
    }

    /** Patch-time replaced: subscribes {@code onDestroy} to a Decompose ComponentContext's Lifecycle. */
    public static void subscribeComponentOnDestroy(Object componentContext, Function0<?> onDestroy) {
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

    /** Patch-time replaced: reads author profileImageUrl from the effective canonical post. */
    @Nullable
    public static String extractAuthorAvatarUrl(Object post) {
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

    /**
     * Patch-time replaced: reads a preview image URL for an image, GIF, or video media model,
     * else null.
     */
    @Nullable
    public static String extractMediaPreviewUrl(@Nullable Object mediaItem) {
        return null;
    }

    /**
     * Patch-time replaced: returns 0 for image, 1 for video, 2 for GIF, or -1 otherwise.
     */
    public static int extractMediaKind(@Nullable Object mediaItem) {
        return -1;
    }

    private static List<BookmarkFolderStore.MediaItem> extractMediaItems(Object post) {
        Iterable<?> media = extractPostMedia(post);
        List<BookmarkFolderStore.MediaItem> items = new ArrayList<>();
        if (media == null) return items;
        Set<String> seen = new HashSet<>();
        for (Object item : media) {
            if (item == null) continue;
            String url = extractMediaPreviewUrl(item);
            if (url == null || url.trim().isEmpty()) continue;
            String trimmed = url.trim();
            if (!seen.add(trimmed)) continue;
            int kindCode = extractMediaKind(item);
            String kind;
            if (kindCode == 1) {
                kind = BookmarkFolderStore.MediaItem.KIND_VIDEO;
            } else if (kindCode == 2) {
                kind = BookmarkFolderStore.MediaItem.KIND_GIF;
            } else {
                kind = BookmarkFolderStore.MediaItem.KIND_PHOTO;
            }
            items.add(new BookmarkFolderStore.MediaItem(trimmed, kind));
            if (items.size() == 4) break;
        }
        return items;
    }

    private static boolean isEnabled() {
        return isToggleEnabled(SETTING_ENABLED, true);
    }

    private static boolean isAutoBookmarkEnabled() {
        return isToggleEnabled(SETTING_AUTO_BOOKMARK, true);
    }

    private static boolean isAutoDownloadEnabled() {
        return isToggleEnabled(SETTING_AUTO_DOWNLOAD, false);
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

        String idStr = Long.toString(id);
        cacheLivePost(idStr, post);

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

        String authorAvatarUrl = null;
        try {
            String rawAvatar = extractAuthorAvatarUrl(post);
            if (rawAvatar != null && !rawAvatar.trim().isEmpty()) {
                authorAvatarUrl = rawAvatar.trim();
            }
        } catch (Throwable ignored) {
        }

        Long postedAtMillis = null;
        try {
            long seconds = extractPostedAtSeconds(post);
            if (seconds > 0L) postedAtMillis = seconds * 1000L;
        } catch (Throwable ignored) {
        }

        List<BookmarkFolderStore.MediaItem> mediaItems = new ArrayList<>();
        try {
            mediaItems = extractMediaItems(post);
        } catch (Throwable ignored) {
        }
        String photoUrl = mediaItems.isEmpty() ? null : mediaItems.get(0).getUrl();

        String nativePostJson = null;
        try {
            String rawJson = serializePost(post);
            if (rawJson != null && !rawJson.trim().isEmpty()) {
                nativePostJson = rawJson;
            }
        } catch (Throwable throwable) {
            NewXLogger.printException(
                    () -> "Failed to serialize ContextualPost for " + idStr,
                    throwable
            );
        }

        return new BookmarkFolderStore.SavedPost(
                idStr,
                text,
                authorName,
                authorUsername,
                authorAvatarUrl,
                postedAtMillis,
                System.currentTimeMillis(),
                photoUrl,
                mediaItems,
                nativePostJson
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
