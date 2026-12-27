/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.devFlags;

import static app.morphe.extension.instagram.utils.IgStr.str;
import static java.nio.charset.StandardCharsets.UTF_8;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.regex.Pattern;

import app.morphe.extension.crimera.PikoUtils;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.settings.RestartPolicy;
import app.morphe.extension.instagram.settings.SettingsRestart;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.utils.InstaUtils;
import app.morphe.extension.shared.Utils;

public class RecommendedFlags {
    private static final String ASSET = "piko/recommended_flags.json";
    private static final String DOWNLOAD_PATH = Constants.PIKO_MAPPINGS_PATH + "recommended_flags/";
    private static final Pattern FLAG_ID = Pattern.compile("[0-9]+(?:::[0-9]+)?");
    private static final Set<Runnable> changeListeners = new CopyOnWriteArraySet<>();

    public static void addChangeListener(Runnable listener) {
        changeListeners.add(listener);
    }

    public static void removeChangeListener(Runnable listener) {
        changeListeners.remove(listener);
    }

    private static File cachedCatalog(String version) {
        return new File(Utils.getContext().getFilesDir(), "piko_recommended_flags_" + version + ".json");
    }

    public static long getLastModified() {
        return readCatalog(false).lastModified;
    }

    static final class Catalog {
        final List<JSONObject> entries = new ArrayList<>();
        final Set<String> activeIds = new HashSet<>();
        private final Map<String, Set<String>> groupFields = new HashMap<>();
        private long lastModified;

        Map<String, Set<String>> targetsFor(Set<String> savedIds) {
            Map<String, Set<String>> targets = new HashMap<>();
            for (String id : savedIds) {
                if (activeIds.contains(id)) targets.put(id, groupFields.getOrDefault(id, Set.of()));
            }
            return targets;
        }

        <T> void filterOverrides(Map<String, T> overrides, Set<String> legacyIds) {
            overrides.keySet().removeIf(id -> !activeIds.contains(id) && !legacyIds.contains(id));
            for (Map.Entry<String, Set<String>> group : groupFields.entrySet()) {
                T value = overrides.remove(group.getKey());
                // Keep the existing precedence of a group over individual choices.
                if (value != null) {
                    for (String field : group.getValue()) overrides.put(field, value);
                }
            }
        }
    }

    private static Catalog parseCatalog(String version, String data) throws JSONException {
        JSONObject document = new JSONObject(data);
        if (!document.getString("version").equals(version)) throw new JSONException("Wrong Instagram version");
        JSONArray entries = document.getJSONArray("flags");
        if (entries.length() == 0) throw new JSONException("Empty recommended flags");

        Catalog catalog = new Catalog();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.getJSONObject(i);
            List<String> members = Arrays.asList(Flag.preferenceKey(entry).split(",", -1));
            for (String id : members) {
                if (!FLAG_ID.matcher(id).matches()) throw new JSONException("Invalid flag ID: " + id);
            }
            for (String id : entry.getString("code").split(",", -1)) {
                if (!members.contains(id) || !catalog.activeIds.add(id)) {
                    throw new JSONException("Unexpected or duplicate flag ID: " + id);
                }
            }
            catalog.entries.add(entry);
        }
        if (document.has("groupFields")) {
            JSONObject groups = document.getJSONObject("groupFields");
            for (Iterator<String> keys = groups.keys(); keys.hasNext();) {
                String group = keys.next();
                JSONArray fields = groups.getJSONArray(group);
                if (group.contains("::") || !catalog.activeIds.contains(group) || fields.length() == 0) {
                    throw new JSONException("Invalid restricted group: " + group);
                }
                Set<String> allowed = new HashSet<>();
                for (int i = 0; i < fields.length(); i++) {
                    String id = fields.getString(i);
                    if (!id.startsWith(group + "::") || !FLAG_ID.matcher(id).matches() || !allowed.add(id)) {
                        throw new JSONException("Invalid group field: " + id);
                    }
                }
                catalog.groupFields.put(group, allowed);
            }
        }
        return catalog;
    }

    static synchronized Catalog readCatalog(boolean notifyErrors) {
        String version = Utils.getAppVersionName();
        File cache = cachedCatalog(version);
        if (cache.isFile()) {
            try {
                Catalog catalog = parseCatalog(version, new String(Files.readAllBytes(cache.toPath()), UTF_8));
                catalog.lastModified = cache.lastModified();
                return catalog;
            } catch (Exception e) {
                PikoUtils.logger(e);
                if (notifyErrors) PikoUtils.toast(str("piko_rec_flags_read_error"));
            }
        }

        // Restored choices must work before the first refresh, even when offline.
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                Utils.getContext().getAssets().open(ASSET), UTF_8))) {
            StringBuilder data = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) data.append(line);
            return parseCatalog(version, data.toString());
        } catch (Exception e) {
            PikoUtils.logger(e);
            if (notifyErrors) PikoUtils.toast(str("piko_rec_flags_no_file"));
            return new Catalog();
        }
    }

    public static final class Snapshot {
        public final List<Flag> flags;
        public final long lastModified;

        private Snapshot(Catalog catalog) {
            lastModified = catalog.lastModified;
            flags = new ArrayList<>(catalog.entries.size());
            for (JSONObject entry : catalog.entries) {
                if (!HookFlags.ownsCatalogEntry(Flag.preferenceKey(entry))) flags.add(new Flag(entry));
            }
        }
    }

    public static Snapshot getSnapshot(boolean notifyErrors) {
        return new Snapshot(SettingsStatus.recommendedFlags ? readCatalog(notifyErrors) : new Catalog());
    }

    public static List<Flag> getFlags() {
        return getFlags(true);
    }

    public static List<Flag> getFlags(boolean notifyErrors) {
        return getSnapshot(notifyErrors).flags;
    }

    private static void replaceCatalog(Path cache, String data) throws IOException {
        Path temp = Files.createTempFile(cache.getParent(), "recommended_flags_", ".tmp");
        try {
            Files.write(temp, data.getBytes(UTF_8), StandardOpenOption.WRITE, StandardOpenOption.SYNC);
            // AtomicFile.finishWrite can log a failed replacement without reporting it to the caller.
            Files.move(temp, cache, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static synchronized boolean saveCatalog(String data) {
        String version = Utils.getAppVersionName();
        Map<String, Set<String>> previous;
        Map<String, Set<String>> next;
        try {
            Catalog updated = parseCatalog(version, data);
            Set<String> savedIds = HookFlags.savedCatalogIds();
            previous = readCatalog(false).targetsFor(savedIds);
            next = updated.targetsFor(savedIds);
            replaceCatalog(cachedCatalog(version).toPath(), data);
        } catch (Exception e) {
            PikoUtils.logger(e);
            return false;
        }
        SettingsRestart.markChanged(ASSET, RestartPolicy.REQUIRED, previous, next);
        return true;
    }

    public static void downloadRecommendedFlagsFile() {
        String version = Utils.getAppVersionName();
        InstaUtils.downloadFile(DOWNLOAD_PATH, version + ".json", cachedCatalog(version).getName(),
                RecommendedFlags::saveCatalog, () -> {
                    for (Runnable listener : changeListeners) listener.run();
                });
    }
}
