package app.morphe.extension.newx.misc;

import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class ProfileDefaultTabResolverTest {
    private enum Tab { All, Posts, Highlights, Videos, Photos }

    private static final List<Tab> TABS = Arrays.asList(Tab.All, Tab.Posts, Tab.Highlights);

    @Test
    public void replacesTheStockDefault() {
        assertSame(Tab.All, ProfileDefaultTabResolver.resolve(TABS, Tab.Posts, "All"));
        assertSame(Tab.Highlights, ProfileDefaultTabResolver.resolve(TABS, Tab.Posts, "Highlights"));
        assertSame(Tab.Posts, ProfileDefaultTabResolver.resolve(TABS, Tab.Posts, "Posts"));
    }

    @Test
    public void keepsTheStockDefaultWhenTheProfileLacksTheChoice() {
        List<Tab> tabs = Arrays.asList(Tab.Posts, Tab.Highlights);
        assertSame(Tab.Posts, ProfileDefaultTabResolver.resolve(tabs, Tab.Posts, "All"));
    }

    @Test
    public void keepsLinksToHighlightsAndTheMediaTab() {
        assertSame(Tab.Highlights, ProfileDefaultTabResolver.resolve(TABS, Tab.Highlights, "All"));
        List<Tab> media = Arrays.asList(Tab.Videos, Tab.Photos);
        assertSame(Tab.Videos, ProfileDefaultTabResolver.resolve(media, Tab.Videos, "All"));
    }
}
