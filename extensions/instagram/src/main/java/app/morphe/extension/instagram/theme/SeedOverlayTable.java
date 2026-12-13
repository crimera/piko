/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Resolves the patch's 0x015A[fam][shade] markers only in ARGB8 Res_value entries. */
final class SeedOverlayTable {
    private static final int RES_VALUE_SIZE = 8;
    private static final int TYPE_INT_COLOR_ARGB8 = 0x1c;

    private SeedOverlayTable() {}

    static byte[] apply(byte[] table, SeedPalette palette) throws IOException {
        ByteBuffer out = ByteBuffer.wrap(table.clone()).order(ByteOrder.LITTLE_ENDIAN);
        boolean found = false;
        for (int i = 0; i + RES_VALUE_SIZE <= table.length; i++) {
            if (table[i] != RES_VALUE_SIZE || table[i + 1] != 0 || table[i + 2] != 0
                    || table[i + 3] != TYPE_INT_COLOR_ARGB8) continue;
            int data = out.getInt(i + 4);
            if ((data >>> 16) != 0x015A) continue;

            out.putInt(i + 4, palette.color((data >>> 8) & 0xff, data & 0xff));
            found = true;
        }
        if (!found) throw new IOException("No seed color sentinels found in overlay table");
        return out.array();
    }
}
