/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

import app.morphe.extension.crimera.downloader.engine.Reservation;
import app.morphe.extension.crimera.downloader.engine.TransferObserver;
import app.morphe.extension.crimera.downloader.engine.TransferOutcome;
import app.morphe.extension.crimera.downloader.model.DownloadRequest;
import app.morphe.extension.newx.settings.NewXLogger;

/**
 * Downloads HLS live stream replay playlists, concatenates MPEG-TS segments,
 * and remuxes them into a standard MP4 container written to the user destination.
 */
final class HlsTransfer {
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final int SAMPLE_BUFFER_SIZE = 1024 * 1024;

    private HlsTransfer() {
    }

    static boolean isHlsUrl(@Nullable String url) {
        if (url == null) return false;
        return url.contains(".m3u8") || url.contains("/live_video_stream/");
    }

    static TransferOutcome download(
            Context context,
            Reservation reservation,
            DownloadRequest request,
            int id,
            TransferObserver observer,
            BooleanSupplier cancelled
    ) {
        List<File> tempTsGroups = new ArrayList<>();
        File tempMp4 = null;
        try {
            checkCancelled(cancelled);

            String mediaPlaylistUrl = resolveMediaPlaylistUrl(request.url());
            NewXLogger.printInfo(() -> "HlsTransfer resolved requestUrl=" + request.url()
                    + " -> mediaPlaylistUrl=" + mediaPlaylistUrl);
            List<List<String>> segmentGroups = extractSegmentGroups(mediaPlaylistUrl);
            int totalSegments = 0;
            for (List<String> group : segmentGroups) {
                totalSegments += group.size();
            }
            if (totalSegments == 0) {
                throw new IOException("No HLS video segments found in playlist: " + mediaPlaylistUrl);
            }
            final int groupCount = segmentGroups.size();
            final int segmentCount = totalSegments;
            NewXLogger.printInfo(() -> "HlsTransfer downloading " + segmentCount
                    + " segments in " + groupCount + " group(s)");

            long totalBytesDownloaded = 0;
            int downloadedSegments = 0;
            byte[] buffer = new byte[BUFFER_SIZE];

            for (int g = 0; g < segmentGroups.size(); g++) {
                List<String> group = segmentGroups.get(g);
                File groupTs = File.createTempFile("piko-hls-g" + g + "-", ".ts", context.getCacheDir());
                tempTsGroups.add(groupTs);
                try (FileOutputStream tsOut = new FileOutputStream(groupTs)) {
                    for (String segmentUrl : group) {
                        checkCancelled(cancelled);
                        totalBytesDownloaded += downloadSegment(segmentUrl, tsOut, buffer, cancelled);
                        downloadedSegments++;
                        // Approximate total bytes estimated based on average segment size so far
                        long avgSegmentSize = totalBytesDownloaded / downloadedSegments;
                        long estimatedTotal = avgSegmentSize * totalSegments;
                        observer.onProgress(totalBytesDownloaded, estimatedTotal);
                    }
                }
            }

            checkCancelled(cancelled);

            // Remux MPEG-TS discontinuity groups into a single standard MP4
            tempMp4 = File.createTempFile("piko-hls-", ".mp4", context.getCacheDir());
            remuxTsGroupsToMp4(tempTsGroups, tempMp4, cancelled);
            final long finalTsBytes = totalBytesDownloaded;
            final long finalMp4Bytes = tempMp4.length();
            NewXLogger.printInfo(() -> "HlsTransfer remuxed tsBytes=" + finalTsBytes
                    + " mp4Bytes=" + finalMp4Bytes
                    + " groups=" + groupCount
                    + " url=" + mediaPlaylistUrl);

            checkCancelled(cancelled);

            // Copy final MP4 to SAF document destination
            Uri docUri = reservation.documentUri();
            if (docUri == null) {
                throw new IOException("No document URI available on reservation");
            }

            try (InputStream in = new FileInputStream(tempMp4);
                 OutputStream out = context.getContentResolver().openOutputStream(docUri, "rwt")) {
                if (out == null) throw new IOException("Cannot open document output stream: " + docUri);
                byte[] copyBuf = new byte[BUFFER_SIZE];
                int read;
                while ((read = in.read(copyBuf)) != -1) {
                    checkCancelled(cancelled);
                    out.write(copyBuf, 0, read);
                }
            }

            return TransferOutcome.saved();
        } catch (CancellationException e) {
            NewXLogger.printInfo(() -> "HLS stream download was cancelled");
            return TransferOutcome.cancelled();
        } catch (Exception e) {
            NewXLogger.printException(() -> "HLS stream download failed", e);
            return TransferOutcome.failed(e);
        } finally {
            for (File tempTs : tempTsGroups) {
                if (tempTs != null && tempTs.exists()) tempTs.delete();
            }
            if (tempMp4 != null && tempMp4.exists()) tempMp4.delete();
        }
    }

