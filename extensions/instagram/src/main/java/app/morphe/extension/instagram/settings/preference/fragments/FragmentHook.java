/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
*/

package app.morphe.extension.instagram.settings.preference.fragments;


import android.content.Context;

import app.morphe.extension.crimera.PikoUtils;
import app.morphe.extension.instagram.settings.ActivityHook;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.settings.preference.RecommendedFlagsScreen;

@SuppressWarnings("deprecation")
public class FragmentHook {

    public static void startFragment(String key) {
        String titleKey = titleKeyForFragment(key);
        if (titleKey != null) {
            ActivityHook.startPikoActivity(key, titleKey);
        }
    }

    public static String titleKeyForFragment(String key) {
        String actionBarTitleKey = null;

        if(key.equals(Constants.PIKO_FRAGMENT_ADS)){
            actionBarTitleKey = "piko_category_ads";
        }else if(key.equals(Constants.PIKO_FRAGMENT_GHOST)){
            actionBarTitleKey = "piko_category_ghost";
        }else if(key.equals(Constants.PIKO_FRAGMENT_STORY)){
            actionBarTitleKey = "piko_category_story";
        }else if(key.equals(Constants.PIKO_FRAGMENT_LINKS)){
            actionBarTitleKey = "piko_category_links";
        }else if(key.equals(Constants.PIKO_FRAGMENT_DISTRACTION_FREE)){
            actionBarTitleKey = "piko_category_distraction_free";
        }else if(key.equals(Constants.PIKO_FRAGMENT_FOCUS_LOCK)){
            actionBarTitleKey = "piko_focus_lock";
        }else if(key.equals(Constants.PIKO_FRAGMENT_APPEARANCE)){
            actionBarTitleKey = "piko_category_appearance";
        }else if(key.equals(Constants.PIKO_FRAGMENT_PROFILE)){
            actionBarTitleKey = "piko_navigation_tab_profile";
        }else if(key.equals(Constants.PIKO_FRAGMENT_POSTS)){
            actionBarTitleKey = "piko_category_posts";
        }else if(key.equals(Constants.PIKO_FRAGMENT_REELS)){
            actionBarTitleKey = "piko_navigation_tab_reels";
        }else if(key.equals(Constants.PIKO_FRAGMENT_DOWNLOAD_MEDIA)){
            actionBarTitleKey = "piko_category_downloads";
        }else if(key.equals(Constants.PIKO_FRAGMENT_NAV_BTNS)){
            actionBarTitleKey = "piko_category_navigation_tabs";
        }else if(key.equals(Constants.PIKO_FRAGMENT_DEV_OPTIONS)){
            actionBarTitleKey = "piko_category_dev_options";
        }else if(key.equals(Constants.PIKO_FRAGMENT_ABOUT)){
            actionBarTitleKey = "piko_category_about";
        }else if(key.equals(Constants.PIKO_FRAGMENT_ACTION_BAR)){
            actionBarTitleKey = "piko_category_action_bar";
        }else if(key.equals(Constants.PIKO_FRAGMENT_DM)){
            actionBarTitleKey = "piko_category_dm";
        }else if(key.equals(Constants.PIKO_FRAGMENT_FILTER_CONTENT)){
            actionBarTitleKey = "piko_category_filter_content";
        }else if(RecommendedFlagsScreen.isFlagsScreen(key)){
            actionBarTitleKey = RecommendedFlagsScreen.titleKey(key);
        }else if(key.equals(Constants.PIKO_FRAGMENT_INSTANTS)){
            actionBarTitleKey = "piko_instants_title";
        }else if(key.equals(Constants.PIKO_FRAGMENT_FONT)){
            actionBarTitleKey = "piko_category_font";
        }else if(key.equals(Constants.PIKO_FRAGMENT_GLASS_NAVIGATION_BAR)){
            actionBarTitleKey = "piko_glass_navigation_bar";
        }

        return actionBarTitleKey;
    }

    public static void startSettings(){
        ActivityHook.startPikoActivity(Constants.PIKO_FRAGMENT_SETTINGS,"piko_title_settings");
    }

}
