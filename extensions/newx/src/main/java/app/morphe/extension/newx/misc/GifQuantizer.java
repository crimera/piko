/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds one palette for a whole clip and maps frames onto it.
 *
 * <p>The palette comes from a median cut over a 15-bit color histogram fed with sample frames,
 * so every frame shares the same colors and the animation does not flicker between palettes.
 * Frames are mapped with ordered (Bayer) dithering: unlike error diffusion it is position-stable,
 * so a pixel that does not change between frames maps to the same index. That keeps animations
 * free of crawling noise and lets {@link GifWriter} turn unchanged pixels transparent.
 *
 * <p>Pure Java so it can be unit tested on the JVM.
 */
final class GifQuantizer {
    /** Palette entries available to colors; index 255 stays free for transparency. */
    static final int MAX_COLORS = 255;

    private static final int HIST_BITS = 5;
    private static final int HIST_SIDE = 1 << HIST_BITS;
    private static final int HIST_SIZE = HIST_SIDE * HIST_SIDE * HIST_SIDE;

    private static final int CACHE_BITS = 6;
    private static final int CACHE_SHIFT = 8 - CACHE_BITS;

    /** Dither spread in 8-bit channel units, from -DITHER/2 to +DITHER/2. */
    private static final int DITHER = 24;

    private static final int[] BAYER_8X8 = {
            0, 32, 8, 40, 2, 34, 10, 42,
            48, 16, 56, 24, 50, 18, 58, 26,
            12, 44, 4, 36, 14, 46, 6, 38,
            60, 28, 52, 20, 62, 30, 54, 22,
            3, 35, 11, 43, 1, 33, 9, 41,
            51, 19, 59, 27, 49, 17, 57, 25,
            15, 47, 7, 39, 13, 45, 5, 37,
            63, 31, 55, 23, 61, 29, 53, 21,
    };

    // Perceptual channel weights for nearest-color distance.
    private static final int WEIGHT_R = 2;
    private static final int WEIGHT_G = 4;
    private static final int WEIGHT_B = 3;

    private final long[] count = new long[HIST_SIZE];
    private final long[] sumR = new long[HIST_SIZE];
    private final long[] sumG = new long[HIST_SIZE];
    private final long[] sumB = new long[HIST_SIZE];

    private int[] palette;
    /** Nearest palette index + 1 per 18-bit color key; 0 means not computed yet. */
    private int[] cache;
    private final int[] ditherOffset = new int[64];

    GifQuantizer() {
        for (int i = 0; i < 64; i++) {
            ditherOffset[i] = (BAYER_8X8[i] * DITHER) / 64 - DITHER / 2;
        }
    }

    /** Adds the opaque RGB of {@code length} ARGB pixels to the palette histogram. */
    void addSample(int[] argb, int length) {
        if (palette != null) throw new IllegalStateException("The palette is already built");
        for (int i = 0; i < length; i++) {
            int color = argb[i];
            int r = (color >> 16) & 0xFF;
            int g = (color >> 8) & 0xFF;
            int b = color & 0xFF;
            int bin = ((r >> 3) << (2 * HIST_BITS)) | ((g >> 3) << HIST_BITS) | (b >> 3);
            count[bin]++;
            sumR[bin] += r;
            sumG[bin] += g;
            sumB[bin] += b;
        }
    }

    /** Builds the palette from the samples; returns at most {@link #MAX_COLORS} RGB entries. */
    int[] buildPalette() {
        if (palette != null) return palette;

        List<Box> boxes = new ArrayList<>(MAX_COLORS);
        Box all = new Box(0, HIST_SIDE - 1, 0, HIST_SIDE - 1, 0, HIST_SIDE - 1);
        if (shrink(all)) boxes.add(all);

        while (boxes.size() < MAX_COLORS) {
            Box target = null;
            long bestScore = 0;
            for (Box box : boxes) {
                if (!box.splittable()) continue;
                long score = box.population * box.longestWeightedSide();
                if (score > bestScore) {
                    bestScore = score;
                    target = box;
                }
            }
            if (target == null) break;
            Box other = split(target);
            if (other == null) break;
            boxes.add(other);
        }

        int[] colors = new int[Math.max(1, boxes.size())];
        for (int i = 0; i < boxes.size(); i++) {
            colors[i] = boxes.get(i).averageColor();
        }
        palette = colors;
        cache = new int[1 << (3 * CACHE_BITS)];
        return palette;
    }

    /**
     * Maps {@code width * height} ARGB pixels to palette indices with ordered dithering.
     * Indices are always below {@link #MAX_COLORS}.
     */
    void map(int[] argb, int width, int height, byte[] out) {
        if (palette == null) throw new IllegalStateException("Build the palette first");
        int[] colors = palette;
        int[] nearest = cache;
        int position = 0;
        for (int y = 0; y < height; y++) {
            int row = (y & 7) << 3;
            for (int x = 0; x < width; x++, position++) {
                int color = argb[position];
                int offset = ditherOffset[row | (x & 7)];
                int r = clamp(((color >> 16) & 0xFF) + offset);
                int g = clamp(((color >> 8) & 0xFF) + offset);
                int b = clamp((color & 0xFF) + offset);
                int key = ((r >> CACHE_SHIFT) << (2 * CACHE_BITS))
                        | ((g >> CACHE_SHIFT) << CACHE_BITS)
                        | (b >> CACHE_SHIFT);
                int index = nearest[key] - 1;
                if (index < 0) {
                    index = nearestIndex(colors, r, g, b);
                    nearest[key] = index + 1;
                }
                out[position] = (byte) index;
            }
        }
    }

