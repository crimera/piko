package app.morphe.extension.newx.bookmarks;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import app.morphe.extension.newx.settings.NewXLogger;

/**
 * Local store for client-side bookmark folders and lightweight post snapshots. Folders and
 * snapshots are kept in memory and written through to {@link BookmarkFolderDatabase}.
 */
public final class BookmarkFolderStore {
    private static final long LOAD_RETRY_DELAY_MS = 5_000L;
    private static final int MAX_IMPORT_BYTES = 64 * 1024 * 1024;
    private static final byte[] SQLITE_MAGIC =
            "SQLite format 3\0".getBytes(StandardCharsets.US_ASCII);
    private static final BookmarkFolderStore SHARED = new BookmarkFolderStore();

    public static final class BookmarkFolder {
        private final String id;
        private final String name;
        private final long createdAtMillis;
        private final List<String> postIds;

        public BookmarkFolder(String id, String name, long createdAtMillis, List<String> postIds) {
            this.id = id;
            this.name = name;
            this.createdAtMillis = createdAtMillis;
            this.postIds = Collections.unmodifiableList(new ArrayList<>(postIds));
        }

        public String getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public long getCreatedAtMillis() {
            return createdAtMillis;
        }

        public List<String> getPostIds() {
            return postIds;
        }

        BookmarkFolder withName(String newName) {
            return new BookmarkFolder(id, newName, createdAtMillis, postIds);
        }

        BookmarkFolder withPostIds(List<String> newPostIds) {
            return new BookmarkFolder(id, name, createdAtMillis, newPostIds);
        }
    }

    public static final class MediaItem {
        public static final String KIND_PHOTO = "photo";
        public static final String KIND_VIDEO = "video";
        public static final String KIND_GIF = "gif";

        private final String url;
        private final String kind;

        public MediaItem(String url, @Nullable String kind) {
            this.url = url;
            this.kind = normalizeKind(kind);
        }

        public String getUrl() {
            return url;
        }

        public String getKind() {
            return kind;
        }

        public boolean isVideo() {
            return KIND_VIDEO.equals(kind);
        }

        public boolean isGif() {
            return KIND_GIF.equals(kind);
        }

        static String normalizeKind(@Nullable String raw) {
            if (KIND_VIDEO.equalsIgnoreCase(raw)) return KIND_VIDEO;
            if (KIND_GIF.equalsIgnoreCase(raw)) return KIND_GIF;
            return KIND_PHOTO;
        }
    }

    public static final class SavedPost {
        private final String id;
        private final String text;
        @Nullable private final String authorName;
        @Nullable private final String authorUsername;
        @Nullable private final String authorAvatarUrl;
        @Nullable private final Long postedAtMillis;
        private final long savedAtMillis;
        @Nullable private final String photoUrl;
        private final List<MediaItem> media;

        public SavedPost(
                String id,
                String text,
                @Nullable String authorName,
                @Nullable String authorUsername,
                @Nullable Long postedAtMillis,
                long savedAtMillis,
                @Nullable String photoUrl
        ) {
            this(id, text, authorName, authorUsername, null, postedAtMillis, savedAtMillis, photoUrl, null);
        }

        public SavedPost(
                String id,
                String text,
                @Nullable String authorName,
                @Nullable String authorUsername,
                @Nullable String authorAvatarUrl,
                @Nullable Long postedAtMillis,
                long savedAtMillis,
                @Nullable String photoUrl,
                @Nullable List<MediaItem> media
        ) {
            this.id = id;
            this.text = text == null ? "" : text;
            this.authorName = authorName;
            this.authorUsername = authorUsername;
            this.authorAvatarUrl = trimToNull(authorAvatarUrl);
            this.postedAtMillis = postedAtMillis;
            this.savedAtMillis = savedAtMillis;
            List<MediaItem> resolvedMedia = normalizeMedia(media, photoUrl);
            this.media = Collections.unmodifiableList(resolvedMedia);
            this.photoUrl = !resolvedMedia.isEmpty()
                    ? resolvedMedia.get(0).url
                    : trimToNull(photoUrl);
        }

        public String getId() {
            return id;
        }

