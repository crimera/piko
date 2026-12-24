/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.patches.devFlags;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;

import app.morphe.extension.crimera.PikoUtils;
import app.morphe.extension.instagram.entity.DeveloperOptions;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.entity.DeveloperOptionsItem;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.settings.SettingsBackup;
import app.morphe.extension.instagram.settings.RestartPolicy;
import app.morphe.extension.instagram.settings.SettingsRestart;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

public class HookFlags {
    private static Map<String, Boolean> BOOL_FLAGS = new HashMap<>();
    private static Map<String, Long> LONG_FLAGS = new HashMap<>();
    private static volatile Map<String, Object> extendedFlags = java.util.Collections.emptyMap();
    private static DeveloperOptions developerOptions = new DeveloperOptions();

    private static final String PROFILE_SUGGESTIONS = "33903::2"; // ig_account_discovery_launcher::self_profile_chaining_enabled
    private static final String SEARCH_SUGGESTIONS = "130063::0"; // ig_su_in_search_null_state_fbid::is_enabled
    private static final String LEGACY_SEARCH_SUGGESTIONS = "63806::0"; // ig_su_in_search_null_state::is_enabled
    private static final String STORY_NETEGO_SUGGESTIONS = "110765::0"; // ig_su_stories_netego_migration::is_enabled
    private static final String STORY_MIDCARD_SUGGESTIONS = "119286::4"; // ig_android_stories_midcard_platform::enable_su_midcard
    private static final String REMOVE_INBOX_SUGGESTIONS = "80010::0"; // ig4a_direct_remove_suggestions::should_remove_suggestions
    private static final String INBOX_SUGGESTIONS_DELAY = "75196::8"; // igd_inbox_fetch_optimizations::null_state_suggestions_queries_delay_ms
    private static volatile boolean hideSuggestedAccounts;

    private static final Set<String> CAPTION_COMMENT_SHEET_FLAGS = Set.of(
            "103882::0", // ig_android_feed_caption_post_tap::show_caption_sheet
            "99585::1" // ig4a_reels_caption_learn_more::is_enabled_for_organic
    );

    // Older catalogs also grouped the search layout and styling flags with the visibility flag.
    private static final Set<String> SUGGESTED_ACCOUNT_KEYS = Set.of(
            PROFILE_SUGGESTIONS, LEGACY_SEARCH_SUGGESTIONS, SEARCH_SUGGESTIONS, INBOX_SUGGESTIONS_DELAY,
            REMOVE_INBOX_SUGGESTIONS, STORY_NETEGO_SUGGESTIONS, STORY_MIDCARD_SUGGESTIONS,
            "130063::4", // ig_su_in_search_null_state_fbid::should_read_params_from_fbid_mc
            "130063::3", // ig_su_in_search_null_state_fbid::is_blue_follow_button_enabled
            "130063::2", // ig_su_in_search_null_state_fbid::new_see_all_label_enabled
            // 130063::0 = ig_su_in_search_null_state_fbid::is_enabled
            // 130063::4 = ig_su_in_search_null_state_fbid::should_read_params_from_fbid_mc
            // 130063::3 = ig_su_in_search_null_state_fbid::is_blue_follow_button_enabled
            // 130063::2 = ig_su_in_search_null_state_fbid::new_see_all_label_enabled
            "130063::0,130063::4,130063::3,130063::2");

    public enum ActionBarButton {
        BLENDS("show_chat_blends", "76757::0"), // ig_android_blends_fbid::enable_thread_header_entrypoint
        MUSE("show_profile_muse", "140592::0"), // ig_profile_hatch_nav_bar_upsell::is_hatch_icon_in_self_nav_bar_enabled
        THREADS("show_profile_threads", "58467::20"); // ig_spain_growth::is_ig_to_p92_app_switcher_enabled_android

        private final String settingKey;
        private final String catalogKey;

        ActionBarButton(String settingKey, String catalogKey) {
            this.settingKey = settingKey;
            this.catalogKey = catalogKey;
        }

        private Boolean savedChoice(SharedPreferences settings) {
            return settings.contains(settingKey) ? settings.getBoolean(settingKey, false) : null;
        }

        public Boolean override() {
            Context context = Utils.getContext();
            if (context == null) return null;
            Boolean choice = savedChoice(context.getSharedPreferences(Constants.PIKO_SETTINGS, Context.MODE_PRIVATE));
            if (choice != null) return choice;
            String state = context.getSharedPreferences(Constants.REC_FLAGS, Context.MODE_PRIVATE).getString(catalogKey, null);
            if ("enable".equals(state)) return true;
            if ("disable".equals(state)) return false;
            return null;
        }

        public void setShown(boolean shown) {
            Boolean previous = override();
            Utils.getContext().getSharedPreferences(Constants.PIKO_SETTINGS, Context.MODE_PRIVATE)
                    .edit().putBoolean(settingKey, shown).apply();
            SettingsRestart.markChanged(settingKey, RestartPolicy.REQUIRED, previous, shown);
        }
    }

