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

import app.morphe.extension.instagram.theme.MaterialYouState.Seeds;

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
    public void cleanupKeepsBothActiveColors() {
        String[] files = {"piko-material-you-light-white-seed-4285f4.arsc",
                "piko-material-you-dark-seed-9c27b0.arsc", "piko-amoled-material-you-seed-9c27b0.arsc",
                "piko-material-you-dark-seed-2196f3.arsc"};
        assertEquals(Collections.singletonList(files[3]),
                MaterialYouThemeAPI31.staleSeedFiles(files, new Seeds(SEED, 0xff9c27b0, true)));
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
                MaterialYouThemeAPI31.staleSeedFiles(existing, new Seeds(SEED, SEED, false))
        );
        assertEquals(
                Arrays.asList(
                        "piko-material-you-light-seed-4285f4.arsc",
                        "piko-material-you-dark-seed-ff0000.arsc"
                ),
                MaterialYouThemeAPI31.staleSeedFiles(existing, new Seeds(null, null, false))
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

        assertTrue(MaterialYouThemeAPI31.staleSeedFiles(existing, new Seeds(null, null, false)).isEmpty());
        assertTrue(MaterialYouThemeAPI31.staleSeedFiles(null, new Seeds(SEED, SEED, false)).isEmpty());
    }
}
