/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;

import app.morphe.extension.instagram.theme.mcu.ColorUtils;
import app.morphe.extension.instagram.theme.mcu.Hct;
import app.morphe.extension.instagram.theme.mcu.TonalPalette;

import org.junit.Test;

public class SeedPaletteTest {
    private static final int SEED = 0xff4285f4;
    private static final int ACCENT1 = 0, ACCENT2 = 1, ACCENT3 = 2, NEUTRAL1 = 3, NEUTRAL2 = 4;
    private static final int SHADE_600 = 8;
    private static final int[] TONES = {100, 99, 95, 90, 80, 70, 60, 50, 40, 30, 20, 10, 0};
    private final SeedPalette palette = new SeedPalette(SEED);

    @Test
    public void shadeMapsToHctTone() throws IOException {
        int c = palette.color(ACCENT1, SHADE_600);
        assertEquals(40.0, ColorUtils.lstarFromArgb(c), 1.0);
    }

    @Test
    public void accentKeepsSeedHue() throws IOException {
        assertEquals(Hct.fromInt(SEED).getHue(),
                Hct.fromInt(palette.color(ACCENT1, SHADE_600)).getHue(), 3.0);
    }

    @Test
    public void accent3RotatesHue60() throws IOException {
        double seedHue = Hct.fromInt(SEED).getHue();
        double hue = Hct.fromInt(palette.color(ACCENT3, SHADE_600)).getHue();
        double delta = ((hue - seedHue) % 360 + 360) % 360;
        assertEquals(60.0, delta, 3.0);
    }

    @Test
    public void extremesAreOpaqueWhiteAndBlack() throws IOException {
        assertEquals(0xffffffff, palette.color(NEUTRAL1, 0));
        assertEquals(0xff000000, palette.color(NEUTRAL1, TONES.length - 1));
    }

    @Test
    public void achromaticSeedsProduceGrayPalettes() throws IOException {
        for (int seed : new int[]{0xff808080, 0xff7f7f80, 0xff000000, 0xffffffff}) {
            SeedPalette gray = new SeedPalette(seed);
            for (int family = ACCENT1; family <= NEUTRAL2; family++) {
                for (int shade = 0; shade < TONES.length; shade++) {
                    int c = gray.color(family, shade);
                    String label = "seed=" + Integer.toHexString(seed) + " " + family + " " + shade
                            + " color=" + Integer.toHexString(c);
                    assertEquals(label, 0xff, c >>> 24);
                    assertEquals(label, TONES[shade], ColorUtils.lstarFromArgb(c), 1.0);
                    int r = (c >> 16) & 0xff, g = (c >> 8) & 0xff, b = c & 0xff;
                    // HCT gives sRGB grays a chroma of up to ~3, so check the channels instead.
                    assertTrue(label, Math.abs(r - g) <= 1 && Math.abs(g - b) <= 1
                            && Math.abs(r - b) <= 1);
                }
            }
        }
    }

    @Test
    public void chromaticSeedKeepsTonalSpotChroma() throws IOException {
        assertEquals(36.0, Hct.fromInt(palette.color(ACCENT1, SHADE_600)).getChroma(), 1.0);
        assertEquals(16.0, Hct.fromInt(palette.color(ACCENT2, SHADE_600)).getChroma(), 1.0);
        assertEquals(8.0, Hct.fromInt(palette.color(NEUTRAL2, SHADE_600)).getChroma(), 1.0);
    }

    @Test
    public void matchesMaterialTonalPalettes() throws IOException {
        double[] chroma = {36, 16, 24, 6, 8};
        boolean yellowToneCovered = false;
        // 0xffcddc39 has a yellow hue; 0xffff9800 has a yellow ACCENT3 hue.
        int[] seeds = {0xff4285f4, 0xffe91e63, 0xff4caf50, 0xffffeb3b, 0xff00bcd4, 0xffcddc39,
                0xffff9800};
        for (int seed : seeds) {
            SeedPalette actual = new SeedPalette(seed);
            for (int family = ACCENT1; family <= NEUTRAL2; family++) {
                double hue = Hct.fromInt(seed).getHue();
                if (family == ACCENT3) hue = (hue + 60) % 360;
                yellowToneCovered |= Hct.isYellow(hue);
                TonalPalette expected = TonalPalette.fromHueAndChroma(hue, chroma[family]);
                for (int i = 0; i < TONES.length; i++) {
                    assertEquals("seed=" + Integer.toHexString(seed) + " " + family + " " + i,
                            expected.tone(TONES[i]), actual.color(family, i));
                }
            }
        }
        assertTrue(yellowToneCovered);
    }
}