        public String getText() {
            return text;
        }

        @Nullable
        public String getAuthorName() {
            return authorName;
        }

        @Nullable
        public String getAuthorUsername() {
            return authorUsername;
        }

        @Nullable
        public String getAuthorAvatarUrl() {
            return authorAvatarUrl;
        }

        @Nullable
        public Long getPostedAtMillis() {
            return postedAtMillis;
        }

        public long getSavedAtMillis() {
            return savedAtMillis;
        }

        @Nullable
        public String getPhotoUrl() {
            return photoUrl;
        }

        public List<MediaItem> getMedia() {
            return media;
        }

        public boolean matches(String lowerQuery) {
            if (text.toLowerCase(Locale.ROOT).contains(lowerQuery)) return true;
            if (authorName != null && authorName.toLowerCase(Locale.ROOT).contains(lowerQuery)) {
                return true;
            }
            if (authorUsername != null
                    && authorUsername.toLowerCase(Locale.ROOT).contains(lowerQuery)) {
                return true;
            }
            return id.contains(lowerQuery);
        }

        private static List<MediaItem> normalizeMedia(
                @Nullable List<MediaItem> raw,
                @Nullable String fallbackPhotoUrl
        ) {
            List<MediaItem> result = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            if (raw != null) {
                for (MediaItem item : raw) {
                    if (item == null) continue;
                    String url = trimToNull(item.url);
                    if (url != null && seen.add(url)) {
                        result.add(new MediaItem(url, item.kind));
                        if (result.size() == 4) break;
                    }
                }
            }
            if (result.isEmpty()) {
                String fallback = trimToNull(fallbackPhotoUrl);
                if (fallback != null) {
                    result.add(new MediaItem(fallback, MediaItem.KIND_PHOTO));
                }
            }
            return result;
        }
    }

    public enum FolderSortOrder {
        NAME_ASC,
        NAME_DESC,
        MOST_POSTS,
        NEWEST_FIRST,
        OLDEST_FIRST
    }

    public static final class ImportSummary {
        private final int foldersAdded;
        private final int postsAdded;

        public ImportSummary(int foldersAdded, int postsAdded) {
            this.foldersAdded = foldersAdded;
            this.postsAdded = postsAdded;
        }

        public int getFoldersAdded() {
            return foldersAdded;
        }

        public int getPostsAdded() {
            return postsAdded;
        }
    }

    static final class Library {
        final List<BookmarkFolder> folders = new ArrayList<>();
        final LinkedHashMap<String, SavedPost> posts = new LinkedHashMap<>();
    }

    private interface Change {
        void apply(SQLiteDatabase db);
    }

    private final Object lock = new Object();
    /** Non-null once the library has been loaded into memory. */
    @Nullable private BookmarkFolderDatabase database;
    private long retryLoadAtUptimeMs;
    private final List<BookmarkFolder> folders = new ArrayList<>();
    private final LinkedHashMap<String, SavedPost> posts = new LinkedHashMap<>();
    private final Map<String, List<BookmarkFolder>> postFoldersIndex = new LinkedHashMap<>();

    private BookmarkFolderStore() {
    }

    public static BookmarkFolderStore shared() {
        return SHARED;
    }

    public List<BookmarkFolder> folders(@Nullable Context context) {
        synchronized (lock) {
            ensureLoaded(context);
            return new ArrayList<>(folders);
        }
    }

    @Nullable
    public BookmarkFolder folder(@Nullable Context context, String folderId) {
        synchronized (lock) {
            ensureLoaded(context);
            for (BookmarkFolder folder : folders) {
                if (folder.id.equals(folderId)) return folder;
            }
            return null;
        }
    }

    public Set<String> folderIdsForPost(@Nullable Context context, String postId) {
        synchronized (lock) {
            ensureLoaded(context);
            List<BookmarkFolder> indexed = postFoldersIndex.get(postId);
            if (indexed == null || indexed.isEmpty()) return Collections.emptySet();
            Set<String> result = new HashSet<>(indexed.size());
            for (BookmarkFolder folder : indexed) {
                result.add(folder.id);
            }
            return result;
        }
    }

