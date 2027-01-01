/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import androidx.annotation.Nullable;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * Converts a GIF-class MP4 (X stores every "GIF" as a silent looping H.264 clip) into an
 * animated GIF file.
 *
 * <p>Two decoding passes: the first records every frame's timestamp and feeds a sample of its
 * pixels into one palette for the whole animation; the second maps each kept frame onto that
 * palette and appends it. Frames closer together than {@link #MIN_DELAY_CS} are dropped, because
 * GIF timing is in centiseconds and viewers slow down shorter delays. Memory stays at one frame.
 */
final class Mp4GifConverter {
    /** Shortest frame delay viewers honor; 2 cs caps the animation at 50 fps. */
    static final int MIN_DELAY_CS = 2;

    /** Roughly this many pixels per frame go into the palette histogram. */
    private static final int PALETTE_SAMPLES_PER_FRAME = 20_000;

    private Mp4GifConverter() {
    }

    /**
     * Writes {@code target} as a GIF of the video in {@code source}.
     *
     * @throws CancellationException when {@code cancelled} becomes true
     */
    static void convert(File source, File target, GifSize gifSize, BooleanSupplier cancelled,
                        @Nullable StringBuilder report) throws IOException {
        long startedAt = System.currentTimeMillis();

        // Pass 1: timestamps, frame size and the palette, sampled from the scaled frames.
        GifQuantizer quantizer = new GifQuantizer();
        long[][] timestamps = {new long[64]};
        int[] size = {0, 0, 0, 0}; // source width, height; output width, height
        int[][] scaled = {null};
        int[] sample = new int[PALETTE_SAMPLES_PER_FRAME + 1];
        VideoFrameDecoder.Result scan = VideoFrameDecoder.decode(source, (index, ptsUs, width, height, argb) -> {
            if (index == 0) {
                int[] output = gifSize.outputSize(width, height);
                size[0] = width;
                size[1] = height;
                size[2] = output[0];
                size[3] = output[1];
                scaled[0] = new int[output[0] * output[1]];
            } else if (width != size[0] || height != size[1]) {
                throw new IOException("Frame size changed from " + size[0] + "x" + size[1]
                        + " to " + width + "x" + height);
            }
            if (index >= timestamps[0].length) timestamps[0] = Arrays.copyOf(timestamps[0], index * 2);
            timestamps[0][index] = ptsUs;
            int[] pixels = scaled[0];
            GifSize.downscale(argb, width, height, pixels, size[2], size[3]);
            int step = Math.max(1, pixels.length / PALETTE_SAMPLES_PER_FRAME) | 1;
            int count = 0;
            for (int i = (index * 7) % step; i < pixels.length && count < sample.length; i += step) {
                sample[count++] = pixels[i];
            }
            quantizer.addSample(sample, count);
        }, cancelled);
        if (scan.frames == 0) throw new IOException("The video has no frames");
        int sourceWidth = size[0];
        int sourceHeight = size[1];
        int width = size[2];
        int height = size[3];
        int[] palette = quantizer.buildPalette();
        int[] delays = frameDelays(Arrays.copyOf(timestamps[0], scan.frames), scan.durationUs,
                gifSize.minDelayCs);

        // Pass 2: scale, map and write every kept frame.
        int[] pixels = scaled[0];
        byte[] indices = new byte[width * height];
        int[] written = {0};
        try (OutputStream output = new BufferedOutputStream(new FileOutputStream(target), 64 * 1024)) {
            GifWriter writer = new GifWriter(output, width, height, palette);
            VideoFrameDecoder.decode(source, (index, ptsUs, frameWidth, frameHeight, argb) -> {
                if (index >= delays.length || delays[index] <= 0) return;
                if (frameWidth != sourceWidth || frameHeight != sourceHeight) {
                    throw new IOException("Frame size changed between passes");
                }
                GifSize.downscale(argb, sourceWidth, sourceHeight, pixels, width, height);
                quantizer.map(pixels, width, height, indices);
                writer.writeFrame(indices, delays[index]);
                written[0]++;
            }, cancelled);
            if (written[0] == 0) throw new IOException("No frames were written");
            writer.finish();
        }

        if (report != null) {
            report.append("gif: ").append(gifSize.key).append(", ")
                    .append(sourceWidth).append('x').append(sourceHeight).append(" -> ")
                    .append(width).append('x').append(height)
                    .append(", ").append(written[0]).append(" of ").append(scan.frames)
                    .append(" frames, ").append(palette.length).append(" colors, ")
                    .append(target.length()).append(" bytes in ")
                    .append(System.currentTimeMillis() - startedAt).append(" ms\n");
        }
    }

    /**
     * Delay in centiseconds for each frame, or 0 for a frame that is dropped, from the frames'
     * presentation times. The last frame lasts until {@code durationUs} when the container gives
     * a usable duration, otherwise as long as the average frame. Times are rounded once against
     * the first frame, so rounding never accumulates drift.
     */
    static int[] frameDelays(long[] presentationUs, long durationUs) {
        return frameDelays(presentationUs, durationUs, MIN_DELAY_CS);
    }

    /** {@link #frameDelays(long[], long)} with a larger minimum delay, which caps the frame rate. */
    static int[] frameDelays(long[] presentationUs, long durationUs, int minDelayCs) {
        int count = presentationUs.length;
        int[] delays = new int[count];
        if (count == 0) return delays;

        long first = presentationUs[0];
        long last = presentationUs[count - 1];
        long averageUs = count > 1 ? (last - first) / (count - 1) : 100_000;
        long endUs = first + durationUs;
        if (durationUs <= 0 || endUs <= last) endUs = last + Math.max(averageUs, 10_000);
        long endCs = Math.round((endUs - first) / 10_000.0);

        long lastKept = 0;
        int lastKeptIndex = 0;
        for (int index = 1; index < count; index++) {
            long startCs = Math.round((presentationUs[index] - first) / 10_000.0);
            if (startCs - lastKept >= minDelayCs) {
                delays[lastKeptIndex] = (int) (startCs - lastKept);
                lastKept = startCs;
                lastKeptIndex = index;
            }
        }
        delays[lastKeptIndex] = (int) Math.max(minDelayCs, endCs - lastKept);
        return delays;
    }
}
