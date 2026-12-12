/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.dm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.NotificationManager;
import android.os.Handler;
import android.os.Looper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.Set;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.db.PikoMessageDb;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class HiddenChatsTest {
    private static final String CHAT = "DirectThreadKey{mThreadId='42'}";

    @Before
    public void setUp() {
        Utils.setContext(RuntimeEnvironment.getApplication());
        SharedPref.setBooleanPref(Settings.HIDDEN_CHATS.key, true);
        SharedPref.setBooleanPref(Settings.HIDDEN_CHATS_MUTE.key, true);
    }

    @After
    public void tearDown() {
        ReflectionHelpers.setField(ReflectionHelpers.getStaticField(HiddenChatsPref.class, "INSTANCE"), "sp", null);
        ReflectionHelpers.setField(ReflectionHelpers.getStaticField(SharedPref.class, "INSTANCE"), "sp", null);
    }

    @Test
    public void hidingAndUnhidingUseTheThreadIdWithinOneAccount() {
        String updated = "DirectThreadKey{mThreadId='42', mShortId='7'}";
        HiddenChatsPref.add("first", CHAT);
        HiddenChatsPref.add("first", updated);
        assertEquals(Set.of(updated), HiddenChatsPref.get("first"));
        assertTrue(HiddenChatsPref.ids("second").isEmpty());

        HiddenChatsPref.add("second", CHAT);
        HiddenChatsPref.remove("first", CHAT);
        assertTrue(HiddenChatsPref.ids("first").isEmpty());
        assertEquals(Set.of("42"), HiddenChatsPref.ids("second"));
    }

    @Test
    public void deletionMuteChecksAllAccountsAndRespectsBothSwitches() {
        // Saved deletions have a thread ID but no receiving account.
        HiddenChatsPref.add("first", "DirectThreadKey{mThreadId='420'}");
        HiddenChatsPref.add("second", CHAT);
        assertTrue(HiddenChats.shouldMuteDeletion("420"));
        assertTrue(HiddenChats.shouldMuteDeletion("42"));
        assertFalse(HiddenChats.shouldMuteDeletion("4"));

        SharedPref.setBooleanPref(Settings.HIDDEN_CHATS_MUTE.key, false);
        assertFalse(HiddenChats.shouldMuteDeletion("42"));
        SharedPref.setBooleanPref(Settings.HIDDEN_CHATS_MUTE.key, true);
        SharedPref.setBooleanPref(Settings.HIDDEN_CHATS.key, false);
        assertFalse(HiddenChats.shouldMuteDeletion("42"));
    }

    @Test
    public void mutedDeletionsStillReachHistoryAndUnhidingRestoresNotifications() {
        SharedPref.setBooleanPref(Settings.SAVE_DELETED_MESSAGES.key, true);
        HiddenChatsPref.add("first", CHAT);
        NotificationManager notifications = RuntimeEnvironment.getApplication()
                .getSystemService(NotificationManager.class);
        PikoMessageDb db = PikoMessageDb.getInstance(RuntimeEnvironment.getApplication());
        // Run the real deletion callback on a queue the test can drain without sleeping.
        ReflectionHelpers.setStaticField(SavedMessagesHook.class, "sWorker", new Handler(Looper.getMainLooper()));
        try {
            db.upsertMessage("101", null, "42", "7", "sender", "Hidden", "text", 100L);
            SavedMessagesHook.onMessageHiddenFromDb("101", null);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, db.getDeletedMessages().size());
            assertEquals(0, notifications.getActiveNotifications().length);

            HiddenChatsPref.remove("first", CHAT);
            db.upsertMessage("102", null, "42", "7", "sender", "Visible", "text", 200L);
            SavedMessagesHook.onMessageHiddenFromDb("102", null);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(2, db.getDeletedMessages().size());
            assertEquals(1, notifications.getActiveNotifications().length);
            assertEquals(SavedMessagesHook.NOTIFICATION_CHANNEL_ID,
                    notifications.getActiveNotifications()[0].getNotification().getChannelId());
        } finally {
            ReflectionHelpers.setStaticField(SavedMessagesHook.class, "sWorker", null);
            db.close();
            ReflectionHelpers.setStaticField(PikoMessageDb.class, "instance", null);
        }
    }
}
