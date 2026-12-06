package app.morphe.extension.newx.bookmarks;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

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

        // Adding richer snapshot to another folder merges non-blank fields, avatar, multi-media, and nativePostJson.
        BookmarkFolderStore.SavedPost enriched = new BookmarkFolderStore.SavedPost(
                "12345",
                "",
                null,
                null,
                "https://pbs.twimg.com/profile_images/1/avatar.jpg",
                null,
                1_700_000_200_000L,
                "https://pbs.twimg.com/media/abc.jpg",
                Arrays.asList(
                        new BookmarkFolderStore.MediaItem("https://pbs.twimg.com/media/abc.jpg", BookmarkFolderStore.MediaItem.KIND_PHOTO),
                        new BookmarkFolderStore.MediaItem("https://pbs.twimg.com/ext_tw_video_thumb/1.jpg", BookmarkFolderStore.MediaItem.KIND_VIDEO)
                ),
                "{\"post\":{\"id\":\"12345\"}}"
        );
        assertTrue(store.addPostToFolder(null, art.getId(), enriched));
        assertEquals(Set.of(reading.getId(), art.getId()), store.folderIdsForPost(null, "12345"));
        assertEquals(1, store.totalUniquePosts(null));

        BookmarkFolderStore.SavedPost merged = store.postsInFolder(null, reading.getId()).get(0);
        assertEquals("Hello world", merged.getText());
        assertEquals("Alice", merged.getAuthorName());
        assertEquals("https://pbs.twimg.com/profile_images/1/avatar.jpg", merged.getAuthorAvatarUrl());
        assertEquals("https://pbs.twimg.com/media/abc.jpg", merged.getPhotoUrl());
        assertEquals(2, merged.getMedia().size());
        assertEquals(BookmarkFolderStore.MediaItem.KIND_VIDEO, merged.getMedia().get(1).getKind());
        assertEquals("{\"post\":{\"id\":\"12345\"}}", merged.getNativePostJson());
        assertEquals(1_700_000_200_000L, merged.getSavedAtMillis());

        // Refreshing an existing post updates its snapshot without adding to new folders; unknown ID returns false.
        assertFalse(store.refreshSnapshotIfPresent(null, new BookmarkFolderStore.SavedPost(
                "99999", "Unknown", null, null, null, 1L, null)));
        assertTrue(store.refreshSnapshotIfPresent(null, new BookmarkFolderStore.SavedPost(
                "12345", "", null, null, null, null, 1_700_000_300_000L, null, null, "{\"post\":{\"id\":\"12345\",\"v\":2}}")));

        // Reload from disk verifies persistence including avatar + media array + nativePostJson.
        BookmarkFolderStore reloaded = new BookmarkFolderStore(storeFile);
        assertEquals(2, reloaded.folders(null).size());
        assertEquals(1, reloaded.totalUniquePosts(null));
        BookmarkFolderStore.SavedPost reloadedPost = reloaded.postsInFolder(null, reading.getId()).get(0);
        assertEquals("https://pbs.twimg.com/profile_images/1/avatar.jpg", reloadedPost.getAuthorAvatarUrl());
        assertEquals(2, reloadedPost.getMedia().size());
        assertTrue(reloadedPost.getMedia().get(1).isVideo());
        assertEquals("{\"post\":{\"id\":\"12345\",\"v\":2}}", reloadedPost.getNativePostJson());
        assertTrue(reloaded.renameFolder(null, reading.getId(), "Saved Reads"));
        assertEquals("Saved Reads", reloaded.folder(null, reading.getId()).getName());

        // Legacy v1 JSON with only photoUrl (no media array) still hydrates a 1-item photo preview.
        BookmarkFolderStore legacyStore = new BookmarkFolderStore(new File(temp.getRoot(), "legacy.json"));
        String legacyJson = "{\"version\":1,\"folders\":[{\"id\":\"f1\",\"name\":\"Old\",\"createdAtMillis\":1,\"postIds\":[\"99\"]}],"
                + "\"posts\":{\"99\":{\"text\":\"hi\",\"savedAtMillis\":2,\"photoUrl\":\"https://pbs.twimg.com/media/legacy.jpg\"}}}";
        assertNotNull(legacyStore.importJson(null, legacyJson));
        BookmarkFolderStore.SavedPost legacyPost = legacyStore.postsInFolder(null, "f1").get(0);
        assertEquals(1, legacyPost.getMedia().size());
        assertEquals("https://pbs.twimg.com/media/legacy.jpg", legacyPost.getMedia().get(0).getUrl());
        assertEquals(BookmarkFolderStore.MediaItem.KIND_PHOTO, legacyPost.getMedia().get(0).getKind());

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

    @Test
    public void folderReorderAndSortPersistAcrossReload() throws Exception {
        File storeFile = new File(temp.getRoot(), "order.json");
        BookmarkFolderStore store = new BookmarkFolderStore(storeFile);

        BookmarkFolderStore.BookmarkFolder zeta = store.createFolder(null, "Zeta");
        Thread.sleep(5);
        BookmarkFolderStore.BookmarkFolder alpha = store.createFolder(null, "alpha");
        Thread.sleep(5);
        BookmarkFolderStore.BookmarkFolder mid = store.createFolder(null, "Mid");
        assertNotNull(zeta);
        assertNotNull(alpha);
        assertNotNull(mid);

        // Give Mid 2 posts, Zeta 1 post, alpha 0 posts.
        store.addPostToFolder(null, mid.getId(),
                new BookmarkFolderStore.SavedPost("1", "a", null, null, null, 1L, null));
        store.addPostToFolder(null, mid.getId(),
                new BookmarkFolderStore.SavedPost("2", "b", null, null, null, 2L, null));
        store.addPostToFolder(null, zeta.getId(),
                new BookmarkFolderStore.SavedPost("3", "c", null, null, null, 3L, null));

        // Sort A-Z (case-insensitive)
        assertTrue(store.sortFolders(null, BookmarkFolderStore.FolderSortOrder.NAME_ASC));
        assertEquals(List.of("alpha", "Mid", "Zeta"), folderNames(store));
        assertFalse(store.sortFolders(null, BookmarkFolderStore.FolderSortOrder.NAME_ASC));

        // Sort Z-A
        assertTrue(store.sortFolders(null, BookmarkFolderStore.FolderSortOrder.NAME_DESC));
        assertEquals(List.of("Zeta", "Mid", "alpha"), folderNames(store));

        // Sort by most posts
        assertTrue(store.sortFolders(null, BookmarkFolderStore.FolderSortOrder.MOST_POSTS));
        assertEquals(List.of("Mid", "Zeta", "alpha"), folderNames(store));

        // Sort oldest first / newest first
        assertTrue(store.sortFolders(null, BookmarkFolderStore.FolderSortOrder.OLDEST_FIRST));
        assertEquals(List.of("Zeta", "alpha", "Mid"), folderNames(store));
        assertTrue(store.sortFolders(null, BookmarkFolderStore.FolderSortOrder.NEWEST_FIRST));
        assertEquals(List.of("Mid", "alpha", "Zeta"), folderNames(store));

        // Move and explicit reorder (with unknown & duplicate IDs ignored, unlisted preserved)
        assertTrue(store.moveFolderBy(null, zeta.getId(), -2));
        assertEquals(List.of("Zeta", "Mid", "alpha"), folderNames(store));
        assertFalse(store.moveFolder(null, zeta.getId(), 0));

        assertTrue(store.reorderFolders(null, Arrays.asList(alpha.getId(), "unknown", alpha.getId())));
        assertEquals(List.of("alpha", "Zeta", "Mid"), folderNames(store));

        // Verify persisted order survives disk reload.
        BookmarkFolderStore reloaded = new BookmarkFolderStore(storeFile);
        assertEquals(List.of("alpha", "Zeta", "Mid"), folderNames(reloaded));
    }

    private static List<String> folderNames(BookmarkFolderStore store) {
        return store.folders(null).stream()
                .map(BookmarkFolderStore.BookmarkFolder::getName)
                .collect(Collectors.toList());
    }
}
