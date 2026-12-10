/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.morphe.extension.instagram.utils.MediaUrls;

public class PikoMessageDb extends SQLiteOpenHelper {

    private static final String DB_NAME = "piko_dm_vault.db";
    static final int DB_VERSION = 7;
    private static final String TABLE = "saved_messages";
    // sender_id → user metadata directory. MQTT-delivered items carry only a numeric sender_id;
    // the REST path occasionally carries a full UserInfo. Every time we resolve a user we
    // persist it here so later MQTT-only items can show the real handle, full name, and avatar.
    private static final String DIR_TABLE = "user_directory";
    private static final String THREAD_TABLE = "thread_directory";

    private static volatile PikoMessageDb instance;

    static String normalizeIdentity(String value) {
        if (value == null) return null;
        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }

    static String canonicalMessageId(String serverId, String clientContext) {
        String server = normalizeIdentity(serverId);
        return server != null ? server : normalizeIdentity(clientContext);
    }

    static String[] identityIndexStatements() {
        return new String[]{
                "CREATE UNIQUE INDEX IF NOT EXISTS idx_server_id ON " + TABLE
                        + "(server_id) WHERE server_id IS NOT NULL AND server_id != ''",
                "CREATE UNIQUE INDEX IF NOT EXISTS idx_client_context ON " + TABLE
                        + "(client_context) WHERE client_context IS NOT NULL AND client_context != ''"
        };
    }

    static String[] upgradeStatements(int oldVersion) {
        List<String> statements = new ArrayList<>();
        if (oldVersion < 3) {
            statements.add("ALTER TABLE " + TABLE + " ADD COLUMN server_id TEXT");
            statements.add("ALTER TABLE " + TABLE + " ADD COLUMN client_context TEXT");
            statements.add("UPDATE " + TABLE + " SET server_id = message_id "
                    + "WHERE message_id GLOB '[0-9]*' AND message_id NOT GLOB '*[^0-9]*'");
            java.util.Collections.addAll(statements, identityIndexStatements());
        }
        return statements.toArray(new String[0]);
    }

