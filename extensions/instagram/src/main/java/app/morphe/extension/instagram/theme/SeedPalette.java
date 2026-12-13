/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import java.io.IOException;

import app.morphe.extension.instagram.theme.mcu.ColorUtils;
import app.morphe.extension.instagram.theme.mcu.Hct;
import app.morphe.extension.instagram.theme.mcu.HctSolver;

/** One TonalSpot palette shared by the light, dark and AMOLED tables of a single selection. */
final class SeedPalette {
    // Index order matches seedFamilies and seedShades in ThemeSeedOverlay.kt.
    private static final int ACCENT3 = 2;
    private static final int[] CHROMA = {36, 16, 24, 6, 8};
    private static final int[] TONES = {100, 99, 95, 90, 80, 70, 60, 50, 40, 30, 20, 10, 0};

    final int seedArgb;
    private final Hct seed;
    private final int[][] colors = new int[CHROMA.length][TONES.length];

    SeedPalette(int seedArgb) {
        this.seedArgb = seedArgb;
        seed = Hct.fromInt(seedArgb);
    }

    int color(int family, int shade) throws IOException {
        if (family < 0 || family >= CHROMA.length || shade < 0 || shade >= TONES.length) {
            throw new IOException("Invalid seed palette family " + family + " or shade index " + shade);
        }
        // All generated colors are opaque, so zero is an unused slot.
        if (colors[family][shade] == 0) {
            double hue = seed.getHue();
            if (family == ACCENT3) hue = (hue + 60) % 360;
            // Near gray the hue is noise. Keep every family neutral.
            double chroma = seed.getChroma() < 5 ? 0 : CHROMA[family];
            colors[family][shade] = tone(hue, chroma, TONES[shade]);
        }
        return colors[family][shade];
    }

    private static int tone(double hue, double chroma, int tone) {
        // Match TonalPalette's yellow correction without searching for a key color.
        if (tone == 99 && Hct.isYellow(hue)) {
            return averageArgb(HctSolver.solveToInt(hue, chroma, 98), 0xffffffff);
        }
        return HctSolver.solveToInt(hue, chroma, tone);
    }

    private static int averageArgb(int a, int b) {
        return ColorUtils.argbFromRgb(
                Math.round((ColorUtils.redFromArgb(a) + ColorUtils.redFromArgb(b)) / 2f),
                Math.round((ColorUtils.greenFromArgb(a) + ColorUtils.greenFromArgb(b)) / 2f),
                Math.round((ColorUtils.blueFromArgb(a) + ColorUtils.blueFromArgb(b)) / 2f)
        );
    }
}