    public List<BookmarkFolder> foldersForPost(@Nullable Context context, String postId) {
        synchronized (lock) {
            ensureLoaded(context);
            List<BookmarkFolder> indexed = postFoldersIndex.get(postId);
            if (indexed == null || indexed.isEmpty()) return Collections.emptyList();
            return new ArrayList<>(indexed);
        }
    }

    @Nullable
    public BookmarkFolder createFolder(@Nullable Context context, @Nullable String rawName) {
        String name = trimToNull(rawName);
        if (name == null) return null;
        synchronized (lock) {
            ensureLoaded(context);
            BookmarkFolder folder = new BookmarkFolder(
                    UUID.randomUUID().toString(),
                    name,
                    System.currentTimeMillis(),
                    Collections.emptyList()
            );
            folders.add(0, folder);
            rebuildPostFoldersIndex();
            return save(db -> BookmarkFolderDatabase.addFolderFirst(db, folder)) ? folder : null;
        }
    }

    public boolean renameFolder(@Nullable Context context, String folderId, @Nullable String rawName) {
        String name = trimToNull(rawName);
        if (name == null) return false;
        synchronized (lock) {
            ensureLoaded(context);
            int index = indexOfFolder(folderId);
            if (index < 0) return false;
            folders.set(index, folders.get(index).withName(name));
            rebuildPostFoldersIndex();
            return save(db -> BookmarkFolderDatabase.renameFolder(db, folderId, name));
        }
    }

    public boolean deleteFolder(@Nullable Context context, String folderId) {
        synchronized (lock) {
            ensureLoaded(context);
            int index = indexOfFolder(folderId);
            if (index < 0) return false;
            folders.remove(index);
            pruneOrphanedPosts();
            rebuildPostFoldersIndex();
            return save(db -> BookmarkFolderDatabase.deleteFolder(db, folderId));
        }
    }

    public boolean moveFolder(@Nullable Context context, String folderId, int toIndex) {
        synchronized (lock) {
            ensureLoaded(context);
            int fromIndex = indexOfFolder(folderId);
            if (fromIndex < 0 || folders.size() < 2) return false;
            int target = Math.max(0, Math.min(toIndex, folders.size() - 1));
            if (fromIndex == target) return false;
            BookmarkFolder folder = folders.remove(fromIndex);
            folders.add(target, folder);
            rebuildPostFoldersIndex();
            return save(db -> BookmarkFolderDatabase.saveFolderOrder(db, folders));
        }
    }

    public boolean moveFolderBy(@Nullable Context context, String folderId, int delta) {
        if (delta == 0) return false;
        synchronized (lock) {
            ensureLoaded(context);
            int fromIndex = indexOfFolder(folderId);
            if (fromIndex < 0 || folders.size() < 2) return false;
            int target = Math.max(0, Math.min(fromIndex + delta, folders.size() - 1));
            if (fromIndex == target) return false;
            BookmarkFolder folder = folders.remove(fromIndex);
            folders.add(target, folder);
            rebuildPostFoldersIndex();
            return save(db -> BookmarkFolderDatabase.saveFolderOrder(db, folders));
        }
    }

    public boolean reorderFolders(@Nullable Context context, @Nullable List<String> orderedIds) {
        if (orderedIds == null || orderedIds.isEmpty()) return false;
        synchronized (lock) {
            ensureLoaded(context);
            if (folders.size() < 2) return false;
            LinkedHashMap<String, BookmarkFolder> remaining = new LinkedHashMap<>(folders.size());
            for (BookmarkFolder folder : folders) {
                remaining.put(folder.id, folder);
            }
            List<BookmarkFolder> reordered = new ArrayList<>(folders.size());
            for (String id : orderedIds) {
                if (id == null) continue;
                BookmarkFolder match = remaining.remove(id);
                if (match != null) {
                    reordered.add(match);
                }
            }
            reordered.addAll(remaining.values());
            if (sameFolderOrder(folders, reordered)) return false;
            folders.clear();
            folders.addAll(reordered);
            rebuildPostFoldersIndex();
            return save(db -> BookmarkFolderDatabase.saveFolderOrder(db, folders));
        }
    }