    public static PikoMessageDb getInstance(Context context) {
        if (instance == null) {
            synchronized (PikoMessageDb.class) {
                if (instance == null) {
                    instance = new PikoMessageDb(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    public static synchronized void resetForTests() {
        if (instance != null) {
            instance.close();
            instance = null;
        }
    }

    private PikoMessageDb(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(
            "CREATE TABLE " + TABLE + " (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "message_id TEXT UNIQUE NOT NULL," +
            "server_id TEXT," +
            "client_context TEXT," +
            "thread_id TEXT NOT NULL," +
            "sender_id TEXT," +
            "sender_username TEXT," +
            "content TEXT," +
            "message_type TEXT," +
            "timestamp INTEGER NOT NULL," +
            "is_deleted INTEGER DEFAULT 0," +
            "media_url TEXT," +
            "thumb_url TEXT," +
            "viewer_id TEXT" +
            ")"
        );
        db.execSQL("CREATE INDEX idx_thread_id ON " + TABLE + "(thread_id)");
        db.execSQL("CREATE INDEX idx_is_deleted ON " + TABLE + "(is_deleted)");
        createIdentityIndexes(db);
        createDirTable(db);
        createThreadTable(db);
    }

    private void createDirTable(SQLiteDatabase db) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS " + DIR_TABLE + " (" +
            "sender_id TEXT PRIMARY KEY," +
            "username TEXT NOT NULL," +
            "full_name TEXT," +
            "avatar_url TEXT" +
            ")"
        );
    }

    private void createThreadTable(SQLiteDatabase db) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS " + THREAD_TABLE + " (" +
            "thread_id TEXT PRIMARY KEY," +
            "thread_title TEXT," +
            "is_group INTEGER DEFAULT 0," +
            "thread_avatar_url TEXT" +
            ")"
        );
    }

    private void createIdentityIndexes(SQLiteDatabase db) {
        for (String statement : identityIndexStatements()) {
            db.execSQL(statement);
        }
    }

    private static void addColumnIfMissing(SQLiteDatabase db, String table, String column, String definition) {
        Cursor c = db.rawQuery("PRAGMA table_info(" + table + ")", null);
        boolean exists = false;
        try {
            int nameCol = c.getColumnIndex("name");
            while (c.moveToNext()) {
                if (nameCol >= 0 && column.equalsIgnoreCase(c.getString(nameCol))) {
                    exists = true;
                    break;
                }
            }
        } finally {
            c.close();
        }
        if (!exists) {
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        }
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) createDirTable(db);
        if (oldVersion < 3) {
            addColumnIfMissing(db, TABLE, "server_id", "TEXT");
            addColumnIfMissing(db, TABLE, "client_context", "TEXT");
            db.execSQL("UPDATE " + TABLE + " SET server_id = message_id "
                    + "WHERE (server_id IS NULL OR server_id = '') "
                    + "AND message_id GLOB '[0-9]*' AND message_id NOT GLOB '*[^0-9]*'");
            createIdentityIndexes(db);
        }
        if (oldVersion < 5) {
            addColumnIfMissing(db, TABLE, "media_url", "TEXT");
            addColumnIfMissing(db, TABLE, "thumb_url", "TEXT");
            addColumnIfMissing(db, TABLE, "viewer_id", "TEXT");
            createDirTable(db);
            addColumnIfMissing(db, DIR_TABLE, "full_name", "TEXT");
            addColumnIfMissing(db, DIR_TABLE, "avatar_url", "TEXT");
        }
        if (oldVersion < 6) {
            createThreadTable(db);
        }
        if (oldVersion < 7) {
            addColumnIfMissing(db, THREAD_TABLE, "thread_avatar_url", "TEXT");
        }
    }

    /** Insert or enrich a captured message using exact Instagram identifiers. */
    public String upsertMessage(String serverId, String clientContext, String threadId,
                                String senderId, String senderUsername, String content,
                                String type, long timestamp) {
        String mediaUrl = (content != null && content.startsWith("http")) ? content : null;
        String text = mediaUrl != null ? null : content;
        return upsertMessage(serverId, clientContext, threadId, senderId, senderUsername,
                text, mediaUrl, null, type, timestamp, null);
    }

    /** Insert or enrich a captured message, keeping text/caption separate from media and thumbnail URLs. */
    public String upsertMessage(String serverId, String clientContext, String threadId,
                                String senderId, String senderUsername, String content,
                                String mediaUrl, String thumbUrl, String type,
                                long timestamp, String viewerId) {
        String normalizedServer = normalizeIdentity(serverId);
        String normalizedClient = normalizeIdentity(clientContext);
        String canonicalId = canonicalMessageId(normalizedServer, normalizedClient);
        if (canonicalId == null) return null;

        String cleanMedia = (mediaUrl != null && mediaUrl.startsWith("http")) ? mediaUrl : null;
        String cleanThumb = (thumbUrl != null && thumbUrl.startsWith("http")) ? thumbUrl : null;
        String cleanViewer = normalizeIdentity(viewerId);

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            String messageId = resolveAndMergeMessageId(db, normalizedServer, normalizedClient);
            boolean freshInsert = false;
            if (messageId == null) {
                ContentValues values = new ContentValues();
                values.put("message_id", canonicalId);
                values.put("server_id", normalizedServer);
                values.put("client_context", normalizedClient);
                values.put("thread_id", threadId != null ? threadId : "");
                values.put("sender_id", senderId);
                values.put("sender_username", senderUsername != null ? senderUsername : "");
                values.put("content", content != null ? content : "");
                values.put("media_url", cleanMedia);
                values.put("thumb_url", cleanThumb);
                values.put("message_type", type != null ? type : "unknown");
                values.put("timestamp", timestamp);
                values.put("viewer_id", cleanViewer);
                long inserted = db.insertWithOnConflict(
                        TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE);
                if (inserted != -1) {
                    messageId = canonicalId;
                    freshInsert = true;
                } else {
                    messageId = resolveAndMergeMessageId(db, normalizedServer, normalizedClient);
                }
            }

            if (messageId == null) return null;

            // Skip re-checking columns the INSERT above just set from these same values - only an
            // existing row (from a concurrent insert or an earlier partial capture) can be missing
            // fields this call has.
            if (!freshInsert) {
                fillIfEmpty(db, messageId, "server_id", normalizedServer);
                fillIfEmpty(db, messageId, "client_context", normalizedClient);
                fillIfEmpty(db, messageId, "thread_id", threadId);
                fillIfEmpty(db, messageId, "sender_id", senderId);
                fillIfEmpty(db, messageId, "sender_username", senderUsername);
                fillIfEmpty(db, messageId, "message_type", type);
                fillIfEmpty(db, messageId, "viewer_id", cleanViewer);
                if (content != null && !content.isEmpty()) {
                    if (content.startsWith("http") && cleanMedia == null) {
                        upgradeColumnToUrl(db, messageId, "content", content);
                    } else {
                        fillTextReplacingPlaceholder(db, messageId, content);
                    }
                }
                if (cleanMedia != null) {
                    upgradeColumnToUrl(db, messageId, "media_url", cleanMedia);
                }
                if (cleanThumb != null) {
                    upgradeColumnToUrl(db, messageId, "thumb_url", cleanThumb);
                }
            }
            db.setTransactionSuccessful();
            return messageId;
        } finally {
            db.endTransaction();
        }
    }

    /** Resolve exact identifiers and merge separate server/client captures when both exist. */
    public String resolveAndMergeMessageId(String serverId, String clientContext) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            String messageId = resolveAndMergeMessageId(db, serverId, clientContext);
            db.setTransactionSuccessful();
            return messageId;
        } finally {
            db.endTransaction();
        }
    }

    private String resolveAndMergeMessageId(SQLiteDatabase db, String serverId,
                                            String clientContext) {
        String normalizedServer = normalizeIdentity(serverId);
        String normalizedClient = normalizeIdentity(clientContext);
        String messageId = null;

        if (normalizedServer != null) {
            messageId = findMessageIdByColumn(db, "server_id", normalizedServer);
        }
        if (normalizedClient != null) {
            String clientMessageId = findMessageIdByColumn(
                    db, "client_context", normalizedClient);
            if (messageId == null) {
                messageId = clientMessageId;
            } else if (clientMessageId != null && !messageId.equals(clientMessageId)) {
                String olderMessageId = findOlderMessageId(db, messageId, clientMessageId);
                String newerMessageId = olderMessageId.equals(messageId)
                        ? clientMessageId : messageId;
                mergeRows(db, olderMessageId, newerMessageId);
                messageId = olderMessageId;
            }
        }

        if (messageId != null) {
            fillIfEmpty(db, messageId, "server_id", normalizedServer);
            fillIfEmpty(db, messageId, "client_context", normalizedClient);
        }
        return messageId;
    }

    private String findMessageIdByColumn(SQLiteDatabase db, String identityColumn,
                                         String identity) {
        Cursor cursor = db.query(
                TABLE,
                new String[]{"message_id"},
                identityColumn + " = ? OR message_id = ?",
                new String[]{identity, identity},
                null,
                null,
                "id ASC",
                "1"
        );
        String result = cursor.moveToFirst() ? cursor.getString(0) : null;
        cursor.close();
        return result;
    }

    private String findOlderMessageId(SQLiteDatabase db, String firstId, String secondId) {
        Cursor cursor = db.query(
                TABLE,
                new String[]{"message_id"},
                "message_id IN (?, ?)",
                new String[]{firstId, secondId},
                null,
                null,
                "id ASC",
                "1"
        );
        String result = cursor.moveToFirst() ? cursor.getString(0) : firstId;
        cursor.close();
        return result;
    }

    /** Merge server-only and client-only captures once a callback supplies both ids. */
    private void mergeRows(SQLiteDatabase db, String primaryId, String secondaryId) {
        Cursor cursor = db.query(
                TABLE,
                new String[]{
                        "server_id", "client_context", "thread_id", "sender_id",
                        "sender_username", "content", "message_type", "is_deleted",
                        "media_url", "thumb_url", "viewer_id"
                },
                "message_id = ?",
                new String[]{secondaryId},
                null,
                null,
                null,
                "1"
        );
        if (!cursor.moveToFirst()) {
            cursor.close();
            return;
        }

        String secondaryServer = cursor.getString(0);
        String secondaryClient = cursor.getString(1);
        String threadId = cursor.getString(2);
        String senderId = cursor.getString(3);
        String senderUsername = cursor.getString(4);
        String content = cursor.getString(5);
        String messageType = cursor.getString(6);
        boolean deleted = cursor.getInt(7) != 0;
        String mediaUrl = cursor.getString(8);
        String thumbUrl = cursor.getString(9);
        String viewerId = cursor.getString(10);
        cursor.close();

        ContentValues released = new ContentValues();
        released.putNull("server_id");
        released.putNull("client_context");
        db.update(TABLE, released, "message_id = ?", new String[]{secondaryId});

        fillIfEmpty(db, primaryId, "server_id", secondaryServer);
        fillIfEmpty(db, primaryId, "client_context", secondaryClient);
        fillIfEmpty(db, primaryId, "thread_id", threadId);
        fillIfEmpty(db, primaryId, "sender_id", senderId);
        fillIfEmpty(db, primaryId, "sender_username", senderUsername);
        fillIfEmpty(db, primaryId, "message_type", messageType);
        fillIfEmpty(db, primaryId, "viewer_id", viewerId);
        if (content != null && !content.isEmpty()) {
            if (content.startsWith("http") && (mediaUrl == null || mediaUrl.isEmpty())) {
                upgradeColumnToUrl(db, primaryId, "content", content);
            } else {
                fillTextReplacingPlaceholder(db, primaryId, content);
            }
        }
        if (mediaUrl != null && mediaUrl.startsWith("http")) {
            upgradeColumnToUrl(db, primaryId, "media_url", mediaUrl);
        }
        if (thumbUrl != null && thumbUrl.startsWith("http")) {
            upgradeColumnToUrl(db, primaryId, "thumb_url", thumbUrl);
        }
        if (deleted) {
            ContentValues values = new ContentValues();
            values.put("is_deleted", 1);
            db.update(TABLE, values, "message_id = ?", new String[]{primaryId});
        }
        db.delete(TABLE, "message_id = ?", new String[]{secondaryId});
    }

    /**
     * A live MQTT capture may contain only a caption or placeholder until REST history supplies
     * the URL. The prefix check preserves any stored value starting with {@code http}.
     */
    private void upgradeColumnToUrl(SQLiteDatabase db, String messageId, String column, String url) {
        ContentValues cv = new ContentValues();
        cv.put(column, url);
        db.update(TABLE, cv,
            "message_id = ? AND (" + column + " IS NULL OR " + column + " = '' OR " + column + " NOT LIKE 'http%')",
            new String[]{messageId});
    }

    /** Fills text content when empty (or replacing an old placeholder/URL-less snippet). */
    private void fillTextReplacingPlaceholder(SQLiteDatabase db, String messageId, String text) {
        if (text == null || text.isEmpty()) return;
        ContentValues cv = new ContentValues();
        cv.put("content", text);
        db.update(TABLE, cv,
            "message_id = ? AND (content IS NULL OR content = '')",
            new String[]{messageId});
    }

    /** Later captures can fill missing fields, including a message type initially stored as {@code unknown}. */
    private void fillIfEmpty(SQLiteDatabase db, String messageId, String column, String value) {
        if (value == null || value.isEmpty()) return;
        ContentValues cv = new ContentValues();
        cv.put(column, value);
        String emptyCondition = column + " IS NULL OR " + column + " = ''";
        if ("message_type".equals(column)) {
            emptyCondition += " OR " + column + " = 'unknown'";
        }
        db.update(TABLE, cv,
            "message_id = ? AND (" + emptyCondition + ")",
            new String[]{messageId});
    }

    /** Persist a sender_id → username mapping (no-op for empty input). Latest non-empty wins. */
    public void putUsername(String senderId, String username) {
        putUser(senderId, username, null, null);
    }

    /** Persist sender metadata (username, optional full name & avatar URL) without clobbering richer fields. */
    public void putUser(String senderId, String username, String fullName, String avatarUrl) {
        if (senderId == null || senderId.isEmpty() || username == null || username.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        String cleanName = (fullName != null && !fullName.trim().isEmpty() && !fullName.equals(username))
                ? fullName.trim() : null;
        String cleanAvatar = (avatarUrl != null && avatarUrl.startsWith("http")) ? avatarUrl : null;

        db.beginTransaction();
        try {
            ContentValues insertValues = new ContentValues();
            insertValues.put("sender_id", senderId);
            insertValues.put("username", username);
            if (cleanName != null) insertValues.put("full_name", cleanName);
            if (cleanAvatar != null) insertValues.put("avatar_url", cleanAvatar);
            long rowId = db.insertWithOnConflict(DIR_TABLE, null, insertValues, SQLiteDatabase.CONFLICT_IGNORE);
            if (rowId == -1) {
                ContentValues updateValues = new ContentValues();
                updateValues.put("username", username);
                if (cleanName != null) updateValues.put("full_name", cleanName);
                if (cleanAvatar != null) updateValues.put("avatar_url", cleanAvatar);
                db.update(DIR_TABLE, updateValues, "sender_id = ?", new String[]{senderId});
            }
            // Backfill any stored messages from this sender that still lack a username.
            ContentValues mv = new ContentValues();
            mv.put("sender_username", username);
            db.update(TABLE, mv,
                "sender_id = ? AND (sender_username IS NULL OR sender_username = '')",
                new String[]{senderId});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Look up a previously-resolved username for a sender_id, or null. */
    public String getUsername(String senderId) {
        if (senderId == null || senderId.isEmpty()) return null;
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.query(DIR_TABLE, new String[]{"username"},
                "sender_id = ?", new String[]{senderId}, null, null, null);
        String result = null;
        if (c.moveToFirst()) result = c.getString(0);
        c.close();
        return (result != null && !result.isEmpty()) ? result : null;
    }

    /** True when user_directory is missing username, full_name, or avatar_url for this sender_id. */
    public boolean needsUserMetadata(String senderId) {
        if (senderId == null || senderId.isEmpty()) return false;
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.query(DIR_TABLE, new String[]{"username", "avatar_url"},
                "sender_id = ?", new String[]{senderId}, null, null, null);
        boolean missing = true;
        if (c.moveToFirst()) {
            String u = c.getString(0);
            String av = c.getString(1);
            missing = (u == null || u.isEmpty())
                    || (av == null || !av.startsWith("http") || MediaUrls.isExpired(av));
        }
        c.close();
        return missing;
    }

    /** Returns all deleted server IDs and client contexts for fast in-chat badge lookup. */
    public Set<String> getDeletedMessageIds() {
        Set<String> ids = new HashSet<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.query(TABLE, new String[]{"message_id", "server_id", "client_context"},
                "is_deleted = 1", null, null, null, "timestamp DESC", "1000");
        try {
            while (c.moveToNext()) {
                String mid = normalizeIdentity(c.getString(0));
                String srv = normalizeIdentity(c.getString(1));
                String ctx = normalizeIdentity(c.getString(2));
                if (mid != null) ids.add(mid);
                if (srv != null) ids.add(srv);
                if (ctx != null) ids.add(ctx);
            }
        } finally {
            c.close();
        }
        return ids;
    }

    /** Persists a discovered thumbnail URL (e.g. from Reel/Post preview) when thumb_url was empty. */
    public void saveThumbUrl(String messageId, String thumbUrl) {
        if (messageId == null || messageId.isEmpty() || thumbUrl == null || !thumbUrl.startsWith("http")) return;
        SQLiteDatabase db = getWritableDatabase();
        upgradeColumnToUrl(db, messageId, "thumb_url", thumbUrl);
    }

    /** Persists a DM thread's group name and group flag without overwriting non-empty values. */
    public void saveThreadInfo(String threadId, String threadTitle, boolean isGroup) {
        saveThreadInfo(threadId, threadTitle, isGroup, null);
    }

    /** Persists a DM thread's group name, group flag, and avatar URL without overwriting richer values. */
    public void saveThreadInfo(String threadId, String threadTitle, boolean isGroup, String threadAvatarUrl) {
        String cleanThreadId = normalizeIdentity(threadId);
        if (cleanThreadId == null) return;
        String cleanTitle = normalizeIdentity(threadTitle);
        String cleanAvatar = (threadAvatarUrl != null && threadAvatarUrl.startsWith("http"))
                ? threadAvatarUrl.trim() : null;
        if (cleanTitle == null && !isGroup && cleanAvatar == null) return;

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            String existingTitle = null;
            int existingGroup = 0;
            String existingAvatar = null;
            Cursor c = db.query(THREAD_TABLE, new String[]{"thread_title", "is_group", "thread_avatar_url"},
                    "thread_id = ?", new String[]{cleanThreadId}, null, null, null);
            boolean exists = false;
            if (c.moveToFirst()) {
                exists = true;
                existingTitle = normalizeIdentity(c.getString(0));
                existingGroup = c.getInt(1);
                String av = normalizeIdentity(c.getString(2));
                if (av != null && av.startsWith("http")) existingAvatar = av;
            }
            c.close();

            ContentValues cv = new ContentValues();
            cv.put("thread_id", cleanThreadId);
            cv.put("thread_title", cleanTitle != null ? cleanTitle : (existingTitle != null ? existingTitle : ""));
            cv.put("is_group", (isGroup || existingGroup == 1) ? 1 : 0);
            String bestAvatar = cleanAvatar != null ? cleanAvatar : existingAvatar;
            if (bestAvatar != null) cv.put("thread_avatar_url", bestAvatar);
            if (!exists) {
                db.insertWithOnConflict(THREAD_TABLE, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            } else {
                db.update(THREAD_TABLE, cv, "thread_id = ?", new String[]{cleanThreadId});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Returns the saved group/thread title for a thread_id, or null. */
    public String getThreadTitle(String threadId) {
        String cleanThreadId = normalizeIdentity(threadId);
        if (cleanThreadId == null) return null;
        Cursor c = getReadableDatabase().query(THREAD_TABLE, new String[]{"thread_title"},
                "thread_id = ?", new String[]{cleanThreadId}, null, null, null);
        String result = c.moveToFirst() ? normalizeIdentity(c.getString(0)) : null;
        c.close();
        return result;
    }

    /** Permanently remove saved messages from the vault as one atomic operation. */
    public void deleteSaved(List<String> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (String messageId : messageIds) {
                if (messageId != null) {
                    db.delete(TABLE, "message_id = ?", new String[]{messageId});
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Marks a live row deleted and returns true only for the first successful transition. */
    public boolean markDeleted(String messageId) {
        if (messageId == null) return false;
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("is_deleted", 1);
        return db.update(TABLE, cv, "message_id = ? AND is_deleted = 0",
                new String[]{messageId}) == 1;
    }

    /** Returns the best available sender name for a notification. */
    public String getSenderDisplay(String messageId) {
        if (messageId == null) return null;
        Cursor cursor = getReadableDatabase().query(
                TABLE, new String[]{"sender_username", "sender_id"},
                "message_id = ?", new String[]{messageId}, null, null, null);
        String username = null;
        String senderId = null;
        if (cursor.moveToFirst()) {
            username = cursor.getString(0);
            senderId = cursor.getString(1);
        }
        cursor.close();
        if (username != null && !username.isEmpty()) return username;
        if (senderId == null || senderId.isEmpty()) return null;
        return getUsername(senderId);
    }

    /** Returns the stored message type, or null when it is unknown. */
    public String getMessageType(String messageId) {
        if (messageId == null) return null;
        Cursor cursor = getReadableDatabase().query(
                TABLE, new String[]{"message_type"},
                "message_id = ?", new String[]{messageId}, null, null, null);
        String type = cursor.moveToFirst() ? cursor.getString(0) : null;
        cursor.close();
        return type != null && !type.isEmpty() && !"unknown".equals(type) ? type : null;
    }

    /** sender_id stored for a message, or null. */
    public String getSenderId(String messageId) {
        if (messageId == null) return null;
        Cursor c = getReadableDatabase().query(TABLE, new String[]{"sender_id"},
                "message_id = ?", new String[]{messageId}, null, null, null);
        String r = c.moveToFirst() ? c.getString(0) : null;
        c.close();
        return (r != null && !r.isEmpty()) ? r : null;
    }

    /** thread_id stored for a message, or null. */
    public String getThreadId(String messageId) {
        if (messageId == null) return null;
        Cursor c = getReadableDatabase().query(TABLE, new String[]{"thread_id"},
                "message_id = ?", new String[]{messageId}, null, null, null);
        String r = c.moveToFirst() ? c.getString(0) : null;
        c.close();
        return (r != null && !r.isEmpty()) ? r : null;
    }

    /** A previously stored username for this sender in this thread, or null. */
    public String getThreadUsername(String threadId, String senderId) {
        if (threadId == null || threadId.isEmpty()
                || senderId == null || senderId.isEmpty()) return null;
        Cursor c = getReadableDatabase().query(TABLE, new String[]{"sender_username"},
                "thread_id = ? AND sender_id = ?"
                        + " AND sender_username IS NOT NULL AND sender_username != ''",
                new String[]{threadId, senderId}, null, null, null, "1");
        String r = c.moveToFirst() ? c.getString(0) : null;
        c.close();
        return (r != null && !r.isEmpty()) ? r : null;
    }

    public String getStoredContent(String messageId) {
        if (messageId == null) return null;
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.query(TABLE, new String[]{"content"}, "message_id = ?",
                new String[]{messageId}, null, null, null);
        String result = null;
        if (c.moveToFirst()) result = c.getString(0);
        c.close();
        return (result != null && !result.isEmpty()) ? result : null;
    }

    public String getStoredMediaUrl(String messageId) {
        if (messageId == null) return null;
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.query(TABLE, new String[]{"media_url", "content"}, "message_id = ?",
                new String[]{messageId}, null, null, null);
        String result = null;
        if (c.moveToFirst()) {
            String mediaUrl = c.getString(0);
            String content = c.getString(1);
            if (mediaUrl != null && mediaUrl.startsWith("http")) result = mediaUrl;
            else if (content != null && content.startsWith("http")) result = content;
        }
        c.close();
        return result;
    }

    public String getStoredThumbUrl(String messageId) {
        if (messageId == null) return null;
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.query(TABLE, new String[]{"thumb_url"}, "message_id = ?",
                new String[]{messageId}, null, null, null);
        String result = null;
        if (c.moveToFirst()) result = c.getString(0);
        c.close();
        return (result != null && result.startsWith("http")) ? result : null;
    }

    private static final String HAS_CONTENT =
        " AND (COALESCE(content, '') <> '' OR COALESCE(media_url, '') <> ''"
            + " OR COALESCE(sender_id, '') <> '' OR COALESCE(sender_username, '') <> '')";

    public List<DeletedMessage> getDeletedMessages() {
        List<DeletedMessage> result = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        // Load user & thread metadata directories once instead of querying per row.
        java.util.Map<String, UserEntry> directory = loadUserDirectory(db);
        java.util.Map<String, ThreadEntry> threadDirectory = loadThreadDirectory(db);
        Cursor c = db.query(TABLE, null, "is_deleted = 1" + HAS_CONTENT, null, null, null, "timestamp DESC");
        while (c.moveToNext()) {
            result.add(new DeletedMessage(c, directory, threadDirectory));
        }
        c.close();
        return result;
    }

    private static final class ThreadEntry {
        final String title;
        final boolean isGroup;
        final String avatarUrl;

        ThreadEntry(String title, boolean isGroup, String avatarUrl) {
            this.title = title;
            this.isGroup = isGroup;
            this.avatarUrl = avatarUrl;
        }
    }

    private java.util.Map<String, ThreadEntry> loadThreadDirectory(SQLiteDatabase db) {
        java.util.Map<String, ThreadEntry> directory = new java.util.HashMap<>();
        Cursor c = db.query(THREAD_TABLE, new String[]{"thread_id", "thread_title", "is_group", "thread_avatar_url"},
                null, null, null, null, null);
        while (c.moveToNext()) {
            String av = normalizeIdentity(c.getString(3));
            directory.put(c.getString(0), new ThreadEntry(
                    normalizeIdentity(c.getString(1)),
                    c.getInt(2) == 1,
                    (av != null && av.startsWith("http")) ? av : null));
        }
        c.close();
        return directory;
    }

    private static final class UserEntry {
        final String username;
        final String fullName;
        final String avatarUrl;

        UserEntry(String username, String fullName, String avatarUrl) {
            this.username = username;
            this.fullName = fullName;
            this.avatarUrl = avatarUrl;
        }
    }

    private java.util.Map<String, UserEntry> loadUserDirectory(SQLiteDatabase db) {
        java.util.Map<String, UserEntry> directory = new java.util.HashMap<>();
        Cursor c = db.query(DIR_TABLE, new String[]{"sender_id", "username", "full_name", "avatar_url"},
                null, null, null, null, null);
        while (c.moveToNext()) {
            directory.put(c.getString(0), new UserEntry(c.getString(1), c.getString(2), c.getString(3)));
        }
        c.close();
        return directory;
    }

    public static final class DeletedMessage {
        public final String messageId;
        public final String threadId;
        public final String threadTitle;
        public final String threadAvatarUrl;
        public final boolean isGroup;
        public final String senderUsername;
        public final String senderFullName;
        public final String senderAvatarUrl;
        public final String content;
        public final String mediaUrl;
        public final String thumbUrl;
        public final String messageType;
        public final String timestamp;
        public final long timestampMs;
        public final String senderId;
        public final String viewerId;

        private DeletedMessage(Cursor cursor, java.util.Map<String, UserEntry> directory,
                               java.util.Map<String, ThreadEntry> threadDirectory) {
            senderId = cursor.getString(cursor.getColumnIndexOrThrow("sender_id"));
            messageId = cursor.getString(cursor.getColumnIndexOrThrow("message_id"));
            threadId = cursor.getString(cursor.getColumnIndexOrThrow("thread_id"));
            ThreadEntry threadEntry = (threadId != null && !threadId.isEmpty() && threadDirectory != null)
                    ? threadDirectory.get(threadId) : null;
            threadTitle = threadEntry != null ? threadEntry.title : null;
            threadAvatarUrl = threadEntry != null ? threadEntry.avatarUrl : null;
            isGroup = threadEntry != null && threadEntry.isGroup;
            UserEntry entry = (senderId != null && !senderId.isEmpty()) ? directory.get(senderId) : null;
            String storedUsername = cursor.getString(cursor.getColumnIndexOrThrow("sender_username"));
            senderUsername = resolveUsername(storedUsername, entry);
            senderFullName = entry != null ? entry.fullName : null;
            senderAvatarUrl = entry != null ? entry.avatarUrl : null;
            content = cursor.getString(cursor.getColumnIndexOrThrow("content"));
            int mediaCol = cursor.getColumnIndex("media_url");
            mediaUrl = mediaCol >= 0 ? cursor.getString(mediaCol) : null;
            int thumbCol = cursor.getColumnIndex("thumb_url");
            thumbUrl = thumbCol >= 0 ? cursor.getString(thumbCol) : null;
            int viewerCol = cursor.getColumnIndex("viewer_id");
            viewerId = viewerCol >= 0 ? cursor.getString(viewerCol) : null;
            messageType = cursor.getString(cursor.getColumnIndexOrThrow("message_type"));
            timestampMs = cursor.getLong(cursor.getColumnIndexOrThrow("timestamp"));
            timestamp = String.valueOf(timestampMs);
        }

        /** Returns the media URL from {@code media_url}, or legacy {@code content} if it held an HTTP link. */
        public String effectiveMediaUrl() {
            if (mediaUrl != null && mediaUrl.startsWith("http")) return mediaUrl;
            if (content != null && content.startsWith("http")) return content;
            return null;
        }

        /** Returns the thumbnail/preview image URL when captured separately. */
        public String effectiveThumbUrl() {
            return (thumbUrl != null && thumbUrl.startsWith("http")) ? thumbUrl : null;
        }

        /** Returns the text/caption body without misreporting a legacy raw media URL as text. */
        public String effectiveText() {
            if (content == null || content.isEmpty()) return null;
            if ((mediaUrl == null || mediaUrl.isEmpty()) && content.startsWith("http")) return null;
            return content;
        }
    }

    private static String resolveUsername(String storedUsername, UserEntry entry) {
        if (storedUsername != null && !storedUsername.isEmpty()) return storedUsername;
        if (entry != null && entry.username != null && !entry.username.isEmpty()) return entry.username;
        return storedUsername;
    }

}
