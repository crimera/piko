/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.patches.devFlags;

import java.util.List;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;

import static app.morphe.extension.instagram.utils.IgStr.str;

import app.morphe.extension.crimera.PikoUtils;
import app.morphe.extension.instagram.entity.DeveloperOptions;
import app.morphe.extension.instagram.entity.DeveloperOptionsItem;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.utils.InstaUtils;
import app.morphe.extension.shared.Utils;

public class RecommendedFlags {
    private static final String MENU_ICON = "117613::0"; // ig_overflow_menu_icon::use_more_lines_icon
    // The shared v3 catalog keeps the original group keys for older clients.
    private static final Set<String> UNAVAILABLE_FLAGS_456 = Set.of(
            "112822::0", // ig_android_aura_upsell::story_viewer_list_aura_icon_enabled
            "136688::11", // subs_entrypoint_experience_rollout::viewer_list_use_orbit_android
            "116170::0", // ig_android_instants_heic_upload::enable_heic_upload
            "97046::1", // ig_android_h2_2025_remix_changes::is_pivot_page_entrypoint_disabled
            // 75689::0 = ig_android_video_super_resolution_ml::enable_clips_hq
            // 75689::1 = ig_android_video_super_resolution_ml::enable_story
            // 75689::2 = ig_android_video_super_resolution_ml::enable_clips
            // 75689::3 = ig_android_video_super_resolution_ml::enable_story_480
            // 75689::4 = ig_android_video_super_resolution_ml::enable_clips_1080
            // 75689::5 = ig_android_video_super_resolution_ml::enable_story_720
            // 75689::6 = ig_android_video_super_resolution_ml::enable_clips_480
            // 75689::7 = ig_android_video_super_resolution_ml::enable_clips_720
            // 75689::8 = ig_android_video_super_resolution_ml::enable_story_1080
            "75689::0", "75689::1", "75689::2", "75689::3", "75689::4", "75689::5", "75689::6", "75689::7", "75689::8"
    );
    private static final Set<String> UNAVAILABLE_FLAGS_458;
    static {
        Set<String> unavailable = new HashSet<>(UNAVAILABLE_FLAGS_456);
        Collections.addAll(unavailable,
                "93316", // ig_story_highlights
                "124823", // ig_relevance_explore_lab_android
                "122162::2", // ig_android_meta_ai_2_share_sheet::pin_meta_ai_enabled
                "72006::9", // ig_android_reels_gestures::enable_fullscreen_view_in_overflow_menu
                "75196::8", // igd_inbox_fetch_optimizations::null_state_suggestions_queries_delay_ms
                "80122::1"); // igd_webp_device_gallery::webp_compression_quality
        UNAVAILABLE_FLAGS_458 = Collections.unmodifiableSet(unavailable);
    }
    private static final Set<Runnable> changeListeners = new CopyOnWriteArraySet<>();

    static Set<String> unavailableFlags() {
        String version = Utils.getAppVersionName();
        if ("458.0.0.58.163".equals(version)) return UNAVAILABLE_FLAGS_458;
        return "456.0.0.53.78".equals(version) ? UNAVAILABLE_FLAGS_456 : Set.of();
    }

    public static void addChangeListener(Runnable listener) {
        changeListeners.add(listener);
    }

    public static void removeChangeListener(Runnable listener) {
        changeListeners.remove(listener);
    }

    private static File getCachedCatalog() {
        return new File(Utils.getContext().getFilesDir(), Constants.REC_FLAGS + ".json");
    }

    public static long getLastModified() {
        return getCachedCatalog().lastModified();
    }

    private static JSONArray readFlagsFromFileDir(boolean notifyErrors){
        try{
            File recFlagsFile = getCachedCatalog();
            if (!recFlagsFile.exists()) {
                if (notifyErrors) PikoUtils.toast(str("piko_rec_flags_no_file"));
            } else {
                String data = PikoUtils.readFile(recFlagsFile);
                return new JSONArray(data);
            }
        } catch (Exception e) {
            PikoUtils.logger(e);
            if (notifyErrors) PikoUtils.toast(str("piko_rec_flags_read_error"));
        }
        return new JSONArray();
    }

    public static List<Flag> getFlags() {
        return getFlags(true);
    }

    public static List<Flag> getFlags(boolean notifyErrors) {
        List<Flag> flags = new ArrayList();
        try {
            JSONArray arr = readFlagsFromFileDir(notifyErrors);
            Set<String> unavailable = unavailableFlags();
            boolean hasMenuIcon = false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                String code = obj.optString("code");
                if (code.isEmpty() || unavailable.containsAll(Arrays.asList(code.split(",")))
                        || HookFlags.ownsCatalogEntry(code)) continue;
                if (MENU_ICON.equals(code)) hasMenuIcon = true;
                flags.add(new Flag(obj));
                // Older patches read only top-level entries, so nesting keeps 456-only flags out of their lists.
                JSONArray parameters = obj.optJSONArray("parameters");
                if (parameters != null) {
                    for (int j = 0; j < parameters.length(); j++) {
                        flags.add(new Flag(parameters.getJSONObject(j)));
                    }
                }
            }
            // Previously downloaded catalogs predate the menu icon's move out of the download patch.
            if (arr.length() > 0 && !hasMenuIcon) {
                flags.add(new Flag(new JSONObject().put("code", MENU_ICON).put("category", "other")
                        .put("name", str("piko_rec_flag_117613_0_name"))));
            }
        } catch (Exception e) {
            PikoUtils.logger(e);
            if (notifyErrors) PikoUtils.toast("getFlags failed");
        }
        return flags;
    }

    public static void downloadRecommendedFlagsFile() {
        File destination = getCachedCatalog();
        InstaUtils.downloadFile(Constants.PIKO_MAPPINGS_PATH, destination.getName(), destination, () -> {
            for (Runnable listener : changeListeners) {
                listener.run();
            }
        });
    }
}
