package app.morphe.extension.newx.misc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Decodes what {@link GifWriter} produces with an independent minimal GIF decoder (Android unit
 * tests have no javax.imageio), composites the delta frames the way a viewer does, and checks
 * every frame against the indices that went in.
 */
public final class GifWriterTest {
    private static final int[] GRAY_PALETTE = new int[254];

    static {
        for (int i = 0; i < GRAY_PALETTE.length; i++) {
            GRAY_PALETTE[i] = (i << 16) | (i << 8) | i;
        }
    }

    @Test
    public void framesRoundTripThroughAnIndependentDecoder() throws Exception {
        int width = 37;
        int height = 23;
        Random random = new Random(7);
        List<byte[]> frames = new ArrayList<>();
        // Noise stresses the LZW table resets; the later frames change only partly or not at all.
        frames.add(randomFrame(random, width * height, 254));
        byte[] partial = frames.get(0).clone();
        for (int y = 5; y < 12; y++) {
            for (int x = 3; x < 30; x++) partial[y * width + x] = (byte) random.nextInt(254);
        }
        frames.add(partial);
        frames.add(partial.clone());
        frames.add(randomFrame(random, width * height, 4));

        byte[] gif = encode(width, height, frames, new int[]{5, 7, 2, 100});
        List<byte[]> decoded = decodeComposited(gif, width, height);

        assertEquals(frames.size(), decoded.size());
        for (int i = 0; i < frames.size(); i++) {
            assertArrayEquals("frame " + i, frames.get(i), decoded.get(i));
        }
        assertEquals(List.of(5, 7, 2, 100), delays(gif));
    }

    @Test
    public void largeFrameExercisesTwelveBitCodesAndClears() throws Exception {
        int width = 640;
        int height = 360;
        Random random = new Random(11);
        List<byte[]> frames = List.of(randomFrame(random, width * height, 254), gradientFrame(width, height));

        byte[] gif = encode(width, height, frames, new int[]{3, 3});
        List<byte[]> decoded = decodeComposited(gif, width, height);

        assertArrayEquals(frames.get(0), decoded.get(0));
        assertArrayEquals(frames.get(1), decoded.get(1));
    }

    @Test
    public void unchangedFrameIsTinyAndStillTimed() throws Exception {
        int width = 200;
        int height = 100;
        byte[] frame = gradientFrame(width, height);
        byte[] single = encode(width, height, List.of(frame), new int[]{4});
        byte[] repeated = encode(width, height, List.of(frame, frame.clone()), new int[]{4, 6});

        assertTrue("an unchanged frame should cost only a few bytes",
                repeated.length - single.length < 32);
        assertEquals(List.of(4, 6), delays(repeated));
    }

    @Test
    public void quantizerKeepsTransparentIndexFreeAndMatchesFlatColors() {
        int[] colors = {0xFF0000, 0x00FF00, 0x0000FF, 0xFFFFFF, 0x000000};
        int[] pixels = new int[colors.length * 64];
        for (int i = 0; i < pixels.length; i++) pixels[i] = 0xFF000000 | colors[i / 64];

        GifQuantizer quantizer = new GifQuantizer();
        quantizer.addSample(pixels, pixels.length);
        int[] palette = quantizer.buildPalette();
        assertEquals(colors.length, palette.length);

        byte[] indices = new byte[pixels.length];
        quantizer.map(pixels, 64, colors.length, indices);
        for (int i = 0; i < pixels.length; i++) {
            int index = indices[i] & 0xFF;
            assertTrue(index < GifQuantizer.MAX_COLORS);
            assertEquals("pixel " + i, colors[i / 64], palette[index]);
        }
    }

