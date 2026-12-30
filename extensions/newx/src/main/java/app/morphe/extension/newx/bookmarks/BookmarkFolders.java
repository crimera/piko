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
import java.util.concurrent.atomic.AtomicBoolean;

import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.coroutines.intrinsics.CoroutineSingletons;
import kotlin.coroutines.jvm.internal.ContinuationImpl;
import kotlin.jvm.functions.Function0;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.misc.DrawerTabOpener;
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
    private static volatile WeakReference<Object> activePostDetailRepo = new WeakReference<>(null);
    private static volatile WeakReference<Object> activePostDetailRepoProvider = new WeakReference<>(null);

    private static final int MAX_LIVE_POST_CACHE = 64;
    private static final long DYNAMIC_FETCH_TIMEOUT_MS = 4_000L;

    private static final FolderReturn<BookmarkFoldersScreen.SavedViewState> MEDIA_GALLERY_RETURN =
            new FolderReturn<>();
    private static final FolderReturn<BookmarkFoldersScreen.SavedViewState> POST_DETAIL_RETURN =
            new FolderReturn<>();
    private static volatile long lastBackUptimeMs;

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
            DrawerTabOpener.closeDrawer();
            return null;
        }
    };

    private BookmarkFolders() {
    }

    /** Injection point: registers activity lifecycle tracking if not already initialized. */
    public static void init(@Nullable Context context) {
        NewXUtils.initialize(context);
        if (context != null) {
            Utils.runOnBackgroundThread(() -> BookmarkFolderStore.shared().migrateIfNeeded(context));
        }
    }

    /** Injection point: captures X's root navigator, which outlives every screen it opens. */
    public static void trackNavigator(@Nullable Object navigator) {
        if (navigator != null) {
            activeNavigator = new WeakReference<>(navigator);
        }
    }

    /** Injection point: captures X's PostDetailRepositoryImpl for on-demand ContextualPost fetches. */
    public static void trackPostDetailRepo(@Nullable Object repo) {
        if (repo != null) {
            activePostDetailRepo = new WeakReference<>(repo);
        }
    }

    /** Injection point: captures X's Metro Provider for PostDetailRepositoryImpl at UserScope init. */
    public static void trackPostDetailRepoProvider(@Nullable Object provider) {
        if (provider != null) {
            activePostDetailRepoProvider = new WeakReference<>(provider);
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

    /**
     * Injection point: removes {@code post} from every local bookmark folder when the user taps
     * the inline unbookmark action so local folders stay in sync with X bookmarks.
     */
    public static void onInlineUnbookmark(@Nullable Object post) {
        if (!isEnabled() || !isAutoBookmarkEnabled() || post == null) return;
        final long id;
        try {
            id = extractPostId(post);
        } catch (Throwable throwable) {
            NewXLogger.printException(() -> "Failed to extract post ID on inline unbookmark", throwable);
            return;
        }
        if (id <= 0L) return;
        Context context = NewXUtils.findUsableActivity(null);
        if (context == null) context = Utils.getContext();
        BookmarkFolderStore.shared().removePostFromAllFolders(context, String.valueOf(id));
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

    static void openPostNatively(
            Activity activity,
            String postId,
            @Nullable BookmarkFoldersScreen.SavedViewState returnState
    ) {
        if (activity instanceof NewXSettingsActivity) {
            activity.finish();
        }
        POST_DETAIL_RETURN.arm(returnState, SystemClock.uptimeMillis());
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
            POST_DETAIL_RETURN.clear();
            NewXLogger.printException(() -> "Fallback post open failed for " + postId, throwable);
        }
    }

    interface MediaOpenCallback {
        void onComplete(boolean openedGallery);
    }

    /**
     * Opens media natively in X. Uses the in-memory {@code ContextualPost} cache synchronously when
     * warm; otherwise fetches the post dynamically via X's {@code PostDetailRepositoryImpl} (local
     * DB first, then GraphQL) before falling back to the lightweight image gallery or post detail.
     */
    static void openMediaGalleryNatively(
            Activity activity,
            BookmarkFolderStore.SavedPost post,
            int tappedMediaIndex,
            @Nullable BookmarkFoldersScreen.SavedViewState returnState,
            MediaOpenCallback callback
    ) {
        List<BookmarkFolderStore.MediaItem> allMedia = post.getMedia();
        if (tappedMediaIndex < 0 || tappedMediaIndex >= allMedia.size()) {
            MEDIA_GALLERY_RETURN.clear();
            openPostNatively(activity, post.getId(), returnState);
            callback.onComplete(false);
            return;
        }
        Object navigator = activeNavigator.get();
        Object cachedPost = getCachedLivePost(post.getId());
        if (navigator != null && cachedPost != null) {
            if (tryOpenFullMediaGallery(activity, navigator, cachedPost, post, tappedMediaIndex, returnState)) {
                callback.onComplete(true);
                return;
            }
        }
        Long numericId = parseLongOrNull(post.getId());
        Object repo = activePostDetailRepo.get();
        Object repoProvider = repo == null ? activePostDetailRepoProvider.get() : null;
        if (navigator != null && cachedPost == null && (repo != null || repoProvider != null) && numericId != null) {
            fetchContextualPostAsync(repo, repoProvider, post.getId(), numericId, fetchedPost -> {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    callback.onComplete(false);
                    return;
                }
                Object liveNavigator = activeNavigator.get();
                if (liveNavigator != null
                        && fetchedPost != null
                        && tryOpenFullMediaGallery(
                                activity, liveNavigator, fetchedPost, post, tappedMediaIndex, returnState)) {
                    callback.onComplete(true);
                    return;
                }
                boolean opened = openFallbackMediaGalleryOrPost(
                        activity, liveNavigator, post, tappedMediaIndex, returnState);
                callback.onComplete(opened);
            });
            return;
        }
        boolean opened = openFallbackMediaGalleryOrPost(activity, navigator, post, tappedMediaIndex, returnState);
        callback.onComplete(opened);
    }

    private static boolean tryOpenFullMediaGallery(
            Activity activity,
            Object navigator,
            Object contextualPost,
            BookmarkFolderStore.SavedPost post,
            int tappedMediaIndex,
            @Nullable BookmarkFoldersScreen.SavedViewState returnState
    ) {
        List<BookmarkFolderStore.MediaItem> allMedia = post.getMedia();
        List<Object> nativeMedia = collectNativeMedia(contextualPost);
        if (nativeMedia.isEmpty()) return false;
        int startIndex = resolveNativeMediaIndex(
                nativeMedia,
                allMedia.get(tappedMediaIndex).getUrl(),
                tappedMediaIndex
        );
        if (activity instanceof NewXSettingsActivity) {
            activity.finish();
        }
        MEDIA_GALLERY_RETURN.arm(returnState, SystemClock.uptimeMillis());
        try {
            navigateToFullMediaGallery(navigator, contextualPost, nativeMedia, startIndex);
            return true;
        } catch (Throwable throwable) {
            MEDIA_GALLERY_RETURN.clear();
            NewXLogger.printException(
                    () -> "Full native media gallery navigation failed for " + post.getId(),
                    throwable
            );
            return false;
        }
    }

    private static boolean openFallbackMediaGalleryOrPost(
            Activity activity,
            @Nullable Object navigator,
            BookmarkFolderStore.SavedPost post,
            int tappedMediaIndex,
            @Nullable BookmarkFoldersScreen.SavedViewState returnState
    ) {
        List<BookmarkFolderStore.MediaItem> allMedia = post.getMedia();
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
                MEDIA_GALLERY_RETURN.arm(returnState, SystemClock.uptimeMillis());
                try {
                    navigateToMediaGallery(
                            navigator,
                            galleryItems,
                            Math.min(startIndex, galleryItems.size() - 1)
                    );
                    return true;
                } catch (Throwable throwable) {
                    MEDIA_GALLERY_RETURN.clear();
                    NewXLogger.printException(
                            () -> "Native media gallery navigation failed for " + post.getId(),
                            throwable
                    );
                }
            }
        }
        MEDIA_GALLERY_RETURN.clear();
        openPostNatively(activity, post.getId(), returnState);
        return false;
    }

    private static final class ActiveScreenReturn {
        final BookmarkFoldersScreen.SavedViewState state;
        final AtomicBoolean handled = new AtomicBoolean(false);
        volatile boolean resumed = true;

        ActiveScreenReturn(BookmarkFoldersScreen.SavedViewState state) {
            this.state = state;
        }
    }

    @Nullable
    private static volatile ActiveScreenReturn activeScreenReturn;

    /**
     * Injection point: called when X instantiates its native MediaGallery component. If this
     * gallery was just opened from {@link BookmarkFoldersScreen}, subscribes to the component's
     * Decompose lifecycle so dismissing the fullscreen viewer returns to the exact bookmark folder
     * view.
     */
    public static void onMediaGalleryCreated(@Nullable Object componentContext) {
        returnToFolderOnClose(componentContext, MEDIA_GALLERY_RETURN, false);
    }

    /**
     * Injection point: called when X instantiates its native post detail component. A post opened
     * from {@link BookmarkFoldersScreen} returns to the same folder view when the user goes back.
     * X also destroys posts by itself, for example when it clears a tab or replaces the detail
     * pane; the folder view must not cover the screen that X opens then.
     */
    public static void onPostDetailCreated(@Nullable Object componentContext) {
        returnToFolderOnClose(componentContext, POST_DETAIL_RETURN, true);
    }

    /**
     * Injection point: called when X handles a system back, and when the back arrow of a post
     * closes it. Restores the hidden folder immediately when the folder-opened screen is on top.
     */
    public static void onBack() {
        lastBackUptimeMs = SystemClock.uptimeMillis();
        ActiveScreenReturn active = activeScreenReturn;
        if (active != null && active.resumed && active.handled.compareAndSet(false, true)) {
            activeScreenReturn = null;
            restoreFolderScreen(active.state);
        }
    }

    private static void returnToFolderOnClose(
            @Nullable Object componentContext,
            FolderReturn<BookmarkFoldersScreen.SavedViewState> folderReturn,
            boolean onlyOnBack
    ) {
        if (componentContext == null) return;
        final BookmarkFoldersScreen.SavedViewState state =
                folderReturn.consume(SystemClock.uptimeMillis());
        if (state == null) return;
        final ActiveScreenReturn session = new ActiveScreenReturn(state);
        activeScreenReturn = session;
        try {
            subscribeComponentLifecycle(
                    componentContext,
                    new Function0<Object>() {
                        @Override
                        public Object invoke() {
                            session.resumed = true;
                            return null;
                        }
                    },
                    new Function0<Object>() {
                        @Override
                        public Object invoke() {
                            session.resumed = false;
                            if (FolderReturn.isBack(lastBackUptimeMs, SystemClock.uptimeMillis())
                                    && session.handled.compareAndSet(false, true)) {
                                if (activeScreenReturn == session) {
                                    activeScreenReturn = null;
                                }
                                restoreFolderScreen(state);
                            }
                            return null;
                        }
                    },
                    new Function0<Object>() {
                        @Override
                        public Object invoke() {
                            session.resumed = false;
                            if (activeScreenReturn == session) {
                                activeScreenReturn = null;
                            }
                            if (!session.handled.compareAndSet(false, true)) return null;
                            if (!onlyOnBack
                                    || FolderReturn.isBack(lastBackUptimeMs, SystemClock.uptimeMillis())) {
                                restoreFolderScreen(state);
                            } else {
                                BookmarkFoldersScreen.dismissHiddenOnUiThread();
                            }
                            return null;
                        }
                    }
            );
        } catch (Throwable throwable) {
            if (activeScreenReturn == session) {
                activeScreenReturn = null;
            }
            BookmarkFoldersScreen.dismissHiddenOnUiThread();
            NewXLogger.printException(
                    () -> "Failed to subscribe to lifecycle of a screen opened from bookmark folders",
                    throwable
            );
        }
    }

    private static void restoreFolderScreen(BookmarkFoldersScreen.SavedViewState state) {
        // The component is also destroyed together with its activity, for example on rotation or
        // in the background. No activity is resumed then, and the folder view must stay closed.
        if (NewXUtils.findUsableActivity(null) == null) {
            BookmarkFoldersScreen.dismissHiddenOnUiThread();
            return;
        }
        Runnable restoreTask = () -> {
            Activity host = NewXUtils.findUsableActivity(null);
            if (host == null || host.isFinishing() || host.isDestroyed() || host.isChangingConfigurations()) {
                BookmarkFoldersScreen.dismissHiddenOnUiThread();
                return;
            }
            try {
                if (!BookmarkFoldersScreen.revealHidden(host)) {
                    BookmarkFoldersScreen.show(host, state);
                }
            } catch (Throwable throwable) {
                NewXLogger.printException(
                        () -> "Failed to restore bookmark folder screen",
                        throwable
                );
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            restoreTask.run();
        } else {
            new Handler(Looper.getMainLooper()).post(restoreTask);
        }
    }

    private interface PostFetchCallback {
        void onResult(@Nullable Object contextualPost);
    }

    private static final class FetchContinuation extends ContinuationImpl {
        FetchContinuation(Continuation<Object> completion, CoroutineContext context) {
            super(completion, context);
        }

        @Override
        protected Object invokeSuspend(Object result) {
            return result;
        }
    }

    private static void fetchContextualPostAsync(
            @Nullable Object existingRepo,
            @Nullable Object repoProvider,
            String postIdStr,
            long postId,
            PostFetchCallback callback
    ) {
        Handler mainHandler = new Handler(Looper.getMainLooper());
        AtomicBoolean delivered = new AtomicBoolean(false);
        Runnable deliverNullOnTimeout = () -> {
            if (delivered.compareAndSet(false, true)) {
                callback.onResult(null);
            }
        };
        mainHandler.postDelayed(deliverNullOnTimeout, DYNAMIC_FETCH_TIMEOUT_MS);

        PostFetchCallback deliver = raw -> {
            if (!delivered.compareAndSet(false, true)) return;
            mainHandler.removeCallbacks(deliverNullOnTimeout);
            Object resolved = (raw != null && isContextualPost(raw)) ? raw : null;
            if (resolved != null) {
                cacheLivePost(postIdStr, resolved);
            }
            mainHandler.post(() -> callback.onResult(resolved));
        };

        Utils.runOnBackgroundThread(() -> {
            try {
                Object repo = existingRepo != null ? existingRepo : activePostDetailRepo.get();
                if (repo == null && repoProvider != null) {
                    repo = invokePostDetailRepoProvider(repoProvider);
                    if (repo != null) {
                        trackPostDetailRepo(repo);
                    }
                }
                if (repo == null) {
                    deliver.onResult(null);
                    return;
                }
                CoroutineContext context = emptyCoroutineContext();
                Continuation<Object> completion = new Continuation<Object>() {
                    @Override
                    public CoroutineContext getContext() {
                        return context;
                    }

                    @Override
                    public void resumeWith(Object result) {
                        deliver.onResult(result);
                    }
                };
                FetchContinuation continuation = new FetchContinuation(completion, context);
                Object result = fetchPostFromRepo(repo, postId, continuation);
                if (result != CoroutineSingletons.COROUTINE_SUSPENDED) {
                    deliver.onResult(result);
                }
            } catch (Throwable throwable) {
                NewXLogger.printException(
                        () -> "Dynamic ContextualPost fetch failed for " + postIdStr,
                        throwable
                );
                deliver.onResult(null);
            }
        });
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

    /**
     * Patch-time replaced: checks whether {@code entry} is an enabled {@code RemoveFromBookmarks}
     * inline action, extracts post from {@code presenter}, and delegates to {@link #onInlineUnbookmark}.
     */
    public static void handleClickEntry(@Nullable Object presenter, @Nullable Object entry) {
    }

    /** Patch-time replaced: dispatches X's native bookmark mutation for {@code post}. */
    public static void performBookmark(Object actionRepo, Object post) {
    }

    /** Patch-time replaced: pushes X's native PostDetailArgs.FromId(postId) route onto {@code navigator}. */
    public static void navigateToPost(Object navigator, long postId) {
    }

    /** Patch-time replaced: invokes X's Metro Provider to lazily create PostDetailRepositoryImpl. */
    @Nullable
    public static Object invokePostDetailRepoProvider(Object provider) {
        return activeNavigator.get();
    }

    /** Patch-time replaced: calls PostDetailRepositoryImpl.getPost(PostIdentifier(postId), false, cont). */
    @Nullable
    public static Object fetchPostFromRepo(Object repo, long postId, Object continuation) {
        return activeNavigator.get();
    }

    /** Patch-time replaced: checks whether {@code value} is an instance of X's ContextualPost. */
    public static boolean isContextualPost(@Nullable Object value) {
        return value != null && value == activeNavigator.get();
    }

    /** Patch-time replaced: returns Kotlin's EmptyCoroutineContext singleton. */
    public static CoroutineContext emptyCoroutineContext() {
        return EmptyCoroutineContext.INSTANCE;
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

    /** Patch-time replaced: subscribes {@code onResume}, {@code onPause}, and {@code onDestroy} to a Decompose ComponentContext's Lifecycle. */
    public static void subscribeComponentLifecycle(
            Object componentContext,
            Function0<?> onResume,
            Function0<?> onPause,
            Function0<?> onDestroy
    ) {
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

        return new BookmarkFolderStore.SavedPost(
                idStr,
                text,
                authorName,
                authorUsername,
                authorAvatarUrl,
                postedAtMillis,
                System.currentTimeMillis(),
                photoUrl,
                mediaItems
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
