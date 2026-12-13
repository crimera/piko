package app.morphe.extension.newx.misc;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class NativeTextSelectionMenuTest {
    private static long packRange(int start, int end) {
        return (((long) start) << 32) | (end & 0xFFFFFFFFL);
    }

    @Test
    public void extractsForwardAndReversedSelectionRanges() {
        assertEquals("world", NativeTextSelectionMenu.extractSelectedText("hello world", packRange(6, 11)));
        assertEquals("world", NativeTextSelectionMenu.extractSelectedText("hello world", packRange(11, 6)));
    }

    @Test
    public void returnsNullForCollapsedEmptyOrOutOfBoundsRanges() {
        assertNull(NativeTextSelectionMenu.extractSelectedText(null, packRange(0, 1)));
        assertNull(NativeTextSelectionMenu.extractSelectedText("", packRange(0, 0)));
        assertNull(NativeTextSelectionMenu.extractSelectedText("hello", packRange(2, 2)));
        assertNull(NativeTextSelectionMenu.extractSelectedText("hello", packRange(-1, 3)));
        assertNull(NativeTextSelectionMenu.extractSelectedText("hello", packRange(0, 10)));
    }

    @Test
    public void allowsAllProcessTextAppsWhenSettingIsUnset() {
        assertTrue(NativeTextSelectionMenu.isAllowedByProcessTextManager(
                null,
                "com.deepl.mobiletranslator.MiniTranslatorActivity"
        ));
    }

    @Test
    public void filtersProcessTextAppsUsingSamsungSettingList() {
        String setting = "com.google.android.apps.translate#"
                + "com.deepl.mobiletranslator.MiniTranslatorActivity#";
        assertTrue(NativeTextSelectionMenu.isAllowedByProcessTextManager(
                setting,
                "com.deepl.mobiletranslator.MiniTranslatorActivity"
        ));
        assertFalse(NativeTextSelectionMenu.isAllowedByProcessTextManager(
                setting,
                "org.example.DisabledProcessTextActivity"
        ));
        assertFalse(NativeTextSelectionMenu.isAllowedByProcessTextManager(
                "",
                "com.deepl.mobiletranslator.MiniTranslatorActivity"
        ));
        assertFalse(NativeTextSelectionMenu.isAllowedByProcessTextManager(setting, null));
        assertFalse(NativeTextSelectionMenu.isAllowedByProcessTextManager(setting, ""));
    }

    @Test
    public void matchesOnlyExactSamsungSettingEntries() {
        String setting = "com.deepl.mobiletranslator.MiniTranslatorActivity#";
        assertFalse(NativeTextSelectionMenu.isAllowedByProcessTextManager(
                setting,
                "com.deepl.mobiletranslator.MiniTranslator"
        ));
        assertFalse(NativeTextSelectionMenu.isAllowedByProcessTextManager(
                setting,
                "MiniTranslatorActivity"
        ));
        assertTrue(NativeTextSelectionMenu.isAllowedByProcessTextManager(
                "#org.example.First##com.deepl.mobiletranslator.MiniTranslatorActivity",
                "com.deepl.mobiletranslator.MiniTranslatorActivity"
        ));
    }

    @Test
    public void identifiesSamsungPriorityTranslatorPackages() {
        assertTrue(NativeTextSelectionMenu.isSamsungPriorityTranslator("com.sec.android.app.translator"));
        assertTrue(NativeTextSelectionMenu.isSamsungPriorityTranslator("com.google.android.apps.translate"));
        assertFalse(NativeTextSelectionMenu.isSamsungPriorityTranslator("com.deepl.mobiletranslator"));
        assertFalse(NativeTextSelectionMenu.isSamsungPriorityTranslator(null));
    }
}