    public boolean sortFolders(@Nullable Context context, FolderSortOrder order) {
        if (order == null) return false;
        synchronized (lock) {
            ensureLoaded(context);
            if (folders.size() < 2) return false;
            List<BookmarkFolder> sorted = new ArrayList<>(folders);
            Comparator<BookmarkFolder> byNameAsc = (a, b) -> {
                int cmp = a.name.toLowerCase(Locale.ROOT).compareTo(b.name.toLowerCase(Locale.ROOT));
                if (cmp != 0) return cmp;
                return a.name.compareTo(b.name);
            };
            Comparator<BookmarkFolder> comparator;
            switch (order) {
                case NAME_ASC:
                    comparator = byNameAsc;
                    break;
                case NAME_DESC:
                    comparator = byNameAsc.reversed();
                    break;
                case MOST_POSTS:
                    comparator = (a, b) -> {
                        int cmp = Integer.compare(b.postIds.size(), a.postIds.size());
                        return cmp != 0 ? cmp : byNameAsc.compare(a, b);
                    };
                    break;
                case NEWEST_FIRST:
                    comparator = (a, b) -> {
                        int cmp = Long.compare(b.createdAtMillis, a.createdAtMillis);
                        return cmp != 0 ? cmp : byNameAsc.compare(a, b);
                    };
                    break;
                case OLDEST_FIRST:
                    comparator = (a, b) -> {
                        int cmp = Long.compare(a.createdAtMillis, b.createdAtMillis);
                        return cmp != 0 ? cmp : byNameAsc.compare(a, b);
                    };
                    break;
                default:
                    return false;
            }
            sorted.sort(comparator);
            if (sameFolderOrder(folders, sorted)) return false;
            folders.clear();
            folders.addAll(sorted);
            rebuildPostFoldersIndex();
            return save(db -> BookmarkFolderDatabase.saveFolderOrder(db, folders));
        }
    }

    /**
     * Adds {@code post} to {@code folderId} (putting it at the top) and updates its cached
     * snapshot. Returns {@code true} if the post was newly added to the folder.
     */
    public boolean addPostToFolder(@Nullable Context context, String folderId, SavedPost post) {
        synchronized (lock) {
            ensureLoaded(context);
            int index = indexOfFolder(folderId);
            if (index < 0) return false;
            BookmarkFolder folder = folders.get(index);
            SavedPost merged = mergeIntoMemory(post);
            boolean alreadyInFolder = folder.postIds.contains(post.id);
            if (!alreadyInFolder) {
                List<String> updatedIds = new ArrayList<>(folder.postIds.size() + 1);
                updatedIds.add(post.id);
                updatedIds.addAll(folder.postIds);
                folders.set(index, folder.withPostIds(updatedIds));
                rebuildPostFoldersIndex();
            }
            boolean saved = save(db -> {
                BookmarkFolderDatabase.savePost(db, merged);
                if (!alreadyInFolder) BookmarkFolderDatabase.addPostFirst(db, folderId, post.id);
            });
            return saved && !alreadyInFolder;
        }
    }

    public boolean refreshSnapshotIfPresent(@Nullable Context context, SavedPost post) {
        synchronized (lock) {
            ensureLoaded(context);
            if (!posts.containsKey(post.id)) return false;
            SavedPost merged = mergeIntoMemory(post);
            return save(db -> BookmarkFolderDatabase.savePost(db, merged));
        }
    }

    public boolean removePostFromFolder(@Nullable Context context, String folderId, String postId) {
        synchronized (lock) {
            ensureLoaded(context);
            int index = indexOfFolder(folderId);
            if (index < 0) return false;
            BookmarkFolder folder = folders.get(index);
            if (!folder.postIds.contains(postId)) return false;
            List<String> updatedIds = new ArrayList<>(folder.postIds.size());
            for (String existingId : folder.postIds) {
                if (!existingId.equals(postId)) updatedIds.add(existingId);
            }
            folders.set(index, folder.withPostIds(updatedIds));
            pruneOrphanedPosts();
            rebuildPostFoldersIndex();
            return save(db -> BookmarkFolderDatabase.removePost(db, folderId, postId));
        }
    }