    private static void simpleOverflowMenuFlags() {
        BOOL_FLAGS.put("104772", false); //ig_ini
        BOOL_FLAGS.put("100002", true); //ig_igds_android_prism_overflow_sheet
    }

    private static void adsFlags() {
//        BOOL_FLAGS.put("58206::0", false); // ig_android_search_grid_ads::is_acp_enabled
//        BOOL_FLAGS.put("72396::0", false); // ig_android_signal_loss_app_ad_invalidation::is_mae_exclusion_feed_enabled
//        BOOL_FLAGS.put("78046::0", false); // ig_android_signal_loss_app_ad_invalidation_v2::is_mae_exclusion_feed_enabled
//        BOOL_FLAGS.put("78046::9", false); // ig_android_signal_loss_app_ad_invalidation_v2::enable_no_invalidation_reason_for_mae_exclusion
//        BOOL_FLAGS.put("79181::0", false); //ig_reels_ads_1x2_explore_halc_android::is_enabled
        BOOL_FLAGS.put("110800::0", false); //ig_android_controller_migration::use_v2_controller Removed in version 435.0.0.0.2
        BOOL_FLAGS.put("114983", false); //ig_stories_restyle_midcard
        BOOL_FLAGS.put("95150", false); //ig_stories_music_midcard
        BOOL_FLAGS.put("84366::12", false); //ig_stories_ayt_midcard::enable_add_yours
        BOOL_FLAGS.put("120110", false); //ig_android_scroll_break
        BOOL_FLAGS.put("105778", false); //ig_android_restyle_post_cap_promo_dialog
    }

    // Thanks to @brosssh
    private static void suggestedContentFlags() {
        BOOL_FLAGS.put("82771::0", false); //igx_foundation_litho_stories_tray::is_litho_stories_tray_enabled
//        BOOL_FLAGS.put("109730", false); //ig_android_ai_discovery_menu
//        BOOL_FLAGS.put("80654", false); //ig_meta_ai_cdd_reels_viewer
    }

    private static void profileActionBarFlags() {
        Set<String> pref = Pref.userProfileActionBarButtons();
        if (!pref.equals(Set.of(Constants.AB_CREATE))) {
            BOOL_FLAGS.put("81826::0", true); //igx_action_bar_service_replacement::is_profile_replaced
            BOOL_FLAGS.put("89230::0", true); // ig_android_profile_overflow_menu_redesign_launcher::enabled
        }
    }

    private static void mainFeedActionBarFlags() {
        Set<String> pref = Pref.mainFeedActionBarButtons();
        if (!pref.equals(Set.of(Constants.AB_CREATE, Constants.AB_NOTIFICATIONS))) {
            BOOL_FLAGS.put("81826::1", true); //igx_action_bar_service_replacement::is_main_feed_replaced
            BOOL_FLAGS.put("81826::4", true); //igx_action_bar_service_replacement::is_main_feed_large_screen_replaced
        }
    }

    static boolean ownsCatalogEntry(String code) {
        if (SUGGESTED_ACCOUNT_KEYS.contains(code)) return true;
        for (ActionBarButton button : ActionBarButton.values()) {
            if (button.catalogKey.equals(code)) return true;
        }
        return false;
    }

    static void applyFeatureFlags(SharedPreferences settings, Map<String, Boolean> previous,
                                  Map<String, Boolean> overrides, boolean hideSuggestedAccounts) {
        if (Pref.hasCustomActionBarButtons(Pref.inboxActionBarButtons())) {
            // The legacy inbox skips the IgdsActionBar that hosts all Piko buttons.
            overrides.put("77074::0", true); // igd_android_inbox_action_bar_rewrite::is_enabled
        }

        if (Pref.openReelsOnFollowing()) {
            // Without sticky mode the dropdown drops For You. Inline switching keeps both feeds in the tab.
            overrides.put("100761::3", true); // enable_reels_sticky_following_subtab
            overrides.put("100761::11", true); // enable_reels_sticky_following_subtab_inline_switch
        }

        if (Pref.disableSpeedLock()) {
            // Holding still plays at 2x. Only the swipe that keeps it at 2x is turned off.
            overrides.put("84259::55", false); // ig_android_fast_reels_fbidv2::enable_lockup
            overrides.put("84259::61", false); // ig_android_fast_reels_fbidv2::enable_lockup_on_ads
            overrides.put("127920::92", false); // ig_android_longform_video::enable_2x_lock
        }

        previous.keySet().removeAll(SUGGESTED_ACCOUNT_KEYS);
        if (hideSuggestedAccounts) {
            overrides.put(PROFILE_SUGGESTIONS, false);
            overrides.put(SEARCH_SUGGESTIONS, false);
            overrides.put(LEGACY_SEARCH_SUGGESTIONS, false);
            overrides.put(STORY_NETEGO_SUGGESTIONS, false);
            overrides.put(STORY_MIDCARD_SUGGESTIONS, false);
            overrides.put(REMOVE_INBOX_SUGGESTIONS, true);
        }
        for (ActionBarButton button : ActionBarButton.values()) {
            Boolean old = previous.remove(button.catalogKey);
            Boolean choice = button.savedChoice(settings);
            Boolean effective = choice != null ? choice : old;
            if (effective != null) overrides.put(button.catalogKey, effective);
        }
    }

