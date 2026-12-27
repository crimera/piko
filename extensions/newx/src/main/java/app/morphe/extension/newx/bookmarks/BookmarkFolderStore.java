package app.morphe.extension.newx.bookmarks;

import android.content.Context;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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
 * Local JSON store for client-side bookmark folders and lightweight post snapshots.
 * Uses the same v1 JSON schema as Reseam bookmark folders so backups remain portable.
 */
public final class BookmarkFolderStore {
    private static final String FILE_NAME = "piko_newx_bookmark_folders.json";
    private static final int VERSION = 1;
    private static final BookmarkFolderStore SHARED = new BookmarkFolderStore(null);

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
        @Nullable private final String nativePostJson;

        public SavedPost(
                String id,
                String text,
                @Nullable String authorName,
                @Nullable String authorUsername,
                @Nullable Long postedAtMillis,
                long savedAtMillis,
                @Nullable String photoUrl
        ) {
            this(id, text, authorName, authorUsername, null, postedAtMillis, savedAtMillis, photoUrl, null, null);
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
            this(id, text, authorName, authorUsername, authorAvatarUrl, postedAtMillis, savedAtMillis, photoUrl, media, null);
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
                @Nullable List<MediaItem> media,
                @Nullable String nativePostJson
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
            this.nativePostJson = trimToNull(nativePostJson);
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

        @Nullable
        public String getNativePostJson() {
            return nativePostJson;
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

    @Nullable
    private final File explicitStoreFile;
    private final Object lock = new Object();
    private boolean loaded = false;
    private final List<BookmarkFolder> folders = new ArrayList<>();
    private final LinkedHashMap<String, SavedPost> posts = new LinkedHashMap<>();
    private final Map<String, List<BookmarkFolder>> postFoldersIndex = new LinkedHashMap<>();

    BookmarkFolderStore(@Nullable File explicitStoreFile) {
        this.explicitStoreFile = explicitStoreFile;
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
            persist(context);
            return folder;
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
            persist(context);
            return true;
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
            persist(context);
            return true;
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
            persist(context);
            return true;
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
            persist(context);
            return true;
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
            persist(context);
            return true;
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
            persist(context);
            return true;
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
            SavedPost existing = posts.get(post.id);
            posts.put(post.id, mergeSnapshot(existing, post));
            boolean alreadyInFolder = folder.postIds.contains(post.id);
            if (!alreadyInFolder) {
                List<String> updatedIds = new ArrayList<>(folder.postIds.size() + 1);
                updatedIds.add(post.id);
                updatedIds.addAll(folder.postIds);
                folders.set(index, folder.withPostIds(updatedIds));
                rebuildPostFoldersIndex();
            }
            persist(context);
            return !alreadyInFolder;
        }
    }

    public boolean refreshSnapshotIfPresent(@Nullable Context context, SavedPost post) {
        synchronized (lock) {
            ensureLoaded(context);
            SavedPost existing = posts.get(post.id);
            if (existing == null) return false;
            posts.put(post.id, mergeSnapshot(existing, post));
            persist(context);
            return true;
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
            persist(context);
            return true;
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

    /**
     * Serializes the library for backup. X's native post payload is left out: it makes up most of
     * the data and only serves as a shortcut into X's media viewer, which has fallbacks without it.
     */
    public String exportJson(@Nullable Context context) {
        synchronized (lock) {
            ensureLoaded(context);
            try {
                return toJson(false).toString();
            } catch (Exception exception) {
                NewXLogger.printException(() -> "Failed to serialize bookmark folders JSON", exception);
                return "{}";
            }
        }
    }

    @Nullable
    public ImportSummary importJson(@Nullable Context context, @Nullable String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        synchronized (lock) {
            ensureLoaded(context);
            JSONObject root;
            try {
                root = new JSONObject(raw.trim());
            } catch (Exception ignored) {
                return null;
            }
            JSONArray incomingFolders = root.optJSONArray("folders");
            if (incomingFolders == null) return null;
            JSONObject incomingPosts = root.optJSONObject("posts");

            int postsAdded = 0;
            if (incomingPosts != null) {
                Iterator<String> keys = incomingPosts.keys();
                while (keys.hasNext()) {
                    String id = keys.next();
                    JSONObject obj = incomingPosts.optJSONObject(id);
                    if (obj == null) continue;
                    SavedPost parsed = parsePost(id, obj);
                    if (parsed == null) continue;
                    if (!posts.containsKey(id)) postsAdded++;
                    posts.put(id, mergeSnapshot(posts.get(id), parsed));
                }
            }

            int foldersAdded = 0;
            for (int i = 0; i < incomingFolders.length(); i++) {
                JSONObject obj = incomingFolders.optJSONObject(i);
                if (obj == null) continue;
                String name = trimToNull(obj.optString("name", ""));
                if (name == null) continue;
                String id = trimToNull(obj.optString("id", ""));
                if (id == null) id = UUID.randomUUID().toString();
                long createdAt = obj.optLong("createdAtMillis", System.currentTimeMillis());
                List<String> postIds = readDistinctStrings(obj.optJSONArray("postIds"));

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
            persist(context);
            return new ImportSummary(foldersAdded, postsAdded);
        }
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
        String nativePostJson = trimToNull(incoming.nativePostJson) != null
                ? incoming.nativePostJson
                : existing.nativePostJson;
        return new SavedPost(
                incoming.id,
                text,
                authorName,
                authorUsername,
                authorAvatarUrl,
                postedAt,
                savedAt,
                photoUrl,
                mergedMedia,
                nativePostJson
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
        if (loaded) return;
        loaded = true;
        File file = storeFile(context);
        if (file == null || !file.exists()) return;
        try {
            JSONObject root = new JSONObject(readUtf8(file));
            folders.clear();
            posts.clear();
            postFoldersIndex.clear();

            JSONObject postsObj = root.optJSONObject("posts");
            if (postsObj != null) {
                Iterator<String> keys = postsObj.keys();
                while (keys.hasNext()) {
                    String id = keys.next();
                    JSONObject obj = postsObj.optJSONObject(id);
                    if (obj == null) continue;
                    SavedPost parsed = parsePost(id, obj);
                    if (parsed != null) posts.put(id, parsed);
                }
            }

            JSONArray foldersArr = root.optJSONArray("folders");
            if (foldersArr != null) {
                for (int i = 0; i < foldersArr.length(); i++) {
                    JSONObject obj = foldersArr.optJSONObject(i);
                    if (obj == null) continue;
                    String id = trimToNull(obj.optString("id", ""));
                    String name = trimToNull(obj.optString("name", ""));
                    if (id == null || name == null) continue;
                    long createdAt = obj.optLong("createdAtMillis", 0L);
                    List<String> postIds = readDistinctStrings(obj.optJSONArray("postIds"));
                    folders.add(new BookmarkFolder(id, name, createdAt, postIds));
                }
            }
            rebuildPostFoldersIndex();
        } catch (Exception exception) {
            NewXLogger.printException(() -> "Failed to read bookmark folders store", exception);
        }
    }

    private void persist(@Nullable Context context) {
        File file = storeFile(context);
        if (file == null) return;
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            File tmp = new File(parent, file.getName() + ".tmp");
            String serialized = toJson(true).toString();
            writeUtf8(tmp, serialized);
            if (!tmp.renameTo(file)) {
                writeUtf8(file, serialized);
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        } catch (Exception exception) {
            NewXLogger.printException(() -> "Failed to write bookmark folders store", exception);
        }
    }

    private JSONObject toJson(boolean includeNativePosts) throws Exception {
        JSONArray foldersArray = new JSONArray();
        for (BookmarkFolder folder : folders) {
            JSONArray ids = new JSONArray();
            for (String postId : folder.postIds) {
                ids.put(postId);
            }
            foldersArray.put(new JSONObject()
                    .put("id", folder.id)
                    .put("name", folder.name)
                    .put("createdAtMillis", folder.createdAtMillis)
                    .put("postIds", ids));
        }
        JSONObject postsObject = new JSONObject();
        for (Map.Entry<String, SavedPost> entry : posts.entrySet()) {
            SavedPost post = entry.getValue();
            JSONObject obj = new JSONObject()
                    .put("text", post.text)
                    .put("savedAtMillis", post.savedAtMillis);
            if (post.authorName != null) obj.put("authorName", post.authorName);
            if (post.authorUsername != null) obj.put("authorUsername", post.authorUsername);
            if (post.authorAvatarUrl != null) obj.put("authorAvatarUrl", post.authorAvatarUrl);
            if (post.postedAtMillis != null) obj.put("postedAtMillis", post.postedAtMillis);
            if (post.photoUrl != null) obj.put("photoUrl", post.photoUrl);
            if (!post.media.isEmpty()) {
                JSONArray mediaArray = new JSONArray();
                for (MediaItem item : post.media) {
                    mediaArray.put(new JSONObject()
                            .put("url", item.url)
                            .put("kind", item.kind));
                }
                obj.put("media", mediaArray);
            }
            if (includeNativePosts && post.nativePostJson != null) obj.put("nativePostJson", post.nativePostJson);
            postsObject.put(entry.getKey(), obj);
        }
        return new JSONObject()
                .put("version", VERSION)
                .put("folders", foldersArray)
                .put("posts", postsObject);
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
        String nativePostJson = trimToNull(obj.optString("nativePostJson", ""));
        return new SavedPost(
                id,
                text,
                authorName,
                authorUsername,
                authorAvatarUrl,
                postedAt,
                savedAt,
                photoUrl,
                media,
                nativePostJson
        );
    }

    private static List<MediaItem> readMediaItems(@Nullable JSONArray array) {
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
    private File storeFile(@Nullable Context context) {
        if (explicitStoreFile != null) return explicitStoreFile;
        if (context == null) return null;
        Context appContext = context.getApplicationContext();
        return new File((appContext != null ? appContext : context).getFilesDir(), FILE_NAME);
    }

    private static String readUtf8(File file) throws IOException {
        try (FileInputStream input = new FileInputStream(file);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void writeUtf8(File file, String text) throws IOException {
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(text.getBytes(StandardCharsets.UTF_8));
            output.flush();
        }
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
