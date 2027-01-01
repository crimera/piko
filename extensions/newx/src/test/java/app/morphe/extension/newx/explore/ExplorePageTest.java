package app.morphe.extension.newx.explore;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

public class ExplorePageTest {
    @Test
    public void readsTheNameFromATimelineId() {
        // The Trending id as X's web app uses it, without Base64 padding.
        assertEquals("trending", ExplorePage.timelineName(
                tab("Trends", "VGltZWxpbmU6DAC2CwABAAAACHRyZW5kaW5nAAA")));
        assertEquals("news_unified", ExplorePage.timelineName(tab("News", id("news_unified"))));
        assertEquals("", ExplorePage.timelineName(tab("News", "not base64!")));
        assertEquals("", ExplorePage.timelineName("something else"));
    }

    @Test
    public void findsTabsInAnyAppLanguage() {
        List<String> tabs = Arrays.asList(
                tab("استكشاف", id("for_you")),
                tab("المتداول", id("trending")),
                tab("الأخبار", id("news_unified")),
                tab("الرياضة", id("sports_unified")));

        assertEquals(0, ExplorePage.findTab(tabs, "for_you"));
        assertEquals(1, ExplorePage.findTab(tabs, "trending"));
        assertEquals(2, ExplorePage.findTab(tabs, "news"));
        assertEquals(3, ExplorePage.findTab(tabs, "sports"));
        assertEquals(-1, ExplorePage.findTab(tabs, "entertainment"));
    }

    @Test
    public void fallsBackToTheTitle() {
        List<String> tabs = Arrays.asList(tab("Explore", "1"), tab("Trending", "2"));

        assertEquals(0, ExplorePage.findTab(tabs, "for_you"));
        assertEquals(1, ExplorePage.findTab(tabs, "trending"));
        assertEquals(-1, ExplorePage.findTab(tabs, "news"));
        assertEquals(-1, ExplorePage.findTab(Collections.emptyList(), "news"));
    }

    private static String tab(String title, String timelineId) {
        return "UrpTimeline(title=" + title + ", timelineId=" + timelineId +
                ", segmentedTimelineId=x, scribeConfig=null, refreshInterval=null, icon=null)";
    }

    private static String id(String name) {
        String raw = "Timeline:\u000c\u0000\u00b6\u000b\u0000\u0001\u0000\u0000\u0000" +
                (char) name.length() + name + "\u0000\u0000";
        return Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.ISO_8859_1));
    }
}
