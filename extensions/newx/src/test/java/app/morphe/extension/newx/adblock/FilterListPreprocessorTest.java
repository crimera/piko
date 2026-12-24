package app.morphe.extension.newx.adblock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;

public class FilterListPreprocessorTest {
    private static final String LIST = "https://lists.example/filters/main.txt";

    @Test
    public void keepsOnlyTheBranchesForThisPlatform() throws IOException {
        String list = "! comment\none\n!#if env_firefox\ntwo\n!#if env_mobile\nnested\n!#endif\n"
                + "!#else\nthree\n!#endif\nfour\n";

        assertEquals("one\nthree\nfour\n", new FilterListPreprocessor(url -> "").process(LIST, list));
    }

    @Test
    public void includesSiblingLists() throws IOException {
        FilterListPreprocessor preprocessor = new FilterListPreprocessor(url -> {
            assertEquals("https://lists.example/filters/more.txt", url);
            return "included\n";
        });

        assertEquals("one\nincluded\n", preprocessor.process(LIST, "one\n!#include more.txt\n"));
    }

    @Test
    public void refusesIncludesFromElsewhere() {
        assertNull(FilterListPreprocessor.resolveInclude(LIST, "../secret.txt"));
        assertNull(FilterListPreprocessor.resolveInclude(LIST, "/root.txt"));
        assertNull(FilterListPreprocessor.resolveInclude(LIST, "https://other.example/list.txt"));
    }

    @Test
    public void evaluatesConditions() {
        assertTrue(FilterListPreprocessor.evaluate("env_chromium && !env_firefox"));
        assertTrue(FilterListPreprocessor.evaluate("env_firefox || env_mobile"));
        assertFalse(FilterListPreprocessor.evaluate("!(env_chromium || env_firefox)"));
        assertFalse(FilterListPreprocessor.evaluate("some_future_token"));
    }
}
