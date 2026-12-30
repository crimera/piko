/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

import app.morphe.extension.crimera.downloader.engine.Reservation;
import app.morphe.extension.crimera.downloader.engine.SafDestination;
import app.morphe.extension.crimera.downloader.engine.TransferOutcome;
import app.morphe.extension.crimera.downloader.model.DownloadRequest;
import app.morphe.extension.newx.settings.NewXLogger;

/**
 * Turns a GIF download into a real {@code .gif} once its MP4 bytes are saved.
 *
 * <p>The transfer has written X's MP4 into a document reserved as {@code image/gif}. The MP4 is
 * copied to the app cache, remuxed into a standard MP4 by {@link Media3GifRemuxer} (Android's
 * parser cannot read X's GIF container), converted by {@link Mp4GifConverter}, and only then written
 * over the document, so the saved file is either the finished GIF or discarded by the engine.
 *
 * <p>When conversion fails, the GIF document is discarded (the transfer fails) and the cached MP4
 * is saved to the videos folder instead, if one is set, so the media is not lost. The status
 * listener then reports that fallback rather than a plain failure.
 */
final class GifDownloadConverter {
    static final String FALLBACK_MESSAGE = "GIF conversion failed, saved as MP4";

    private final Context context;
    private final SafDestination fallbackDestination = new SafDestination();
    private final Set<DownloadRequest> savedAsMp4 =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    GifDownloadConverter(Context context) {
        this.context = context;
    }

    /**
     * True once for a failed request whose MP4 was saved instead. Requests compare by identity,
     * and the engine reports failures with the request object the transfer ran.
     */
    boolean consumeMp4Fallback(@Nullable DownloadRequest request) {
        return request != null && savedAsMp4.remove(request);
    }

    // One conversion at a time: decoding is CPU- and memory-heavy, and transfers run in parallel.
    synchronized TransferOutcome convert(Reservation reservation, DownloadRequest request,
                                         BooleanSupplier cancelled) {
        StringBuilder report = NewXLogger.isLoggingEnabled() ? new StringBuilder(512) : null;
        if (report != null) {
            report.append("\n--- ").append(DownloadDebugLog.timestamp()).append('\n')
                    .append("gif download: ").append(reservation.fileName()).append('\n');
        }

        TransferOutcome outcome;
        Uri documentUri = reservation.documentUri();
        File source = null;
        File remuxed = null;
        File gif = null;
        boolean writeBackStarted = false;
        try {
            if (documentUri == null) throw new IOException("The saved file has no document URI");
            ContentResolver resolver = context.getContentResolver();

            source = File.createTempFile("piko-gif-source-", ".mp4", context.getCacheDir());
            try (InputStream input = resolver.openInputStream(documentUri);
                 OutputStream output = new FileOutputStream(source)) {
                if (input == null) throw new FileNotFoundException("Cannot read the saved MP4");
                DownloadRemuxer.copyIntoDocument(input, output, -1, cancelled);
            }
            if (source.length() == 0) throw new IOException("The saved MP4 is empty");

            // Android's own MP4 parser finds no video track in X's GIF container; rewrite it
            // with the bundled Media3 remuxer into a standard MP4 that MediaCodec can decode.
            remuxed = File.createTempFile("piko-gif-remuxed-", ".mp4", context.getCacheDir());
            Media3GifRemuxer.remux(source, remuxed, report, cancelled);
            checkCancelled(cancelled);

            gif = File.createTempFile("piko-gif-", ".gif", context.getCacheDir());
            Mp4GifConverter.convert(remuxed, gif, GifSize.fromKey(DownloadSettings.gifSize()), cancelled, report);
            checkCancelled(cancelled);

            long gifBytes = gif.length();
            try (InputStream input = new FileInputStream(gif);
                 OutputStream output = DownloadRemuxer.openForRewrite(resolver, documentUri)) {
                writeBackStarted = true;
                DownloadRemuxer.copyIntoDocument(input, output, gifBytes, cancelled);
            }
            DownloadRemuxer.requireMatchingSize(gifBytes, DownloadRemuxer.documentSize(resolver, documentUri));
            if (report != null) report.append("status: saved as GIF (").append(gifBytes).append(" bytes)\n");
            outcome = TransferOutcome.saved();
        } catch (CancellationException exception) {
            if (report != null) report.append("status: conversion cancelled\n");
            outcome = TransferOutcome.cancelled();
        } catch (IOException | RuntimeException | OutOfMemoryError throwable) {
            NewXLogger.printException(() -> "GIF conversion failed for " + reservation.fileName(), throwable);
            if (report != null) {
                report.append("status: conversion failed")
                        .append(writeBackStarted ? " during write-back" : "")
                        .append(": ").append(throwable).append('\n');
            }
            if (saveMp4Fallback(source, reservation, request, cancelled, report)) {
                savedAsMp4.add(request);
            }
            outcome = TransferOutcome.failed(throwable instanceof OutOfMemoryError
                    ? new IOException("Out of memory while converting the GIF") : throwable);
        } finally {
            deleteQuietly(source);
            deleteQuietly(remuxed);
            deleteQuietly(gif);
        }

        if (report != null) DownloadDebugLog.append(context, report.toString());
        return outcome;
    }

    /** Saves the cached MP4 into the videos folder; false when that is impossible. */
    private boolean saveMp4Fallback(@Nullable File source, Reservation reservation, DownloadRequest request,
                                    BooleanSupplier cancelled, @Nullable StringBuilder report) {
        if (source == null || source.length() == 0 || cancelled.getAsBoolean()) return false;
        Reservation fallback = null;
        try {
            if (!NewXDownloadFolders.isConfigured(context, NewXDownloadFolders.MediaKind.VIDEOS)) {
                if (report != null) report.append("fallback: no videos folder, MP4 not kept\n");
                return false;
            }
            Uri videosTree = NewXDownloadFolders.treeUri(NewXDownloadFolders.MediaKind.VIDEOS);
            if (videosTree == null) return false;

            DownloadRequest mp4Request = new DownloadRequest(
                    request.url(),
                    Collections.emptyList(),
                    videosTree,
                    Collections.emptyList(),
                    withExtension(reservation.fileName(), "mp4"),
                    "video/mp4",
                    request.conflict(),
                    request.label()
            );
            fallback = fallbackDestination.reserve(context, mp4Request);
            if (fallback == null) {
                // Skip policy and the MP4 is already there.
                if (report != null) report.append("fallback: MP4 already saved\n");
                return true;
            }
            try (InputStream input = new FileInputStream(source);
                 OutputStream output = DownloadRemuxer.openForRewrite(
                         context.getContentResolver(), fallback.documentUri())) {
                DownloadRemuxer.copyIntoDocument(input, output, source.length(), cancelled);
            }
            if (report != null) report.append("fallback: saved ").append(fallback.fileName()).append('\n');
            return true;
        } catch (IOException | RuntimeException exception) {
            NewXLogger.printException(() -> "Could not save the MP4 after GIF conversion failed", exception);
            if (fallback != null) fallbackDestination.discard(context, fallback);
            return false;
        }
    }

    static String withExtension(String fileName, String extension) {
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        return base + "." + extension.toLowerCase(Locale.ROOT);
    }

    private static void checkCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) throw new CancellationException("GIF conversion cancelled");
    }

    private static void deleteQuietly(@Nullable File file) {
        if (file != null && file.exists() && !file.delete()) {
            NewXLogger.printInfo(() -> "Could not delete GIF conversion cache file " + file.getName());
        }
    }
}
