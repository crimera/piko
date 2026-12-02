/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.patches.devFlags;

import android.content.Context;
import java.util.List;
import java.util.ArrayList;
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
    // All parameters for these catalog entries were removed in 456.0.0.53.78.
    private static final Set<String> UNAVAILABLE_FLAGS_456 = Set.of(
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
            "75689::0,75689::1,75689::2,75689::3,75689::4,75689::5,75689::6,75689::7,75689::8"
    );
    private static final Set<Runnable> changeListeners = new CopyOnWriteArraySet<>();

    public static void addChangeListener(Runnable listener) {
        changeListeners.add(listener);
    }

    public static void removeChangeListener(Runnable listener) {
        changeListeners.remove(listener);
    }

    private static File getRecommendedFlagsFile() {
        Context context = PikoUtils.getContext();
        return new File(context.getFilesDir(), Constants.REC_FLAGS + ".json");
    }

    public static long getLastModified() {
        File file = getRecommendedFlagsFile();
        return file.exists() ? file.lastModified() : 0L;
    }

    private static JSONArray readFlagsFromFileDir(boolean notifyErrors){
        try{
            File recFlagsFile = getRecommendedFlagsFile();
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
            boolean is456Stable = "456.0.0.53.78".equals(Utils.getAppVersionName());
            boolean hasMenuIcon = false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                String code = obj.optString("code");
                if (HookFlags.ownsCatalogEntry(code) || (is456Stable && UNAVAILABLE_FLAGS_456.contains(code))) continue;
                if (MENU_ICON.equals(code)) hasMenuIcon = true;
                flags.add(new Flag(obj));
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
        String filename = Constants.REC_FLAGS+".json";
        String host = Constants.PIKO_MAPPINGS_PATH;
        InstaUtils.downloadFile(host, filename, getRecommendedFlagsFile(), () -> {
            for (Runnable listener : changeListeners) {
                listener.run();
            }
        });
    }
}
