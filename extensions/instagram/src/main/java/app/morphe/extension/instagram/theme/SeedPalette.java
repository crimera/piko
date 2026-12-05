/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import app.morphe.extension.instagram.theme.mcu.Hct;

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

    // Below this seed chroma the hue is noise (grays, black, white), so all families are gray.
    private static final double ACHROMATIC_SEED_CHROMA = 5.0;

    private static final int SENTINEL_PREFIX = 0x015A;

    private SeedPalette() {}

    public static int color(int seedArgb, Family family, int shade) {
        int index = shadeIndex(shade);
        Hct seed = Hct.fromInt(seedArgb);
        double hue = seed.getHue();
        if (family == Family.ACCENT3) hue = (hue + 60) % 360;
        double chroma = seed.getChroma() < ACHROMATIC_SEED_CHROMA ? 0 : CHROMA[family.ordinal()];
        return 0xff000000 | tone(hue, chroma, TONES[index]);
    }

    /**
     * Same color as {@code TonalPalette.fromHueAndChroma(hue, chroma).tone(tone)}, without the
     * key color search that {@code fromHueAndChroma} runs and that is not needed here.
     */
    private static int tone(double hue, double chroma, int tone) {
        if (tone == 99 && Hct.isYellow(hue)) {
            return averageArgb(tone(hue, chroma, 98), tone(hue, chroma, 100));
        }
        return Hct.from(hue, chroma, tone).toInt();
    }

    /** Copy of {@code TonalPalette.averageArgb}, which is private. */
    private static int averageArgb(int argb1, int argb2) {
        int red1 = (argb1 >>> 16) & 0xff;
        int green1 = (argb1 >>> 8) & 0xff;
        int blue1 = argb1 & 0xff;
        int red2 = (argb2 >>> 16) & 0xff;
        int green2 = (argb2 >>> 8) & 0xff;
        int blue2 = argb2 & 0xff;
        int red = Math.round((red1 + red2) / 2f);
        int green = Math.round((green1 + green2) / 2f);
        int blue = Math.round((blue1 + blue2) / 2f);
        return (255 << 24 | (red & 255) << 16 | (green & 255) << 8 | (blue & 255)) >>> 0;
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
