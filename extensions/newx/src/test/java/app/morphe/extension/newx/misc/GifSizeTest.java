package app.morphe.extension.newx.misc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class GifSizeTest {
    @Test
    public void presetsCapTheLongestSideWithoutUpscaling() {
        assertArrayEquals(new int[]{800, 462}, GifSize.ORIGINAL.outputSize(800, 462));
        assertArrayEquals(new int[]{480, 277}, GifSize.MEDIUM.outputSize(800, 462));
        assertArrayEquals(new int[]{320, 185}, GifSize.SMALL.outputSize(800, 462));
        // Portrait clips are capped by their height.
        assertArrayEquals(new int[]{360, 480}, GifSize.MEDIUM.outputSize(480, 640));
        // Small clips are left alone.
        assertArrayEquals(new int[]{376, 246}, GifSize.MEDIUM.outputSize(376, 246));
        assertArrayEquals(new int[]{320, 1}, GifSize.SMALL.outputSize(4000, 2));
    }

    @Test
    public void unknownSettingFallsBackToMedium() {
        assertEquals(GifSize.MEDIUM, GifSize.fromKey(null));
        assertEquals(GifSize.MEDIUM, GifSize.fromKey("huge"));
        assertEquals(GifSize.SMALL, GifSize.fromKey("small"));
        assertEquals(GifSize.ORIGINAL, GifSize.fromKey("original"));
    }

    @Test
    public void downscaleAveragesTheCoveredPixels() {
        int black = 0xFF000000;
        int white = 0xFFFFFFFF;
        // 4x2 checkerboard averaged into 2x1: each output pixel covers two black and two white.
        int[] source = {black, white, black, white, white, black, white, black};
        int[] target = new int[2];
        GifSize.downscale(source, 4, 2, target, 2, 1);
        for (int color : target) {
            int gray = color & 0xFF;
            assertTrue("gray " + gray, gray == 127 || gray == 128);
            assertEquals(0xFF, color >>> 24);
        }

        // Same size is a copy.
        int[] copy = new int[8];
        GifSize.downscale(source, 4, 2, copy, 4, 2);
        assertArrayEquals(source, copy);
    }

    @Test
    public void largerMinimumDelayCapsTheFrameRate() {
        // 25 fps for 2 s (frames 4 cs apart): medium keeps every other frame, total time unchanged.
        long[] timestamps = new long[50];
        for (int i = 0; i < timestamps.length; i++) timestamps[i] = i * 40_000L;
        int[] delays = Mp4GifConverter.frameDelays(timestamps, 2_000_000, GifSize.MEDIUM.minDelayCs);
        int kept = 0;
        int total = 0;
        for (int delay : delays) {
            if (delay == 0) continue;
            assertTrue(delay >= GifSize.MEDIUM.minDelayCs);
            kept++;
            total += delay;
        }
        assertEquals(25, kept);
        assertEquals(200, total);
    }
}
