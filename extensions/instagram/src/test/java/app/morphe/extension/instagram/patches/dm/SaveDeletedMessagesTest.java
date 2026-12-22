/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.dm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;

import java.util.List;

import app.morphe.extension.instagram.db.PikoMessageDb;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class SaveDeletedMessagesTest {
    private PikoMessageDb db;

    @Before
    public void openDatabase() {
        db = PikoMessageDb.getInstance(RuntimeEnvironment.getApplication());
    }

    @After
    public void closeDatabase() {
        db.close();
        ReflectionHelpers.setStaticField(PikoMessageDb.class, "instance", null);
    }

    @Test
    public void opensVoiceMessagesWithTheDefaultAudioPlayerEvenForMp4Urls() {
        String url = "https://example.invalid/voice.mp4?token=a%2Fb";
        String id = db.upsertMessage("123", null, "thread", "42", "sender", url, "voice_media", 100L);
        assertTrue(db.markDeleted(id));

        Utils.setContext(RuntimeEnvironment.getApplication());
        try (var host = Robolectric.buildActivity(Activity.class).create()) {
            Activity activity = host.get();
            DeletedMessagesActivity.setupOnActivity(activity);
            host.start().resume();
            ListView messages = findMessageList(activity.findViewById(android.R.id.content));
            assertNotNull(messages);
            assertTrue(messages.performItemClick(null, 0, 0));
            ListView options = ShadowAlertDialog.getLatestAlertDialog().getListView();
            assertTrue(options.performItemClick(null, 1, 1));

            Intent intent = Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(Intent.ACTION_VIEW, intent.getAction());
            assertEquals("audio/*", intent.getType());
            assertEquals(url, intent.getDataString());
            assertNull(intent.getPackage());
        }
    }

    private static ListView findMessageList(View view) {
        if (view instanceof ListView list) return list;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                ListView list = findMessageList(group.getChildAt(i));
                if (list != null) return list;
            }
        }
        return null;
    }

    @Test
    public void excludesOwnMessages() {
        assertFalse(SavedMessagesHook.shouldCaptureReceived(true, null, "me"));
        assertFalse(SavedMessagesHook.shouldCaptureReceived(false, "me", "me"));
        assertTrue(SavedMessagesHook.shouldCaptureReceived(false, "sender", "me"));
        assertFalse(SavedMessagesHook.shouldCaptureStored("me", "me"));
        assertTrue(SavedMessagesHook.shouldCaptureStored("sender", "me"));
    }

    @Test
    public void mergesTwoCapturesWithoutLosingDeletion() {
        String imageUrl = "https://example.invalid/image.jpg";
        String local = db.upsertMessage(null, "client", "thread", "42", null,
                "Photo", "unknown", 100L);
        String remote = db.upsertMessage("123", null, null, "42", "sender",
                imageUrl, "media", 101L);
        assertNotNull(local);
        assertNotEquals(local, remote);
        assertTrue(db.getDeletedMessages().isEmpty());
        assertTrue(db.markDeleted(remote));

        String merged = db.resolveAndMergeMessageId("123", "client");
        assertNotNull(merged);
        db.close();
        assertEquals(merged, db.resolveAndMergeMessageId("123", null));
        assertEquals(merged, db.resolveAndMergeMessageId(null, "client"));
        List<PikoMessageDb.DeletedMessage> history = db.getDeletedMessages();
        assertEquals(1, history.size());
        PikoMessageDb.DeletedMessage message = history.get(0);
        assertEquals(merged, message.messageId);
        assertEquals("thread", message.threadId);
        assertEquals("42", message.senderId);
        assertEquals("sender", message.senderUsername);
        assertEquals("media", message.messageType);
        assertEquals(imageUrl, message.content);
        assertFalse(db.markDeleted(merged));
    }

    @Test
    public void deletingSelectionKeepsOtherMessages() {
        String selected = db.upsertMessage("123", null, "first", "42", "sender",
                "Hello", "text", 100L);
        String other = db.upsertMessage("456", null, "second", "42", "sender",
                "Hello", "text", 101L);
        assertTrue(db.markDeleted(selected));
        assertTrue(db.markDeleted(other));

        db.deleteSaved(List.of(selected));
        db.close();
        assertNull(db.resolveAndMergeMessageId("123", null));
        List<PikoMessageDb.DeletedMessage> history = db.getDeletedMessages();
        assertEquals(1, history.size());
        assertEquals(other, history.get(0).messageId);
        assertEquals("second", history.get(0).threadId);
        assertEquals("Hello", history.get(0).content);
    }
}
