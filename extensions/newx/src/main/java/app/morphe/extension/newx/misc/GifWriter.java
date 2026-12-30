/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * Streams an endlessly looping GIF89a animation with one global palette.
 *
 * <p>Frames are written as deltas: after the first frame only the bounding box of changed pixels
 * is stored, and pixels inside it that did not change use the transparent index, so the previous
 * frame shows through (disposal "do not dispose"). Static backgrounds then compress to almost
 * nothing. Index {@link #TRANSPARENT_INDEX} is reserved and must not be used by frame pixels.
 *
 * <p>Pure Java so it can be unit tested on the JVM.
 */
final class GifWriter {
    static final int TRANSPARENT_INDEX = 255;

    private final OutputStream out;
    private final int width;
    private final int height;
    private final Lzw lzw;
    private byte[] previous;
    private byte[] scratch;
    private boolean finished;

    GifWriter(OutputStream out, int width, int height, int[] palette) throws IOException {
        if (width <= 0 || height <= 0 || width > 0xFFFF || height > 0xFFFF) {
            throw new IllegalArgumentException("Unsupported GIF size " + width + "x" + height);
        }
        if (palette.length == 0 || palette.length > TRANSPARENT_INDEX) {
            throw new IllegalArgumentException("Palette must hold 1 to 255 colors");
        }
        this.out = out;
        this.width = width;
        this.height = height;
        this.lzw = new Lzw(out);

        out.write(new byte[]{'G', 'I', 'F', '8', '9', 'a'});
        writeShort(width);
        writeShort(height);
        // Global color table present, 8 bits of color resolution, 256 entries (2^(7+1)).
        out.write(0x80 | 0x70 | 0x07);
        out.write(0); // background color index
        out.write(0); // pixel aspect ratio
        for (int i = 0; i < 256; i++) {
            int color = i < palette.length ? palette[i] : 0;
            out.write((color >> 16) & 0xFF);
            out.write((color >> 8) & 0xFF);
            out.write(color & 0xFF);
        }
        // NETSCAPE2.0 application extension: loop forever.
        out.write(0x21);
        out.write(0xFF);
        out.write(11);
        out.write(new byte[]{'N', 'E', 'T', 'S', 'C', 'A', 'P', 'E', '2', '.', '0'});
        out.write(3);
        out.write(1);
        writeShort(0);
        out.write(0);
    }

    /**
     * Appends a full-size frame of palette indices, shown for {@code delayCentiseconds}.
     * The writer keeps its own copy of the frame for the next delta.
     */
    void writeFrame(byte[] indices, int delayCentiseconds) throws IOException {
        if (finished) throw new IllegalStateException("The GIF is already finished");
        int size = width * height;
        if (indices.length < size) throw new IllegalArgumentException("Frame is smaller than the GIF");
        int delay = Math.max(0, Math.min(0xFFFF, delayCentiseconds));

        if (previous == null) {
            writeImage(indices, 0, 0, width, height, delay, false);
            previous = Arrays.copyOf(indices, size);
            scratch = new byte[size];
            return;
        }

        int left = width, right = -1, top = height, bottom = -1;
        for (int y = 0; y < height; y++) {
            int row = y * width;
            for (int x = 0; x < width; x++) {
                if (indices[row + x] != previous[row + x]) {
                    if (x < left) left = x;
                    if (x > right) right = x;
                    if (y < top) top = y;
                    bottom = y;
                }
            }
        }

        if (right < 0) {
            // Nothing changed: a single transparent pixel keeps the frame's timing.
            scratch[0] = (byte) TRANSPARENT_INDEX;
            writeImage(scratch, 0, 0, 1, 1, delay, true);
            return;
        }

        int boxWidth = right - left + 1;
        int boxHeight = bottom - top + 1;
        int position = 0;
        for (int y = top; y <= bottom; y++) {
            int row = y * width;
            for (int x = left; x <= right; x++) {
                byte value = indices[row + x];
                scratch[position++] = value == previous[row + x] ? (byte) TRANSPARENT_INDEX : value;
            }
            System.arraycopy(indices, row + left, previous, row + left, boxWidth);
        }
        writeImage(scratch, left, top, boxWidth, boxHeight, delay, true);
    }

    /** Writes the trailer. The stream is left open. */
    void finish() throws IOException {
        if (finished) return;
        finished = true;
        out.write(0x3B);
        out.flush();
    }

    private void writeImage(byte[] pixels, int left, int top, int imageWidth, int imageHeight,
                            int delay, boolean transparent) throws IOException {
        // Graphic control extension: disposal 1 (leave in place), optional transparency.
        out.write(0x21);
        out.write(0xF9);
        out.write(4);
        out.write((1 << 2) | (transparent ? 1 : 0));
        writeShort(delay);
        out.write(transparent ? TRANSPARENT_INDEX : 0);
        out.write(0);

        // Image descriptor: no local color table, not interlaced.
        out.write(0x2C);
        writeShort(left);
        writeShort(top);
        writeShort(imageWidth);
        writeShort(imageHeight);
        out.write(0);

        lzw.encode(pixels, imageWidth * imageHeight);
    }

    private void writeShort(int value) throws IOException {
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
    }

    /** GIF-flavored LZW with 8-bit pixels, variable code width up to 12 bits, and 255-byte sub-blocks. */
    private static final class Lzw {
        private static final int MIN_CODE_SIZE = 8;
        private static final int CLEAR_CODE = 1 << MIN_CODE_SIZE;
        private static final int END_CODE = CLEAR_CODE + 1;
        private static final int MAX_BITS = 12;
        private static final int MAX_MAX_CODE = 1 << MAX_BITS;
        private static final int HASH_SIZE = 5003;
        private static final int HASH_SHIFT = 4;

        private final OutputStream out;
        private final int[] hashKeys = new int[HASH_SIZE];
        private final int[] hashCodes = new int[HASH_SIZE];
        private final byte[] block = new byte[255];
        private int blockLength;

        private int bits;
        private int maxCode;
        private int freeCode;
        private boolean clearPending;
        private int accumulator;
        private int accumulatorBits;

        Lzw(OutputStream out) {
            this.out = out;
        }

        void encode(byte[] pixels, int length) throws IOException {
            out.write(MIN_CODE_SIZE);
            blockLength = 0;
            accumulator = 0;
            accumulatorBits = 0;
            bits = MIN_CODE_SIZE + 1;
            maxCode = (1 << bits) - 1;
            freeCode = CLEAR_CODE + 2;
            clearPending = false;
            Arrays.fill(hashKeys, -1);

            output(CLEAR_CODE);
            int prefix = pixels[0] & 0xFF;
            outer:
            for (int position = 1; position < length; position++) {
                int next = pixels[position] & 0xFF;
                int key = (next << MAX_BITS) + prefix;
                int slot = (next << HASH_SHIFT) ^ prefix;
                if (hashKeys[slot] == key) {
                    prefix = hashCodes[slot];
                    continue;
                }
                if (hashKeys[slot] >= 0) {
                    int step = slot == 0 ? 1 : HASH_SIZE - slot;
                    do {
                        slot -= step;
                        if (slot < 0) slot += HASH_SIZE;
                        if (hashKeys[slot] == key) {
                            prefix = hashCodes[slot];
                            continue outer;
                        }
                    } while (hashKeys[slot] >= 0);
                }
                output(prefix);
                prefix = next;
                if (freeCode < MAX_MAX_CODE) {
                    hashCodes[slot] = freeCode++;
                    hashKeys[slot] = key;
                } else {
                    Arrays.fill(hashKeys, -1);
                    freeCode = CLEAR_CODE + 2;
                    clearPending = true;
                    output(CLEAR_CODE);
                }
            }
            output(prefix);
            output(END_CODE);
        }

        private void output(int code) throws IOException {
            accumulator &= (1 << accumulatorBits) - 1;
            accumulator |= code << accumulatorBits;
            accumulatorBits += bits;
            while (accumulatorBits >= 8) {
                writeByte(accumulator & 0xFF);
                accumulator >>>= 8;
                accumulatorBits -= 8;
            }

            if (freeCode > maxCode || clearPending) {
                if (clearPending) {
                    bits = MIN_CODE_SIZE + 1;
                    maxCode = (1 << bits) - 1;
                    clearPending = false;
                } else {
                    bits++;
                    maxCode = bits == MAX_BITS ? MAX_MAX_CODE : (1 << bits) - 1;
                }
            }

            if (code == END_CODE) {
                while (accumulatorBits > 0) {
                    writeByte(accumulator & 0xFF);
                    accumulator >>>= 8;
                    accumulatorBits -= 8;
                }
                accumulatorBits = 0;
                flushBlock();
                out.write(0); // block terminator
            }
        }

        private void writeByte(int value) throws IOException {
            block[blockLength++] = (byte) value;
            if (blockLength == block.length) flushBlock();
        }

        private void flushBlock() throws IOException {
            if (blockLength == 0) return;
            out.write(blockLength);
            out.write(block, 0, blockLength);
            blockLength = 0;
        }
    }
}
