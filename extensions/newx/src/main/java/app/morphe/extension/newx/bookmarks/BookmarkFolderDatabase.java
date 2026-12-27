package app.morphe.extension.newx.bookmarks;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import app.morphe.extension.newx.bookmarks.BookmarkFolderStore.BookmarkFolder;
import app.morphe.extension.newx.bookmarks.BookmarkFolderStore.Library;
import app.morphe.extension.newx.bookmarks.BookmarkFolderStore.SavedPost;
import app.morphe.extension.newx.settings.NewXLogger;

/**
 * SQLite persistence for {@link BookmarkFolderStore}. X's native post payloads are large and only
 * needed when media is opened, so they are gzipped in their own table and never loaded in bulk.
 */
final class BookmarkFolderDatabase extends SQLiteOpenHelper {
    private static final String FILE_NAME = "piko_newx_bookmark_folders.db";
    private static final String LEGACY_FILE_NAME = "piko_newx_bookmark_folders.json";
    private static final int VERSION = 1;

    private final File legacyFile;

    BookmarkFolderDatabase(Context context) {
        super(context, FILE_NAME, null, VERSION);
        legacyFile = legacyFile(context);
    }

    static boolean needsMigration(Context context) {
        return !context.getDatabasePath(FILE_NAME).exists() && legacyFile(context).exists();
    }

    private static File legacyFile(Context context) {
        return new File(context.getFilesDir(), LEGACY_FILE_NAME);
    }

    /**
     * SQLiteOpenHelper runs this in a transaction, so a migration that throws leaves no database
     * behind and is retried on the next open.
     */
    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE folders (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, "
                + "created_at INTEGER NOT NULL, position INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE posts (id TEXT PRIMARY KEY NOT NULL, text TEXT NOT NULL, "
                + "author_name TEXT, author_username TEXT, author_avatar_url TEXT, "
                + "posted_at INTEGER, saved_at INTEGER NOT NULL, photo_url TEXT, media TEXT)");
        db.execSQL("CREATE TABLE folder_posts (folder_id TEXT NOT NULL, post_id TEXT NOT NULL, "
                + "position INTEGER NOT NULL, PRIMARY KEY (folder_id, post_id)) WITHOUT ROWID");
        db.execSQL("CREATE INDEX folder_posts_post_id ON folder_posts (post_id)");
        db.execSQL("CREATE TABLE native_posts (post_id TEXT PRIMARY KEY NOT NULL, json_gzip BLOB NOT NULL)");
        migrateLegacyFile(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new SQLiteException("Unsupported bookmark folders upgrade: " + oldVersion + " to " + newVersion);
    }

    /** The legacy file is left in place as a fallback for downgrades and database corruption. */
    private void migrateLegacyFile(SQLiteDatabase db) {
        if (!legacyFile.exists()) return;
        Library library;
        try (InputStream input = new FileInputStream(legacyFile)) {
            library = BookmarkFolderStore.parseLibrary(new JSONObject(readUtf8(input)));
        } catch (JSONException exception) {
            // Retrying cannot fix a malformed file, and it is kept for manual recovery.
            NewXLogger.printException(() -> "Ignoring malformed legacy bookmark folders file", exception);
            return;
        } catch (IOException exception) {
            throw new SQLiteException("Could not read legacy bookmark folders file", exception);
        }

        int nativePosts = 0;
        for (SavedPost post : library.posts.values()) {
            savePost(db, post, post.getNativePostJson());
            if (post.getNativePostJson() != null) nativePosts++;
        }
        replaceFolders(db, library.folders);

        int memberships = 0;
        for (BookmarkFolder folder : library.folders) memberships += folder.getPostIds().size();
        requireCount(db, "posts", library.posts.size());
        requireCount(db, "native_posts", nativePosts);
        requireCount(db, "folders", library.folders.size());
        requireCount(db, "folder_posts", memberships);
    }

    private static void requireCount(SQLiteDatabase db, String table, long expected) {
        long actual = DatabaseUtils.queryNumEntries(db, table);
        if (actual != expected) {
            throw new SQLiteException("Bookmark folders migration wrote " + actual + " of " + expected
                    + " rows to " + table);
        }
    }

    static Library readLibrary(SQLiteDatabase db) throws JSONException {
        Library library = new Library();
        try (Cursor cursor = db.rawQuery("SELECT id, text, author_name, author_username, author_avatar_url, "
                + "posted_at, saved_at, photo_url, media FROM posts", null)) {
            while (cursor.moveToNext()) {
                String id = cursor.getString(0);
                String media = cursor.getString(8);
                library.posts.put(id, new SavedPost(
                        id,
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getString(3),
                        cursor.getString(4),
                        cursor.isNull(5) ? null : cursor.getLong(5),
                        cursor.getLong(6),
                        cursor.getString(7),
                        media == null ? null : BookmarkFolderStore.readMediaItems(new JSONArray(media))
                ));
            }
        }
        try (Cursor cursor = db.rawQuery("SELECT id, name, created_at FROM folders ORDER BY position", null)) {
            while (cursor.moveToNext()) {
                String id = cursor.getString(0);
                library.folders.add(new BookmarkFolder(
                        id, cursor.getString(1), cursor.getLong(2), readPostIds(db, id)));
            }
        }
        return library;
    }

