/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import app.morphe.extension.instagram.theme.SeedPalette.Family;

import java.io.IOException;

import org.junit.Test;

public class SeedOverlayTableTest {
    private static final int SEED = 0xff4285f4;
    private static final int SENTINEL = 0x015A0008; // ACCENT1, 600
    private static final int BLACK = 0xff000000;

    /** Padding bytes, Res_value(sentinel), padding, Res_value(black), padding. */
    private static byte[] table(int dataType, int first, int second) {
        byte[] t = new byte[4 + 8 + 3 + 8 + 2];
        put(t, 4, dataType, first);
        put(t, 4 + 8 + 3, 0x1c, second);
        return t;
    }

    private static void put(byte[] t, int off, int dataType, int data) {
        t[off] = 8;
        t[off + 1] = 0;
        t[off + 2] = 0;
        t[off + 3] = (byte) dataType;
        t[off + 4] = (byte) data;
        t[off + 5] = (byte) (data >>> 8);
        t[off + 6] = (byte) (data >>> 16);
        t[off + 7] = (byte) (data >>> 24);
    }

    private static int read(byte[] t, int off) {
        return (t[off + 4] & 0xff) | (t[off + 5] & 0xff) << 8
                | (t[off + 6] & 0xff) << 16 | (t[off + 7] & 0xff) << 24;
    }

    @Test
    public void replacesSentinelWithPaletteColor() throws IOException {
        byte[] out = SeedOverlayTable.apply(table(0x1c, SENTINEL, BLACK), SEED);
        assertEquals(SeedPalette.color(SEED, Family.ACCENT1, 600), read(out, 4));
        assertEquals(BLACK, read(out, 4 + 8 + 3));
    }

    @Test
    public void leavesInputUntouched() throws IOException {
        byte[] in = table(0x1c, SENTINEL, BLACK);
        byte[] copy = in.clone();
        SeedOverlayTable.apply(in, SEED);
        assertArrayEquals(copy, in);
    }

    @Test
    public void ignoresSentinelBytesWithOtherType() throws IOException {
        byte[] in = table(0x10, SENTINEL, SENTINEL);
        // Second value is a real sentinel, so apply succeeds; the first must be untouched.
        byte[] out = SeedOverlayTable.apply(in, SEED);
        assertEquals(SENTINEL, read(out, 4));
        assertEquals(1, SeedOverlayTable.countSentinels(in));
    }

    @Test
    public void noSentinelsThrows() {
        try {
            SeedOverlayTable.apply(table(0x1c, BLACK, BLACK), SEED);
            fail("expected IOException");
        } catch (IOException expected) {
            // ok
        }
    }

    @Test
    public void outOfRangeSentinelThrows() {
        try {
            SeedOverlayTable.apply(table(0x1c, 0x015A0520, BLACK), SEED);
            fail("expected IOException");
        } catch (IOException expected) {
            // ok
        }
    }

    @Test
    public void countsOnlyTypedSentinels() {
        assertEquals(1, SeedOverlayTable.countSentinels(table(0x1c, SENTINEL, BLACK)));
        assertEquals(0, SeedOverlayTable.countSentinels(table(0x10, SENTINEL, BLACK)));
    }

    @Test
    public void shortInputDoesNotOverrun() {
        assertEquals(0, SeedOverlayTable.countSentinels(new byte[5]));
        assertEquals(0, SeedOverlayTable.countSentinels(new byte[0]));
    }
}
