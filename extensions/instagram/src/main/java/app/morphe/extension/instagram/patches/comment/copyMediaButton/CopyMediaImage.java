/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.patches.comment.copyMediaButton;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

import app.morphe.extension.crimera.PikoUtils;
import app.morphe.extension.shared.Logger;

// Copies a comment image to the clipboard as an image, not as a link.
// The bytes are downloaded and placed in MediaStore (Pictures/Piko, the same
// folder the tweet share-as-image flow uses) so the clipboard holds a
// content:// URI the app being pasted into can read. Pasting then pastes
// the image itself.
public final class CopyMediaImage {
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;
    private static final long CLEANUP_AGE_SECONDS = 24L * 60L * 60L;
    private static final String CLIPBOARD_FILE_PREFIX = "piko_clipboard_";
    private static final String RELATIVE_DIR = Environment.DIRECTORY_PICTURES + "/Piko";

    private static final class MainHandlerHolder {
        static final Handler INSTANCE = new Handler(Looper.getMainLooper());
    }

    private CopyMediaImage() {}

    private static final class DownloadedMedia {
        final byte[] bytes;
        final String mimeType;

        DownloadedMedia(byte[] bytes, String mimeType) {
            this.bytes = bytes;
            this.mimeType = mimeType;
        }
    }

