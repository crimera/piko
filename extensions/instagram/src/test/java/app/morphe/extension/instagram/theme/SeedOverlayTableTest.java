/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.io.IOException;

import org.junit.Test;

public class SeedOverlayTableTest {
    private static final int BLUE_600 = 0xff445e91;
    private final SeedPalette palette = new SeedPalette(0xff4285f4);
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
        byte[] out = SeedOverlayTable.apply(table(0x1c, SENTINEL, BLACK), palette);
        assertEquals(BLUE_600, read(out, 4));
        assertEquals(BLACK, read(out, 4 + 8 + 3));
    }

    @Test
    public void leavesInputUntouched() throws IOException {
        byte[] in = table(0x1c, SENTINEL, BLACK);
        byte[] copy = in.clone();
        SeedOverlayTable.apply(in, palette);
        assertArrayEquals(copy, in);
    }

    @Test
    public void ignoresSentinelBytesWithOtherType() throws IOException {
        byte[] in = table(0x10, SENTINEL, SENTINEL);
        // Second value is a real sentinel, so apply succeeds; the first must be untouched.
        byte[] out = SeedOverlayTable.apply(in, palette);
        assertEquals(SENTINEL, read(out, 4));
        assertEquals(BLUE_600, read(out, 4 + 8 + 3));
    }

    @Test
    public void noSentinelsThrows() {
        assertInvalidTable(table(0x1c, BLACK, BLACK));
    }

    @Test
    public void untypedSentinelOnlyThrows() {
        assertInvalidTable(table(0x10, SENTINEL, BLACK));
    }

    @Test
    public void shortInputDoesNotOverrun() {
        assertInvalidTable(new byte[5]);
        assertInvalidTable(new byte[0]);
    }

    private void assertInvalidTable(byte[] table) {
        try {
            SeedOverlayTable.apply(table, palette);
            fail("expected IOException");
        } catch (IOException expected) {
            // ok
        }
    }

    @Test
    public void rejectsUnknownFamilyAndShadeIndependently() {
        assertInvalidTable(table(0x1c, 0x015A0500, SENTINEL));
        assertInvalidTable(table(0x1c, 0x015A000D, SENTINEL));
    }

    @Test
    public void sharesColorsAcrossTablesButNeverBetweenSeeds() throws IOException {
        byte[] first = table(0x1c, SENTINEL, 0x015A040B);
        byte[] second = table(0x1c, 0x015A040B, SENTINEL);
        byte[] light = SeedOverlayTable.apply(first, palette);
        byte[] dark = SeedOverlayTable.apply(second, palette);
        assertEquals(palette.color(4, 11), read(light, 15));
        assertEquals(read(light, 15), read(dark, 4));
        assertEquals(BLUE_600, read(dark, 15));
        byte[] gray = SeedOverlayTable.apply(first, new SeedPalette(0xff808080));
        assertEquals(0xff5e5e5e, read(gray, 4));
    }
}
