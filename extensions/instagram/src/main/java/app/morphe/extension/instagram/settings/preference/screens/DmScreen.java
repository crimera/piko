/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference.screens;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.preference.PreferenceScreen;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.settings.preference.PreferenceHelper;

public final class DmScreen {
    private DmScreen() {}

    public static boolean isAvailable() {
        return SettingsStatus.markChatAsRead || SettingsStatus.unlimitedReplaysOnEphemeralMedia
                || SettingsStatus.saveDeletedMessages || SettingsStatus.inboxLock || SettingsStatus.hiddenChats
                || SettingsStatus.disableDisappearingMessagesGesture || SettingsStatus.sendKeyboardGifs;
    }

    public static void build(PreferenceScreen screen, PreferenceHelper helper) {
        if (!isAvailable()) return;

        if (SettingsStatus.disableDisappearingMessagesGesture) {
            screen.addPreference(helper.switchPreference(
                    str("piko_disable_disappearing_messages_gesture"),
                    str("piko_disable_disappearing_messages_gesture_desc"),
                    Settings.DISABLE_DISAPPEARING_MESSAGES_GESTURE));
        }

        if (SettingsStatus.sendKeyboardGifs) {
            screen.addPreference(helper.switchPreference(
                    str("piko_send_keyboard_gifs"),
                    str("piko_send_keyboard_gifs_desc"),
                    Settings.SEND_KEYBOARD_GIFS));
        }

        if (SettingsStatus.unlimitedReplaysOnEphemeralMedia) {
            screen.addPreference(helper.switchPreference(
                    str("piko_unlimited_replays"),
                    str("piko_unlimited_replays_desc"),
                    Settings.UNLIMITED_REPLAYS));
            screen.addPreference(helper.switchPreference(
                    str("piko_ephemeral_caption"),
                    str("piko_ephemeral_caption_desc"),
                    Settings.EPHEMERAL_MEDIA_CAPTION));
        }

        if (SettingsStatus.markChatAsRead) {
            screen.addPreference(helper.switchPreference(
                    str("piko_enable_mark_chat_as_read"),
                    str("piko_enable_mark_chat_as_read_desc"),
                    Settings.ENABLE_MARK_CHAT_AS_READ));
        }

        if (SettingsStatus.inboxLock) {
            screen.addPreference(helper.switchPreference(
                    str("piko_inbox_lock"), str("piko_inbox_lock_desc"), Settings.INBOX_LOCK));
            screen.addPreference(helper.availableWhen(
                    helper.switchPreference(
                            str("piko_inbox_lock_notifications"),
                            str("piko_inbox_lock_notifications_desc"),
                            Settings.INBOX_LOCK_NOTIFICATIONS),
                    () -> SharedPref.getBooleanPref(Settings.INBOX_LOCK)));
        }

        if (SettingsStatus.hiddenChats) {
            screen.addPreference(helper.switchPreference(
                    str("piko_hidden_chats"), str("piko_hidden_chats_desc"), Settings.HIDDEN_CHATS));
            screen.addPreference(helper.availableWhen(
                    helper.buttonPreference(
                            str("piko_view_hidden_chats"),
                            "",
                            "view_hidden_chats"),
                    () -> SharedPref.getBooleanPref(Settings.HIDDEN_CHATS)));
            screen.addPreference(helper.availableWhen(
                    helper.switchPreference(
                            str("piko_hidden_chats_mute"),
                            str("piko_hidden_chats_mute_desc"),
                            Settings.HIDDEN_CHATS_MUTE),
                    () -> SharedPref.getBooleanPref(Settings.HIDDEN_CHATS)));
        }

        if (SettingsStatus.saveDeletedMessages) {
            screen.addPreference(helper.switchPreference(
                    str("piko_save_deleted_messages"),
                    str("piko_save_deleted_messages_desc"),
                    Settings.SAVE_DELETED_MESSAGES));
            screen.addPreference(helper.buttonPreference(
                    str("piko_view_deleted_messages"), "", "view_deleted_messages"));
        }
    }
}
