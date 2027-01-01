package app.morphe.extension.newx.timeline;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PostBottomBarPolicyTest {
    private static class Destination {}
    private static class Post extends Destination {}

    private static final class Screen {
        @SuppressWarnings("unused")
        private final Destination destination;
        Screen(Destination destination) { this.destination = destination; }
    }

    @Test
    public void onlyAnActivePostScreenCounts() {
        assertFalse(PostBottomBarPolicy.isPost(new Screen(new Post())));
        PostBottomBarPolicy.registerPostRoute(Screen.class, "destination", Post.class);
        assertTrue(PostBottomBarPolicy.isPost(new Screen(new Post())));
        assertFalse(PostBottomBarPolicy.isPost(new Screen(new Destination())));
        assertFalse(PostBottomBarPolicy.isPost(new Screen(null)));
        assertFalse(PostBottomBarPolicy.isPost(new Post()));
        assertFalse(PostBottomBarPolicy.isPost(null));
    }

    @Test
    public void recheckClearsOnlyTheFourthArgumentBits() {
        assertEquals(~0x1C00, PostBottomBarPolicy.recheckHidden(-1, true));
        assertEquals(0x2001, PostBottomBarPolicy.recheckHidden(0x2801, true));
        assertEquals(-1, PostBottomBarPolicy.recheckHidden(-1, false));
        assertEquals(0x2801, PostBottomBarPolicy.recheckHidden(0x2801, false));
    }
}
