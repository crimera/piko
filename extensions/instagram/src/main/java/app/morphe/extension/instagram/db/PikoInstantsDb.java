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
import java.util.List;

import app.morphe.extension.instagram.utils.MediaUrls;
import app.morphe.extension.shared.Logger;

/**
 * Store for captured Instants: InstantsDownloadHook writes their CDN links here, and the
 * "Saved Instants" screen reads them back for viewing and download.
 */
public class PikoInstantsDb extends SQLiteOpenHelper {

    private static final String DB_NAME = "piko_instants_vault.db";
    private static final int DB_VERSION = 4;
    private static final String TABLE = "saved_instants";

    private static final String COL_ID = "media_id";
    private static final String COL_USERNAME = "username";
    private static final String COL_IMAGE_URL = "image_url";
    private static final String COL_VIDEO_URL = "video_url";
    private static final String COL_IS_VIDEO = "is_video";
    private static final String COL_TS = "ts";
    private static final String COL_USERID = "userid";
    private static final String COL_EXPIRES_AT = "expires_at";
    private static final String COL_TAKEN_AT = "taken_at_ms";
    private static final String COL_SHORTCODE = "shortcode";

    private static volatile PikoInstantsDb sInstance;

    public static synchronized PikoInstantsDb getInstance(Context context) {
        if (sInstance == null) {
            sInstance = new PikoInstantsDb(context.getApplicationContext());
        }
        return sInstance;
    }

    private PikoInstantsDb(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(
            "CREATE TABLE " + TABLE + " (" +
                COL_ID + " TEXT PRIMARY KEY, " +
                COL_USERNAME + " TEXT, " +
                COL_IMAGE_URL + " TEXT, " +
                COL_VIDEO_URL + " TEXT, " +
                COL_IS_VIDEO + " INTEGER DEFAULT 0, " +
                COL_TS + " INTEGER, " +
                COL_USERID + " TEXT, " +
                COL_EXPIRES_AT + " INTEGER DEFAULT 0, " +
                COL_TAKEN_AT + " INTEGER, " +
                COL_SHORTCODE + " TEXT" +
            ")"
        );
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // v1 -> v2: add a stable userid so grouping survives username changes. Best-effort.
        if (oldVersion < 2) {
            try {
                db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN " + COL_USERID + " TEXT");
            } catch (Throwable t) {
                Logger.printException(() -> "PikoInstantsDb.onUpgrade v2 failed", t);
            }
        }
        // v2 -> v3: store the CDN expiry so the vault can remove expired rows when opened.
        if (oldVersion < 3) {
            try {
                db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN " + COL_EXPIRES_AT
                        + " INTEGER DEFAULT 0");
            } catch (Throwable t) {
                Logger.printException(() -> "PikoInstantsDb.onUpgrade v3 failed", t);
            }
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN " + COL_TAKEN_AT + " INTEGER");
            db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN " + COL_SHORTCODE + " TEXT");
        }
    }

    /** Records an instant, ignoring duplicates (same media id). Best-effort — never throws. */
    public void insertOrIgnore(String mediaId, String username, String userId, String imageUrl,
                               String videoUrl, boolean isVideo, Long takenAtMillis, String shortcode) {
        if (mediaId == null || mediaId.isEmpty()) return;
        try {
            String playbackUrl = isVideo && videoUrl != null && !videoUrl.isEmpty()
                    ? videoUrl : imageUrl;
            ContentValues cv = new ContentValues();
            cv.put(COL_ID, mediaId);
            cv.put(COL_USERNAME, username);
            cv.put(COL_USERID, userId);
            cv.put(COL_IMAGE_URL, imageUrl);
            cv.put(COL_VIDEO_URL, videoUrl);
            cv.put(COL_IS_VIDEO, isVideo ? 1 : 0);
            cv.put(COL_TS, System.currentTimeMillis());
            cv.put(COL_EXPIRES_AT, MediaUrls.expiresAt(playbackUrl));
            cv.put(COL_TAKEN_AT, takenAtMillis);
            cv.put(COL_SHORTCODE, shortcode);
            getWritableDatabase().insertWithOnConflict(
                TABLE, null, cv, SQLiteDatabase.CONFLICT_IGNORE);
        } catch (Throwable t) {
            Logger.printException(() -> "PikoInstantsDb.insertOrIgnore failed", t);
        }
    }

    public boolean has(String mediaId) {
        if (mediaId == null || mediaId.isEmpty()) return false;
        try (Cursor c = getReadableDatabase().query(
                TABLE, new String[]{COL_ID}, COL_ID + "=?", new String[]{mediaId},
                null, null, null, "1")) {
            return c.moveToFirst();
        } catch (Throwable t) {
            return false;
        }
    }

    public static final class SavedInstant {
        public final String mediaId;
        public final String username;
        public final String imageUrl;
        public final String videoUrl;
        public final String videoFlag;
        public final String capturedAtMillis;
        public final String userId;
        public final String expiresAtMillis;
        public final String takenAtMillis;
        public final String shortcode;

        private SavedInstant(Cursor cursor) {
            mediaId = cursor.getString(0);
            username = cursor.getString(1);
            imageUrl = cursor.getString(2);
            videoUrl = cursor.getString(3);
            videoFlag = String.valueOf(cursor.getInt(4));
            capturedAtMillis = String.valueOf(cursor.getLong(5));
            userId = cursor.getString(6);
            expiresAtMillis = String.valueOf(cursor.getLong(7));
            takenAtMillis = cursor.getString(8);
            shortcode = cursor.getString(9);
        }
    }

    /** Newest capture first, independent of the original posting time. */
    public List<SavedInstant> getAll() {
        List<SavedInstant> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query(
                TABLE,
                new String[]{COL_ID, COL_USERNAME, COL_IMAGE_URL, COL_VIDEO_URL, COL_IS_VIDEO, COL_TS,
                        COL_USERID, COL_EXPIRES_AT, COL_TAKEN_AT, COL_SHORTCODE},
                null, null, null, null, COL_TS + " DESC")) {
            while (c.moveToNext()) {
                out.add(new SavedInstant(c));
            }
        } catch (Throwable t) {
            Logger.printException(() -> "PikoInstantsDb.getAll failed", t);
        }
        return out;
    }

    /** Only rows with a known expiry can be purged without checking the CDN. */
    public int purgeExpired() {
        try {
            return getWritableDatabase().delete(
                    TABLE,
                    COL_EXPIRES_AT + " > 0 AND " + COL_EXPIRES_AT + " <= ?",
                    new String[]{String.valueOf(System.currentTimeMillis())});
        } catch (Throwable t) {
            Logger.printException(() -> "PikoInstantsDb.purgeExpired failed", t);
            return 0;
        }
    }

    public void delete(String mediaId) {
        try {
            getWritableDatabase().delete(TABLE, COL_ID + "=?", new String[]{mediaId});
        } catch (Throwable t) {
            Logger.printException(() -> "PikoInstantsDb.delete failed", t);
        }
    }

    public void clearAll() {
        try {
            getWritableDatabase().delete(TABLE, null, null);
        } catch (Throwable t) {
            Logger.printException(() -> "PikoInstantsDb.clearAll failed", t);
        }
    }
}
