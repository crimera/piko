package app.morphe.extension.newx.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class ProfileLikesTest {
    private final List<Runnable> requests = new ArrayList<>();
    private final List<String> loaded = new ArrayList<>();

    @Test
    public void requestsOnceAndNotifiesTheLatestHeader() {
        ProfileLikes likes = new ProfileLikes(id -> 42, requests::add, Runnable::run);

        assertNull(likes.get(1, () -> loaded.add("first")));
        assertNull(likes.get(1, () -> loaded.add("second")));
        assertEquals(1, requests.size());
        requests.get(0).run();

        assertEquals(List.of("second"), loaded);
        assertEquals(Long.valueOf(42), likes.get(1, () -> loaded.add("third")).count());
        assertEquals(1, requests.size());
    }

    @Test
    public void readsTheCountOfTheRightAccount() throws IOException {
        String response = "[{\"id_str\":\"11\",\"favourites_count\":1},{\"id_str\":\"12\",\"favourites_count\":3456}]";
        assertEquals(3456, ProfileLikes.parse(response, 12));
        assertThrows(IOException.class, () -> ProfileLikes.parse(response, 13));
        assertThrows(IOException.class, () -> ProfileLikes.parse("{\"errors\":[]}", 12));
    }

    @Test
    public void readsFollowedListsAndTheNextPage() throws IOException {
        FollowedListsSheet.Page page = FollowedListsSheet.parse("{\"next_cursor_str\":\"77\",\"lists\":["
                + "{\"id_str\":\"5\",\"name\":\"News\",\"member_count\":9,\"user\":{\"screen_name\":\"ann\"}}]}");
        assertEquals(List.of(new FollowedListsSheet.XList(5, "News", "ann", 9)), page.lists());
        assertEquals("77", page.nextCursor());
        assertNull(FollowedListsSheet.parse("{\"next_cursor_str\":\"0\",\"lists\":[]}").nextCursor());
    }
}