    public boolean removePostFromAllFolders(@Nullable Context context, String postId) {
        synchronized (lock) {
            ensureLoaded(context);
            boolean removed = false;
            for (int i = 0; i < folders.size(); i++) {
                BookmarkFolder folder = folders.get(i);
                if (!folder.postIds.contains(postId)) continue;
                List<String> updatedIds = new ArrayList<>(folder.postIds.size());
                for (String existingId : folder.postIds) {
                    if (!existingId.equals(postId)) updatedIds.add(existingId);
                }
                folders.set(i, folder.withPostIds(updatedIds));
                removed = true;
            }
            if (!removed) return false;
            pruneOrphanedPosts();
            rebuildPostFoldersIndex();
            return save(db -> BookmarkFolderDatabase.removePostFromAllFolders(db, postId));
        }
    }

    public List<SavedPost> postsInFolder(@Nullable Context context, String folderId) {
        synchronized (lock) {
            ensureLoaded(context);
            BookmarkFolder folder = folder(context, folderId);
            if (folder == null) return Collections.emptyList();
            List<SavedPost> result = new ArrayList<>(folder.postIds.size());
            for (String id : folder.postIds) {
                SavedPost post = posts.get(id);
                result.add(post != null ? post : placeholderPost(id));
            }
            return result;
        }
    }

    public List<SavedPost> allSavedPosts(@Nullable Context context) {
        synchronized (lock) {
            ensureLoaded(context);
            Set<String> referenced = new LinkedHashSet<>();
            for (BookmarkFolder folder : folders) {
                referenced.addAll(folder.postIds);
            }
            List<SavedPost> result = new ArrayList<>(referenced.size());
            for (String id : referenced) {
                SavedPost post = posts.get(id);
                result.add(post != null ? post : placeholderPost(id));
            }
            result.sort(Comparator.comparingLong(SavedPost::getSavedAtMillis).reversed());
            return result;
        }
    }

    public int totalUniquePosts(@Nullable Context context) {
        synchronized (lock) {
            ensureLoaded(context);
            Set<String> referenced = new HashSet<>();
            for (BookmarkFolder folder : folders) {
                referenced.addAll(folder.postIds);
            }
            return referenced.size();
        }
    }

    /** Moves a legacy JSON library into the database ahead of its first use. Blocks. */
    void migrateIfNeeded(Context context) {
        if (BookmarkFolderDatabase.needsMigration(context)) folders(context);
    }

