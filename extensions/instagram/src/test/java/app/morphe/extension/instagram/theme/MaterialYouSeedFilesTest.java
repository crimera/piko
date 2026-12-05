/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

public class MaterialYouSeedFilesTest {
    private static final int SEED = 0xff4285f4;

    @Test
    public void seedFileNameIsPerModeAndColor() {
        assertEquals(
                "piko-amoled-material-you-seed-4285f4.arsc",
                MaterialYouThemeAPI31.seedOverlayFileName("piko-amoled-material-you", SEED)
        );
        assertEquals(
                "piko-material-you-light-seed-4285f4.arsc",
                MaterialYouThemeAPI31.seedOverlayFileName("piko-material-you-light", SEED)
        );
        // Alpha is dropped and leading zeros are kept.
        assertEquals(
                "piko-material-you-dark-seed-0000ff.arsc",
                MaterialYouThemeAPI31.seedOverlayFileName("piko-material-you-dark", 0xff0000ff)
        );
    }

    @Test
    public void staleSeedFilesExcludeCurrent() {
        String[] existing = {
                "piko-material-you-light.arsc",
                "piko-material-you-light-seed-4285f4.arsc",
                "piko-material-you-dark-seed-ff0000.arsc"
        };

        assertEquals(
                Collections.singletonList("piko-material-you-dark-seed-ff0000.arsc"),
                MaterialYouThemeAPI31.staleSeedFiles(existing, SEED)
        );
        assertEquals(
                Arrays.asList(
                        "piko-material-you-light-seed-4285f4.arsc",
                        "piko-material-you-dark-seed-ff0000.arsc"
                ),
                MaterialYouThemeAPI31.staleSeedFiles(existing, null)
        );
    }

    @Test
    public void staleSeedFilesIgnoreUnrelatedAndTemporaryFiles() {
        String[] existing = {
                "piko-amoled.arsc",
                "piko-material-you-dark-seed-ff0000.arsc.123456.tmp",
                "other-seed-ff0000.arsc",
                "piko-material-you-dark-seed-ff00.arsc"
        };

        assertTrue(MaterialYouThemeAPI31.staleSeedFiles(existing, null).isEmpty());
        assertTrue(MaterialYouThemeAPI31.staleSeedFiles(null, SEED).isEmpty());
    }
}