    private static String resolveMediaPlaylistUrl(String url) throws IOException {
        String content = BroadcastStreamResolver.fetchHttp(url, null);
        if (content == null) throw new IOException("Could not fetch playlist from " + url);
        return findMasterVariantUrl(url, content);
    }

    static String findMasterVariantUrl(String url, String content) {
        if (content.contains("#EXT-X-STREAM-INF")) {
            // Master playlist: pick first variant URL following #EXT-X-STREAM-INF.
            String[] lines = content.split("\n");
            boolean expectingVariant = false;
            for (String raw : lines) {
                String line = raw.trim();
                if (line.startsWith("#EXT-X-STREAM-INF:")) {
                    expectingVariant = true;
                } else if (expectingVariant && !line.startsWith("#") && !line.isEmpty()) {
                    return URI.create(url).resolve(line).toString();
                }
            }
        }
        return url;
    }

    private static List<List<String>> extractSegmentGroups(String mediaPlaylistUrl) throws IOException {
        String content = BroadcastStreamResolver.fetchHttp(mediaPlaylistUrl, null);
        if (content == null) throw new IOException("Could not fetch media playlist from " + mediaPlaylistUrl);
        return parseSegmentGroups(mediaPlaylistUrl, content);
    }

    static List<String> parseSegmentUrls(String mediaPlaylistUrl, String content) throws IOException {
        List<String> all = new ArrayList<>();
        for (List<String> group : parseSegmentGroups(mediaPlaylistUrl, content)) {
            all.addAll(group);
        }
        return all;
    }

