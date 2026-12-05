/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import java.io.IOException;

/**
 * Replaces seed color sentinels in a compiled resource table (.arsc) with palette colors.
 * Sentinels are stored as Res_value entries of type TYPE_INT_COLOR_ARGB8.
 */
final class SeedOverlayTable {
    private static final int RES_VALUE_SIZE = 8;
    private static final int TYPE_INT_COLOR_ARGB8 = 0x1c;

    private SeedOverlayTable() {}

    /** Returns a copy of {@code table} with every sentinel resolved for {@code seedArgb}. */
    static byte[] apply(byte[] table, int seedArgb) throws IOException {
        byte[] out = table.clone();
        int[] cache = new int[SeedPalette.Family.values().length * SeedPalette.SHADES.length];
        int found = 0;
        for (int i = 0; i + RES_VALUE_SIZE <= out.length; i++) {
            if (!isColorValue(out, i)) continue;
            int data = readInt(out, i + 4);
            if (!SeedPalette.isSentinel(data)) continue;

            int family = (data >>> 8) & 0xff;
            int shade = data & 0xff;
            if (family >= SeedPalette.Family.values().length || shade >= SeedPalette.SHADES.length) {
                throw new IOException("Invalid sentinel 0x" + Integer.toHexString(data) + " at offset " + i);
            }
            int slot = family * SeedPalette.SHADES.length + shade;
            // Resolved colors are opaque, so 0 means "not resolved yet".
            if (cache[slot] == 0) cache[slot] = SeedPalette.resolveSentinel(seedArgb, data);
            writeInt(out, i + 4, cache[slot]);
            found++;
        }
        if (found == 0) throw new IOException("No seed color sentinels found in overlay table");
        return out;
    }

    static int countSentinels(byte[] table) {
        int count = 0;
        for (int i = 0; i + RES_VALUE_SIZE <= table.length; i++) {
            if (isColorValue(table, i) && SeedPalette.isSentinel(readInt(table, i + 4))) count++;
        }
        return count;
    }

    private static boolean isColorValue(byte[] t, int i) {
        return t[i] == RES_VALUE_SIZE && t[i + 1] == 0 && t[i + 2] == 0
                && (t[i + 3] & 0xff) == TYPE_INT_COLOR_ARGB8;
    }

    private static int readInt(byte[] t, int off) {
        return (t[off] & 0xff) | (t[off + 1] & 0xff) << 8
                | (t[off + 2] & 0xff) << 16 | (t[off + 3] & 0xff) << 24;
    }

    private static void writeInt(byte[] t, int off, int v) {
        t[off] = (byte) v;
        t[off + 1] = (byte) (v >>> 8);
        t[off + 2] = (byte) (v >>> 16);
        t[off + 3] = (byte) (v >>> 24);
    }
}
