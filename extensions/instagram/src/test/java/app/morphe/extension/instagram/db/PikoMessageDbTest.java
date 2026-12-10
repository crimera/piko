package app.morphe.extension.instagram.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.List;

import app.morphe.extension.instagram.db.PikoMessageDb.DeletedMessage;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class PikoMessageDbTest {

    private Context context;
    private PikoMessageDb db;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        PikoMessageDb.resetForTests();
        context.deleteDatabase("piko_dm_vault.db");
        db = PikoMessageDb.getInstance(context);
    }

    @After
    public void tearDown() {
        PikoMessageDb.resetForTests();
        context.deleteDatabase("piko_dm_vault.db");
    }

    @Test
    public void preservesFullTextAlongsideMediaThumbAndViewerId() {
        String longCaption = "A".repeat(1200) + " end-of-caption";
        String id = db.upsertMessage(
                "srv-1", "cli-1", "thread-42", "1001", "alice",
                longCaption,
                "https://cdn.example.com/video.mp4",
                "https://cdn.example.com/thumb.jpg",
                "reel_share",
                1_700_000_000_000L,
                "viewer-99"
        );
        assertEquals("srv-1", id);
        assertTrue(db.markDeleted(id));

        db.putUser("1001", "alice", "Alice Wonderland", "https://cdn.example.com/avatar.jpg");

        List<DeletedMessage> deleted = db.getDeletedMessages();
        assertEquals(1, deleted.size());
        DeletedMessage msg = deleted.get(0);
        assertEquals(longCaption, msg.effectiveText());
        assertEquals("https://cdn.example.com/video.mp4", msg.effectiveMediaUrl());
        assertEquals("https://cdn.example.com/thumb.jpg", msg.effectiveThumbUrl());
        assertEquals("viewer-99", msg.viewerId);
        assertEquals("Alice Wonderland", msg.senderFullName);
        assertEquals("https://cdn.example.com/avatar.jpg", msg.senderAvatarUrl);
    }

    @Test
    public void putUsernameDoesNotClearExistingFullNameOrAvatar() {
        db.putUser("2002", "bob", "Bob Builder", "https://cdn.example.com/bob.jpg");
        db.putUsername("2002", "bob_new");
        db.upsertMessage("srv-2", null, "t-2", "2002", "", "hi", null, null, "text", 100L, "v1");
        db.markDeleted("srv-2");

        List<DeletedMessage> deleted = db.getDeletedMessages();
        assertEquals(1, deleted.size());
        assertEquals("bob_new", deleted.get(0).senderUsername);
        assertEquals("Bob Builder", deleted.get(0).senderFullName);
        assertEquals("https://cdn.example.com/bob.jpg", deleted.get(0).senderAvatarUrl);
    }

    @Test
    public void upgradeFromV4AddsColumnsAndReadsLegacyUrlRowsCleanly() {
        SQLiteDatabase raw = db.getWritableDatabase();
        raw.execSQL("DROP TABLE IF EXISTS saved_messages");
        raw.execSQL("DROP TABLE IF EXISTS user_directory");
        raw.execSQL("CREATE TABLE saved_messages ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "message_id TEXT UNIQUE NOT NULL,"
                + "server_id TEXT,"
                + "client_context TEXT,"
                + "thread_id TEXT NOT NULL,"
                + "sender_id TEXT,"
                + "sender_username TEXT,"
                + "content TEXT,"
                + "message_type TEXT,"
                + "timestamp INTEGER NOT NULL,"
                + "is_deleted INTEGER DEFAULT 0)");
        raw.execSQL("CREATE TABLE user_directory (sender_id TEXT PRIMARY KEY, username TEXT NOT NULL)");
        raw.execSQL("INSERT INTO saved_messages (message_id, server_id, thread_id, sender_id, sender_username, content, message_type, timestamp, is_deleted) "
                + "VALUES ('legacy-1', 'legacy-1', 't-legacy', '55', 'charlie', 'https://cdn.example.com/old.jpg', 'image', 5000, 1)");

        db.onUpgrade(raw, 4, PikoMessageDb.DB_VERSION);

        List<DeletedMessage> deleted = db.getDeletedMessages();
        assertEquals(1, deleted.size());
        DeletedMessage legacy = deleted.get(0);
        assertEquals("https://cdn.example.com/old.jpg", legacy.effectiveMediaUrl());
        assertNull(legacy.effectiveText());

        db.deleteSaved(Collections.singletonList("legacy-1"));
        assertEquals(0, db.getDeletedMessages().size());
    }

    @Test
    public void needsUserMetadataAndSaveThumbUrlWorkAcrossReload() {
        assertTrue(db.needsUserMetadata("u-42"));
        assertFalse(db.needsUserMetadata(null));

        db.putUser("u-42", "alice", "Alice", null);
        assertTrue(db.needsUserMetadata("u-42"));

        db.putUser("u-42", "alice", "Alice", "https://cdn.example.com/alice.jpg");
        assertFalse(db.needsUserMetadata("u-42"));

        String msgId = db.upsertMessage("srv-reel", null, "t-1", "u-42", "alice",
                "Watch this", "https://www.instagram.com/reel/XYZ/", null, "xma_reel_share", 9000L, "v1");
        assertTrue(db.markDeleted(msgId));
        db.saveThumbUrl(msgId, "not-http");
        assertNull(db.getDeletedMessages().get(0).effectiveThumbUrl());

        db.saveThumbUrl(msgId, "https://cdn.example.com/reel-thumb.jpg");
        List<DeletedMessage> deleted = db.getDeletedMessages();
        assertEquals(1, deleted.size());
        assertEquals("https://cdn.example.com/reel-thumb.jpg", deleted.get(0).effectiveThumbUrl());

        db.saveThreadInfo("t-1", "Weekend Trip", true, "https://cdn.example.com/group.jpg");
        db.saveThreadInfo("t-1", "", true, null);
        assertEquals("Weekend Trip", db.getThreadTitle("t-1"));
        List<DeletedMessage> withThread = db.getDeletedMessages();
        assertEquals("Weekend Trip", withThread.get(0).threadTitle);
        assertEquals("https://cdn.example.com/group.jpg", withThread.get(0).threadAvatarUrl);
        assertTrue(withThread.get(0).isGroup);

        // Expired CDN URL (oe=<past hex>) should trigger metadata refresh.
        db.putUser("u-expired", "bob", "Bob", "https://scontent.cdninstagram.com/v/p.jpg?oe=1");
        assertTrue(db.needsUserMetadata("u-expired"));

        // Deleted message IDs set should contain both server ID and client_context.
        String ctxId = db.upsertMessage("srv-99", "ctx-99", "t-1", "u-42", "alice",
                "hi", null, null, "text", 9500L, "v1");
        assertTrue(db.markDeleted(ctxId));
        java.util.Set<String> ids = db.getDeletedMessageIds();
        assertTrue(ids.contains("srv-99"));
        assertTrue(ids.contains("ctx-99"));
    }
}