    static List<List<String>> parseSegmentGroups(String mediaPlaylistUrl, String content) throws IOException {
        List<List<String>> groups = new ArrayList<>();
        List<String> current = new ArrayList<>();
        URI base = URI.create(mediaPlaylistUrl);
        String[] lines = content.split("\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("#EXT-X-KEY:") && !line.contains("METHOD=NONE")) {
                throw new IOException("Encrypted HLS streams are not supported: " + line);
            }
            if (line.startsWith("#EXT-X-MAP:")) {
                throw new IOException("fMP4/CMAF HLS streams with #EXT-X-MAP are not supported");
            }
            if (line.equals("#EXT-X-DISCONTINUITY")) {
                if (!current.isEmpty()) {
                    groups.add(current);
                    current = new ArrayList<>();
                }
                continue;
            }
            if (!line.isEmpty() && !line.startsWith("#")) {
                current.add(base.resolve(line).toString());
            }
        }
        if (!current.isEmpty()) {
            groups.add(current);
        }
        return groups;
    }

    private static long downloadSegment(String segmentUrl, OutputStream out, byte[] buffer,
                                        BooleanSupplier cancelled) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(segmentUrl).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Mobile)");

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code + " for segment " + segmentUrl);
            }

            long total = 0;
            try (InputStream in = conn.getInputStream()) {
                int read;
                while ((read = in.read(buffer)) != -1) {
                    checkCancelled(cancelled);
                    out.write(buffer, 0, read);
                    total += read;
                }
            }
            return total;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static void remuxTsGroupsToMp4(List<File> sourceGroups, File destMp4, BooleanSupplier cancelled)
            throws IOException {
        MediaMuxer muxer = null;
        try {
            muxer = new MediaMuxer(destMp4.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            Map<String, Integer> muxerTrackByMime = new HashMap<>();
            Map<Integer, Long> lastPtsByTrack = new HashMap<>();
            boolean muxerStarted = false;
            ByteBuffer buffer = ByteBuffer.allocateDirect(SAMPLE_BUFFER_SIZE);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long runningOffsetUs = 0;
            int totalWritten = 0;
            int totalSkipped = 0;

            for (int g = 0; g < sourceGroups.size(); g++) {
                checkCancelled(cancelled);
                File groupFile = sourceGroups.get(g);
                MediaExtractor extractor = new MediaExtractor();
                try {
                    extractor.setDataSource(groupFile.getAbsolutePath());
                    int trackCount = extractor.getTrackCount();
                    if (trackCount == 0) {
                        if (g == 0) throw new IOException("No tracks found in MPEG-TS stream");
                        continue;
                    }

                    Map<Integer, Integer> extractorToMuxer = new HashMap<>(trackCount);
                    Map<Integer, String> trackMime = new HashMap<>(trackCount);
                    for (int i = 0; i < trackCount; i++) {
                        MediaFormat format = extractor.getTrackFormat(i);
                        String mime = format.getString(MediaFormat.KEY_MIME);
                        if (mime == null || (!mime.startsWith("video/") && !mime.startsWith("audio/"))) {
                            continue;
                        }
                        Integer muxerTrack = muxerTrackByMime.get(mime);
                        if (muxerTrack == null && !muxerStarted) {
                            muxerTrack = muxer.addTrack(format);
                            muxerTrackByMime.put(mime, muxerTrack);
                        }
                        if (muxerTrack != null) {
                            extractor.selectTrack(i);
                            extractorToMuxer.put(i, muxerTrack);
                            trackMime.put(muxerTrack, mime);
                        }
                    }

                    if (!muxerStarted) {
                        if (muxerTrackByMime.isEmpty()) {
                            throw new IOException("No compatible audio/video tracks found in stream");
                        }
                        muxer.start();
                        muxerStarted = true;
                    }

                    long groupFirstPtsUs = -1;
                    long groupMaxPtsUs = -1;
                    int groupWritten = 0;
                    int groupSkipped = 0;

                    while (!cancelled.getAsBoolean()) {
                        int sampleTrack = extractor.getSampleTrackIndex();
                        if (sampleTrack < 0) break;

                        Integer muxTrack = extractorToMuxer.get(sampleTrack);
                        if (muxTrack != null) {
                            buffer.clear();
                            int sampleSize = extractor.readSampleData(buffer, 0);
                            long rawPtsUs = extractor.getSampleTime();
                            if (sampleSize < 0 || rawPtsUs < 0) {
                                groupSkipped++;
                                extractor.advance();
                                continue;
                            }
                            if (groupFirstPtsUs < 0) {
                                groupFirstPtsUs = rawPtsUs;
                            }
                            long remappedPtsUs = remapTimestampUs(rawPtsUs, groupFirstPtsUs, runningOffsetUs);
                            String mime = trackMime.get(muxTrack);
                            boolean isAudio = mime != null && mime.startsWith("audio/");
                            Long lastPtsUs = lastPtsByTrack.get(muxTrack);
                            if (shouldSkipSample(isAudio, sampleSize, rawPtsUs, remappedPtsUs, lastPtsUs)) {
                                groupSkipped++;
                                extractor.advance();
                                continue;
                            }
                            info.offset = 0;
                            info.size = sampleSize;
                            info.presentationTimeUs = remappedPtsUs;
                            info.flags = extractor.getSampleFlags();
                            try {
                                muxer.writeSampleData(muxTrack, buffer, info);
                            } catch (IllegalStateException e) {
                                final int groupIdx = g;
                                final int failIdx = groupWritten;
                                final long prevPts = lastPtsUs != null ? lastPtsUs : -1L;
                                final long failedPts = remappedPtsUs;
                                NewXLogger.printInfo(() -> "HlsTransfer writeSampleData failed: group=" + groupIdx
                                        + " track=" + muxTrack
                                        + " mime=" + mime
                                        + " sampleIdx=" + failIdx
                                        + " pts=" + failedPts
                                        + " rawPts=" + rawPtsUs
                                        + " prevPts=" + prevPts
                                        + " size=" + sampleSize
                                        + " flags=" + info.flags);
                                throw e;
                            }
                            lastPtsByTrack.put(muxTrack, remappedPtsUs);
                            if (rawPtsUs > groupMaxPtsUs) {
                                groupMaxPtsUs = rawPtsUs;
                            }
                            groupWritten++;
                        }
                        extractor.advance();
                    }

                    if (groupFirstPtsUs >= 0 && groupMaxPtsUs >= groupFirstPtsUs) {
                        runningOffsetUs += (groupMaxPtsUs - groupFirstPtsUs) + 33_333L;
                    }
                    totalWritten += groupWritten;
                    totalSkipped += groupSkipped;
                } finally {
                    extractor.release();
                }
            }

            final int finalWritten = totalWritten;
            final int finalSkipped = totalSkipped;
            NewXLogger.printInfo(() -> "HlsTransfer muxed samples=" + finalWritten + " skipped=" + finalSkipped);

            checkCancelled(cancelled);
            if (!muxerStarted) {
                throw new IOException("No compatible audio/video tracks found in stream");
            }
            muxer.stop();
        } finally {
            if (muxer != null) {
                try {
                    muxer.release();
                } catch (Exception ignored) {
                }
            }
        }
    }

    static long remapTimestampUs(long rawPtsUs, long groupFirstPtsUs, long runningOffsetUs) {
        long remapped = (rawPtsUs - groupFirstPtsUs) + runningOffsetUs;
        return Math.max(remapped, runningOffsetUs);
    }

    static boolean shouldSkipSample(
            boolean isAudio,
            int sampleSize,
            long rawPtsUs,
            long remappedPtsUs,
            @Nullable Long lastPtsUs
    ) {
        if (sampleSize < 0 || rawPtsUs < 0) return true;
        return isAudio && lastPtsUs != null && remappedPtsUs <= lastPtsUs;
    }

    private static void checkCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) {
            throw new CancellationException("HLS download cancelled");
        }
    }
}