    public static boolean hideInboxSuggestions(String category) {
        // The same response also carries pending follow requests.
        return hideSuggestedAccounts && ("message_suggestions".equals(category)
                || "people_who_follow_you".equals(category)
                || "suggested_accounts_to_follow".equals(category));
    }

    static Map<String, Long> loadLongFlags() {
        Map<String, Long> flags = SettingsStatus.recommendedFlags ? FlagsSharedPref.getAllLong() : new HashMap<>();
        // Ignore the removed inbox delay left in older backups.
        flags.remove(INBOX_SUGGESTIONS_DELAY);
        return flags;
    }

    private static Map<String, Object> loadExtendedFlags(Context context) {
        return FlagsSharedPref.extendedOverrides(
                context.getSharedPreferences(Constants.REC_FLAGS, Context.MODE_PRIVATE).getAll());
    }

    static Set<String> savedCatalogIds() {
        Set<String> ids = new HashSet<>(FlagsSharedPref.getAll().keySet());
        // These overrides are handled independently of the downloaded catalog.
        ids.removeIf(HookFlags::ownsCatalogEntry);
        ids.removeAll(CAPTION_COMMENT_SHEET_FLAGS);
        ids.addAll(loadLongFlags().keySet());
        ids.addAll(loadExtendedFlags(Utils.getContext()).keySet());
        return ids;
    }

    public static void load() {
        Context context = Utils.getContext();
        if (context != null) {
            try {
                SettingsBackup.finishPendingFlagRestore(context);
            } catch (Exception e) {
                Logger.printException(() -> "Could not finish restoring recommended flags", e);
            }
            Map<String, Boolean> choices = FlagsSharedPref.getAll();
            hideSuggestedAccounts = (SettingsStatus.disableDiscoverPeople || SettingsStatus.recommendedFlags)
                    && Pref.disableDiscoverPeople();
            applyFeatureFlags(context.getSharedPreferences(Constants.PIKO_SETTINGS, Context.MODE_PRIVATE),
                    choices, BOOL_FLAGS, hideSuggestedAccounts);
            LONG_FLAGS = loadLongFlags();
            extendedFlags = java.util.Collections.emptyMap();
            if (SettingsStatus.recommendedFlags) {
                Map<String, Object> extended = loadExtendedFlags(context);
                if (choices.isEmpty() && LONG_FLAGS.isEmpty() && extended.isEmpty()) return;

                // Filter expanded choices, leaving the saved group keys and other patches' overrides intact.
                RecommendedFlags.Catalog catalog = RecommendedFlags.readCatalog(false);
                catalog.filterOverrides(LONG_FLAGS, Set.of());
                extended.keySet().retainAll(catalog.activeIds);
                extendedFlags = extended;
                // Caption taps also have legacy overrides outside the recommended catalog.
                catalog.filterOverrides(choices, CAPTION_COMMENT_SHEET_FLAGS);
                BOOL_FLAGS.putAll(choices);
            }
        }
    }

    private static Object extendedOverride(long specifier) {
        Map<String, Object> overrides = extendedFlags;
        if (overrides.isEmpty()) return null;
        return overrides.get(new DeveloperOptionsItem(specifier).getConfigId());
    }

    public static Double handleDoubleFlags(long specifier) {
        Object value = extendedOverride(specifier);
        return value instanceof Double ? (Double) value : null;
    }

    public static String handleStringFlags(long specifier) {
        Object value = extendedOverride(specifier);
        return value instanceof String ? (String) value : null;
    }

    public static Boolean handleBoolFlags(long mobileConfigSpecifier) {
        try {
            DeveloperOptionsItem developerOptionsItem = new DeveloperOptionsItem(mobileConfigSpecifier);
            String configId = developerOptionsItem.getConfigId();
            // Focus Lock can expire while Instagram is running, so leave the saved overrides intact.
            if (CAPTION_COMMENT_SHEET_FLAGS.contains(configId) && Pref.hideCommentButtons()) return false;

            Boolean universalFlag = BOOL_FLAGS.get(developerOptionsItem.getUniversalId());
            return universalFlag != null ? universalFlag : BOOL_FLAGS.get(configId);
        } catch (Exception e) {
            PikoUtils.logger(e);
        }
        return null;
    }

    // mobileConfig has no dedicated int type, hence the integer-valued flags (counts, limits) are stored and returned.
    // as long instead of boolean
    public static Long handleLongFlags(long mobileConfigSpecifier) {
        try {
            DeveloperOptionsItem developerOptionsItem = new DeveloperOptionsItem(mobileConfigSpecifier);
            String universalId = developerOptionsItem.getUniversalId();
            Long universalFlag = LONG_FLAGS.getOrDefault(universalId, null);
            if(universalFlag!=null) return universalFlag;

            String configId = developerOptionsItem.getConfigId();
            return LONG_FLAGS.getOrDefault(configId, null);
        } catch (Exception e) {
            PikoUtils.logger(e);
        }
        return null;
    }

}
