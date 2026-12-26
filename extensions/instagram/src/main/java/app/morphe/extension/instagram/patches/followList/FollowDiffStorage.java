/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.followList;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import app.morphe.extension.crimera.sharedPreference.BaseSharedPref;
import app.morphe.extension.instagram.patches.followList.FollowDiffEngine.ListType;
import app.morphe.extension.instagram.patches.followList.FollowDiffEngine.UserEntry;
import app.morphe.extension.shared.Logger;

/**
 * Account-isolated local snapshot storage backed by private app SharedPreferences ("piko_follow_diff").
 * Never stores data outside the app's private ApplicationContext storage.
 */
public final class FollowDiffStorage extends BaseSharedPref {

    private static final String LOG_TAG = "FollowDiff";
    private static final String PREF_NAME = "piko_follow_diff";
    private static final FollowDiffStorage INSTANCE = new FollowDiffStorage();

    private FollowDiffStorage() {
        super(PREF_NAME);
    }

    public static final class StoredSnapshot {
        public final long timestampMs;
        public final Map<String, UserEntry> users;

        public StoredSnapshot(long timestampMs, Map<String, UserEntry> users) {
            this.timestampMs = timestampMs;
            this.users = Collections.unmodifiableMap(users);
        }

        public boolean isEmpty() {
            return users.isEmpty();
        }
    }

    private static String listKey(ListType listType) {
        return listType == ListType.FOLLOWERS ? "followers" : "following";
    }

    private static String currentKey(String userId, ListType listType) {
        return "curr_" + listKey(listType) + "_" + userId;
    }

    private static String previousKey(String userId, ListType listType) {
        return "prev_" + listKey(listType) + "_" + userId;
    }

    public static StoredSnapshot loadCurrent(String userId, ListType listType) {
        if (userId == null || userId.trim().isEmpty() || listType == ListType.UNKNOWN) {
            return new StoredSnapshot(0L, Collections.emptyMap());
        }
        return deserialize(INSTANCE.getString(currentKey(userId.trim(), listType), ""));
    }

    public static StoredSnapshot loadPrevious(String userId, ListType listType) {
        if (userId == null || userId.trim().isEmpty() || listType == ListType.UNKNOWN) {
            return new StoredSnapshot(0L, Collections.emptyMap());
        }
        return deserialize(INSTANCE.getString(previousKey(userId.trim(), listType), ""));
    }

    /**
     * Rotates the existing current snapshot into previous (if non-empty) and persists the new
     * snapshot as current for the given account and list type.
     *
     * @return the previous snapshot that was rotated (or an empty snapshot if none existed)
     */
    public static StoredSnapshot saveSnapshot(
            String userId,
            ListType listType,
            Map<String, UserEntry> capturedUsers
    ) {
        if (userId == null || userId.trim().isEmpty() || listType == ListType.UNKNOWN) {
            return new StoredSnapshot(0L, Collections.emptyMap());
        }
        String uid = userId.trim();
        StoredSnapshot existingCurrent = loadCurrent(uid, listType);
        if (!existingCurrent.isEmpty()) {
            INSTANCE.setString(previousKey(uid, listType), serialize(existingCurrent.timestampMs, existingCurrent.users));
        }
        long now = System.currentTimeMillis();
        Map<String, UserEntry> copy = capturedUsers == null
                ? Collections.emptyMap()
                : new LinkedHashMap<>(capturedUsers);
        INSTANCE.setString(currentKey(uid, listType), serialize(now, copy));
        return existingCurrent;
    }

    private static String serialize(long timestampMs, Map<String, UserEntry> users) {
        try {
            JSONObject root = new JSONObject();
            root.put("ts", timestampMs);
            JSONArray array = new JSONArray();
            if (users != null) {
                for (UserEntry entry : users.values()) {
                    if (entry == null || entry.userId.isEmpty()) continue;
                    JSONObject item = new JSONObject();
                    item.put("id", entry.userId);
                    item.put("u", entry.username);
                    item.put("n", entry.fullName);
                    if (entry.followedBy != null) {
                        item.put("fb", entry.followedBy.booleanValue());
                    }
                    array.put(item);
                }
            }
            root.put("users", array);
            return root.toString();
        } catch (Exception e) {
            Logger.printException(() -> "[" + LOG_TAG + "] Failed to serialize snapshot", e);
            return "";
        }
    }

    private static StoredSnapshot deserialize(String raw) {
        if (raw == null || raw.isEmpty()) {
            return new StoredSnapshot(0L, Collections.emptyMap());
        }
        try {
            JSONObject root = new JSONObject(raw);
            long ts = root.optLong("ts", 0L);
            JSONArray array = root.optJSONArray("users");
            Map<String, UserEntry> users = new LinkedHashMap<>();
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    JSONObject item = array.optJSONObject(i);
                    if (item == null) continue;
                    String id = item.optString("id", "").trim();
                    if (id.isEmpty()) continue;
                    String username = item.optString("u", "");
                    String fullName = item.optString("n", "");
                    Boolean fb = item.has("fb") ? item.optBoolean("fb") : null;
                    users.put(id, new UserEntry(id, username, fullName, fb));
                }
            }
            return new StoredSnapshot(ts, users);
        } catch (Exception e) {
            Logger.printException(() -> "[" + LOG_TAG + "] Failed to deserialize snapshot", e);
            return new StoredSnapshot(0L, Collections.emptyMap());
        }
    }
}