    /**
     * Flushes the SQLite database to disk and streams the complete `.db` file to {@code destination}.
     */
    public void exportDatabase(@Nullable Context context, OutputStream destination) throws IOException {
        synchronized (lock) {
            ensureLoaded(context);
            if (database == null || context == null) {
                throw new IOException("Bookmark folders database is not available");
            }
            Context appContext = context.getApplicationContext();
            File dbFile = (appContext != null ? appContext : context)
                    .getDatabasePath(BookmarkFolderDatabase.FILE_NAME);
            BookmarkFolderDatabase.checkpoint(database.getWritableDatabase());
            database.close();
            if (!dbFile.isFile()) {
                throw new IOException("Bookmark folders database file does not exist");
            }
            try (InputStream input = new FileInputStream(dbFile)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    destination.write(buffer, 0, read);
                }
            }
            destination.flush();
        }
    }

    /**
     * Reads a bookmark folders SQLite `.db` backup from {@code source} and merges its folders and
     * posts into the local library.
     */
    @Nullable
    public ImportSummary importDatabase(@Nullable Context context, @Nullable InputStream source) {
        if (context == null || source == null) return null;
        Context appContext = context.getApplicationContext();
        Context safeContext = appContext != null ? appContext : context;
        File tempFile = null;
        SQLiteDatabase importDb = null;
        try {
            tempFile = File.createTempFile("piko_bookmark_import_", ".db", safeContext.getCacheDir());
            copyValidatedSqliteStream(source, tempFile);
            importDb = SQLiteDatabase.openDatabase(
                    tempFile.getPath(), null, SQLiteDatabase.OPEN_READONLY);
            if (importDb.getVersion() > BookmarkFolderDatabase.VERSION) {
                return null;
            }
            Library incoming = BookmarkFolderDatabase.readLibrary(importDb);
            importDb.close();
            importDb = null;

            synchronized (lock) {
                ensureLoaded(safeContext);
                if (database == null) return null;

                int postsAdded = 0;
                for (Map.Entry<String, SavedPost> entry : incoming.posts.entrySet()) {
                    String id = entry.getKey();
                    SavedPost parsed = entry.getValue();
                    if (isBlank(id) || parsed == null) continue;
                    if (!posts.containsKey(id)) postsAdded++;
                    mergeIntoMemory(parsed);
                }

                int foldersAdded = 0;
                for (BookmarkFolder incomingFolder : incoming.folders) {
                    String name = trimToNull(incomingFolder.name);
                    if (name == null) continue;
                    String id = trimToNull(incomingFolder.id);
                    if (id == null) id = UUID.randomUUID().toString();
                    long createdAt = incomingFolder.createdAtMillis;
                    List<String> postIds = incomingFolder.postIds;

                    int existingIndex = -1;
                    for (int j = 0; j < folders.size(); j++) {
                        BookmarkFolder candidate = folders.get(j);
                        if (candidate.id.equals(id) || candidate.name.equalsIgnoreCase(name)) {
                            existingIndex = j;
                            break;
                        }
                    }
                    if (existingIndex >= 0) {
                        BookmarkFolder existing = folders.get(existingIndex);
                        Set<String> merged = new LinkedHashSet<>(existing.postIds);
                        merged.addAll(postIds);
                        folders.set(existingIndex, existing.withPostIds(new ArrayList<>(merged)));
                    } else {
                        folders.add(new BookmarkFolder(id, name, createdAt, postIds));
                        foldersAdded++;
                    }
                }

                pruneOrphanedPosts();
                rebuildPostFoldersIndex();
                boolean saved = save(db -> {
                    for (String id : incoming.posts.keySet()) {
                        SavedPost post = posts.get(id);
                        if (post != null) BookmarkFolderDatabase.savePost(db, post);
                    }
                    BookmarkFolderDatabase.replaceFolders(db, folders);
                });
                return saved ? new ImportSummary(foldersAdded, postsAdded) : null;
            }
        } catch (Exception exception) {
            NewXLogger.printException(() -> "Failed to import bookmark folders database", exception);
            return null;
        } finally {
            if (importDb != null) {
                try {
                    importDb.close();
                } catch (Exception ignored) {
                }
            }
            if (tempFile != null) {
                deleteTempDbFiles(tempFile);
            }
        }
    }

    private static void copyValidatedSqliteStream(InputStream source, File target) throws IOException {
        byte[] buffer = new byte[8192];
        byte[] header = new byte[SQLITE_MAGIC.length];
        int headerRead = 0;
        int total = 0;
        try (OutputStream output = new FileOutputStream(target)) {
            int read;
            while ((read = source.read(buffer)) != -1) {
                total += read;
                if (total > MAX_IMPORT_BYTES) {
                    throw new IOException("Bookmark folders import file is larger than " + MAX_IMPORT_BYTES + " bytes");
                }
                if (headerRead < header.length) {
                    int toCopy = Math.min(header.length - headerRead, read);
                    System.arraycopy(buffer, 0, header, headerRead, toCopy);
                    headerRead += toCopy;
                    if (headerRead == header.length && !Arrays.equals(header, SQLITE_MAGIC)) {
                        throw new IOException("File is not a SQLite database");
                    }
                }
                output.write(buffer, 0, read);
            }
        }
        if (headerRead < header.length || !Arrays.equals(header, SQLITE_MAGIC)) {
            throw new IOException("File is not a SQLite database");
        }
    }

    private static void deleteTempDbFiles(File dbFile) {
        String basePath = dbFile.getPath();
        //noinspection ResultOfMethodCallIgnored
        dbFile.delete();
        //noinspection ResultOfMethodCallIgnored
        new File(basePath + "-journal").delete();
        //noinspection ResultOfMethodCallIgnored
        new File(basePath + "-wal").delete();
        //noinspection ResultOfMethodCallIgnored
        new File(basePath + "-shm").delete();
    }

    private int indexOfFolder(String folderId) {
        for (int i = 0; i < folders.size(); i++) {
            if (folders.get(i).id.equals(folderId)) return i;
        }
        return -1;
    }

    private static boolean sameFolderOrder(List<BookmarkFolder> a, List<BookmarkFolder> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).id.equals(b.get(i).id)) return false;
        }
        return true;
    }

    private SavedPost mergeIntoMemory(SavedPost incoming) {
        SavedPost merged = mergeSnapshot(posts.get(incoming.id), incoming);
        posts.put(incoming.id, merged);
        return merged;
    }

    private static SavedPost mergeSnapshot(@Nullable SavedPost existing, SavedPost incoming) {
        if (existing == null) return incoming;
        String text = isBlank(incoming.text) ? existing.text : incoming.text;
        String authorName = trimToNull(incoming.authorName) != null ? incoming.authorName : existing.authorName;
        String authorUsername = trimToNull(incoming.authorUsername) != null
                ? incoming.authorUsername
                : existing.authorUsername;
        String authorAvatarUrl = trimToNull(incoming.authorAvatarUrl) != null
                ? incoming.authorAvatarUrl
                : existing.authorAvatarUrl;
        Long postedAt = incoming.postedAtMillis != null ? incoming.postedAtMillis : existing.postedAtMillis;
        long savedAt = Math.max(existing.savedAtMillis, incoming.savedAtMillis);
        List<MediaItem> mergedMedia;
        if (!incoming.media.isEmpty() && incoming.media.size() >= existing.media.size()) {
            mergedMedia = incoming.media;
        } else if (!existing.media.isEmpty()) {
            mergedMedia = existing.media;
        } else {
            mergedMedia = incoming.media;
        }
        String photoUrl = !mergedMedia.isEmpty()
                ? mergedMedia.get(0).url
                : (incoming.photoUrl != null ? incoming.photoUrl : existing.photoUrl);
        return new SavedPost(
                incoming.id,
                text,
                authorName,
                authorUsername,
                authorAvatarUrl,
                postedAt,
                savedAt,
                photoUrl,
                mergedMedia
        );
    }

    private static SavedPost placeholderPost(String id) {
        return new SavedPost(id, "", null, null, null, 0L, null);
    }

    private void pruneOrphanedPosts() {
        Set<String> referenced = new HashSet<>();
        for (BookmarkFolder folder : folders) {
            referenced.addAll(folder.postIds);
        }
        posts.keySet().retainAll(referenced);
    }

    private void rebuildPostFoldersIndex() {
        postFoldersIndex.clear();
        for (BookmarkFolder folder : folders) {
            for (String postId : folder.postIds) {
                List<BookmarkFolder> list = postFoldersIndex.get(postId);
                if (list == null) {
                    list = new ArrayList<>(2);
                    postFoldersIndex.put(postId, list);
                }
                list.add(folder);
            }
        }
    }

    private void ensureLoaded(@Nullable Context context) {
        if (database != null || context == null) return;
        if (SystemClock.uptimeMillis() < retryLoadAtUptimeMs) return;
        Context appContext = context.getApplicationContext();
        BookmarkFolderDatabase opened =
                new BookmarkFolderDatabase(appContext != null ? appContext : context);
        try {
            SQLiteDatabase db = opened.getWritableDatabase();
            opened.vacuumIfNeeded(db);
            Library library = BookmarkFolderDatabase.readLibrary(db);
            folders.clear();
            folders.addAll(library.folders);
            posts.clear();
            posts.putAll(library.posts);
            rebuildPostFoldersIndex();
            database = opened;
        } catch (Exception exception) {
            opened.close();
            // One screen render reads the store many times; don't repeat a failing load for each.
            retryLoadAtUptimeMs = SystemClock.uptimeMillis() + LOAD_RETRY_DELAY_MS;
            NewXLogger.printException(() -> "Failed to open bookmark folders database", exception);
        }
    }

    /** Commits a change already made in memory, or drops the memory copy so it is read again. */
    private boolean save(Change change) {
        try {
            if (database == null) throw new IllegalStateException("Bookmark folders are not loaded");
            SQLiteDatabase db = database.getWritableDatabase();
            db.beginTransaction();
            try {
                change.apply(db);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            return true;
        } catch (Exception exception) {
            NewXLogger.printException(() -> "Failed to save bookmark folders", exception);
            if (database != null) database.close();
            database = null;
            folders.clear();
            posts.clear();
            postFoldersIndex.clear();
            return false;
        }
    }

    static Library parseLibrary(JSONObject root) {
        Library library = new Library();
        JSONObject postsObj = root.optJSONObject("posts");
        if (postsObj != null) {
            Iterator<String> keys = postsObj.keys();
            while (keys.hasNext()) {
                String id = keys.next();
                JSONObject obj = postsObj.optJSONObject(id);
                if (obj == null) continue;
                SavedPost parsed = parsePost(id, obj);
                if (parsed != null) library.posts.put(id, parsed);
            }
        }

        JSONArray foldersArr = root.optJSONArray("folders");
        if (foldersArr != null) {
            Set<String> folderIds = new HashSet<>();
            for (int i = 0; i < foldersArr.length(); i++) {
                JSONObject obj = foldersArr.optJSONObject(i);
                if (obj == null) continue;
                String id = trimToNull(obj.optString("id", ""));
                String name = trimToNull(obj.optString("name", ""));
                if (id == null || name == null) continue;
                if (!folderIds.add(id)) id = UUID.randomUUID().toString();
                long createdAt = obj.optLong("createdAtMillis", 0L);
                List<String> postIds = readDistinctStrings(obj.optJSONArray("postIds"));
                library.folders.add(new BookmarkFolder(id, name, createdAt, postIds));
            }
        }
        return library;
    }

    @Nullable
    private static SavedPost parsePost(String id, JSONObject obj) {
        if (isBlank(id)) return null;
        String text = obj.optString("text", "");
        String authorName = trimToNull(obj.optString("authorName", ""));
        String authorUsername = trimToNull(obj.optString("authorUsername", ""));
        String authorAvatarUrl = trimToNull(obj.optString("authorAvatarUrl", ""));
        long postedAtRaw = obj.optLong("postedAtMillis", 0L);
        Long postedAt = postedAtRaw > 0L ? postedAtRaw : null;
        long savedAt = obj.optLong("savedAtMillis", 0L);
        String photoUrl = trimToNull(obj.optString("photoUrl", ""));
        List<MediaItem> media = readMediaItems(obj.optJSONArray("media"));
        return new SavedPost(
                id,
                text,
                authorName,
                authorUsername,
                authorAvatarUrl,
                postedAt,
                savedAt,
                photoUrl,
                media
        );
    }

    static JSONArray writeMediaItems(List<MediaItem> media) throws JSONException {
        JSONArray array = new JSONArray();
        for (MediaItem item : media) {
            array.put(new JSONObject()
                    .put("url", item.url)
                    .put("kind", item.kind));
        }
        return array;
    }

    static List<MediaItem> readMediaItems(@Nullable JSONArray array) {
        if (array == null || array.length() == 0) return Collections.emptyList();
        List<MediaItem> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.optJSONObject(i);
            if (obj == null) continue;
            String url = trimToNull(obj.optString("url", ""));
            if (url == null || !seen.add(url)) continue;
            String kind = obj.optString("kind", MediaItem.KIND_PHOTO);
            result.add(new MediaItem(url, kind));
            if (result.size() == 4) break;
        }
        return result;
    }

    private static List<String> readDistinctStrings(@Nullable JSONArray array) {
        if (array == null) return Collections.emptyList();
        Set<String> unique = new LinkedHashSet<>();
        for (int i = 0; i < array.length(); i++) {
            String value = array.optString(i, "");
            if (!isBlank(value)) unique.add(value);
        }
        return new ArrayList<>(unique);
    }

    @Nullable
    private static String trimToNull(@Nullable String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.trim().isEmpty();
    }
}