    public static void copyFromUrl(Context context, String url, String fileName, String fallbackMimeType) {
        if (context == null || url == null || url.isEmpty()) {
            PikoUtils.toast(str("piko_media_copy_failed"));
            return;
        }
        Context appContext = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        new Thread(() -> {
            Uri uri = null;
            try {
                DownloadedMedia downloaded = download(url, fallbackMimeType);
                if (downloaded != null && downloaded.bytes.length > 0) {
                    cleanupOldClipboardFiles(appContext);
                    String safeName = buildDisplayName(fileName, downloaded.mimeType);
                    uri = insertIntoMediaStore(appContext, downloaded.bytes, safeName, downloaded.mimeType);
                }
            } catch (Exception e) {
                Logger.printException(() -> "Could not copy comment media", e);
            }
            Uri copiedUri = uri;
            MainHandlerHolder.INSTANCE.post(() -> {
                if (copiedUri == null) {
                    PikoUtils.toast(str("piko_media_copy_failed"));
                    return;
                }
                ClipboardManager clipboard =
                        (ClipboardManager) appContext.getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard == null) {
                    PikoUtils.toast(str("piko_media_copy_failed"));
                    return;
                }
                try {
                    clipboard.setPrimaryClip(
                            ClipData.newUri(appContext.getContentResolver(), "media", copiedUri));
                    PikoUtils.toast(str("piko_media_copied"));
                } catch (Exception e) {
                    Logger.printException(() -> "Could not write clipboard media", e);
                    PikoUtils.toast(str("piko_media_copy_failed"));
                }
            });
        }).start();
    }

    public static String mimeTypeForUrl(String url) {
        String lower = url == null ? "" : url.toLowerCase(Locale.ROOT);
        // Strip any query string before checking the extension.
        int query = lower.indexOf('?');
        if (query != -1) lower = lower.substring(0, query);
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".webp")) return "image/webp";
        return "image/jpeg";
    }

    private static DownloadedMedia download(String url, String fallbackMimeType) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) "
                        + "Chrome/120.0.0.0 Mobile Safari/537.36");
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            String contentType = connection.getContentType();
            byte[] bytes;
            try (InputStream input = connection.getInputStream();
                    ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                bytes = output.toByteArray();
            }
            if (bytes.length == 0) return null;
            String mimeType = resolveMimeType(bytes, contentType, fallbackMimeType, url);
            return new DownloadedMedia(bytes, mimeType);
        } finally {
            connection.disconnect();
        }
    }

    static String resolveMimeType(
            byte[] bytes, String contentType, String fallbackMimeType, String url) {
        String detected = detectMimeFromBytes(bytes);
        if (detected != null) return detected;

        if (contentType != null) {
            int semi = contentType.indexOf(';');
            String clean = (semi == -1 ? contentType : contentType.substring(0, semi))
                    .trim()
                    .toLowerCase(Locale.ROOT);
            if ("image/jpg".equals(clean)) return "image/jpeg";
            if ("image/jpeg".equals(clean)
                    || "image/png".equals(clean)
                    || "image/gif".equals(clean)
                    || "image/webp".equals(clean)) {
                return clean;
            }
        }
        return fallbackMimeType != null ? fallbackMimeType : mimeTypeForUrl(url);
    }

    static String detectMimeFromBytes(byte[] bytes) {
        if (bytes == null) return null;
        if (bytes.length >= 6
                && bytes[0] == 'G'
                && bytes[1] == 'I'
                && bytes[2] == 'F'
                && bytes[3] == '8'
                && (bytes[4] == '7' || bytes[4] == '9')
                && bytes[5] == 'a') {
            return "image/gif";
        }
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89
                && bytes[1] == 'P'
                && bytes[2] == 'N'
                && bytes[3] == 'G'
                && bytes[4] == 0x0D
                && bytes[5] == 0x0A
                && bytes[6] == 0x1A
                && bytes[7] == 0x0A) {
            return "image/png";
        }
        if (bytes.length >= 12
                && bytes[0] == 'R'
                && bytes[1] == 'I'
                && bytes[2] == 'F'
                && bytes[3] == 'F'
                && bytes[8] == 'W'
                && bytes[9] == 'E'
                && bytes[10] == 'B'
                && bytes[11] == 'P') {
            return "image/webp";
        }
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        return null;
    }

    static String extensionForMimeType(String mimeType) {
        if ("image/png".equals(mimeType)) return ".png";
        if ("image/gif".equals(mimeType)) return ".gif";
        if ("image/webp".equals(mimeType)) return ".webp";
        return ".jpg";
    }

    static String buildDisplayName(String fileName, String mimeType) {
        String ext = extensionForMimeType(mimeType);
        String stem = fileName == null ? "" : fileName.trim();
        int dot = stem.lastIndexOf('.');
        if (dot > 0) stem = stem.substring(0, dot);
        stem = stem.replaceAll("[^a-zA-Z0-9._-]", "_").replaceFirst("^\\.+", "");
        if (stem.isEmpty() || "null".equals(stem) || "null_null".equals(stem)) {
            stem = String.valueOf(System.currentTimeMillis());
        }
        if (!stem.startsWith(CLIPBOARD_FILE_PREFIX)) {
            stem = CLIPBOARD_FILE_PREFIX + stem;
        }
        return stem + ext;
    }

    private static Uri insertIntoMediaStore(
            Context context, byte[] bytes, String fileName, String mimeType) throws Exception {
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_DIR);
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        }
        Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) return null;
        try {
            try (OutputStream output = resolver.openOutputStream(uri)) {
                if (output == null) {
                    deleteQuietly(resolver, uri);
                    return null;
                }
                output.write(bytes);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues done = new ContentValues();
                done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                resolver.update(uri, done, null, null);
            }
            return uri;
        } catch (Exception e) {
            deleteQuietly(resolver, uri);
            throw e;
        }
    }

    private static void cleanupOldClipboardFiles(Context context) {
        try {
            long cutoff = (System.currentTimeMillis() / 1000L) - CLEANUP_AGE_SECONDS;
            String selection = MediaStore.MediaColumns.DATE_ADDED + " < ? AND "
                    + MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?";
            String[] args = new String[]{
                    String.valueOf(cutoff),
                    CLIPBOARD_FILE_PREFIX + "%",
            };
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                selection += " AND " + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?";
                args = new String[]{
                        String.valueOf(cutoff),
                        CLIPBOARD_FILE_PREFIX + "%",
                        RELATIVE_DIR + "/%",
                };
            }
            context.getContentResolver().delete(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, selection, args);
        } catch (Exception ignored) {
        }
    }

    private static void deleteQuietly(ContentResolver resolver, Uri uri) {
        try {
            resolver.delete(uri, null, null);
        } catch (Exception ignored) {
        }
    }
}