    private static List<String> readPostIds(SQLiteDatabase db, String folderId) {
        List<String> ids = new ArrayList<>();
        try (Cursor cursor = db.rawQuery(
                "SELECT post_id FROM folder_posts WHERE folder_id = ? ORDER BY position",
                new String[]{folderId})) {
            while (cursor.moveToNext()) ids.add(cursor.getString(0));
        }
        return ids;
    }

    /** Saves the post, keeping any stored native payload when {@code nativePostJson} is null. */
    static void savePost(SQLiteDatabase db, SavedPost post, @Nullable String nativePostJson) {
        ContentValues values = new ContentValues();
        values.put("id", post.getId());
        values.put("text", post.getText());
        values.put("author_name", post.getAuthorName());
        values.put("author_username", post.getAuthorUsername());
        values.put("author_avatar_url", post.getAuthorAvatarUrl());
        values.put("posted_at", post.getPostedAtMillis());
        values.put("saved_at", post.getSavedAtMillis());
        values.put("photo_url", post.getPhotoUrl());
        try {
            JSONArray media = BookmarkFolderStore.writeMediaItems(post.getMedia());
            values.put("media", media.length() == 0 ? null : media.toString());
            db.replaceOrThrow("posts", null, values);
            if (nativePostJson == null) return;

            ContentValues nativeValues = new ContentValues();
            nativeValues.put("post_id", post.getId());
            nativeValues.put("json_gzip", gzip(nativePostJson));
            db.replaceOrThrow("native_posts", null, nativeValues);
        } catch (JSONException | IOException exception) {
            throw new SQLiteException("Could not encode bookmarked post " + post.getId(), exception);
        }
    }

    @Nullable
    static String readNativePost(SQLiteDatabase db, String postId) throws IOException {
        try (Cursor cursor = db.rawQuery(
                "SELECT json_gzip FROM native_posts WHERE post_id = ?", new String[]{postId})) {
            if (!cursor.moveToFirst()) return null;
            try (InputStream input = new GZIPInputStream(new ByteArrayInputStream(cursor.getBlob(0)))) {
                return readUtf8(input);
            }
        }
    }

    static void addFolderFirst(SQLiteDatabase db, BookmarkFolder folder) {
        db.execSQL("INSERT INTO folders (id, name, created_at, position) "
                        + "SELECT ?, ?, ?, COALESCE(MIN(position), 0) - 1 FROM folders",
                new Object[]{folder.getId(), folder.getName(), folder.getCreatedAtMillis()});
    }

    static void renameFolder(SQLiteDatabase db, String folderId, String name) {
        db.execSQL("UPDATE folders SET name = ? WHERE id = ?", new Object[]{name, folderId});
    }

    static void deleteFolder(SQLiteDatabase db, String folderId) {
        db.execSQL("DELETE FROM folders WHERE id = ?", new Object[]{folderId});
        db.execSQL("DELETE FROM folder_posts WHERE folder_id = ?", new Object[]{folderId});
        pruneOrphanedPosts(db);
    }

    static void saveFolderOrder(SQLiteDatabase db, List<BookmarkFolder> folders) {
        for (int i = 0; i < folders.size(); i++) {
            db.execSQL("UPDATE folders SET position = ? WHERE id = ?", new Object[]{i, folders.get(i).getId()});
        }
    }

    static void addPostFirst(SQLiteDatabase db, String folderId, String postId) {
        db.execSQL("INSERT INTO folder_posts (folder_id, post_id, position) "
                        + "SELECT ?, ?, COALESCE(MIN(position), 0) - 1 FROM folder_posts WHERE folder_id = ?",
                new Object[]{folderId, postId, folderId});
    }

    static void removePost(SQLiteDatabase db, String folderId, String postId) {
        db.execSQL("DELETE FROM folder_posts WHERE folder_id = ? AND post_id = ?", new Object[]{folderId, postId});
        pruneOrphanedPosts(db);
    }

    static void replaceFolders(SQLiteDatabase db, List<BookmarkFolder> folders) {
        db.execSQL("DELETE FROM folder_posts");
        db.execSQL("DELETE FROM folders");
        for (int i = 0; i < folders.size(); i++) {
            BookmarkFolder folder = folders.get(i);
            db.execSQL("INSERT INTO folders (id, name, created_at, position) VALUES (?, ?, ?, ?)",
                    new Object[]{folder.getId(), folder.getName(), folder.getCreatedAtMillis(), i});
            List<String> postIds = folder.getPostIds();
            for (int j = 0; j < postIds.size(); j++) {
                db.execSQL("INSERT INTO folder_posts (folder_id, post_id, position) VALUES (?, ?, ?)",
                        new Object[]{folder.getId(), postIds.get(j), j});
            }
        }
    }

    static void pruneOrphanedPosts(SQLiteDatabase db) {
        db.execSQL("DELETE FROM posts WHERE id NOT IN (SELECT post_id FROM folder_posts)");
        db.execSQL("DELETE FROM native_posts WHERE post_id NOT IN (SELECT post_id FROM folder_posts)");
    }

    private static byte[] gzip(String text) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
            gzip.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return output.toByteArray();
    }

    private static String readUtf8(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }
}
