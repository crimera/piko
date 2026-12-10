package app.morphe.extension.instagram.patches.dm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;

import app.morphe.extension.instagram.db.PikoMessageDb;
import app.morphe.extension.instagram.db.PikoMessageDb.DeletedMessage;
import app.morphe.extension.instagram.patches.dm.DeletedMessageSupport.ChatThread;
import app.morphe.extension.instagram.patches.dm.DeletedMessageSupport.MediaKind;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class DeletedMessageSupportTest {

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
    public void groupsThreadsByLatestDescendingAndMessagesChronologically() {
        String veryLongMessage = "Long message start " + "word ".repeat(300) + "end.";
        db.upsertMessage("m1", null, "thread-a", "10", "alice", veryLongMessage, null, null, "text", 1000L, "v1");
        db.upsertMessage("m2", null, "thread-a", "10", "alice", "Look at this reel",
                "https://www.instagram.com/reel/XYZ/", "https://cdn.example.com/reel.jpg", "reel_share", 3000L, "v1");
        db.upsertMessage("m3", null, "thread-b", "20", "bob", null,
                "https://cdn.example.com/voice.m4a", null, "voice_media", 2000L, "v2");
        db.markDeleted("m1");
        db.markDeleted("m2");
        db.markDeleted("m3");

        List<DeletedMessage> all = db.getDeletedMessages();
        List<ChatThread> threads = DeletedMessageSupport.buildThreads(all, "", DeletedMessageSupport.FILTER_ALL);
        assertEquals(2, threads.size());
        // thread-a has latest timestamp 3000L so it appears first in Inbox
        assertEquals("thread:thread-a", threads.get(0).threadKey);
        assertEquals("thread:thread-b", threads.get(1).threadKey);

        // Inside thread-a, messages are chronological oldest -> newest
        assertEquals(2, threads.get(0).messages.size());
        assertEquals("m1", threads.get(0).messages.get(0).messageId);
        assertEquals(veryLongMessage, threads.get(0).messages.get(0).effectiveText());
        assertEquals("m2", threads.get(0).messages.get(1).messageId);
        assertEquals(MediaKind.REEL, DeletedMessageSupport.classify(threads.get(0).messages.get(1)));
        assertEquals(MediaKind.VOICE, DeletedMessageSupport.classify(threads.get(1).messages.get(0)));
    }

    @Test
    public void filtersByQueryTabAndViewerAccount() {
        db.upsertMessage("m1", null, "t1", "10", "alice", "hello world", null, null, "text", 1000L, "acc1");
        db.upsertMessage("m2", null, "t2", "20", "bob", null,
                "https://cdn.example.com/clip.mp4", null, "video", 2000L, "acc2");
        db.markDeleted("m1");
        db.markDeleted("m2");

        List<DeletedMessage> all = db.getDeletedMessages();

        assertEquals(1, DeletedMessageSupport.buildThreads(all, "alice", DeletedMessageSupport.FILTER_ALL).size());
        assertEquals(1, DeletedMessageSupport.buildThreads(all, "", DeletedMessageSupport.FILTER_REELS).size());
        assertEquals("thread:t2",
                DeletedMessageSupport.buildThreads(all, "", DeletedMessageSupport.FILTER_MEDIA).get(0).threadKey);
        assertEquals(1, DeletedMessageSupport.buildThreads(all, "", DeletedMessageSupport.FILTER_TEXT).size());

        List<ChatThread> acc1Only = DeletedMessageSupport.buildThreads(
                all, "", DeletedMessageSupport.FILTER_ALL, "acc1");
        assertEquals(1, acc1Only.size());
        assertEquals("thread:t1", acc1Only.get(0).threadKey);

        assertTrue(DeletedMessageSupport.isInstagramPermalink("https://www.instagram.com/reel/ABC/"));
        assertFalse(DeletedMessageSupport.isInstagramPermalink("https://cdn.example.com/clip.mp4"));
    }

    @Test
    public void groupThreadsShowGroupNameAvatarAndMatchSearch() {
        db.putUser("10", "alice", "Alice", "https://cdn.example.com/alice.jpg");
        db.upsertMessage("m-g1", null, "t-grp", "10", "alice", "hey squad", null, null, "text", 1000L, "acc1");
        db.markDeleted("m-g1");
        db.saveThreadInfo("t-grp", "College Friends", true, "https://cdn.example.com/group.jpg");

        List<DeletedMessage> all = db.getDeletedMessages();
        List<ChatThread> threads = DeletedMessageSupport.buildThreads(all, "college", DeletedMessageSupport.FILTER_ALL);
        assertEquals(1, threads.size());
        assertEquals("College Friends", threads.get(0).title);
        assertEquals("@alice", threads.get(0).subtitle);
        assertEquals("https://cdn.example.com/group.jpg", threads.get(0).avatarUrl);
        assertTrue(threads.get(0).isGroup);
    }

    @Test
    public void buildThreadsExcludesViewerHandleFromOneToOneHeader() {
        db.putUser("viewer-1", "alt__kun", "Senku", "https://cdn.example.com/viewer.jpg");
        db.putUser("peer-2", "kuntal_devvrat", "Devrat Kuntal", "https://cdn.example.com/peer.jpg");
        db.upsertMessage("m-self", null, "t-dm", "viewer-1", "alt__kun", "hi", null, null, "text", 1000L, "viewer-1");
        db.upsertMessage("m-peer", null, "t-dm", "peer-2", "kuntal_devvrat", "hello", null, null, "text", 2000L, "viewer-1");
        db.markDeleted("m-self");
        db.markDeleted("m-peer");

        List<ChatThread> threads = DeletedMessageSupport.buildThreads(
                db.getDeletedMessages(), "", DeletedMessageSupport.FILTER_ALL, "viewer-1");
        assertEquals(1, threads.size());
        assertFalse(threads.get(0).isGroup);
        assertEquals("Devrat Kuntal", threads.get(0).title);
        assertEquals("@kuntal_devvrat", threads.get(0).subtitle);
        assertEquals("https://cdn.example.com/peer.jpg", threads.get(0).avatarUrl);
    }

    @Test
    public void formatInChatDeletedTextPrependsIndicatorOnce() {
        assertEquals("[Deleted]\nsecret text",
                SavedMessagesHook.formatInChatDeletedText("[Deleted]", "text", "secret text", null));
        assertEquals("[Deleted]\nsecret text",
                SavedMessagesHook.formatInChatDeletedText("[Deleted]", "text", "[Deleted]\nsecret text", null));
        assertEquals("[Deleted] [video]",
                SavedMessagesHook.formatInChatDeletedText("[Deleted]", "video", null, "https://cdn.example.com/v.mp4"));
        assertEquals("[Deleted]",
                SavedMessagesHook.formatInChatDeletedText("[Deleted]", null, null, null));
    }

    @Test
    public void localDeleteAllowedAfterKeptOrBypass() {
        SavedMessagesHook.markDeletedChatIds("old-srv", "old-ctx");
        assertTrue(SavedMessagesHook.shouldAllowLocalDelete("old-srv", "old-ctx", false));

        SavedMessagesHook.markKeptInChatNow("fresh-srv", "fresh-ctx");
        SavedMessagesHook.markDeletedChatIds("fresh-srv", "fresh-ctx");
        assertFalse(SavedMessagesHook.shouldAllowLocalDelete("fresh-srv", "fresh-ctx", false));

        SavedMessagesHook.markBypassLocalDelete("fresh-srv", "fresh-ctx");
        assertTrue(SavedMessagesHook.shouldAllowLocalDelete("fresh-srv", "fresh-ctx", false));

        SavedMessagesHook.markDeletedAndKeptIfNew("live-mqtt-srv", "live-mqtt-ctx");
        assertFalse(SavedMessagesHook.shouldAllowLocalDelete("live-mqtt-srv", "live-mqtt-ctx", false));

        // Regression: unsend bypass in account B (17630515216) must never suppress saving in account A.
        SavedMessagesHook.markBypassLocalDelete("17630515216", "331464", null);
        assertTrue(SavedMessagesHook.shouldAllowLocalDelete("17630515216", "331464", null, false));
        assertFalse(SavedMessagesHook.shouldAllowLocalDelete("999999999", "331464", null, false));
    }

    @Test
    public void crossAccountSessionViewerNeverRejectsIncomingItem() {
        assertTrue(SavedMessagesHook.shouldCaptureReceived(false, "sender-b", null));
        assertTrue(SavedMessagesHook.shouldCaptureReceived(false, "sender-b", "viewer-a"));
        assertFalse(SavedMessagesHook.shouldCaptureReceived(true, "viewer-a", "viewer-a"));
        assertTrue(SavedMessagesHook.shouldCaptureStored("sender-b", null));
        assertTrue(SavedMessagesHook.shouldCaptureStored("sender-b", "viewer-a"));
    }

    @Test
    public void unseenCountHidesAfterThreadOpenedAndUpdatesOnNewDeletes() {
        db.upsertMessage("u1", null, "t-seen", "10", "alice", "one", null, null, "text", 1000L, "v1");
        db.upsertMessage("u2", null, "t-seen", "10", "alice", "two", null, null, "text", 2000L, "v1");
        db.markDeleted("u1");
        db.markDeleted("u2");

        ChatThread thread = DeletedMessageSupport.buildThreads(
                db.getDeletedMessages(), "", DeletedMessageSupport.FILTER_ALL).get(0);
        assertEquals(2, DeletedMessageSupport.unseenCountForThread(thread, 0, 0L));
        assertEquals(0, DeletedMessageSupport.unseenCountForThread(thread, 2, 2000L));

        db.upsertMessage("u3", null, "t-seen", "10", "alice", "three", null, null, "text", 3000L, "v1");
        db.markDeleted("u3");
        ChatThread updated = DeletedMessageSupport.buildThreads(
                db.getDeletedMessages(), "", DeletedMessageSupport.FILTER_ALL).get(0);
        assertEquals(1, DeletedMessageSupport.unseenCountForThread(updated, 2, 2000L));
    }

    @Test
    public void groupsConsecutiveMessagesFromSameSenderOnSameDay() {
        db.upsertMessage("c1", null, "t-grp", "10", "alice", "one", null, null, "text", 1_700_000_000_000L, "v1");
        db.upsertMessage("c2", null, "t-grp", "10", "alice", "two", null, null, "text", 1_700_000_005_000L, "v1");
        db.upsertMessage("c3", null, "t-grp", "20", "bob", "three", null, null, "text", 1_700_000_010_000L, "v1");
        db.upsertMessage("c4", null, "t-grp", "20", "bob", "next day", null, null, "text", 1_700_200_000_000L, "v1");
        db.markDeleted("c1");
        db.markDeleted("c2");
        db.markDeleted("c3");
        db.markDeleted("c4");

        List<DeletedMessage> msgs = DeletedMessageSupport.buildThreads(
                db.getDeletedMessages(), "", DeletedMessageSupport.FILTER_ALL).get(0).messages;
        assertTrue(DeletedMessageSupport.isSameSenderCluster(msgs.get(0), msgs.get(1)));
        assertFalse(DeletedMessageSupport.isSameSenderCluster(msgs.get(1), msgs.get(2)));
        assertFalse(DeletedMessageSupport.isSameSenderCluster(msgs.get(2), msgs.get(3)));
    }
}
