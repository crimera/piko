package app.morphe.extension.newx.bookmarks;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BookmarkFolderStoreTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void folderLifecycleSnapshotMergePruningAndJsonRoundTrip() throws Exception {
        File storeFile = new File(temp.getRoot(), "bookmarks.json");
        BookmarkFolderStore store = new BookmarkFolderStore(storeFile);

        assertNull(store.createFolder(null, "   "));
        BookmarkFolderStore.BookmarkFolder reading = store.createFolder(null, "Reading");
        BookmarkFolderStore.BookmarkFolder art = store.createFolder(null, "Art");
        assertNotNull(reading);
        assertNotNull(art);
        // Newest folder appears first.
        assertEquals(List.of(art.getId(), reading.getId()),
                List.of(store.folders(null).get(0).getId(), store.folders(null).get(1).getId()));

        BookmarkFolderStore.SavedPost initial = new BookmarkFolderStore.SavedPost(
                "12345",
                "Hello world",
                "Alice",
                "alice",
                1_700_000_000_000L,
                1_700_000_100_000L,
                null
        );
        assertTrue(store.addPostToFolder(null, reading.getId(), initial));
        assertFalse(store.addPostToFolder(null, reading.getId(), initial));

        // Adding richer snapshot to another folder merges non-blank fields.
        BookmarkFolderStore.SavedPost enriched = new BookmarkFolderStore.SavedPost(
                "12345",
                "",
                null,
                null,
                null,
                1_700_000_200_000L,
                "https://pbs.twimg.com/media/abc.jpg"
        );
        assertTrue(store.addPostToFolder(null, art.getId(), enriched));
        assertEquals(Set.of(reading.getId(), art.getId()), store.folderIdsForPost(null, "12345"));
        assertEquals(1, store.totalUniquePosts(null));

        BookmarkFolderStore.SavedPost merged = store.postsInFolder(null, reading.getId()).get(0);
        assertEquals("Hello world", merged.getText());
        assertEquals("Alice", merged.getAuthorName());
        assertEquals("https://pbs.twimg.com/media/abc.jpg", merged.getPhotoUrl());
        assertEquals(1_700_000_200_000L, merged.getSavedAtMillis());

        // Reload from disk verifies persistence.
        BookmarkFolderStore reloaded = new BookmarkFolderStore(storeFile);
        assertEquals(2, reloaded.folders(null).size());
        assertEquals(1, reloaded.totalUniquePosts(null));
        assertTrue(reloaded.renameFolder(null, reading.getId(), "Saved Reads"));
        assertEquals("Saved Reads", reloaded.folder(null, reading.getId()).getName());

        // Export & import into a fresh store merges folders by name/id and rejects malformed JSON.
        String exported = reloaded.exportJson(null);
        BookmarkFolderStore target = new BookmarkFolderStore(new File(temp.getRoot(), "imported.json"));
        assertNull(target.importJson(null, "not json"));
        BookmarkFolderStore.ImportSummary summary = target.importJson(null, exported);
        assertNotNull(summary);
        assertEquals(2, summary.getFoldersAdded());
        assertEquals(1, summary.getPostsAdded());
        assertEquals(1, target.totalUniquePosts(null));

        // Removing post from both folders prunes orphaned snapshot.
        assertTrue(target.removePostFromFolder(null, art.getId(), "12345"));
        assertEquals(1, target.totalUniquePosts(null));
        assertTrue(target.deleteFolder(null, reading.getId()));
        assertEquals(0, target.totalUniquePosts(null));
        assertTrue(target.allSavedPosts(null).isEmpty());
    }
}
