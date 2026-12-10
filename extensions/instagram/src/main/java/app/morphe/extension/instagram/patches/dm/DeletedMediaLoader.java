/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.dm;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.webkit.CookieManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.morphe.extension.crimera.sheet.MediaDiskCache;
import app.morphe.extension.crimera.sheet.MediaThumbnailLoader;
import app.morphe.extension.instagram.db.PikoMessageDb;
import app.morphe.extension.instagram.patches.download.InstagramDownloadBatch;
import app.morphe.extension.instagram.patches.download.InstagramImageCache;
import app.morphe.extension.instagram.utils.MediaUrls;

/**
 * OOM-safe loader for deleted DM thumbnails: images, extracted video frames,
 * and Instagram Reel/Post preview covers, backed by bounded memory + disk caches.
 */
final class DeletedMediaLoader {

    interface Callback {
        void onLoaded(Bitmap bitmap);
        default void onFailed() {}
    }

    interface PermalinkCallback {
        void onResolved(Bitmap coverBitmap, String videoUrl);
        default void onFailed() {}
    }

    private static final int MAX_MEMORY_KB = 4 * 1024;
    private static final int MAX_HTML_BYTES = 2 * 1024 * 1024;
    private static final int MAX_IMAGE_BYTES = 6 * 1024 * 1024;
    private static final int MAX_VIDEO_FRAME_BYTES = 2 * 1024 * 1024;
    private static final long FAILED_TTL_MS = 30_000L;
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";

