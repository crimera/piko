/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import app.morphe.extension.instagram.theme.SeedPalette.Family;
import app.morphe.extension.instagram.theme.mcu.ColorUtils;
import app.morphe.extension.instagram.theme.mcu.Hct;
import app.morphe.extension.instagram.theme.mcu.TonalPalette;

import org.junit.Test;

public class SeedPaletteTest {
    private static final int SEED = 0xff4285f4;
    // HCT tone expected for each entry of SeedPalette.SHADES.
    private static final int[] TONES = {100, 99, 95, 90, 80, 70, 60, 50, 40, 30, 20, 10, 0};

    @Test
    public void shadeMapsToHctTone() {
        int c = SeedPalette.color(SEED, Family.ACCENT1, 600);
        assertEquals(40.0, ColorUtils.lstarFromArgb(c), 1.0);
    }

    @Test
    public void accentKeepsSeedHue() {
        assertEquals(Hct.fromInt(SEED).getHue(),
                Hct.fromInt(SeedPalette.color(SEED, Family.ACCENT1, 600)).getHue(), 3.0);
    }

    @Test
    public void accent3RotatesHue60() {
        double seedHue = Hct.fromInt(SEED).getHue();
        double hue = Hct.fromInt(SeedPalette.color(SEED, Family.ACCENT3, 600)).getHue();
        double delta = ((hue - seedHue) % 360 + 360) % 360;
        assertEquals(60.0, delta, 3.0);
    }

    @Test
    public void extremesAreOpaqueWhiteAndBlack() {
        assertEquals(0xffffffff, SeedPalette.color(SEED, Family.NEUTRAL1, 0));
        assertEquals(0xff000000, SeedPalette.color(SEED, Family.NEUTRAL1, 1000));
    }

    @Test
    public void lowChromaSeedsProduceValidPalettes() {
        for (int seed : new int[]{0xff808080, 0xff000000, 0xffffffff}) {
            for (Family f : Family.values()) {
                for (int i = 0; i < SeedPalette.SHADES.length; i++) {
                    int c = SeedPalette.color(seed, f, SeedPalette.SHADES[i]);
                    assertEquals(0xff, c >>> 24);
                    double lstar = ColorUtils.lstarFromArgb(c);
                    assertFalse(Double.isNaN(lstar));
                    assertEquals("seed=" + Integer.toHexString(seed) + " " + f + " "
                            + SeedPalette.SHADES[i], TONES[i], lstar, 1.0);
                }
            }
        }
    }

    @Test
    public void achromaticSeedsProduceGrayPalettes() {
        for (int seed : new int[]{0xff808080, 0xff7f7f80, 0xff000000, 0xffffffff}) {
            for (Family f : Family.values()) {
                for (int shade : SeedPalette.SHADES) {
                    int c = SeedPalette.color(seed, f, shade);
                    String label = "seed=" + Integer.toHexString(seed) + " " + f + " " + shade
                            + " color=" + Integer.toHexString(c);
                    int r = (c >> 16) & 0xff, g = (c >> 8) & 0xff, b = c & 0xff;
                    // HCT gives sRGB grays a chroma of up to ~3, so check the channels instead.
                    assertTrue(label, Math.abs(r - g) <= 1 && Math.abs(g - b) <= 1
                            && Math.abs(r - b) <= 1);
                }
            }
        }
    }

    @Test
    public void chromaticSeedKeepsTonalSpotChroma() {
        assertEquals(36.0, Hct.fromInt(SeedPalette.color(SEED, Family.ACCENT1, 600)).getChroma(), 1.0);
        assertEquals(16.0, Hct.fromInt(SeedPalette.color(SEED, Family.ACCENT2, 600)).getChroma(), 1.0);
        assertEquals(8.0, Hct.fromInt(SeedPalette.color(SEED, Family.NEUTRAL2, 600)).getChroma(), 1.0);
    }

    @Test
    public void matchesMaterialTonalPalettes() {
        // TonalSpot chroma per family, in Family order.
        double[] chroma = {36, 16, 24, 6, 8};
        boolean yellowToneCovered = false;
        // 0xffcddc39 has a yellow hue; 0xffff9800 has a yellow ACCENT3 hue.
        int[] seeds = {0xff4285f4, 0xffe91e63, 0xff4caf50, 0xffffeb3b, 0xff00bcd4, 0xffcddc39,
                0xffff9800};
        for (int seed : seeds) {
            for (Family f : Family.values()) {
                double hue = Hct.fromInt(seed).getHue();
                if (f == Family.ACCENT3) hue = (hue + 60) % 360;
                yellowToneCovered |= Hct.isYellow(hue);
                TonalPalette palette = TonalPalette.fromHueAndChroma(hue, chroma[f.ordinal()]);
                for (int i = 0; i < SeedPalette.SHADES.length; i++) {
                    assertEquals("seed=" + Integer.toHexString(seed) + " " + f + " "
                                    + SeedPalette.SHADES[i],
                            0xff000000 | palette.tone(TONES[i]),
                            SeedPalette.color(seed, f, SeedPalette.SHADES[i]));
                }
            }
        }
        // Tone 99 of a yellow hue is a special case in TonalPalette.
        assertTrue(yellowToneCovered);
    }

    @Test
    public void sentinelRoundTrip() {
        int s = SeedPalette.sentinel(Family.ACCENT1, 600);
        assertEquals(0x015A0008, s);
        assertTrue(SeedPalette.isSentinel(s));
        assertFalse(SeedPalette.isSentinel(0xff000000));
        assertEquals(SeedPalette.color(SEED, Family.ACCENT1, 600),
                SeedPalette.resolveSentinel(SEED, s));
    }

    @Test
    public void sentinelEncodesFamilyAndShadeIndex() {
        // Must match the sentinels the patch writes into the overlay tables.
        assertEquals(0x015A040B, SeedPalette.sentinel(Family.NEUTRAL2, 900));
        assertEquals(0x015A0200, SeedPalette.sentinel(Family.ACCENT3, 0));
    }

    @Test(expected = IllegalArgumentException.class)
    public void unknownShadeRejected() {
        SeedPalette.color(SEED, Family.ACCENT1, 650);
    }
}
