/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.theme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MaterialYouSeedStateTest {
    @Test
    public void parsesHexForms() {
        assertEquals(Integer.valueOf(0xff4285f4), MaterialYouState.parseSeedColor("#4285F4"));
        assertEquals(Integer.valueOf(0xff4285f4), MaterialYouState.parseSeedColor("4285f4"));
        assertEquals(Integer.valueOf(0xffff0000), MaterialYouState.parseSeedColor(" #FF0000 "));
        // Leading zeros are kept and the result is always opaque.
        assertEquals(Integer.valueOf(0xff000000), MaterialYouState.parseSeedColor("#000000"));
    }

    @Test
    public void rejectsInvalid() {
        for (String s : new String[]{"red", "#12345", "#80ff0000", "#gggggg"}) {
            assertNull(s, MaterialYouState.parseSeedColor(s));
        }
        assertNull(MaterialYouState.parseSeedColor(""));
        assertNull(MaterialYouState.parseSeedColor("   "));
        assertNull(MaterialYouState.parseSeedColor(null));
    }

    @Test
    public void rejectsOtherNotations() {
        // Integer.parseInt alone would accept a sign, a 0x prefix or non-ASCII digits.
        for (String s : new String[]{"+42854", "0x4285f4", "##4285f4", "#fff", "４285f4"}) {
            assertNull(s, MaterialYouState.parseSeedColor(s));
            assertNull(s, MaterialYouState.storedSeedColor(s));
        }
    }

    @Test
    public void storedFormIsLowercaseWithoutHash() {
        assertEquals("4285f4", MaterialYouState.storedSeedColor("#4285F4"));
        assertEquals("ff0000", MaterialYouState.storedSeedColor(" #FF0000 "));
        assertEquals("", MaterialYouState.storedSeedColor(""));
        assertEquals("", MaterialYouState.storedSeedColor("  "));
        assertNull(MaterialYouState.storedSeedColor("red"));
        assertNull(MaterialYouState.storedSeedColor(null));
    }

    @Test
    public void storedFormParsesToSameSeed() {
        assertEquals(
                MaterialYouState.parseSeedColor("#4285F4"),
                MaterialYouState.parseSeedColor(MaterialYouState.storedSeedColor("#4285F4"))
        );
    }

    @Test
    public void seedIgnoredWhenMaterialYouOff() {
        assertFalse(MaterialYouState.seedAffectsMode(ThemeMode.BASE));
        assertFalse(MaterialYouState.seedAffectsMode(ThemeMode.AMOLED));
        assertTrue(MaterialYouState.seedAffectsMode(ThemeMode.MATERIAL_YOU));
        assertTrue(MaterialYouState.seedAffectsMode(ThemeMode.AMOLED_MATERIAL_YOU));
    }
}
