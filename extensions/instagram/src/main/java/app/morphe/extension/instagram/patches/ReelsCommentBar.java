/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches;

import android.view.View;
import android.view.ViewGroup;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;

public final class ReelsCommentBar {
    private ReelsCommentBar() {}

    public static boolean shouldHide(Enum<?> source) {
        if (source == null || !SettingsStatus.hideReelsCommentBar
                || !SharedPref.getBooleanPref(Settings.HIDE_REELS_COMMENT_BAR)) return false;
        String name = source.name();
        return !name.equals("CLIPS_TAB") && !name.equals("CLIPS_TAB_HOMECOMING") && !name.equals("UNKNOWN");
    }

    public static void removePrompt(View prompt, Integer actionLabel, Integer actionDescription) {
        if (!(prompt.getParent() instanceof ViewGroup)) return;
        ViewGroup row = (ViewGroup) prompt.getParent();
        // Instagram can make the prompt visible again when the active reel changes.
        row.removeView(prompt);
        if (actionLabel != null || actionDescription != null) return;

        row.setVisibility(View.GONE);
        // Other controls can be added directly to the outer frame as the user scrolls.
        if (row.getParent() instanceof View) {
            View frame = (View) row.getParent();
            ViewGroup.LayoutParams params = frame.getLayoutParams();
            params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            frame.setLayoutParams(params);
        }
    }
}
