/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import androidx.annotation.Nullable;

/**
 * Output size presets for converted GIFs. GIF size grows with pixels times frames, so the
 * smaller presets cap both the longest side and the frame rate.
 *
 * <p>Pure Java so it can be unit tested on the JVM.
 */
enum GifSize {
    ORIGINAL("original", 0, 2),
    MEDIUM("medium", 480, 6),
    SMALL("small", 320, 8);

    static final GifSize DEFAULT = MEDIUM;

    /** Settings value. */
    final String key;
    /** Longest side in pixels, or 0 to keep the video size. */
    final int maxSide;
    /** Shortest frame delay in centiseconds; frames closer together are dropped. */
    final int minDelayCs;

    GifSize(String key, int maxSide, int minDelayCs) {
        this.key = key;
        this.maxSide = maxSide;
        this.minDelayCs = minDelayCs;
    }

    static GifSize fromKey(@Nullable String key) {
        for (GifSize size : values()) {
            if (size.key.equals(key)) return size;
        }
        return DEFAULT;
    }

    /** Output {width, height} for a video frame, never upscaled and never below 1 pixel. */
    int[] outputSize(int width, int height) {
        int longest = Math.max(width, height);
        if (maxSide <= 0 || longest <= maxSide) return new int[]{width, height};
        int scaledWidth = Math.max(1, (int) Math.round((double) width * maxSide / longest));
        int scaledHeight = Math.max(1, (int) Math.round((double) height * maxSide / longest));
        return new int[]{scaledWidth, scaledHeight};
    }

    /**
     * Area-averaging downscale of opaque ARGB pixels: every output pixel is the mean of the
     * source pixels it covers, which keeps detail without the shimmer of point sampling.
     */
    static void downscale(int[] source, int sourceWidth, int sourceHeight,
                          int[] target, int targetWidth, int targetHeight) {
        if (sourceWidth == targetWidth && sourceHeight == targetHeight) {
            System.arraycopy(source, 0, target, 0, targetWidth * targetHeight);
            return;
        }
        int[] xStart = new int[targetWidth];
        int[] xEnd = new int[targetWidth];
        for (int x = 0; x < targetWidth; x++) {
            xStart[x] = (int) ((long) x * sourceWidth / targetWidth);
            xEnd[x] = Math.max(xStart[x] + 1, (int) ((long) (x + 1) * sourceWidth / targetWidth));
        }
        int position = 0;
        for (int y = 0; y < targetHeight; y++) {
            int yStart = (int) ((long) y * sourceHeight / targetHeight);
            int yEnd = Math.max(yStart + 1, (int) ((long) (y + 1) * sourceHeight / targetHeight));
            for (int x = 0; x < targetWidth; x++) {
                int r = 0, g = 0, b = 0, n = 0;
                for (int sy = yStart; sy < yEnd; sy++) {
                    int row = sy * sourceWidth;
                    for (int sx = xStart[x]; sx < xEnd[x]; sx++) {
                        int color = source[row + sx];
                        r += (color >> 16) & 0xFF;
                        g += (color >> 8) & 0xFF;
                        b += color & 0xFF;
                        n++;
                    }
                }
                int half = n / 2;
                target[position++] = 0xFF000000
                        | (((r + half) / n) << 16) | (((g + half) / n) << 8) | ((b + half) / n);
            }
        }
    }
}
