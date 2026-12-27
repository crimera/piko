package app.morphe.extension.newx.adblock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FilterEngineTest {
    private static final String PAGE = "news.example.com";

    @Test
    public void hostFiltersBlockTheHostAndItsSubdomainsOnly() {
        FilterEngine engine = engine("||ads.net^");

        assertTrue(blocks(engine, "https://ads.net/a.js", FilterRequest.SCRIPT));
        assertTrue(blocks(engine, "https://cdn.ads.net/a.js", FilterRequest.SCRIPT));
        assertFalse(blocks(engine, "https://notads.net/a.js", FilterRequest.SCRIPT));
        assertFalse(blocks(engine, "https://ads.net.example.org/a.js", FilterRequest.SCRIPT));
    }

    @Test
    public void hostsFileEntriesBlockTheirHost() {
        FilterEngine engine = engine("0.0.0.0 tracker.org", "127.0.0.1 localhost");

        assertTrue(blocks(engine, "https://tracker.org/pixel", FilterRequest.IMAGE));
        assertFalse(blocks(engine, "https://localhost/pixel", FilterRequest.IMAGE));
    }

    @Test
    public void patternsSupportWildcardsSeparatorsAndAnchors() {
        FilterEngine engine = engine("/banner/*/ad_", "|https://start.org/", "tail.gif|", "/track^");

        assertTrue(blocks(engine, "https://a.org/banner/320/ad_1.png", FilterRequest.IMAGE));
        assertFalse(blocks(engine, "https://a.org/banner/320/logo.png", FilterRequest.IMAGE));
        assertTrue(blocks(engine, "https://start.org/x", FilterRequest.IMAGE));
        assertFalse(blocks(engine, "https://b.org/?u=https://start.org/", FilterRequest.IMAGE));
        assertTrue(blocks(engine, "https://a.org/tail.gif", FilterRequest.IMAGE));
        assertFalse(blocks(engine, "https://a.org/tail.gif?x", FilterRequest.IMAGE));
        assertTrue(blocks(engine, "https://a.org/track?id=1", FilterRequest.IMAGE));
        assertFalse(blocks(engine, "https://a.org/tracks", FilterRequest.IMAGE));
    }

    @Test
    public void typePartyAndDomainOptionsLimitAFilter() {
        FilterEngine engine = engine(
                "||typed.net^$script",
                "||cdn.example.com^$third-party",
                "||party.net^$third-party",
                "||sited.net^$domain=example.com|~sport.example.com"
        );

        assertTrue(blocks(engine, "https://typed.net/x", FilterRequest.SCRIPT));
        assertFalse(blocks(engine, "https://typed.net/x", FilterRequest.IMAGE));
        assertTrue(blocks(engine, "https://party.net/x", FilterRequest.IMAGE));
        assertFalse(blocks(engine, "https://cdn.example.com/x", FilterRequest.IMAGE));
        assertTrue(blocks(engine, "https://sited.net/x", FilterRequest.IMAGE));
        assertFalse(engine.decide(request("https://sited.net/x", "sport.example.com", FilterRequest.IMAGE)).blocks());
        assertFalse(engine.decide(request("https://sited.net/x", "other.org", FilterRequest.IMAGE)).blocks());
    }

    @Test
    public void exceptionsYieldOnlyToImportantFilters() {
        FilterEngine engine = engine(
                "||ads.net^", "@@||ads.net/allowed/", "||strict.net^$important", "@@||strict.net^");

        assertFalse(blocks(engine, "https://ads.net/allowed/a.js", FilterRequest.SCRIPT));
        assertTrue(blocks(engine, "https://ads.net/a.js", FilterRequest.SCRIPT));
        assertTrue(blocks(engine, "https://strict.net/a.js", FilterRequest.SCRIPT));
    }

    @Test
    public void badfilterDisablesTheMatchingFilter() {
        FilterEngine engine = engine("||ads.net^$script,third-party", "||ads.net^$third-party,script,badfilter");

        assertFalse(blocks(engine, "https://ads.net/a.js", FilterRequest.SCRIPT));
    }

    @Test
    public void unsupportedFiltersAreIgnoredInsteadOfBroadened() {
        FilterEngine engine = engine(
                "||a.net^$csp=script-src 'none'",
                "||a.net^$removeparam=utm",
                "||a.net^$unknown-option",
                "example.com##+js(noop)",
                "example.com##div:has-text(Ad)",
                "example.com##^script"
        );

        assertFalse(blocks(engine, "https://a.net/a.js", FilterRequest.SCRIPT));
        assertEquals("", engine.styleSheet("example.com", 0));
    }

    @Test
    public void cosmeticFiltersFollowDomainsAndExceptions() {
        FilterEngine engine = engine(
                "##.generic-ad", "example.com##.site-ad", "~other.org##.not-other", "news.example.com#@#.generic-ad");

        String site = engine.styleSheet("www.example.com", 0);
        assertTrue(site.contains(".site-ad{"));
        assertTrue(site.contains(".generic-ad{"));
        assertFalse(engine.styleSheet("elsewhere.org", 0).contains(".site-ad"));
        assertFalse(engine.styleSheet(PAGE, 0).contains(".generic-ad"));
        assertFalse(engine.styleSheet("other.org", 0).contains(".not-other"));
    }

    @Test
    public void genericHideExceptionsKeepSiteFilters() {
        FilterEngine engine = engine("##.generic-ad", "example.com##.site-ad", "@@||example.com^$generichide");

        String sheet = engine.styleSheet("example.com", engine.pageFlags("https://example.com/post"));

        assertFalse(sheet.contains(".generic-ad"));
        assertTrue(sheet.contains(".site-ad"));
        assertEquals(0, engine.pageFlags("https://unrelated.org/"));
    }

    @Test
    public void redirectsNameTheFileThatAnswersTheRequest() {
        FilterEngine engine = engine(
                "||ads.net^$script,redirect=noop.js:10",
                "||plain.net^",
                "||plain.net/ima.js$script,redirect-rule=google-ima.js",
                "||unblocked.net^$script,redirect-rule=noop.js",
                "||cancelled.net^$script,redirect=noop.js",
                "@@||cancelled.net^$script,redirect-rule=noop.js",
                "||both.net^",
                "||both.net^$script,redirect=noop.js",
                "||both.net/gpt.js$script,redirect=gpt.js:5"
        );

        assertEquals("noop.js", standIn(engine, "https://ads.net/a.js"));
        assertEquals("google-ima.js", standIn(engine, "https://plain.net/ima.js"));
        assertNull(standIn(engine, "https://plain.net/other.js"));
        assertFalse(blocks(engine, "https://unblocked.net/a.js", FilterRequest.SCRIPT));
        assertTrue(blocks(engine, "https://cancelled.net/a.js", FilterRequest.SCRIPT));
        assertNull(standIn(engine, "https://cancelled.net/a.js"));
        // Another filter blocks this host first, and the higher priority wins.
        assertEquals("noop.js", standIn(engine, "https://both.net/a.js"));
        assertEquals("gpt.js", standIn(engine, "https://both.net/gpt.js"));
    }

    private static String standIn(FilterEngine engine, String url) {
        return engine.decide(request(url, PAGE, FilterRequest.SCRIPT)).standIn;
    }

    private static FilterEngine engine(String... lines) {
        return engine(true, lines);
    }

    static FilterEngine engine(boolean trusted, String... lines) {
        FilterEngine.Builder builder = new FilterEngine.Builder();
        for (String line : lines) builder.collectDisabled(line);
        for (String line : lines) builder.add(line, trusted);
        return builder.build();
    }

    private static boolean blocks(FilterEngine engine, String url, int type) {
        return engine.decide(request(url, PAGE, type)).blocks();
    }

    private static FilterRequest request(String url, String page, int type) {
        return new FilterRequest(url, page, type, "GET");
    }
}
