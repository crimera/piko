package app.morphe.extension.instagram.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

public class SettingsSearchMatcherTest {
    @Test
    public void findsEnglishWordsAndNumbersAfterTextWithoutSpaces() {
        assertFindsWordPrefixesAfter("Japanese (hiragana no)", "\u306e");
        assertFindsWordPrefixesAfter("Chinese (button)", "\u6309\u94ae");
        assertFindsWordPrefixesAfter("Korean (button)", "\ubc84\ud2bc");
        assertFindsWordPrefixesAfter("Thai (button)", "\u0e1b\u0e38\u0e48\u0e21");
    }

    private static void assertFindsWordPrefixesAfter(String example, String prefix) {
        String title = prefix + "Muse";
        String description = prefix + "24";
        String category = prefix + "Meta AI";
        SettingsSearchMatcher.SearchDocument item =
                new SettingsSearchMatcher.SearchDocument(title, description, category);

        assertMatches(example, item, "muse", "mu", prefix + "Mu");
        assertNoMatch(example, item, "use");
        assertMatches(example, item, "24", "meta ai");
        // A multi-word query can match words in both the title and the category.
        assertMatches(example, item, "muse ai");
    }

    @Test
    public void startsNewWordsAfterJapaneseMarksAndKeepsAccentedWordsTogether() {
        String japaneseLongVowelMark = "\u30fc";
        String japaneseLetterWithVoicingMark = "\u304c";
        String cafeWithAccent = "Caf\u00e9";
        SettingsSearchMatcher.SearchDocument item = new SettingsSearchMatcher.SearchDocument(
                japaneseLongVowelMark + "GIF",
                japaneseLetterWithVoicingMark + "Threads",
                cafeWithAccent + "Menu");

        assertMatches("Japanese long vowel mark", item, "gif");
        assertMatches("Japanese voicing mark", item, "threads");
        assertMatches("Accented Latin word", item, cafeWithAccent + "m");
        assertNoMatch("Accented Latin word", item, "menu");
    }

    private static void assertMatches(String example, SettingsSearchMatcher.SearchDocument item,
                                      String... queries) {
        for (String query : queries) {
            assertNotEquals(example + " should match '" + query + "'", SettingsSearchMatcher.RANK_NONE,
                    SettingsSearchMatcher.matchRank(item, new SettingsSearchMatcher.Query(query)));
        }
    }

    private static void assertNoMatch(String example, SettingsSearchMatcher.SearchDocument item, String query) {
        assertEquals(example + " should not match '" + query + "'", SettingsSearchMatcher.RANK_NONE,
                SettingsSearchMatcher.matchRank(item, new SettingsSearchMatcher.Query(query)));
    }
}
