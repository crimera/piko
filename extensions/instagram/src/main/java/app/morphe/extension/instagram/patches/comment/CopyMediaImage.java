/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.comment;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import app.morphe.extension.crimera.PikoUtils;
import app.morphe.extension.instagram.entity.CommentData;
import app.morphe.extension.instagram.entity.MediaData;
import app.morphe.extension.instagram.patches.download.InstagramImageCache;
import app.morphe.extension.shared.Utils;

public final class CopyMediaImage {
    private static final String DIRECTORY = "piko_comment_clipboard";
    private static final int MAX_IMAGE_BYTES = 32 * 1024 * 1024;

    // Clicks and clipboard writes run on the main thread. Downloads can finish in any order.
    private static CopyMediaImage pending;
    private final Context context;
    private final ClipboardManager clipboard;
    private final Long initialClipTimestamp;

    private CopyMediaImage(Context context) {
        this.context = context;
        clipboard = context.getSystemService(ClipboardManager.class);
        initialClipTimestamp = clipTimestamp();
    }

    private Long clipTimestamp() {
        ClipDescription description = clipboard.getPrimaryClipDescription();
        return description == null ? null : description.getTimestamp();
    }

    static CopyMediaImage begin(Context context) {
        pending = new CopyMediaImage(context);
        return pending;
    }

    public static void cancelPending() {
        pending = null;
    }

    static void copy(Context context, CommentData comment) {
        CopyMediaImage request;
        try {
            request = begin(context);
        } catch (RuntimeException e) {
            cancelPending();
            PikoUtils.toast(str("piko_media_copy_failed"));
            return;
        }
        Utils.runOnBackgroundThread(() -> {
            File image = request.download(comment);
            Utils.runOnMainThread(() -> request.publish(image));
        });
    }

    private File download(CommentData comment) {
        HttpURLConnection connection = null;
        File image = null;
        try {
            cleanup(context);
            String url;
            if (comment.hasGifMedia()) {
                url = comment.getGifUrl();
                if (url == null || url.isEmpty()) url = comment.getWebpUrl();
            } else {
                MediaData media = comment.getImageMedia();
                url = media == null ? null : media.getImageLink();
            }
            if (url == null || url.isEmpty()) return null;
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            if (connection.getContentLengthLong() > MAX_IMAGE_BYTES) return null;
            try (InputStream input = connection.getInputStream()) {
                image = cacheImage(context, input);
            }
            return image;
        } catch (Exception e) {
            if (image != null) image.delete();
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    void publish(File image) {
        if (pending != this) {
            if (image != null) image.delete();
            return;
        }
        pending = null;
        if (image != null) {
            try {
                // Clone changes the authority. Instagram 458 maps its cache directory to "cache".
                ComponentName provider = new ComponentName(context, "androidx.core.content.FileProvider");
                String authority = context.getPackageManager().getProviderInfo(provider, 0).authority;
                Uri uri = new Uri.Builder().scheme("content").authority(authority)
                        .appendPath("cache").appendPath(DIRECTORY).appendPath(image.getName()).build();
                ClipData clip = ClipData.newUri(context.getContentResolver(), str("piko_copy_media"), uri);
                if (!clip.getDescription().hasMimeType("image/*")) throw new IOException("Missing image type");
                // Instagram's native copy actions bypass InstaUtils.setClipboard.
                Long currentTimestamp = clipTimestamp();
                // Android also returns no description when the app loses input focus.
                if (currentTimestamp == null) {
                    Activity activity = Utils.getActivity();
                    if (activity == null || !activity.hasWindowFocus()) {
                        throw new IOException("Clipboard unavailable");
                    }
                }
                if (!Objects.equals(initialClipTimestamp, currentTimestamp)) {
                    image.delete();
                    return;
                }
                clipboard.setPrimaryClip(clip);
            } catch (PackageManager.NameNotFoundException | IOException | RuntimeException e) {
                image.delete();
                PikoUtils.toast(str("piko_media_copy_failed"));
                return;
            }
            PikoUtils.toast(str("piko_copied"));
            return;
        }
        PikoUtils.toast(str("piko_media_copy_failed"));
    }

    static File cacheImage(Context context, InputStream input) throws IOException {
        File directory = new File(context.getCacheDir(), DIRECTORY);
        if (!directory.mkdirs() && !directory.isDirectory()) throw new IOException("No clipboard cache");
        File temp = File.createTempFile("image-", ".tmp", directory);
        try {
            try (FileOutputStream output = new FileOutputStream(temp)) {
                byte[] buffer = new byte[16 * 1024];
                int remaining = MAX_IMAGE_BYTES;
                int count;
                // Read one extra byte to distinguish an exact fit from an oversized response.
                while ((count = input.read(buffer, 0, Math.min(buffer.length, remaining + 1))) != -1) {
                    if (count > remaining) throw new IOException("Comment image too large");
                    output.write(buffer, 0, count);
                    remaining -= count;
                }
            }
            String type = InstagramImageCache.validatedMimeType(temp);
            if (type == null) throw new IOException("Invalid comment image");
            String extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(type);
            if (extension == null) throw new IOException("Unsupported comment image " + type);
            String name = temp.getName();
            File image = new File(directory, name.substring(0, name.lastIndexOf('.') + 1) + extension);
            if (!temp.renameTo(image)) throw new IOException("Cannot publish comment image");
            return image;
        } finally {
            temp.delete();
        }
    }

    public static void cleanupOnStartup() {
        Utils.runOnBackgroundThread(() -> cleanup(Utils.getContext()));
    }

    static void cleanup(Context context) {
        File[] files = new File(context.getCacheDir(), DIRECTORY).listFiles();
        if (files == null) return;
        long cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1);
        for (File file : files) {
            if (file.isFile() && file.lastModified() < cutoff) file.delete();
        }
    }
}
