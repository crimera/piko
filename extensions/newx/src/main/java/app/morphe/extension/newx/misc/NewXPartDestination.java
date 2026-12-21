/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import app.morphe.extension.crimera.downloader.engine.DestinationWriter;
import app.morphe.extension.crimera.downloader.engine.Reservation;
import app.morphe.extension.crimera.downloader.engine.SafDestination;
import app.morphe.extension.crimera.downloader.model.DownloadRequest;

/** Adds a temporary .part document around the shared SAF destination. */
final class NewXPartDestination implements DestinationWriter {
    private final SafDestination destination;

    NewXPartDestination(SafDestination destination) {
        this.destination = destination;
    }

    @Override
    public Reservation reserve(Context context, DownloadRequest request) throws IOException {
        Reservation finalReservation = destination.reserve(context, request);
        if (finalReservation == null) return null;

        String partName = partFileName(finalReservation.fileName(), UUID.randomUUID().toString());
        Uri partUri = DocumentsContract.renameDocument(
                context.getContentResolver(), finalReservation.documentUri(), partName);
        if (partUri == null) throw new IOException("Could not mark download as incomplete");
        return new Reservation(partUri, finalReservation.fileName(), finalReservation.mimeType());
    }

    void complete(Context context, Reservation reservation) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        Uri finalUri = DocumentsContract.renameDocument(
                resolver, reservation.documentUri(), reservation.fileName());
        if (finalUri == null) throw new IOException("Could not finalize download file");
    }

    @Override
    public void discard(Context context, Reservation reservation) {
        destination.discard(context, reservation);
    }

    static String partFileName(String fileName, String token) {
        String suffix = "." + token + ".part";
        int maxPrefixBytes = 255 - suffix.getBytes(StandardCharsets.UTF_8).length;
        String prefix = fileName;
        while (prefix.getBytes(StandardCharsets.UTF_8).length > maxPrefixBytes) {
            prefix = prefix.substring(0, prefix.offsetByCodePoints(prefix.length(), -1));
        }
        return prefix + suffix;
    }
}
