package app.morphe.extension.newx.bookmarks;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FolderReturnTest {
    private final FolderReturn<String> folderReturn = new FolderReturn<>();

    @Test
    public void onlyTheFirstScreenReturnsToTheFolder() {
        folderReturn.arm("folder", 1000L);

        assertEquals("folder", folderReturn.consume(1200L));
        assertNull(folderReturn.consume(1300L));
    }

    @Test
    public void aScreenOpenedLaterDoesNotReturnToTheFolder() {
        folderReturn.arm("folder", 1000L);
        assertNull(folderReturn.consume(1000L + FolderReturn.WINDOW_MS + 1L));

        folderReturn.arm("folder", 1000L);
        folderReturn.clear();
        assertNull(folderReturn.consume(1100L));
    }

    @Test
    public void onlyAScreenClosedByBackCounts() {
        assertTrue(FolderReturn.isBack(5000L, 5000L));
        assertTrue(FolderReturn.isBack(5000L, 5300L));

        // Closed by X long after the last back, or before any back at all.
        assertFalse(FolderReturn.isBack(5000L, 5000L + FolderReturn.BACK_WINDOW_MS + 1L));
        assertFalse(FolderReturn.isBack(0L, 300L));
    }
}