    @Test
    public void quantizerCapsPaletteAndStaysCloseOnGradients() {
        int width = 256;
        int height = 64;
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                pixels[y * width + x] = 0xFF000000 | (x << 16) | ((y * 4) << 8) | (255 - x);
            }
        }
        GifQuantizer quantizer = new GifQuantizer();
        quantizer.addSample(pixels, pixels.length);
        int[] palette = quantizer.buildPalette();
        assertTrue(palette.length <= GifQuantizer.MAX_COLORS);

        byte[] indices = new byte[pixels.length];
        quantizer.map(pixels, width, height, indices);
        long error = 0;
        for (int i = 0; i < pixels.length; i++) {
            int a = pixels[i];
            int b = palette[indices[i] & 0xFF];
            error += Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF))
                    + Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF))
                    + Math.abs((a & 0xFF) - (b & 0xFF));
        }
        double meanPerChannel = error / (pixels.length * 3.0);
        assertTrue("mean channel error " + meanPerChannel, meanPerChannel < 12);
    }

    @Test
    public void frameDelaysFollowTimestampsAndDropFramesFasterThanFiftyFps() {
        // 60 fps for one second: 100 cs, every kept frame at least 2 cs.
        int[] delays = Mp4GifConverter.frameDelays(evenTimestamps(60, 1_000_000), 1_000_000);
        int total = 0;
        int kept = 0;
        for (int delay : delays) {
            if (delay == 0) continue;
            assertTrue(delay >= Mp4GifConverter.MIN_DELAY_CS);
            total += delay;
            kept++;
        }
        assertEquals(100, total);
        assertTrue(kept <= 50 && kept >= 30);

        // 15 fps keeps every frame and the total duration.
        int[] slow = Mp4GifConverter.frameDelays(evenTimestamps(30, 2_000_000), 2_000_000);
        int sum = 0;
        for (int delay : slow) {
            assertTrue(delay >= 6 && delay <= 7);
            sum += delay;
        }
        assertEquals(200, sum);

        // Uneven timestamps are honored, and a missing duration falls back to the average frame.
        assertArrayEquals(new int[]{10, 30, 20},
                Mp4GifConverter.frameDelays(new long[]{0, 100_000, 400_000}, -1));
        assertArrayEquals(new int[]{50}, Mp4GifConverter.frameDelays(new long[]{0}, 500_000));
        // Streams that start late are measured from their first frame.
        assertArrayEquals(new int[]{4, 4}, Mp4GifConverter.frameDelays(new long[]{1_000_000, 1_040_000}, 80_000));
    }

    private static long[] evenTimestamps(int frames, long durationUs) {
        long[] timestamps = new long[frames];
        for (int i = 0; i < frames; i++) timestamps[i] = i * durationUs / frames;
        return timestamps;
    }

    private static byte[] encode(int width, int height, List<byte[]> frames, int[] delays) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        GifWriter writer = new GifWriter(out, width, height, GRAY_PALETTE);
        for (int i = 0; i < frames.size(); i++) writer.writeFrame(frames.get(i), delays[i]);
        writer.finish();
        return out.toByteArray();
    }

    private static byte[] randomFrame(Random random, int size, int colors) {
        byte[] frame = new byte[size];
        for (int i = 0; i < size; i++) frame[i] = (byte) random.nextInt(colors);
        return frame;
    }

    private static byte[] gradientFrame(int width, int height) {
        byte[] frame = new byte[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) frame[y * width + x] = (byte) ((x + y) % 254);
        }
        return frame;
    }

    /** Applies each sub-image over the canvas, skipping transparent pixels (disposal 1). */
    private static List<byte[]> decodeComposited(byte[] gif, int width, int height) {
        List<byte[]> result = new ArrayList<>();
        byte[] canvas = new byte[width * height];
        for (Frame frame : MiniGifDecoder.decode(gif)) {
            for (int y = 0; y < frame.height; y++) {
                for (int x = 0; x < frame.width; x++) {
                    int index = frame.pixels[y * frame.width + x] & 0xFF;
                    if (frame.transparentIndex == index) continue;
                    canvas[(frame.top + y) * width + frame.left + x] = (byte) index;
                }
            }
            result.add(canvas.clone());
        }
        return result;
    }

    private static List<Integer> delays(byte[] gif) {
        List<Integer> delays = new ArrayList<>();
        for (Frame frame : MiniGifDecoder.decode(gif)) delays.add(frame.delay);
        return delays;
    }

    private static final class Frame {
        int left, top, width, height, delay;
        int transparentIndex = -1;
        byte[] pixels;
    }

    /** Spec-following GIF89a decoder written independently of the encoder under test. */
    private static final class MiniGifDecoder {
        private final byte[] data;
        private int position;

        private MiniGifDecoder(byte[] data) {
            this.data = data;
        }

        static List<Frame> decode(byte[] data) {
            return new MiniGifDecoder(data).frames();
        }

        private int u8() {
            return data[position++] & 0xFF;
        }

        private int u16() {
            return u8() | (u8() << 8);
        }

        private List<Frame> frames() {
            assertEquals("GIF89a", new String(data, 0, 6, java.nio.charset.StandardCharsets.US_ASCII));
            position = 6;
            u16();
            u16();
            int packed = u8();
            u8();
            u8();
            if ((packed & 0x80) != 0) position += 3 * (1 << ((packed & 7) + 1));

            List<Frame> frames = new ArrayList<>();
            int delay = 0;
            int transparent = -1;
            while (true) {
                int marker = u8();
                if (marker == 0x3B) return frames;
                if (marker == 0x21) {
                    int label = u8();
                    if (label == 0xF9) {
                        assertEquals(4, u8());
                        int flags = u8();
                        delay = u16();
                        int index = u8();
                        transparent = (flags & 1) != 0 ? index : -1;
                        assertEquals(0, u8());
                    } else {
                        skipSubBlocks();
                    }
                } else if (marker == 0x2C) {
                    Frame frame = new Frame();
                    frame.left = u16();
                    frame.top = u16();
                    frame.width = u16();
                    frame.height = u16();
                    int imagePacked = u8();
                    if ((imagePacked & 0x80) != 0) position += 3 * (1 << ((imagePacked & 7) + 1));
                    frame.delay = delay;
                    frame.transparentIndex = transparent;
                    int minCodeSize = u8();
                    frame.pixels = lzw(minCodeSize, readSubBlocks(), frame.width * frame.height);
                    frames.add(frame);
                    delay = 0;
                    transparent = -1;
                } else {
                    throw new AssertionError("Unexpected block 0x" + Integer.toHexString(marker));
                }
            }
        }

        private void skipSubBlocks() {
            int size;
            while ((size = u8()) != 0) position += size;
        }

        private byte[] readSubBlocks() {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            int size;
            while ((size = u8()) != 0) {
                out.write(data, position, size);
                position += size;
            }
            return out.toByteArray();
        }

        private static byte[] lzw(int minCodeSize, byte[] input, int pixelCount) {
            int clear = 1 << minCodeSize;
            int end = clear + 1;
            int[] prefix = new int[4096];
            byte[] suffix = new byte[4096];
            int[] length = new int[4096];
            for (int i = 0; i < clear; i++) {
                suffix[i] = (byte) i;
                length[i] = 1;
            }
            byte[] out = new byte[pixelCount];
            int outPos = 0;
            int codeSize = minCodeSize + 1;
            int next = clear + 2;
            int previous = -1;
            long bits = 0;
            int bitCount = 0;
            int inPos = 0;
            byte[] stack = new byte[4096];
            while (true) {
                while (bitCount < codeSize) {
                    if (inPos >= input.length) throw new AssertionError("LZW data ended without an end code");
                    bits |= (long) (input[inPos++] & 0xFF) << bitCount;
                    bitCount += 8;
                }
                int code = (int) (bits & ((1 << codeSize) - 1));
                bits >>>= codeSize;
                bitCount -= codeSize;

                if (code == clear) {
                    codeSize = minCodeSize + 1;
                    next = clear + 2;
                    previous = -1;
                    continue;
                }
                if (code == end) {
                    assertEquals("pixel count", pixelCount, outPos);
                    return out;
                }

                int emit = code;
                byte first;
                int stackSize = 0;
                if (code >= next) {
                    if (code != next || previous < 0) throw new AssertionError("Bad LZW code " + code);
                    emit = previous;
                }
                int walk = emit;
                while (walk >= clear) {
                    stack[stackSize++] = suffix[walk];
                    walk = prefix[walk];
                }
                stack[stackSize++] = suffix[walk];
                first = suffix[walk];
                for (int i = stackSize - 1; i >= 0; i--) out[outPos++] = stack[i];
                if (code >= next) out[outPos++] = first;

                if (previous >= 0 && next < 4096) {
                    prefix[next] = previous;
                    suffix[next] = first;
                    length[next] = length[previous] + 1;
                    next++;
                    if (next == (1 << codeSize) && codeSize < 12) codeSize++;
                }
                previous = code;
            }
        }
    }
}