    private static int nearestIndex(int[] colors, int r, int g, int b) {
        int best = 0;
        int bestDistance = Integer.MAX_VALUE;
        for (int i = 0; i < colors.length; i++) {
            int color = colors[i];
            int dr = ((color >> 16) & 0xFF) - r;
            int dg = ((color >> 8) & 0xFF) - g;
            int db = (color & 0xFF) - b;
            int distance = WEIGHT_R * dr * dr + WEIGHT_G * dg * dg + WEIGHT_B * db * db;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    private static int clamp(int value) {
        return value < 0 ? 0 : Math.min(value, 255);
    }

    private static int bin(int r, int g, int b) {
        return (r << (2 * HIST_BITS)) | (g << HIST_BITS) | b;
    }

    /** Tightens the box to its non-empty bins; false when it holds no samples. */
    private boolean shrink(Box box) {
        int r0 = HIST_SIDE, r1 = -1, g0 = HIST_SIDE, g1 = -1, b0 = HIST_SIDE, b1 = -1;
        long population = 0;
        for (int r = box.r0; r <= box.r1; r++) {
            for (int g = box.g0; g <= box.g1; g++) {
                for (int b = box.b0; b <= box.b1; b++) {
                    long n = count[bin(r, g, b)];
                    if (n == 0) continue;
                    population += n;
                    if (r < r0) r0 = r;
                    if (r > r1) r1 = r;
                    if (g < g0) g0 = g;
                    if (g > g1) g1 = g;
                    if (b < b0) b0 = b;
                    if (b > b1) b1 = b;
                }
            }
        }
        if (population == 0) return false;
        box.r0 = r0;
        box.r1 = r1;
        box.g0 = g0;
        box.g1 = g1;
        box.b0 = b0;
        box.b1 = b1;
        box.population = population;
        return true;
    }

    /** Splits the box at the population median of its longest side; returns the upper half. */
    private Box split(Box box) {
        int axis = box.longestAxis();
        int lo = box.lo(axis);
        int hi = box.hi(axis);
        long[] slices = new long[hi - lo + 1];
        for (int r = box.r0; r <= box.r1; r++) {
            for (int g = box.g0; g <= box.g1; g++) {
                for (int b = box.b0; b <= box.b1; b++) {
                    long n = count[bin(r, g, b)];
                    if (n == 0) continue;
                    int value = axis == 0 ? r : axis == 1 ? g : b;
                    slices[value - lo] += n;
                }
            }
        }

        long half = box.population / 2;
        long running = 0;
        int cut = lo;
        for (int value = lo; value < hi; value++) {
            running += slices[value - lo];
            cut = value;
            if (running >= half) break;
        }

        Box upper = box.copy();
        box.setHi(axis, cut);
        upper.setLo(axis, cut + 1);
        boolean lowerFilled = shrink(box);
        boolean upperFilled = shrink(upper);
        if (!lowerFilled || !upperFilled) {
            // A cut leaves samples on both sides because both ends of a shrunk box hold samples.
            throw new IllegalStateException("Median cut produced an empty box");
        }
        return upper;
    }

    private final class Box {
        int r0, r1, g0, g1, b0, b1;
        long population;

        Box(int r0, int r1, int g0, int g1, int b0, int b1) {
            this.r0 = r0;
            this.r1 = r1;
            this.g0 = g0;
            this.g1 = g1;
            this.b0 = b0;
            this.b1 = b1;
        }

        Box copy() {
            Box copy = new Box(r0, r1, g0, g1, b0, b1);
            copy.population = population;
            return copy;
        }

        boolean splittable() {
            return r1 > r0 || g1 > g0 || b1 > b0;
        }

        long longestWeightedSide() {
            return Math.max((long) (r1 - r0) * WEIGHT_R,
                    Math.max((long) (g1 - g0) * WEIGHT_G, (long) (b1 - b0) * WEIGHT_B)) + 1;
        }

        int longestAxis() {
            int r = (r1 - r0) * WEIGHT_R;
            int g = (g1 - g0) * WEIGHT_G;
            int b = (b1 - b0) * WEIGHT_B;
            if (g >= r && g >= b) return 1;
            if (r >= b) return 0;
            return 2;
        }

        int lo(int axis) {
            return axis == 0 ? r0 : axis == 1 ? g0 : b0;
        }

        int hi(int axis) {
            return axis == 0 ? r1 : axis == 1 ? g1 : b1;
        }

        void setLo(int axis, int value) {
            if (axis == 0) r0 = value;
            else if (axis == 1) g0 = value;
            else b0 = value;
        }

        void setHi(int axis, int value) {
            if (axis == 0) r1 = value;
            else if (axis == 1) g1 = value;
            else b1 = value;
        }

        int averageColor() {
            long n = 0, r = 0, g = 0, b = 0;
            for (int ri = r0; ri <= r1; ri++) {
                for (int gi = g0; gi <= g1; gi++) {
                    for (int bi = b0; bi <= b1; bi++) {
                        int bin = bin(ri, gi, bi);
                        n += count[bin];
                        r += sumR[bin];
                        g += sumG[bin];
                        b += sumB[bin];
                    }
                }
            }
            if (n == 0) return 0;
            int red = (int) ((r + n / 2) / n);
            int green = (int) ((g + n / 2) / n);
            int blue = (int) ((b + n / 2) / n);
            return (red << 16) | (green << 8) | blue;
        }
    }
}
