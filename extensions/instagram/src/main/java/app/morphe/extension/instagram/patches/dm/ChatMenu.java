/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.dm;

import android.content.Context;

import app.morphe.extension.instagram.settings.SettingsStatus;
import com.instagram.common.session.UserSession;
import com.instagram.model.direct.DirectThreadKey;

public final class ChatMenu {
    private ChatMenu() { }

    public static boolean onButton(Context context, UserSession session, Object button,
                                   Object threadInfo, DirectThreadKey threadKey) {
        if (SettingsStatus.markChatAsRead && MarkChatAsRead.buttonAction(context, session, button, threadInfo, threadKey)) {
            return true;
        }
        return SettingsStatus.hiddenChats && HiddenChats.onMenuButton(session, button, threadKey);
    }
}
