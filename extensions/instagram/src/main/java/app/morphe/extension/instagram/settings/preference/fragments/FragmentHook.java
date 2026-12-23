/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
*/

package app.morphe.extension.instagram.settings.preference.fragments;

import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.settings.ActivityHook;
import app.morphe.extension.instagram.settings.preference.screens.RecommendedFlagsScreen;
import app.morphe.extension.instagram.settings.preference.SettingsCategory;

public class FragmentHook {

    public static void startFragment(String key) {
        String titleKey = titleKeyForFragment(key);
        if (titleKey != null) {
            ActivityHook.startPikoActivity(key, titleKey);
        }
    }

    public static boolean isFragmentKey(String key) {
        return key != null && key.startsWith("piko_frag_");
    }

    private static String titleKeyForFragment(String key) {
        SettingsCategory category = SettingsCategory.forKey(key);
        if (category != null) return category.titleKey;
        if (Constants.PIKO_FRAGMENT_FOCUS_LOCK.equals(key)) return "piko_focus_lock";
        if (Constants.PIKO_FRAGMENT_FONT.equals(key)) return "piko_category_font";
        if (RecommendedFlagsScreen.isFlagsScreen(key)) return RecommendedFlagsScreen.titleKey(key);
        return null;
    }

    public static void startSettings() {
        ActivityHook.startPikoActivity(Constants.PIKO_FRAGMENT_SETTINGS, "piko_title_settings");
    }
}
