/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import androidx.annotation.Nullable;

import java.util.Locale;

import app.morphe.extension.crimera.downloader.engine.Reservation;
import app.morphe.extension.crimera.downloader.model.DownloadRequest;

/**
 * Decides, when a download is queued, whether an X GIF is saved as a real {@code .gif}.
 *
 * <p>X keeps every GIF as a looping MP4. With "Save GIFs as GIF files" on, such a download is
 * queued as {@code image/gif} with a {@code .gif} name, so it is reserved in the images folder;
 * the MP4 bytes are then converted in place by {@link GifDownloadConverter}. The decision is
 * baked into the request, so toggling the setting never affects a download already queued.
 */
final class GifDownloadMode {
    static final String GIF_MIME_TYPE = "image/gif";
    static final String GIF_EXTENSION = "gif";

    private GifDownloadMode() {
    }

    /**
     * True when this download should be queued as a GIF file: the setting is on and the URL is an
     * X GIF MP4. Read it once per download and derive both the MIME type and the extension from it.
     */
    static boolean savesAsGif(@Nullable String url, @Nullable String mimeType) {
        return converts(DownloadSettings.saveGifsAsGif(), url, mimeType);
    }

    static boolean converts(boolean enabled, @Nullable String url, @Nullable String mimeType) {
        if (!enabled || !DownloadRemuxer.isGifSourceUrl(url)) return false;
        return mimeType == null || mimeType.toLowerCase(Locale.ROOT).startsWith("video/");
    }

    /** True for a saved transfer that holds GIF-source MP4 bytes in a document reserved as a GIF. */
    static boolean needsConversion(DownloadRequest request, Reservation reservation) {
        return DownloadRemuxer.isGifSourceUrl(request.url())
                && GIF_MIME_TYPE.equalsIgnoreCase(reservation.mimeType());
    }
}
