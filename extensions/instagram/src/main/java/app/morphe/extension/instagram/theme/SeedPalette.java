/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import app.morphe.extension.instagram.theme.mcu.Hct;
import app.morphe.extension.instagram.theme.mcu.TonalPalette;

/**
 * Generates the Android 12 Material You tonal palettes (TonalSpot style) from a seed color.
 * Palette entries can also be encoded as sentinel values and resolved later.
 */
public final class SeedPalette {
    public enum Family { ACCENT1, ACCENT2, ACCENT3, NEUTRAL1, NEUTRAL2 }

    /** Android shade names, in order. The index is stored in sentinels. */
    public static final int[] SHADES = {0, 10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000};

    /** HCT tone for each entry of {@link #SHADES}. */
    private static final int[] TONES = {100, 99, 95, 90, 80, 70, 60, 50, 40, 30, 20, 10, 0};

    private static final double[] CHROMA = {36, 16, 24, 6, 8};

    private static final int SENTINEL_PREFIX = 0x015A;

    private SeedPalette() {}

    public static int color(int seedArgb, Family family, int shade) {
        int index = shadeIndex(shade);
        double hue = Hct.fromInt(seedArgb).getHue();
        if (family == Family.ACCENT3) hue = (hue + 60) % 360;
        int argb = TonalPalette.fromHueAndChroma(hue, CHROMA[family.ordinal()]).tone(TONES[index]);
        return 0xff000000 | argb;
    }

    public static int sentinel(Family family, int shade) {
        return (SENTINEL_PREFIX << 16) | (family.ordinal() << 8) | shadeIndex(shade);
    }

    public static boolean isSentinel(int argb) {
        return (argb >>> 16) == SENTINEL_PREFIX;
    }

    public static int resolveSentinel(int seedArgb, int sentinel) {
        Family family = Family.values()[(sentinel >>> 8) & 0xff];
        return color(seedArgb, family, SHADES[sentinel & 0xff]);
    }

    private static int shadeIndex(int shade) {
        for (int i = 0; i < SHADES.length; i++) {
            if (SHADES[i] == shade) return i;
        }
        throw new IllegalArgumentException("Unknown shade: " + shade);
    }
}