    private static final Pattern META_OG_IMAGE_A = Pattern.compile(
            "<meta[^>]+(?:property|name)=[\"']og:image[\"'][^>]+content=[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern META_OG_IMAGE_B = Pattern.compile(
            "<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:property|name)=[\"']og:image[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern META_OG_VIDEO_A = Pattern.compile(
            "<meta[^>]+(?:property|name)=[\"']og:video(?::secure_url)?[\"'][^>]+content=[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern META_OG_VIDEO_B = Pattern.compile(
            "<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:property|name)=[\"']og:video(?::secure_url)?[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern EMBED_IMG_A = Pattern.compile(
            "<img[^>]+class=[\"'][^\"']*EmbeddedMediaImage[^\"']*[\"'][^>]+src=[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern EMBED_IMG_B = Pattern.compile(
            "<img[^>]+src=[\"']([^\"']+)[\"'][^>]+class=[\"'][^\"']*EmbeddedMediaImage[^\"']*[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CDN_IMG_TAG = Pattern.compile(
            "<img[^>]+src=[\"'](https://[^\"']*(?:cdninstagram|fbcdn)[^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern VIDEO_POSTER = Pattern.compile(
            "<video[^>]+poster=[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern VIDEO_TAG_SRC = Pattern.compile(
            "<video[^>]+src=[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern JSON_IMAGE_URL = Pattern.compile(
            "\\\\?\"(?:display_url|thumbnail_src|thumbnail_url)\\\\?\"\\s*:\\s*\\\\?\"((?:https?:\\\\/\\\\/|https?://)[^\"\\\\]+)\\\\?\"",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern JSON_VIDEO_URL = Pattern.compile(
            "\\\\?\"(?:video_url|playback_url)\\\\?\"\\s*:\\s*\\\\?\"((?:https?:\\\\/\\\\/|https?://)[^\"\\\\]+)\\\\?\"",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PERMALINK_CODE_PATTERN = Pattern.compile(
            "instagram\\.com/(?:reel|reels|p|tv)/([A-Za-z0-9_-]+)",
            Pattern.CASE_INSENSITIVE);

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(5);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<String, Long> FAILED_UNTIL = new ConcurrentHashMap<>();
    private static final Map<String, String> VIDEO_URL_CACHE = new ConcurrentHashMap<>();
    private static final LruCache<String, Bitmap> MEMORY_CACHE = new LruCache<String, Bitmap>(MAX_MEMORY_KB) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };

    private DeletedMediaLoader() {}

    static void loadImage(Context context, String url, int targetPx, Callback callback) {
        if (callback == null) return;
        if (url == null || !url.startsWith("http")) {
            MAIN.post(callback::onFailed);
            return;
        }
        String viewUrl = MediaUrls.forViewing(url);
        String memKey = "img:" + targetPx + ":" + viewUrl;
        String failKey = "img:" + viewUrl;
        Bitmap mem = MEMORY_CACHE.get(memKey);
        if (mem != null && !mem.isRecycled()) {
            MAIN.post(() -> callback.onLoaded(mem));
            return;
        }
        if (isFailedRecently(failKey)) {
            MAIN.post(callback::onFailed);
            return;
        }

        EXECUTOR.execute(() -> {
            File dir = diskDir(context);
            Bitmap bmp = readCachedBitmap(dir, url, viewUrl, targetPx);
            if (bmp == null) {
                byte[] igBytes = readFromInstagramImageCache(url, viewUrl);
                if (igBytes != null) {
                    bmp = decodeSampled(igBytes, targetPx);
                    if (bmp != null && dir != null && igBytes.length <= MediaDiskCache.MAX_DISK_ENTRY_BYTES) {
                        MediaDiskCache.write(dir, url, igBytes);
                        if (viewUrl != null && !viewUrl.equals(url)) {
                            MediaDiskCache.write(dir, viewUrl, igBytes);
                        }
                    }
                }
            }
            if (bmp != null) {
                FAILED_UNTIL.remove(failKey);
                MEMORY_CACHE.put(memKey, bmp);
                Bitmap finalBmp = bmp;
                MAIN.post(() -> callback.onLoaded(finalBmp));
                return;
            }
            MediaThumbnailLoader.load(context, url, viewUrl, targetPx,
                    new MediaThumbnailLoader.Callback() {
                        @Override
                        public void onLoaded(Bitmap bitmap) {
                            if (bitmap != null && !bitmap.isRecycled()) {
                                FAILED_UNTIL.remove(failKey);
                                MEMORY_CACHE.put(memKey, bitmap);
                                cacheBitmapToDiskIfMissingAsync(context, url, bitmap);
                                callback.onLoaded(bitmap);
                            } else {
                                fallbackDirectImageLoad(context, url, viewUrl, memKey, failKey, targetPx, callback);
                            }
                        }

                        @Override
                        public void onFailed(boolean transientError) {
                            fallbackDirectImageLoad(context, url, viewUrl, memKey, failKey, targetPx, callback);
                        }
                    });
        });
    }

    static void cacheBitmapToDiskIfMissingAsync(Context context, String rawUrl, Bitmap bitmap) {
        if (context == null || rawUrl == null || bitmap == null || bitmap.isRecycled()) return;
        EXECUTOR.execute(() -> {
            File dir = diskDir(context);
            if (dir == null || bitmap.isRecycled()) return;
            String viewUrl = MediaUrls.forViewing(rawUrl);
            if (MediaDiskCache.read(dir, rawUrl, viewUrl) != null) return;
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)) {
                    byte[] data = out.toByteArray();
                    if (data.length > 0 && data.length <= MediaDiskCache.MAX_DISK_ENTRY_BYTES) {
                        MediaDiskCache.write(dir, rawUrl, data);
                        if (viewUrl != null && !viewUrl.equals(rawUrl)) {
                            MediaDiskCache.write(dir, viewUrl, data);
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        });
    }

    static void prefetchBytesToDisk(Context context, String rawUrl) {
        if (context == null || rawUrl == null || !rawUrl.startsWith("http")) return;
        EXECUTOR.execute(() -> prefetchImageBytesNow(context, rawUrl));
    }

    static boolean prefetchImageBytesNow(Context context, String rawUrl) {
        if (context == null || rawUrl == null || !rawUrl.startsWith("http")) return false;
        File dir = diskDir(context);
        if (dir == null) return false;
        String viewUrl = MediaUrls.forViewing(rawUrl);
        if (MediaDiskCache.read(dir, rawUrl, viewUrl) != null) return true;

        byte[] igBytes = readFromInstagramImageCache(rawUrl, viewUrl);
        if (igBytes != null && igBytes.length > 0 && igBytes.length <= MediaDiskCache.MAX_DISK_ENTRY_BYTES) {
            MediaDiskCache.write(dir, rawUrl, igBytes);
            if (viewUrl != null && !viewUrl.equals(rawUrl)) {
                MediaDiskCache.write(dir, viewUrl, igBytes);
            }
            return true;
        }

        byte[] bytes = downloadBytes(context, rawUrl, MAX_IMAGE_BYTES, "image/*,*/*;q=0.8");
        if (bytes == null && viewUrl != null && !viewUrl.equals(rawUrl)) {
            bytes = downloadBytes(context, viewUrl, MAX_IMAGE_BYTES, "image/*,*/*;q=0.8");
        }
        if (bytes != null && bytes.length > 0 && bytes.length <= MediaDiskCache.MAX_DISK_ENTRY_BYTES) {
            Bitmap verify = decodeSampled(bytes, 512);
            if (verify != null) {
                MediaDiskCache.write(dir, rawUrl, bytes);
                if (viewUrl != null && !viewUrl.equals(rawUrl)) {
                    MediaDiskCache.write(dir, viewUrl, bytes);
                }
                verify.recycle();
                return true;
            }
        }
        return false;
    }

    private static byte[] readFromInstagramImageCache(String rawUrl, String viewUrl) {
        String[] candidates = (viewUrl != null && !viewUrl.equals(rawUrl))
                ? new String[]{rawUrl, viewUrl}
                : new String[]{rawUrl};
        for (String key : candidates) {
            if (key == null) continue;
            try (InputStream is = InstagramImageCache.open(key)) {
                if (is == null) continue;
                ByteArrayOutputStream out = new ByteArrayOutputStream(16384);
                byte[] buf = new byte[16384];
                int total = 0;
                int n;
                while ((n = is.read(buf)) != -1) {
                    if (total + n > MAX_IMAGE_BYTES) break;
                    out.write(buf, 0, n);
                    total += n;
                }
                if (total > 0 && total <= MAX_IMAGE_BYTES) return out.toByteArray();
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    static void prefetchPermalinkPreview(Context context, String messageId, String permalink, int targetPx) {
        if (context == null || permalink == null || !permalink.startsWith("http")) return;
        loadInstagramPermalinkMedia(context, messageId, permalink, targetPx, new PermalinkCallback() {
            @Override
            public void onResolved(Bitmap coverBitmap, String videoUrl) {}
        });
    }

    private static void fallbackDirectImageLoad(Context context, String rawUrl, String viewUrl,
                                                String memKey, String failKey, int targetPx, Callback callback) {
        EXECUTOR.execute(() -> {
            File dir = diskDir(context);
            Bitmap bmp = readCachedBitmap(dir, rawUrl, viewUrl, targetPx);
            if (bmp == null) {
                byte[] bytes = downloadBytes(context, rawUrl, MAX_IMAGE_BYTES, "image/*,*/*;q=0.8");
                if (bytes == null && viewUrl != null && !viewUrl.equals(rawUrl)) {
                    bytes = downloadBytes(context, viewUrl, MAX_IMAGE_BYTES, "image/*,*/*;q=0.8");
                }
                if (bytes != null) {
                    bmp = decodeSampled(bytes, targetPx);
                    if (bmp != null && dir != null && bytes.length <= MediaDiskCache.MAX_DISK_ENTRY_BYTES) {
                        MediaDiskCache.write(dir, rawUrl, bytes);
                        if (viewUrl != null && !viewUrl.equals(rawUrl)) {
                            MediaDiskCache.write(dir, viewUrl, bytes);
                        }
                    }
                }
            }
            if (bmp != null) {
                FAILED_UNTIL.remove(failKey);
                MEMORY_CACHE.put(memKey, bmp);
                Bitmap loaded = bmp;
                MAIN.post(() -> callback.onLoaded(loaded));
            } else {
                markFailed(failKey);
                MAIN.post(callback::onFailed);
            }
        });
    }

    private static boolean isFailedRecently(String key) {
        Long until = FAILED_UNTIL.get(key);
        if (until == null) return false;
        if (System.currentTimeMillis() < until) return true;
        FAILED_UNTIL.remove(key);
        return false;
    }

    private static void markFailed(String key) {
        FAILED_UNTIL.put(key, System.currentTimeMillis() + FAILED_TTL_MS);
    }

    static void loadVideoThumbnail(Context context, String videoUrl, int targetPx, Callback callback) {
        if (callback == null) return;
        if (videoUrl == null || !videoUrl.startsWith("http")) {
            MAIN.post(callback::onFailed);
            return;
        }
        String cleanUrl = MediaUrls.forViewing(videoUrl);
        String diskKey = "vidframe:" + cleanUrl;
        String memKey = diskKey + "@" + targetPx;

        Bitmap mem = MEMORY_CACHE.get(memKey);
        if (mem != null && !mem.isRecycled()) {
            MAIN.post(() -> callback.onLoaded(mem));
            return;
        }
        if (isFailedRecently(diskKey)) {
            MAIN.post(callback::onFailed);
            return;
        }

        EXECUTOR.execute(() -> {
            File dir = diskDir(context);
            Bitmap bmp = readCachedBitmap(dir, diskKey, diskKey, targetPx);
            if (bmp == null) {
                bmp = extractVideoFrame(context, cleanUrl, targetPx);
                if (bmp == null && !cleanUrl.equals(videoUrl)) {
                    bmp = extractVideoFrame(context, videoUrl, targetPx);
                }
                if (bmp != null && dir != null) {
                    writeCachedBitmap(dir, diskKey, bmp);
                }
            }
            if (bmp != null) {
                FAILED_UNTIL.remove(diskKey);
                MEMORY_CACHE.put(memKey, bmp);
                Bitmap finalBmp = bmp;
                MAIN.post(() -> callback.onLoaded(finalBmp));
            } else {
                markFailed(diskKey);
                MAIN.post(callback::onFailed);
            }
        });
    }

    static void loadInstagramPermalinkPreview(Context context, String messageId, String permalink,
                                            int targetPx, Callback callback) {
        loadInstagramPermalinkMedia(context, messageId, permalink, targetPx, new PermalinkCallback() {
            @Override
            public void onResolved(Bitmap coverBitmap, String videoUrl) {
                if (coverBitmap != null) {
                    callback.onLoaded(coverBitmap);
                } else {
                    callback.onFailed();
                }
            }

            @Override
            public void onFailed() {
                callback.onFailed();
            }
        });
    }

    static void loadInstagramPermalinkMedia(Context context, String messageId, String permalink,
                                          int targetPx, PermalinkCallback callback) {
        if (callback == null) return;
        if (permalink == null || !permalink.startsWith("http")) {
            MAIN.post(callback::onFailed);
            return;
        }
        String diskKey = "igpreview:" + permalink;
        String memKey = diskKey + "@" + targetPx;

        Bitmap mem = MEMORY_CACHE.get(memKey);
        String cachedVideo = VIDEO_URL_CACHE.get(permalink);
        if (mem != null && !mem.isRecycled()) {
            MAIN.post(() -> callback.onResolved(mem, cachedVideo));
            return;
        }
        if (isFailedRecently(diskKey) && cachedVideo == null) {
            MAIN.post(callback::onFailed);
            return;
        }

        EXECUTOR.execute(() -> {
            File dir = diskDir(context);
            Bitmap bmp = readCachedBitmap(dir, diskKey, diskKey, targetPx);
            if (bmp != null) {
                FAILED_UNTIL.remove(diskKey);
                MEMORY_CACHE.put(memKey, bmp);
                Bitmap cachedBmp = bmp;
                MAIN.post(() -> callback.onResolved(cachedBmp, cachedVideo));
                return;
            }
            String discoveredThumb = null;
            String fastMediaUrl = fastMediaRedirectUrl(permalink);
            if (fastMediaUrl != null) {
                byte[] fastBytes = downloadBytes(fastMediaUrl, MAX_IMAGE_BYTES, "image/*,*/*;q=0.8");
                if (fastBytes != null) {
                    bmp = decodeSampled(fastBytes, targetPx);
                    if (bmp != null) {
                        discoveredThumb = fastMediaUrl;
                        if (dir != null && fastBytes.length <= MediaDiskCache.MAX_DISK_ENTRY_BYTES) {
                            MediaDiskCache.write(dir, diskKey, fastBytes);
                        }
                    }
                }
            }
            PermalinkInfo info = bmp != null ? new PermalinkInfo(discoveredThumb, null) : fetchInstagramPermalinkInfo(permalink);
            if (info.videoUrl != null) {
                VIDEO_URL_CACHE.put(permalink, info.videoUrl);
            }
            if (info.imageUrl != null && context != null && messageId != null) {
                try {
                    PikoMessageDb.getInstance(context.getApplicationContext())
                            .saveThumbUrl(messageId, info.imageUrl);
                } catch (Throwable ignored) {
                }
            }
            if (bmp == null && info.imageUrl != null) {
                byte[] imgBytes = downloadBytes(info.imageUrl, MAX_IMAGE_BYTES, "image/*,*/*;q=0.8");
                if (imgBytes != null) {
                    bmp = decodeSampled(imgBytes, targetPx);
                    if (bmp != null && dir != null && imgBytes.length <= MediaDiskCache.MAX_DISK_ENTRY_BYTES) {
                        MediaDiskCache.write(dir, diskKey, imgBytes);
                    }
                }
                if (bmp == null && context != null) {
                    bmp = loadViaThumbnailLoaderSync(context, info.imageUrl, targetPx);
                    if (bmp != null && dir != null) {
                        writeCachedBitmap(dir, diskKey, bmp);
                    }
                }
            }
            if (bmp == null && fastMediaUrl != null && context != null) {
                bmp = loadViaThumbnailLoaderSync(context, fastMediaUrl, targetPx);
                if (bmp != null && dir != null) {
                    writeCachedBitmap(dir, diskKey, bmp);
                }
            }
            if (bmp == null && info.videoUrl != null) {
                bmp = extractVideoFrame(context, info.videoUrl, targetPx);
                if (bmp != null && dir != null) {
                    writeCachedBitmap(dir, diskKey, bmp);
                }
            }
            String resolvedVideo = info.videoUrl != null ? info.videoUrl : VIDEO_URL_CACHE.get(permalink);
            if (bmp != null || resolvedVideo != null) {
                FAILED_UNTIL.remove(diskKey);
                if (bmp != null) MEMORY_CACHE.put(memKey, bmp);
                Bitmap finalBmp = bmp;
                MAIN.post(() -> callback.onResolved(finalBmp, resolvedVideo));
            } else {
                markFailed(diskKey);
                MAIN.post(callback::onFailed);
            }
        });
    }

    private static Bitmap loadViaThumbnailLoaderSync(Context context, String url, int targetPx) {
        if (context == null || url == null || !url.startsWith("http")) return null;
        String viewUrl = MediaUrls.forViewing(url);
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<Bitmap> ref = new AtomicReference<>();
        MAIN.post(() -> {
            try {
                MediaThumbnailLoader.load(context, url, viewUrl, targetPx,
                        new MediaThumbnailLoader.Callback() {
                            @Override
                            public void onLoaded(Bitmap bitmap) {
                                ref.set(bitmap);
                                latch.countDown();
                            }

                            @Override
                            public void onFailed(boolean transientError) {
                                latch.countDown();
                            }
                        });
            } catch (Throwable ignored) {
                latch.countDown();
            }
        });
        try {
            latch.await(4500L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
        }
        Bitmap bmp = ref.get();
        return (bmp != null && !bmp.isRecycled()) ? bmp : null;
    }

    private static Bitmap extractVideoFrame(Context context, String url, int targetPx) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        File tempFile = null;
        try {
            Map<String, String> headers = new HashMap<>();
            headers.put("User-Agent", USER_AGENT);
            boolean set = false;
            try {
                retriever.setDataSource(url, headers);
                set = true;
            } catch (Throwable ignored) {
            }
            if (!set) {
                byte[] bytes = downloadBytes(url, MAX_VIDEO_FRAME_BYTES, "*/*");
                if (bytes != null && bytes.length > 0 && context != null) {
                    File cacheDir = context.getCacheDir();
                    if (cacheDir != null) {
                        tempFile = File.createTempFile("piko_vf_", ".mp4", cacheDir);
                        try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                            fos.write(bytes);
                        }
                        retriever.setDataSource(tempFile.getAbsolutePath());
                        set = true;
                    }
                }
            }
            if (!set) return null;
            Bitmap frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (frame == null) frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (frame == null) frame = retriever.getFrameAtTime(-1);
            if (frame == null) return null;
            Bitmap scaled = scaleDown(frame, targetPx);
            if (scaled != frame) frame.recycle();
            return scaled;
        } catch (Throwable ignored) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (Throwable ignored) {
            }
            if (tempFile != null) {
                //noinspection ResultOfMethodCallIgnored
                tempFile.delete();
            }
        }
    }

    private static final class PermalinkInfo {
        final String imageUrl;
        final String videoUrl;

        PermalinkInfo(String imageUrl, String videoUrl) {
            this.imageUrl = imageUrl;
            this.videoUrl = videoUrl;
        }
    }

    private static String fastMediaRedirectUrl(String permalink) {
        if (permalink == null) return null;
        Matcher codeMatcher = PERMALINK_CODE_PATTERN.matcher(permalink);
        if (codeMatcher.find()) {
            return "https://www.instagram.com/p/" + codeMatcher.group(1) + "/media/?size=l";
        }
        return null;
    }

    private static PermalinkInfo fetchInstagramPermalinkInfo(String permalink) {
        String normalized = permalink;
        int q = normalized.indexOf('?');
        if (q > 0) normalized = normalized.substring(0, q);
        if (!normalized.endsWith("/")) normalized += "/";

        String foundImage = null;
        String foundVideo = null;

        String[] htmlEndpoints = {normalized + "embed/captioned/", normalized + "embed/"};
        for (String endpoint : htmlEndpoints) {
            byte[] htmlBytes = downloadBytes(endpoint, MAX_HTML_BYTES,
                    "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
            if (htmlBytes == null) continue;
            String html = new String(htmlBytes, StandardCharsets.UTF_8);
            if (foundImage == null) {
                foundImage = firstMatch(html, EMBED_IMG_A, EMBED_IMG_B, META_OG_IMAGE_A,
                        META_OG_IMAGE_B, VIDEO_POSTER, JSON_IMAGE_URL, CDN_IMG_TAG);
            }
            if (foundVideo == null) {
                foundVideo = firstMatch(html, META_OG_VIDEO_A, META_OG_VIDEO_B, JSON_VIDEO_URL, VIDEO_TAG_SRC);
            }
            if (foundImage != null && foundVideo != null) break;
        }

        if (foundImage == null) {
            try {
                String oembedUrl = "https://www.instagram.com/api/v1/oembed/?url="
                        + android.net.Uri.encode(normalized);
                byte[] jsonBytes = downloadBytes(oembedUrl, MAX_HTML_BYTES, "application/json,*/*;q=0.8");
                if (jsonBytes != null) {
                    String json = new String(jsonBytes, StandardCharsets.UTF_8);
                    foundImage = firstMatch(json, JSON_IMAGE_URL);
                }
            } catch (Throwable ignored) {
            }
        }
        return new PermalinkInfo(foundImage, foundVideo);
    }

    private static String firstMatch(String html, Pattern... patterns) {
        for (Pattern p : patterns) {
            String found = matchUrl(p, html);
            if (found != null) return found;
        }
        return null;
    }

    private static String matchUrl(Pattern pattern, String html) {
        Matcher m = pattern.matcher(html);
        while (m.find()) {
            String raw = m.group(1);
            if (raw == null) continue;
            String decoded = raw
                    .replace("\\/", "/")
                    .replace("\\u0026", "&")
                    .replace("&amp;", "&")
                    .trim();
            if (decoded.startsWith("http")) return decoded;
        }
        return null;
    }

    private static byte[] downloadBytes(String urlStr, int maxBytes, String accept) {
        return downloadBytes(null, urlStr, maxBytes, accept);
    }

    private static byte[] downloadBytes(Context context, String urlStr, int maxBytes, String accept) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(3500);
            conn.setReadTimeout(4500);
            conn.setInstanceFollowRedirects(true);
            String igUa = (context != null && accept != null && !accept.startsWith("text/html"))
                    ? InstagramDownloadBatch.userAgent(context) : null;
            conn.setRequestProperty("User-Agent", igUa != null ? igUa : USER_AGENT);
            if (accept != null) conn.setRequestProperty("Accept", accept);
            if (context != null) {
                try {
                    String cookie = CookieManager.getInstance().getCookie(urlStr);
                    if (cookie != null && !cookie.isEmpty()) {
                        conn.setRequestProperty("Cookie", cookie);
                    }
                } catch (Throwable ignored) {
                }
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            if (accept != null && accept.startsWith("image/")) {
                String ct = conn.getContentType();
                if (ct != null && ct.toLowerCase(java.util.Locale.ROOT).contains("text/html")) return null;
            }
            int len = conn.getContentLength();
            if (len > maxBytes) return null;
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream(len > 0 ? Math.min(len, 65536) : 16384);
                byte[] buf = new byte[16384];
                int total = 0;
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (total + n > maxBytes) return null;
                    out.write(buf, 0, n);
                    total += n;
                }
                return out.toByteArray();
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static File diskDir(Context context) {
        if (context == null) return null;
        try {
            return MediaDiskCache.resolveDir(context.getCacheDir());
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap readCachedBitmap(File dir, String rawKey, String viewKey, int targetPx) {
        if (dir == null) return null;
        try {
            byte[] data = MediaDiskCache.read(dir, rawKey, viewKey);
            return data != null ? decodeSampled(data, targetPx) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void writeCachedBitmap(File dir, String key, Bitmap bmp) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)) {
                MediaDiskCache.write(dir, key, out.toByteArray());
            }
        } catch (Throwable ignored) {
        }
    }

    private static Bitmap decodeSampled(byte[] data, int targetPx) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = 1;
        while (bounds.outWidth / opts.inSampleSize > targetPx
                && bounds.outHeight / opts.inSampleSize > targetPx) {
            opts.inSampleSize *= 2;
        }
        opts.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap decoded = BitmapFactory.decodeByteArray(data, 0, data.length, opts);
        if (decoded == null) return null;
        Bitmap scaled = scaleDown(decoded, targetPx);
        if (scaled != decoded) decoded.recycle();
        return scaled;
    }

    private static Bitmap scaleDown(Bitmap src, int maxDim) {
        int w = src.getWidth();
        int h = src.getHeight();
        int largest = Math.max(w, h);
        if (w <= 0 || h <= 0 || largest <= maxDim) return src;
        float ratio = (float) maxDim / largest;
        return Bitmap.createScaledBitmap(src, Math.max(1, Math.round(w * ratio)),
                Math.max(1, Math.round(h * ratio)), true);
    }
}
