/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.followList;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.instagram.patches.followList.FollowDiffEngine.ListType;
import app.morphe.extension.instagram.patches.followList.FollowDiffEngine.SnapshotDiff;
import app.morphe.extension.instagram.patches.followList.FollowDiffEngine.UserEntry;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

/**
 * Account-isolated local snapshot and persistent diff-history storage backed by private app
 * SharedPreferences ("piko_follow_diff"). Uses synchronous commit() so snapshots survive
 * immediate app restarts and account switches.
 */
public final class FollowDiffStorage {

    private static final String LOG_TAG = "FollowDiff";
    private static final String PREF_NAME = "piko_follow_diff";

    public static final String EVENT_LEFT = "left";
    public static final String EVENT_ADDED = "added";

    private static volatile Context appContext;

    private FollowDiffStorage() { }

    public static void init(Context context) {
        if (context != null && appContext == null) {
            appContext = context.getApplicationContext();
        }
    }

    private static SharedPreferences prefs() {
        Context ctx = appContext != null ? appContext : Utils.getContext();
        if (ctx == null) {
            android.util.Log.w(LOG_TAG, "Storage context is null!");
            return null;
        }
        return ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    private static String readString(String key) {
        SharedPreferences sp = prefs();
        return sp == null ? "" : sp.getString(key, "");
    }

    private static void writeString(String key, String value) {
        SharedPreferences sp = prefs();
        if (sp == null) return;
        sp.edit().putString(key, value).commit();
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

    public static final class HistoryEvent {
        public final UserEntry user;
        public final long detectedAtMs;

        public HistoryEvent(UserEntry user, long detectedAtMs) {
            this.user = user;
            this.detectedAtMs = detectedAtMs;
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

    private static String historyKey(String userId, ListType listType, String eventKind) {
        return "hist_" + eventKind + "_" + listKey(listType) + "_" + userId;
    }

    public static StoredSnapshot loadCurrent(String userId, ListType listType) {
        if (userId == null || userId.trim().isEmpty() || listType == ListType.UNKNOWN) {
            return new StoredSnapshot(0L, Collections.emptyMap());
        }
        return deserializeSnapshot(readString(currentKey(userId.trim(), listType)));
    }

    public static StoredSnapshot loadPrevious(String userId, ListType listType) {
        if (userId == null || userId.trim().isEmpty() || listType == ListType.UNKNOWN) {
            return new StoredSnapshot(0L, Collections.emptyMap());
        }
        return deserializeSnapshot(readString(previousKey(userId.trim(), listType)));
    }

    /**
     * Loads the persistent event history (newest first) for the given account, list type, and event kind.
     */
    public static List<HistoryEvent> loadHistory(String userId, ListType listType, String eventKind) {
        if (userId == null || userId.trim().isEmpty() || listType == ListType.UNKNOWN) {
            return Collections.emptyList();
        }
        Map<String, HistoryEvent> map = deserializeHistory(
                readString(historyKey(userId.trim(), listType, eventKind)));
        List<HistoryEvent> list = new ArrayList<>(map.values());
        list.sort(Comparator.comparingLong((HistoryEvent e) -> e.detectedAtMs).reversed());
        return list;
    }

    public static void clearHistory(String userId, ListType listType, String eventKind) {
        if (userId == null || userId.trim().isEmpty() || listType == ListType.UNKNOWN) return;
        writeString(historyKey(userId.trim(), listType, eventKind), "");
    }

    /**
     * Rotates the existing current snapshot into previous, persists the new snapshot as current,
     * and appends any newly detected left/added accounts into the persistent event history so
     * past unfollowers and new followers are never erased by subsequent scans.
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
        long now = System.currentTimeMillis();
        StoredSnapshot existingCurrent = loadCurrent(uid, listType);

        Map<String, UserEntry> copy = capturedUsers == null
                ? Collections.emptyMap()
                : new LinkedHashMap<>(capturedUsers);

        if (!existingCurrent.isEmpty()) {
            writeString(
                    previousKey(uid, listType),
                    serializeSnapshot(existingCurrent.timestampMs, existingCurrent.users)
            );
            SnapshotDiff diff = FollowDiffEngine.computeDiff(existingCurrent.users, copy);
            appendHistoryDiff(uid, listType, diff, now);
        }

        writeString(currentKey(uid, listType), serializeSnapshot(now, copy));
        return existingCurrent;
    }

    private static void appendHistoryDiff(
            String uid,
            ListType listType,
            SnapshotDiff diff,
            long nowMs
    ) {
        if (diff.left.isEmpty() && diff.added.isEmpty()) return;

        Map<String, HistoryEvent> leftHistory = deserializeHistory(
                readString(historyKey(uid, listType, EVENT_LEFT)));
        Map<String, HistoryEvent> addedHistory = deserializeHistory(
                readString(historyKey(uid, listType, EVENT_ADDED)));

        for (UserEntry u : diff.left) {
            leftHistory.put(u.userId, new HistoryEvent(u, nowMs));
            addedHistory.remove(u.userId);
        }
        for (UserEntry u : diff.added) {
            addedHistory.put(u.userId, new HistoryEvent(u, nowMs));
            // If an account re-followed, remove it from the "left" history.
            leftHistory.remove(u.userId);
        }

        writeString(historyKey(uid, listType, EVENT_LEFT), serializeHistory(leftHistory));
        writeString(historyKey(uid, listType, EVENT_ADDED), serializeHistory(addedHistory));
    }

    private static String serializeSnapshot(long timestampMs, Map<String, UserEntry> users) {
        try {
            JSONObject root = new JSONObject();
            root.put("ts", timestampMs);
            JSONArray array = new JSONArray();
            if (users != null) {
                for (UserEntry entry : users.values()) {
                    if (entry == null || entry.userId.isEmpty()) continue;
                    array.put(userToJson(entry));
                }
            }
            root.put("users", array);
            return root.toString();
        } catch (Exception e) {
            Logger.printException(() -> "[" + LOG_TAG + "] Failed to serialize snapshot", e);
            return "";
        }
    }

    private static StoredSnapshot deserializeSnapshot(String raw) {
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
                    UserEntry entry = jsonToUser(array.optJSONObject(i));
                    if (entry != null) users.put(entry.userId, entry);
                }
            }
            return new StoredSnapshot(ts, users);
        } catch (Exception e) {
            Logger.printException(() -> "[" + LOG_TAG + "] Failed to deserialize snapshot", e);
            return new StoredSnapshot(0L, Collections.emptyMap());
        }
    }

    private static String serializeHistory(Map<String, HistoryEvent> events) {
        try {
            JSONArray array = new JSONArray();
            for (HistoryEvent event : events.values()) {
                if (event == null || event.user == null || event.user.userId.isEmpty()) continue;
                JSONObject item = userToJson(event.user);
                item.put("ts", event.detectedAtMs);
                array.put(item);
            }
            return array.toString();
        } catch (Exception e) {
            Logger.printException(() -> "[" + LOG_TAG + "] Failed to serialize history", e);
            return "[]";
        }
    }

    private static Map<String, HistoryEvent> deserializeHistory(String raw) {
        Map<String, HistoryEvent> events = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return events;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                UserEntry entry = jsonToUser(item);
                if (entry == null) continue;
                long ts = item.optLong("ts", 0L);
                events.put(entry.userId, new HistoryEvent(entry, ts));
            }
        } catch (Exception e) {
            Logger.printException(() -> "[" + LOG_TAG + "] Failed to deserialize history", e);
        }
        return events;
    }

    private static JSONObject userToJson(UserEntry entry) throws Exception {
        JSONObject item = new JSONObject();
        item.put("id", entry.userId);
        item.put("u", entry.username);
        item.put("n", entry.fullName);
        if (entry.followedBy != null) {
            item.put("fb", entry.followedBy.booleanValue());
        }
        return item;
    }

    private static UserEntry jsonToUser(JSONObject item) {
        if (item == null) return null;
        String id = item.optString("id", "").trim();
        if (id.isEmpty()) return null;
        String username = item.optString("u", "");
        String fullName = item.optString("n", "");
        Boolean fb = item.has("fb") ? item.optBoolean("fb") : null;
        return new UserEntry(id, username, fullName, fb);
    }
}
