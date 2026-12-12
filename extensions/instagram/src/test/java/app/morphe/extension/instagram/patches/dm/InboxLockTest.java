/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.dm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Intent;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class InboxLockTest {
    private static final String SENDER = "Private sender";
    private static final String BODY = "Private message";
    private Application app;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        Utils.setContext(app);
        ReflectionHelpers.setField(ReflectionHelpers.getStaticField(SharedPref.class, "INSTANCE"), "sp", null);
        SharedPref.setBooleanPref(Settings.INBOX_LOCK_NOTIFICATIONS.key, true);
    }

    @After
    public void tearDown() {
        ReflectionHelpers.setStaticField(InboxLock.class, "initialized", false);
        ReflectionHelpers.setStaticField(InboxLock.class, "unlocked", false);
        ReflectionHelpers.setField(ReflectionHelpers.getStaticField(SharedPref.class, "INSTANCE"), "sp", null);
    }

    private void lockInbox() {
        SharedPref.setBooleanPref(Settings.INBOX_LOCK.key, true);
        InboxLock.init(app);
        assertTrue(InboxLock.mustConfirmToDisable());
    }

    private Notification notification(String channel, String category) {
        PendingIntent open = PendingIntent.getActivity(app, 0,
                new Intent("open").setPackage(app.getPackageName()), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(app, channel)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setCategory(category)
                .setContentTitle(SENDER)
                .setContentText(BODY)
                .setStyle(new Notification.BigTextStyle().bigText(SENDER + ": " + BODY))
                .setContentIntent(open)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build();
    }

    @Test
    public void lockedInboxHidesRegularAndDeletedMessagesButKeepsTheTapAction() {
        lockInbox();
        assertPrivate(notification("ig_direct", null));
        assertPrivate(notification("another_channel", Notification.CATEGORY_MESSAGE));
        assertPrivate(notification(SavedMessagesHook.NOTIFICATION_CHANNEL_ID, Notification.CATEGORY_MESSAGE));
    }

    private void assertPrivate(Notification original) {
        Notification hidden = InboxLock.hideNotification(original);
        assertEquals(Notification.VISIBILITY_PRIVATE, hidden.visibility);
        assertEquals(original.getChannelId(), hidden.getChannelId());
        assertEquals(original.contentIntent, hidden.contentIntent);
        assertNull(hidden.extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        for (String key : new String[]{Notification.EXTRA_TITLE, Notification.EXTRA_TEXT}) {
            CharSequence value = hidden.extras.getCharSequence(key);
            assertNotNull(key, value);
            assertFalse(key, value.toString().contains(SENDER));
            assertFalse(key, value.toString().contains(BODY));
        }
    }

    @Test
    public void unrelatedNotificationsPassThroughWhileLocked() {
        lockInbox();
        Notification social = notification("likes", Notification.CATEGORY_SOCIAL);
        assertSame(social, InboxLock.hideNotification(social));
    }

    @Test
    public void hidesPreviewsOnlyWhileLockedWithNotificationPrivacyEnabled() {
        Notification message = notification("ig_direct", Notification.CATEGORY_MESSAGE);
        InboxLock.init(app);
        assertSame(message, InboxLock.hideNotification(message));

        lockInbox();
        SharedPref.setBooleanPref(Settings.INBOX_LOCK_NOTIFICATIONS.key, false);
        assertSame(message, InboxLock.hideNotification(message));

        SharedPref.setBooleanPref(Settings.INBOX_LOCK_NOTIFICATIONS.key, true);
        assertPrivate(message);
        ReflectionHelpers.setStaticField(InboxLock.class, "unlocked", true);
        assertSame(message, InboxLock.hideNotification(message));
    }
}
