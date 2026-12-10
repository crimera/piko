/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.dm;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOverlay;

import com.instagram.common.session.UserSession;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import static app.morphe.extension.instagram.utils.IgStr.str;

import app.morphe.extension.crimera.PikoUtils;
import app.morphe.extension.crimera.sheet.MediaThumbnailLoader;
import app.morphe.extension.instagram.db.PikoMessageDb;
import app.morphe.extension.instagram.entity.DirectItem;
import app.morphe.extension.instagram.entity.UserData;
import app.morphe.extension.instagram.settings.ActivityHook;
import app.morphe.extension.instagram.utils.MediaUrls;
import app.morphe.extension.instagram.utils.Pref;

/** Runtime hooks for "Save deleted messages". Fields are resolved at patch time. */
@SuppressWarnings("unused")
public class SavedMessagesHook {

    static final String NOTIFICATION_CHANNEL_ID = "piko_deleted_messages";

    private static volatile String sMyUserId;
    private static volatile java.lang.ref.WeakReference<UserSession> sLastSession =
            new java.lang.ref.WeakReference<>(null);
    private static android.os.HandlerThread sWorkerThread;
    private static android.os.Handler sWorker;
    private static final java.util.concurrent.ExecutorService sMetaExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "piko-dm-meta");
                t.setDaemon(true);
                return t;
            });
    private static final Set<String> DELETED_CHAT_IDS = Collections.synchronizedSet(new HashSet<>());
    private static final Object DELETED_IDS_LOCK = new Object();
    private static final Map<String, Long> KEPT_IN_CHAT_AT = new ConcurrentHashMap<>();
    private static final Map<String, Long> BYPASS_LOCAL_DELETE_UNTIL = new ConcurrentHashMap<>();
    private static volatile boolean sDeletedIdsPreloaded = false;
    private static final Map<View, DeletedTagDrawable> ACTIVE_BADGE_OVERLAYS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View, Integer> BASE_COMPOSE_PAD_START =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Class<?>, ComposeHolderMeta> COMPOSE_META_CACHE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, java.util.List<Field>> HOLDER_VIEW_FIELDS_CACHE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, BulkSelectMeta> BULK_SELECT_META_CACHE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Field> MODEL_ID_FIELD_CACHE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, java.util.List<Field>> STRING_FIELDS_CACHE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, java.util.List<Field>> NESTED_OBJ_FIELDS_CACHE = new ConcurrentHashMap<>();
    private static final Map<Object, UserSession> ITEM_SESSIONS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Set<String> LOGGED_BIND_MISS_CLASSES = Collections.synchronizedSet(new HashSet<>());

    private static final int MAX_RECENT_CACHE = 250;
    private static final Map<String, CachedMessage> RECENT_CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, CachedMessage>(MAX_RECENT_CACHE, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CachedMessage> eldest) {
                    return size() > MAX_RECENT_CACHE;
                }
            });

    private static final class CachedMessage {
        final String content;
        final String mediaUrl;
        final String messageType;
        final boolean deleted;

        CachedMessage(String content, String mediaUrl, String messageType, boolean deleted) {
            this.content = content;
            this.mediaUrl = mediaUrl;
            this.messageType = messageType;
            this.deleted = deleted;
        }
    }

    private static final class CapturedContent {
        final String text;
        final String mediaUrl;
        final String thumbUrl;

        CapturedContent(String text, String mediaUrl, String thumbUrl) {
            this.text = text;
            this.mediaUrl = mediaUrl;
            this.thumbUrl = thumbUrl;
        }
    }

    private static CapturedContent captureContentForSave(DirectItem directItem, String type) {
        String text = directItem.getText();
        String badge = resolveDeletedBadge();
        if (text != null && text.startsWith(badge)) {
            String stripped = text.substring(badge.length()).trim();
            text = stripped.isEmpty() ? null : stripped;
        }
        String mediaUrl = null;
        String thumbUrl = null;
        if (!"text".equals(type)) {
            DirectItem.MediaCapture capture = directItem.getMediaCapture();
            if (capture == null && type != null) {
                capture = directItem.xmaCapture(!type.startsWith("xma") && !"link".equals(type));
            }
            if (capture != null) {
                mediaUrl = capture.mediaUrl;
                thumbUrl = capture.thumbUrl;
            }
        } else if (isBlank(text)) {
            DirectItem.MediaCapture capture = directItem.getMediaCapture();
            if (capture == null) capture = directItem.xmaCapture(false);
            if (capture != null) {
                mediaUrl = capture.mediaUrl;
                thumbUrl = capture.thumbUrl;
            }
        }
        if (mediaUrl == null && text != null && text.startsWith("http")
                && !text.contains(" ") && !text.contains("\n") && !"text".equals(type)) {
            mediaUrl = text;
            text = null;
        }
        return new CapturedContent(text, mediaUrl, thumbUrl);
    }

    private static void rememberRecent(String serverId, String clientContext,
                                       String content, String mediaUrl, String type) {
        rememberRecent(serverId, clientContext, content, mediaUrl, type, false);
    }

    private static void rememberRecent(String serverId, String clientContext,
                                       String content, String mediaUrl, String type, boolean deleted) {
        if (isBlank(content) && isBlank(mediaUrl) && !deleted) return;
        CachedMessage existing = findRecent(serverId, clientContext);
        String finalContent = !isBlank(content) ? content : (existing != null ? existing.content : null);
        String finalMedia = !isBlank(mediaUrl) ? mediaUrl : (existing != null ? existing.mediaUrl : null);
        String finalType = !isBlank(type) ? type : (existing != null ? existing.messageType : null);
        CachedMessage entry = new CachedMessage(finalContent, finalMedia, finalType,
                deleted || (existing != null && existing.deleted));
        if (!isBlank(serverId)) RECENT_CACHE.put("s:" + serverId.trim(), entry);
        if (!isBlank(clientContext)) RECENT_CACHE.put("c:" + clientContext.trim(), entry);
    }

    private static CachedMessage findRecent(String serverId, String clientContext) {
        CachedMessage found = !isBlank(serverId) ? RECENT_CACHE.get("s:" + serverId.trim()) : null;
        if (found == null && !isBlank(clientContext)) {
            found = RECENT_CACHE.get("c:" + clientContext.trim());
        }
        return found;
    }

    private static void piko(String message) {
        android.util.Log.e("piko", message);
    }

    private static void pikoDm(String message) {
        android.util.Log.i("piko-dm", message);
    }

    public static void openDeletedMessages(Context context) {
        try {
            if (context == null) context = PikoUtils.getContext();
            if (context == null) return;
            ActivityHook.startDeletedMessagesActivity(context);
        } catch (Exception e) {
            piko("SavedMessagesHook.openDeletedMessages: " + e);
        }
    }

    private static String threadIdFieldName() {
        return "threadIdField";
    }

    private static String threadTitleFieldName() {
        return "threadTitleField";
    }

    private static String threadIsGroupFieldName() {
        return "threadIsGroupField";
    }

    private static String threadImageFieldName() {
        return "threadImageField";
    }

    private static String threadStoreSessionFieldName() {
        return "threadStoreSessionField";
    }

    private static String threadLookupItemMethodName() {
        return "threadLookupItemMethod";
    }

    private static String threadEventSpec() {
        return "threadEventSpec";
    }

    /** Captures an active UserSession early (e.g. DirectThreadStoreImpl.<init>) and preloads deleted IDs. */
    public static void noteSession(final UserSession userSession) {
        if (userSession == null) return;
        try {
            sLastSession = new java.lang.ref.WeakReference<>(userSession);
            String uid = userSession.getUserId();
            if (!isBlank(uid)) rememberMyUserId(uid);
        } catch (Throwable ignored) {
        }
        ensureDeletedIdsPreloaded();
    }

    private static void ensureDeletedIdsPreloaded() {
        if (sDeletedIdsPreloaded) return;
        synchronized (DELETED_IDS_LOCK) {
            if (sDeletedIdsPreloaded) return;
            try {
                Context ctx = PikoUtils.getContext();
                if (ctx != null) {
                    Set<String> dbIds = PikoMessageDb.getInstance(ctx).getDeletedMessageIds();
                    if (dbIds != null && !dbIds.isEmpty()) {
                        DELETED_CHAT_IDS.addAll(dbIds);
                    }
                    sDeletedIdsPreloaded = true;
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static String scopedKey(String viewerId, String id) {
        String cleanId = id.trim();
        return isBlank(viewerId) ? cleanId : viewerId.trim() + ":" + cleanId;
    }

    static void markDeletedChatIds(String serverId, String clientContext) {
        if (!isBlank(serverId)) DELETED_CHAT_IDS.add(serverId.trim());
        if (!isBlank(clientContext)) DELETED_CHAT_IDS.add(clientContext.trim());
    }

    static void markDeletedAndKeptIfNew(String serverId, String clientContext) {
        markDeletedAndKeptIfNew(null, serverId, clientContext);
    }

    /**
     * Marks message IDs as deleted-and-kept in chat while recording a fresh kept timestamp if the ID
     * wasn't already loaded from earlier sessions, so immediate MQTT/H7Q follow-ups don't get
     * mistaken for a user "Delete for you" action.
     */
    static void markDeletedAndKeptIfNew(String viewerId, String serverId, String clientContext) {
        if (isBypassLocalDelete(viewerId, serverId, clientContext)) return;
        long now = System.currentTimeMillis();
        if (!isBlank(serverId)) {
            String clean = serverId.trim();
            String k = scopedKey(viewerId, clean);
            if (!DELETED_CHAT_IDS.contains(clean) || !KEPT_IN_CHAT_AT.containsKey(k)) {
                KEPT_IN_CHAT_AT.put(k, now);
            }
            DELETED_CHAT_IDS.add(clean);
        }
        if (!isBlank(clientContext)) {
            String clean = clientContext.trim();
            String k = scopedKey(viewerId, clean);
            if (!DELETED_CHAT_IDS.contains(clean) || !KEPT_IN_CHAT_AT.containsKey(k)) {
                KEPT_IN_CHAT_AT.put(k, now);
            }
            DELETED_CHAT_IDS.add(clean);
        }
    }

    static void markKeptInChatNow(String serverId, String clientContext) {
        markKeptInChatNow(null, serverId, clientContext);
    }

    static void markKeptInChatNow(String viewerId, String serverId, String clientContext) {
        long now = System.currentTimeMillis();
        if (!isBlank(serverId)) KEPT_IN_CHAT_AT.put(scopedKey(viewerId, serverId), now);
        if (!isBlank(clientContext)) KEPT_IN_CHAT_AT.put(scopedKey(viewerId, clientContext), now);
    }

    static void markBypassLocalDelete(String serverId, String clientContext) {
        markBypassLocalDelete(null, serverId, clientContext);
    }

    static void markBypassLocalDelete(String viewerId, String serverId, String clientContext) {
        long until = System.currentTimeMillis() + 15_000L;
        if (!isBlank(serverId)) {
            String clean = serverId.trim();
            String k = scopedKey(viewerId, clean);
            BYPASS_LOCAL_DELETE_UNTIL.put(k, until);
            KEPT_IN_CHAT_AT.remove(k);
            if (isBlank(viewerId)) {
                DELETED_CHAT_IDS.remove(clean);
                KEPT_IN_CHAT_AT.remove(clean);
            }
        }
        if (!isBlank(clientContext)) {
            String clean = clientContext.trim();
            String k = scopedKey(viewerId, clean);
            BYPASS_LOCAL_DELETE_UNTIL.put(k, until);
            KEPT_IN_CHAT_AT.remove(k);
            if (isBlank(viewerId)) {
                DELETED_CHAT_IDS.remove(clean);
                KEPT_IN_CHAT_AT.remove(clean);
            }
        }
    }

    private static boolean isBypassLocalDelete(String viewerId, String serverId, String clientContext) {
        long now = System.currentTimeMillis();
        for (String raw : new String[]{serverId, clientContext}) {
            if (isBlank(raw)) continue;
            String k = scopedKey(viewerId, raw);
            Long until = BYPASS_LOCAL_DELETE_UNTIL.get(k);
            if (until != null && now < until) return true;
        }
        return false;
    }

    /**
     * Distinguishes a user-initiated "Delete for you" in the chat UI (or removing an already-kept
     * deleted message) from a remote sender unsend so users can always delete messages locally.
     */
    static boolean shouldAllowLocalDelete(String serverId, String clientContext, boolean checkUiStack) {
        return shouldAllowLocalDelete(null, serverId, clientContext, checkUiStack);
    }

    static boolean shouldAllowLocalDelete(String viewerId, String serverId, String clientContext, boolean checkUiStack) {
        if (isBypassLocalDelete(viewerId, serverId, clientContext)) return true;
        long now = System.currentTimeMillis();
        for (String raw : new String[]{serverId, clientContext}) {
            if (isBlank(raw)) continue;
            String id = raw.trim();
            Long keptAt = KEPT_IN_CHAT_AT.get(scopedKey(viewerId, id));
            if (keptAt == null && !isBlank(viewerId)) {
                keptAt = KEPT_IN_CHAT_AT.get(id);
            }
            if (keptAt != null && now - keptAt > 1500L) return true;
            if (keptAt == null && DELETED_CHAT_IDS.contains(id)) return true;
        }
        return checkUiStack && isLocalUiDeleteInvocation();
    }

    private static boolean isLocalUiDeleteInvocation() {
        try {
            if (!android.os.Looper.getMainLooper().isCurrentThread()) return false;
            StackTraceElement[] trace = Thread.currentThread().getStackTrace();
            boolean sawClickOrDialog = false;
            for (int i = 0; i < Math.min(trace.length, 48); i++) {
                String cls = trace[i].getClassName().toLowerCase(java.util.Locale.ROOT);
                String m = trace[i].getMethodName().toLowerCase(java.util.Locale.ROOT);
                if (cls.contains("mqtt") || cls.contains("iris") || cls.contains("realtime")
                        || cls.contains("delta") || m.contains("postprocess")) {
                    return false;
                }
                if (m.contains("onclick") || m.contains("performclick")
                        || cls.contains("dialog") || cls.contains("bottomsheet")
                        || cls.contains("actionsheet") || cls.contains("menuitem")
                        || cls.contains("clicklistener")) {
                    sawClickOrDialog = true;
                }
            }
            return sawClickOrDialog;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isDeletedItemId(String itemId) {
        if (isBlank(itemId)) return false;
        String clean = itemId.trim();
        if (DELETED_CHAT_IDS.contains(clean)) return true;
        CachedMessage recent = findRecent(clean, clean);
        return recent != null && recent.deleted;
    }

    private static String composeRowSpec() {
        return "composeRowSpec";
    }

    private static String legacyModelIdFieldName() {
        return "legacyModelIdField";
    }

    private static Field findField(Class<?> cls, String name) {
        if (cls == null || name == null || name.isEmpty() || name.startsWith("thread")) return null;
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            }
        }
        return null;
    }

    /** Unwraps LX/03f7 -> ImageInfoImpl -> ImageUrl/ExtendedImageUrl candidates into an HTTP(S) URL. */
    private static String extractThreadAvatarUrl(Object threadObj) {
        try {
            Field imgField = findField(threadObj.getClass(), threadImageFieldName());
            if (imgField == null) return null;
            Object holder = imgField.get(threadObj);
            if (holder == null) return null;
            String direct = scanImageCandidates(holder, 0, new java.util.IdentityHashMap<>());
            return (direct != null && direct.startsWith("http")) ? direct : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String scanImageCandidates(Object node, int depth, java.util.IdentityHashMap<Object, Boolean> seen) {
        if (node == null || depth > 3 || seen.containsKey(node)) return null;
        seen.put(node, Boolean.TRUE);
        if (node instanceof String) {
            String s = (String) node;
            return s.startsWith("http") ? s : null;
        }
        if (node instanceof com.instagram.model.mediasize.ExtendedImageUrl
                || com.instagram.common.typedurl.ImageUrl.class.isAssignableFrom(node.getClass())) {
            String u = UserData.extractImageUrl(node);
            if (u != null && u.startsWith("http")) return u;
        }
        if (node instanceof java.util.Collection) {
            for (Object item : (java.util.Collection<?>) node) {
                String u = scanImageCandidates(item, depth + 1, seen);
                if (u != null && u.startsWith("http")) return u;
            }
            return null;
        }
        if (depth >= 3) return null;
        for (Class<?> c = node.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(node);
                    if (v == null) continue;
                    if (v instanceof java.util.Collection) {
                        String u = scanImageCandidates(v, depth + 1, seen);
                        if (u != null && u.startsWith("http")) return u;
                    } else if (v instanceof com.instagram.model.mediasize.ExtendedImageUrl
                            || com.instagram.common.typedurl.ImageUrl.class.isAssignableFrom(v.getClass())
                            || v.getClass().getName().startsWith("com.instagram.model.mediasize.")
                            || v.getClass().getName().startsWith("X.")) {
                        String u = scanImageCandidates(v, depth + 1, seen);
                        if (u != null && u.startsWith("http")) return u;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    public static void noteThreadInfo(Object threadObj) {
        if (threadObj == null || !Pref.saveDeletedMessages()) return;
        try {
            Class<?> cls = threadObj.getClass();
            Field idField = findField(cls, threadIdFieldName());
            if (idField == null) return;
            Object rawId = idField.get(threadObj);
            if (!(rawId instanceof String) || ((String) rawId).isEmpty()) return;
            final String threadId = (String) rawId;

            String title = null;
            Field titleField = findField(cls, threadTitleFieldName());
            if (titleField != null) {
                Object rawTitle = titleField.get(threadObj);
                if (rawTitle instanceof String) title = (String) rawTitle;
            }

            boolean isGroup = false;
            Field groupField = findField(cls, threadIsGroupFieldName());
            if (groupField != null) {
                Object rawGroup = groupField.get(threadObj);
                if (rawGroup instanceof Boolean) isGroup = (Boolean) rawGroup;
            }

            final String threadAvatarUrl = extractThreadAvatarUrl(threadObj);
            if (isBlank(title) && !isGroup && isBlank(threadAvatarUrl)) return;
            final String finalTitle = title;
            final boolean finalIsGroup = isGroup;
            getWorker().post(() -> {
                try {
                    PikoMessageDb.getInstance(PikoUtils.getContext())
                            .saveThreadInfo(threadId, finalTitle, finalIsGroup, threadAvatarUrl);
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable ignored) {
        }
    }

    public static void noteThreadUser(Object user) {
        if (user == null || !Pref.saveDeletedMessages()) return;
        getWorker().post(() -> {
            try {
                UserData data = new UserData(user);
                String id = data.getUserId();
                if (id == null || !id.matches("\\d{6,14}")) return;
                String name = data.getUsername();
                if (name == null || name.isEmpty()) return;
                String fullName = null;
                String avatarUrl = null;
                try {
                    fullName = data.getFullName();
                } catch (Throwable ignored) {
                }
                try {
                    avatarUrl = data.getBestProfilePictureUrl();
                } catch (Throwable ignored) {
                }
                PikoMessageDb.getInstance(PikoUtils.getContext())
                        .putUser(id, name, fullName, avatarUrl);
            } catch (Throwable ignored) {
            }
        });
    }

    private static String myUserId() {
        if (sMyUserId == null) {
            try {
                Context context = PikoUtils.getContext();
                if (context != null) {
                    String value = context.getSharedPreferences("piko_dm", Context.MODE_PRIVATE)
                            .getString("my_user_id", null);
                    if (value != null && !value.isEmpty()) sMyUserId = value;
                }
            } catch (Exception ignored) {
            }
        }
        return sMyUserId;
    }

    private static void rememberMyUserId(String id) {
        if (id == null || id.isEmpty() || id.equals(sMyUserId)) return;
        sMyUserId = id;
        try {
            Context context = PikoUtils.getContext();
            if (context != null) {
                context.getSharedPreferences("piko_dm", Context.MODE_PRIVATE)
                        .edit().putString("my_user_id", id).apply();
            }
        } catch (Exception ignored) {
        }
    }

    static boolean shouldCaptureReceived(boolean sentByViewer, String senderId, String viewerId) {
        return !sentByViewer && (isBlank(senderId) || !senderId.equals(viewerId));
    }

    static String resolveViewerId(boolean sentByViewer, String senderId,
                                  String sessionViewerId) {
        if (sentByViewer) rememberMyUserId(senderId);
        return !isBlank(sessionViewerId) ? sessionViewerId : myUserId();
    }

    static boolean shouldCaptureStored(String senderId, String viewerId) {
        return senderId == null || viewerId == null || !senderId.equals(viewerId);
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static synchronized android.os.Handler getWorker() {
        if (sWorker == null) {
            sWorkerThread = new android.os.HandlerThread("piko-dm-hook");
            sWorkerThread.start();
            sWorker = new android.os.Handler(sWorkerThread.getLooper());
        }
        return sWorker;
    }

    /** REST thread-history path. */
    public static void onMessageReceived(final Object item) {
        enqueueReceivedItem(item, null, null);
    }

    /** MQTT path. Parameters match A0P's contiguous p0..p2 registers. */
    public static void onMessageReceived(final Object item, final UserSession userSession,
                                         final Object delta) {
        enqueueReceivedItem(item, userSession, delta);
    }

    /** MQTT post-process return hook: captures A0n / XMA media populated during A0O and re-applies in-chat badge. */
    public static void onMessagePostprocessed(final Object item) {
        if (item == null || !Pref.saveDeletedMessages()) return;
        if (!item.getClass().getName().startsWith("X.")) return;
        UserSession tracked = ITEM_SESSIONS.get(item);
        final UserSession session = tracked != null ? tracked : sLastSession.get();
        String sessionUid = null;
        try {
            if (session != null) {
                sessionUid = session.getUserId();
                if (!isBlank(sessionUid)) rememberMyUserId(sessionUid);
            }
        } catch (Throwable ignored) {
        }
        try {
            if (Pref.showDeletedMessagesInChat()) {
                DirectItem directItem = new DirectItem(item);
                if (!directItem.isSentByViewer()) {
                    String serverId = directItem.getItemId();
                    String clientContext = directItem.getClientContext();
                    boolean shouldSync = directItem.isHideInThread();
                    if (!shouldSync) {
                        String curText = directItem.getText();
                        String badge = resolveDeletedBadge();
                        if (!isBlank(curText) && (curText.startsWith(badge) || curText.startsWith("[Deleted]"))) {
                            shouldSync = true;
                        } else {
                            CachedMessage cached = findRecent(serverId, clientContext);
                            if (cached != null && cached.deleted) shouldSync = true;
                        }
                    }
                    if (shouldSync && shouldCaptureReceived(false, directItem.getUserId(), sessionUid)) {
                        applyInChatDeletedSync(sessionUid, directItem, serverId, clientContext);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        final String finalSessionUid = sessionUid;
        getWorker().post(() -> processReceivedItem(item, null, finalSessionUid, session));
    }

    private static void enqueueReceivedItem(final Object item, final UserSession userSession,
                                            final Object delta) {
        boolean enabled = Pref.saveDeletedMessages();
        if (item == null || !enabled) return;
        boolean acceptedClass = item.getClass().getName().startsWith("X.");
        if (!acceptedClass) return;
        String sessionUserId = null;
        try {
            if (userSession != null) {
                sLastSession = new java.lang.ref.WeakReference<>(userSession);
                ITEM_SESSIONS.put(item, userSession);
            }
            sessionUserId = userSession != null ? userSession.getUserId() : null;
            if (!isBlank(sessionUserId)) rememberMyUserId(sessionUserId);
        } catch (Exception ignored) {}
        final String viewerId = sessionUserId;
        try {
            if (Pref.showDeletedMessagesInChat()) {
                DirectItem directItem = new DirectItem(item);
                if (!directItem.isSentByViewer()) {
                    String curText = directItem.getText();
                    boolean hasLegacyBadge = !isBlank(curText)
                            && (curText.startsWith(resolveDeletedBadge()) || curText.startsWith("[Deleted]"));
                    if (directItem.isHideInThread() || hasLegacyBadge) {
                        String senderId = directItem.getUserId();
                        if (shouldCaptureReceived(false, senderId, viewerId)) {
                            applyInChatDeletedSync(viewerId, directItem, directItem.getItemId(), directItem.getClientContext());
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        getWorker().post(() -> processReceivedItem(
                item, resolveThreadIdHint(delta), viewerId, userSession));
    }

    private static void applyInChatDeletedSync(String viewerId, DirectItem directItem, String serverId, String clientContext) {
        CachedMessage cached = findRecent(serverId, clientContext);
        String restoredText = cached != null ? cached.content : null;
        if (isBlank(restoredText)) restoredText = directItem.getText();
        String restoredMedia = cached != null ? cached.mediaUrl : null;
        if (isBlank(restoredText) && isBlank(restoredMedia)) {
            try {
                PikoMessageDb db = PikoMessageDb.getInstance(PikoUtils.getContext());
                String messageId = db.resolveAndMergeMessageId(serverId, clientContext);
                if (messageId != null) {
                    restoredText = db.getStoredContent(messageId);
                    restoredMedia = db.getStoredMediaUrl(messageId);
                }
            } catch (Throwable ignored) {
            }
        }
        markDeletedAndKeptIfNew(viewerId, serverId, clientContext);
        antiRevokeItemClean(viewerId, directItem, restoredText, restoredMedia);
    }

    static String formatInChatDeletedText(String badge, String type, String content, String mediaUrl) {
        String cleanBadge = !isBlank(badge) ? badge.trim() : "[Deleted]";
        if (!isBlank(content)) {
            String trimmed = content.trim();
            if (trimmed.startsWith(cleanBadge)) return trimmed;
            return cleanBadge + "\n" + content;
        }
        if (!isBlank(type) || !isBlank(mediaUrl)) {
            String label = describeTypeSafe(type, mediaUrl);
            if (!isBlank(label) && label.startsWith("[") && label.endsWith("]")
                    && label.toLowerCase(java.util.Locale.ROOT).contains("deleted")) {
                return label;
            }
            if (!isBlank(label)) return cleanBadge + " " + label;
        }
        return cleanBadge;
    }

    private static String describeTypeSafe(String type, String mediaUrl) {
        try {
            String desc = describeMediaType(type, mediaUrl);
            if (!isBlank(desc) && !desc.startsWith("piko_")) return desc;
        } catch (Throwable ignored) {
        }
        return !isBlank(type) ? "[" + type + "]" : "[deleted]";
    }

    static String resolveThreadIdHint(Object delta) {
        if (delta == null) return null;
        try {
            Field field = delta.getClass().getDeclaredField(deltaThreadIdFieldName());
            if (field.getType() != String.class || Modifier.isStatic(field.getModifiers())) return null;
            field.setAccessible(true);
            return (String) field.get(delta);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String deltaThreadIdFieldName() {
        return "deltaThreadIdField";
    }

    private static Object lookupCachedUser(UserSession session, String senderId) {
        // Replaced with Instagram's session-scoped user cache lookup at patch time.
        return null;
    }

    private static String resolveSenderUsername(PikoMessageDb db, String senderId,
                                                String threadId, UserSession session,
                                                String viewerId) {
        String username = db.getUsername(senderId);
        if (username == null) username = db.getThreadUsername(threadId, senderId);
        boolean needsMeta = !isBlank(senderId) && db.needsUserMetadata(senderId);
        if (isBlank(senderId) || session == null) return username;
        if (username == null || needsMeta) {
            try {
                Object cached = lookupCachedUser(session, senderId);
                if (cached != null) {
                    UserData data = new UserData(cached);
                    if (senderId.equals(data.getUserId())) {
                        String resolvedName = data.getUsername();
                        if (!isBlank(resolvedName)) {
                            String fullName = null;
                            String avatarUrl = null;
                            try { fullName = data.getFullName(); } catch (Throwable ignored) {}
                            try { avatarUrl = data.getBestProfilePictureUrl(); } catch (Throwable ignored) {}
                            db.putUser(senderId, resolvedName, fullName, avatarUrl);
                            if (username == null) username = resolvedName;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            if (db.needsUserMetadata(senderId)) {
                final String targetSenderId = senderId;
                final UserSession targetSession = session;
                sMetaExecutor.execute(() -> {
                    try {
                        UserData fetched = UserData.fetchUserById(targetSession, targetSenderId);
                        if (fetched != null && targetSenderId.equals(fetched.getUserId())) {
                            String uname = fetched.getUsername();
                            if (!isBlank(uname)) {
                                String fname = null;
                                String av = null;
                                try { fname = fetched.getFullName(); } catch (Throwable ignored) {}
                                try { av = fetched.getBestProfilePictureUrl(); } catch (Throwable ignored) {}
                                PikoMessageDb.getInstance(PikoUtils.getContext())
                                        .putUser(targetSenderId, uname, fname, av);
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                });
            }
        }
        return username;
    }

    /** Backfills missing or expired sender avatars / full names using Instagram's UserCache or profile fetch. */
    public static void backfillMissingUsersAsync(final Context context,
                                                 final java.util.List<String> senderIds,
                                                 final Runnable onUpdated) {
        refreshUsersAsync(context, senderIds, false, onUpdated);
    }

    /** Refreshes user metadata (and profile photos) for missing, expired, or failed avatar loads. */
    public static void refreshUsersAsync(final Context context,
                                         final java.util.List<String> senderIds,
                                         final boolean forceRefresh,
                                         final Runnable onUpdated) {
        if (context == null || senderIds == null || senderIds.isEmpty()) return;
        final UserSession session = sLastSession.get();
        if (session == null) return;
        final java.util.List<String> idsCopy = new java.util.ArrayList<>(senderIds);
        getWorker().post(() -> {
            boolean anyUpdated = false;
            try {
                PikoMessageDb db = PikoMessageDb.getInstance(context.getApplicationContext());
                for (String senderId : idsCopy) {
                    if (isBlank(senderId)) continue;
                    if (!forceRefresh && !db.needsUserMetadata(senderId)) continue;
                    UserData data = null;
                    try {
                        Object cached = lookupCachedUser(session, senderId);
                        if (cached != null) data = new UserData(cached);
                    } catch (Throwable ignored) {
                    }
                    String avatarUrl = data != null ? data.getBestProfilePictureUrl() : "";
                    if (forceRefresh || isBlank(avatarUrl)
                            || DeletedMessageSupport.isExpiredMediaUrl(avatarUrl)) {
                        UserData fetched = UserData.fetchUserById(session, senderId);
                        if (fetched != null) {
                            String fetchedAvatar = fetched.getBestProfilePictureUrl();
                            if (!isBlank(fetchedAvatar) || data == null) {
                                data = fetched;
                                avatarUrl = fetchedAvatar;
                            }
                        }
                    }
                    if (data != null) {
                        String uname = null;
                        String fname = null;
                        try { uname = data.getUsername(); } catch (Throwable ignored) {}
                        try { fname = data.getFullName(); } catch (Throwable ignored) {}
                        if (!isBlank(uname) && (!isBlank(avatarUrl) || !isBlank(fname))) {
                            db.putUser(senderId, uname, fname, avatarUrl);
                            anyUpdated = true;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            if (anyUpdated && onUpdated != null) {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(onUpdated);
            }
        });
    }

    private static void processReceivedItem(Object item, String threadIdHint,
                                            String sessionViewerId, UserSession session) {
        try {
            DirectItem directItem = new DirectItem(item);
            String senderId = directItem.getUserId();
            boolean sentByViewer = directItem.isSentByViewer();
            if (!shouldCaptureReceived(sentByViewer, senderId, sessionViewerId)) return;
            String viewerId = resolveViewerId(sentByViewer, senderId, sessionViewerId);

            String serverId = directItem.getItemId();
            String clientContext = directItem.getClientContext();
            if (isBlank(serverId) && isBlank(clientContext)) return;

            String threadId = directItem.getThreadId();
            if (isBlank(threadId) && !isBlank(threadIdHint)) threadId = threadIdHint;
            if (threadId == null) threadId = "";

            PikoMessageDb db = PikoMessageDb.getInstance(PikoUtils.getContext());
            String senderUsername = resolveSenderUsername(
                    db, senderId, threadId, session, sessionViewerId);
            String type = directItem.getItemType();
            if (type != null) type = type.trim().toLowerCase(java.util.Locale.ROOT);
            long timestamp = directItem.getTimestampMs();
            boolean hidden = directItem.isHideInThread();

            if ("action_log".equals(type) || "expired_placeholder".equals(type)
                    || "placeholder".equals(type)) {
                if (hidden) {
                    String existingId = db.resolveAndMergeMessageId(serverId, clientContext);
                    if (existingId != null) {
                        pikoDm("processReceivedItem placeholder-hidden merged id=" + existingId);
                        markDeletedAndKeptIfNew(serverId, clientContext);
                        markDeletedAndNotify(db, existingId);
                    }
                }
                return;
            }

            CapturedContent captured = captureContentForSave(directItem, type);
            String text = captured.text;
            String mediaUrl = captured.mediaUrl;
            String thumbUrl = captured.thumbUrl;

            CachedMessage recent = findRecent(serverId, clientContext);
            boolean alreadyMarkedDeleted = recent != null && recent.deleted;

            if (hidden) {
                String messageId = db.upsertMessage(serverId, clientContext, threadId, senderId,
                        senderUsername, text, mediaUrl, thumbUrl, type, timestamp, viewerId);
                if (messageId == null) {
                    messageId = db.resolveAndMergeMessageId(serverId, clientContext);
                }
                if (messageId == null) return;
                markDeletedAndKeptIfNew(sessionViewerId, serverId, clientContext);
                markDeletedAndNotify(db, messageId);
                if (Pref.showDeletedMessagesInChat()) {
                    String storedContent = db.getStoredContent(messageId);
                    String storedMedia = db.getStoredMediaUrl(messageId);
                    String fallback = !isBlank(storedContent) ? storedContent : text;
                    String media = !isBlank(storedMedia) ? storedMedia : mediaUrl;
                    antiRevokeItemClean(sessionViewerId, directItem, fallback, media);
                }
                return;
            }

            if (alreadyMarkedDeleted) {
                if (!isBlank(mediaUrl) || !isBlank(thumbUrl)) {
                    db.upsertMessage(serverId, clientContext, threadId, senderId,
                            senderUsername, text, mediaUrl, thumbUrl, type, timestamp, viewerId);
                    prefetchThumbnail(type, mediaUrl, thumbUrl);
                }
                return;
            }
            if (recent == null) {
                pikoDm("recv upsert srv=" + serverId + " ctx=" + clientContext
                        + " sender=" + senderId + " viewer=" + viewerId + " type=" + type
                        + " media=" + (!isBlank(mediaUrl)) + " thumb=" + (!isBlank(thumbUrl))
                        + " txt=" + (!isBlank(text)));
            }
            rememberRecent(serverId, clientContext, text, mediaUrl, type);
            db.upsertMessage(serverId, clientContext, threadId, senderId,
                    senderUsername, text, mediaUrl, thumbUrl, type, timestamp, viewerId);
            prefetchThumbnail(type, mediaUrl, thumbUrl);
        } catch (Exception e) {
            piko("SavedMessagesHook.processReceivedItem: " + e);
        }
    }

    private static void antiRevokeItemClean(DirectItem directItem, String restoredText, String restoredMedia) {
        antiRevokeItemClean(null, directItem, restoredText, restoredMedia);
    }

    private static void antiRevokeItemClean(String viewerId, DirectItem directItem, String restoredText, String restoredMedia) {
        directItem.setHideInThread(false);
        markDeletedAndKeptIfNew(viewerId, directItem.getItemId(), directItem.getClientContext());
        String current = directItem.getText();
        String badge = resolveDeletedBadge();
        String matchedPrefix = null;
        if (current != null && current.startsWith(badge)) matchedPrefix = badge;
        else if (current != null && current.startsWith("[Deleted]")) matchedPrefix = "[Deleted]";
        if (matchedPrefix != null) {
            String stripped = current.substring(matchedPrefix.length()).trim();
            if (!isBlank(stripped)) {
                directItem.setText(stripped);
            }
            return;
        }
        if (isBlank(current) && !isBlank(restoredText) && isBlank(restoredMedia)) {
            directItem.setText(restoredText);
        }
    }

    private static void antiRevokeItem(DirectItem directItem, String restoredContent) {
        directItem.setHideInThread(false);
        markDeletedAndKeptIfNew(directItem.getItemId(), directItem.getClientContext());
        if (!isBlank(restoredContent)) directItem.setText(restoredContent);
    }

    private static void markDeletedAndNotify(PikoMessageDb db, String messageId) {
        markDeletedAndKeptIfNew(messageId, null);
        if (!db.markDeleted(messageId)) return;
        pikoDm("markDeletedAndNotify id=" + messageId + " srv/type=" + db.getMessageType(messageId));
        String threadId = db.getThreadId(messageId);
        // The notice shows who wrote what, so a hidden chat gets none.
        if (HiddenChats.shouldMuteDeletion(threadId)) return;

        String type = db.getMessageType(messageId);
        String text = db.getStoredContent(messageId);
        String mediaUrl = db.getStoredMediaUrl(messageId);
        String thumbUrl = db.getStoredThumbUrl(messageId);
        prefetchThumbnail(type, mediaUrl, thumbUrl);

        boolean textIsUrl = !isBlank(text) && (text.startsWith("http") || text.startsWith("["));
        String body;
        if (!isBlank(text) && !textIsUrl) {
            body = !isBlank(mediaUrl)
                    ? describeMediaType(type, mediaUrl) + " " + text
                    : text;
        } else {
            body = describeMediaType(type, mediaUrl);
        }
        String who = db.getSenderDisplay(messageId);
        String threadTitle = !isBlank(threadId) ? db.getThreadTitle(threadId) : null;
        if (!isBlank(threadTitle)) {
            String cleanWho = !isBlank(who) ? who : str("piko_someone");
            who = cleanWho + " (" + threadTitle + ")";
        }
        notifyDeletion(who, body, type, threadId);
    }

    private static void prefetchThumbnail(String type, String mediaUrl, String thumbUrl) {
        try {
            Context context = PikoUtils.getContext();
            if (context == null) return;
            prefetchImageCandidate(context, thumbUrl);
            if (!isBlank(mediaUrl) && mediaUrl.startsWith("http") && !mediaUrl.equals(thumbUrl)) {
                if (DeletedMessageSupport.isInstagramPermalink(mediaUrl)) {
                    if (isBlank(thumbUrl)) {
                        DeletedMediaLoader.prefetchPermalinkPreview(context, null, mediaUrl, 512);
                    }
                } else if (!MediaUrls.isVideo(mediaUrl)
                        && !"video".equals(type)
                        && !"voice_media".equals(type)
                        && !"audio".equals(type)) {
                    prefetchImageCandidate(context, mediaUrl);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void prefetchImageCandidate(final Context context, final String url) {
        if (context == null || isBlank(url) || !url.startsWith("http")) return;
        DeletedMediaLoader.prefetchBytesToDisk(context, url);
    }

    private static void notifyDeletion(String sender, String content, String type, String threadId) {
        try {
            Context context = PikoUtils.getContext();
            if (context == null) return;

            android.app.NotificationManager manager =
                    (android.app.NotificationManager) context.getSystemService(
                            Context.NOTIFICATION_SERVICE);
            if (manager == null) return;

            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                android.app.NotificationChannel channel = new android.app.NotificationChannel(
                        NOTIFICATION_CHANNEL_ID, str("piko_deleted_messages_channel"),
                        android.app.NotificationManager.IMPORTANCE_DEFAULT);
                channel.setDescription(str("piko_deleted_messages_channel_desc"));
                manager.createNotificationChannel(channel);
            }

            String who = !isBlank(sender) ? sender : str("piko_someone");
            String body = !isBlank(content)
                    ? content
                    : !isBlank(type) ? "[" + type + "]" : str("piko_media_deleted_generic");

            Intent intent = ActivityHook.createDeletedMessagesIntent(context, threadId);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int pendingIntentFlags = android.app.PendingIntent.FLAG_UPDATE_CURRENT
                    | (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M
                    ? android.app.PendingIntent.FLAG_IMMUTABLE : 0);
            int requestCode = !isBlank(threadId) ? threadId.hashCode() : 0;
            android.app.PendingIntent pendingIntent = android.app.PendingIntent.getActivity(
                    context, requestCode, intent, pendingIntentFlags);

            int icon = context.getApplicationInfo().icon;
            android.app.Notification.Builder builder =
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
                            ? new android.app.Notification.Builder(context, NOTIFICATION_CHANNEL_ID)
                            : new android.app.Notification.Builder(context);
            android.app.Notification notification = builder
                    .setSmallIcon(icon != 0 ? icon : android.R.drawable.ic_dialog_info)
                    .setCategory(android.app.Notification.CATEGORY_MESSAGE)
                    .setContentTitle(String.format(str("piko_deleted_a_message"), who))
                    .setContentText(body)
                    .setStyle(new android.app.Notification.BigTextStyle().bigText(body))
                    .setAutoCancel(true)
                    .setContentIntent(pendingIntent)
                    .build();

            manager.notify((int) (System.currentTimeMillis() & Integer.MAX_VALUE),
                    InboxLock.hideNotification(notification));
        } catch (Exception e) {
            piko("SavedMessagesHook.notifyDeletion: " + e);
        }
    }

    private static String describeMediaType(String type, String url) {
        if (type == null) return str("piko_media_deleted_generic");
        if (("media".equals(type) || "raven_media".equals(type) || "visual_media".equals(type))
                && MediaUrls.isVideo(url)) {
            type = "video";
        }
        String label;
        switch (type) {
            case "media":
            case "visual_media":
            case "image":           label = str("piko_media_photo"); break;
            case "raven_media":     label = str("piko_media_disappearing_photo"); break;
            case "video":           label = str("piko_media_video"); break;
            case "voice_media":
            case "audio":           label = str("piko_media_voice"); break;
            case "animated_media":  label = str("piko_media_gif"); break;
            case "clip":
            case "xma_clip":
            case "reel_share":      label = str("piko_media_reel"); break;
            case "story_share":     label = str("piko_media_story"); break;
            case "xma_media_share":
            case "media_share":     label = str("piko_media_post"); break;
            case "like":            label = str("piko_media_like"); break;
            case "link":            label = str("piko_media_link"); break;
            case "action_log":      label = str("piko_media_activity"); break;
            default:                 label = type; break;
        }
        return String.format(str("piko_media_deleted"), label);
    }

    /**
     * Intercepts DirectThreadStoreImpl live unsend / delete before the message is evicted from the
     * in-memory thread list and SQLite. Always captures the item (including media payloads) before
     * deletion, and returns {@code true} when "Show deleted messages in chat" should keep it visible.
     */
    public static boolean onThreadMessageUnsent(final Object store, final Object threadObj,
                                                final Object threadKey, final String serverId,
                                                final String clientContext) {
        if (!Pref.saveDeletedMessages() || threadObj == null) return false;
        if (isBlank(serverId) && isBlank(clientContext)) return false;

        UserSession session = null;
        String sessionViewerId = null;
        try {
            if (store != null) {
                Field sf = findField(store.getClass(), threadStoreSessionFieldName());
                if (sf != null) {
                    Object raw = sf.get(store);
                    if (raw instanceof UserSession) {
                        session = (UserSession) raw;
                        sLastSession = new java.lang.ref.WeakReference<>(session);
                        String uid = session.getUserId();
                        if (!isBlank(uid)) {
                            sessionViewerId = uid;
                            rememberMyUserId(uid);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        Object itemObj = findItemInThreadStore(threadObj, serverId, clientContext);
        String threadIdHint = extractThreadIdFromKey(threadKey);
        boolean keepInChat = Pref.showDeletedMessagesInChat();

        if (keepInChat && shouldAllowLocalDelete(sessionViewerId, serverId, clientContext, true)) {
            markBypassLocalDelete(sessionViewerId, serverId, clientContext);
            pikoDm("H7Q allowLocalDelete(early) viewer=" + sessionViewerId + " srv=" + serverId + " ctx=" + clientContext);
            return false;
        }

        if (itemObj != null) {
            DirectItem directItem = new DirectItem(itemObj);
            final String effServerId = !isBlank(directItem.getItemId()) ? directItem.getItemId() : serverId;
            final String effClientCtx = !isBlank(directItem.getClientContext()) ? directItem.getClientContext() : clientContext;
            if (keepInChat && shouldAllowLocalDelete(sessionViewerId, effServerId, effClientCtx, true)) {
                markBypassLocalDelete(sessionViewerId, effServerId, effClientCtx);
                pikoDm("H7Q allowLocalDelete(item) viewer=" + sessionViewerId + " srv=" + effServerId + " ctx=" + effClientCtx);
                return false;
            }
            final String senderId = directItem.getUserId();
            final boolean sentByViewer = directItem.isSentByViewer();
            if (!shouldCaptureReceived(sentByViewer, senderId, sessionViewerId)) {
                markBypassLocalDelete(sessionViewerId, effServerId, effClientCtx);
                pikoDm("H7Q skipOwn sent=" + sentByViewer + " sender=" + senderId + " sessionUid=" + sessionViewerId);
                return false;
            }
            final String effViewerId = resolveViewerId(sentByViewer, senderId, sessionViewerId);
            final String effSessionViewer = sessionViewerId;

            String effThreadId = directItem.getThreadId();
            if (isBlank(effThreadId)) effThreadId = threadIdHint;
            if (effThreadId == null) effThreadId = "";

            String rawType = directItem.getItemType();
            final String type = rawType != null ? rawType.trim().toLowerCase(java.util.Locale.ROOT) : null;
            final long timestamp = directItem.getTimestampMs();
            CapturedContent cap = captureContentForSave(directItem, type);
            final String capturedText = cap.text;
            final String capturedMedia = cap.mediaUrl;
            final String capturedThumb = cap.thumbUrl;
            final String capturedThreadId = effThreadId;
            final UserSession finalSession = session;

            if ("action_log".equals(type) || "expired_placeholder".equals(type)
                    || "placeholder".equals(type)) {
                return false;
            }

            rememberRecent(effServerId, effClientCtx, capturedText, capturedMedia, type, true);
            markDeletedAndKeptIfNew(sessionViewerId, effServerId, effClientCtx);
            markKeptInChatNow(sessionViewerId, effServerId, effClientCtx);
            pikoDm("H7Q capture viewer=" + sessionViewerId + " sender=" + senderId
                    + " srv=" + effServerId + " ctx=" + effClientCtx
                    + " type=" + type + " media=" + (!isBlank(capturedMedia))
                    + " thumb=" + (!isBlank(capturedThumb)) + " txt=" + (!isBlank(capturedText)));

            getWorker().post(() -> persistUnsentCapturedMessage(
                    effServerId, effClientCtx, capturedThreadId, senderId,
                    capturedText, capturedMedia, capturedThumb, type, timestamp,
                    effViewerId, effSessionViewer, finalSession));

            if (keepInChat) {
                antiRevokeItemClean(sessionViewerId, directItem, capturedText, capturedMedia);
                dispatchThreadItemUpdated(store, threadKey, itemObj);
                return true;
            }
            return false;
        }

        // Item wasn't found in the live thread object; ensure DB marks any previously-saved copy.
        final String fallbackServer = serverId;
        final String fallbackClient = clientContext;
        final String fallbackViewer = sessionViewerId;
        pikoDm("H7Q fallback(item=null) viewer=" + sessionViewerId + " keep=" + keepInChat + " srv=" + serverId + " ctx=" + clientContext);
        if (keepInChat) markKeptInChatNow(sessionViewerId, serverId, clientContext);
        getWorker().post(() -> processMessageHiddenFromDb(fallbackServer, fallbackClient, fallbackViewer));
        return keepInChat;
    }

    private static void persistUnsentCapturedMessage(
            String serverId, String clientContext, String threadId, String senderId,
            String text, String mediaUrl, String thumbUrl, String type, long timestamp,
            String viewerId, String sessionViewerId, UserSession session) {
        try {
            prefetchThumbnail(type, mediaUrl, thumbUrl);
            PikoMessageDb db = PikoMessageDb.getInstance(PikoUtils.getContext());
            String senderUsername = resolveSenderUsername(db, senderId, threadId, session, viewerId);
            String messageId = db.upsertMessage(serverId, clientContext, threadId, senderId,
                    senderUsername, text, mediaUrl, thumbUrl, type, timestamp, viewerId);
            if (messageId == null) {
                messageId = db.resolveAndMergeMessageId(serverId, clientContext);
            }
            if (messageId != null && shouldCaptureStored(db.getSenderId(messageId), sessionViewerId)) {
                markDeletedAndNotify(db, messageId);
            }
        } catch (Exception e) {
            piko("SavedMessagesHook.persistUnsentCapturedMessage: " + e);
        }
    }

    private static Object findItemInThreadStore(Object threadObj, String serverId, String clientContext) {
        String lookupMethod = threadLookupItemMethodName();
        if (!isBlank(serverId) && lookupMethod != null && !lookupMethod.startsWith("thread")) {
            try {
                java.lang.reflect.Method m = threadObj.getClass().getDeclaredMethod(lookupMethod, String.class);
                m.setAccessible(true);
                Object found = m.invoke(threadObj, serverId);
                if (found != null) return found;
            } catch (Throwable ignored) {
            }
        }
        // Scan List<?> fields on LX/06BY (supports clientContext-only or delayed map cases).
        for (Class<?> c = threadObj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || !java.util.List.class.isAssignableFrom(f.getType())) {
                    continue;
                }
                try {
                    f.setAccessible(true);
                    Object rawList = f.get(threadObj);
                    if (!(rawList instanceof java.util.List)) continue;
                    for (Object candidate : (java.util.List<?>) rawList) {
                        if (candidate == null || !candidate.getClass().getName().startsWith("X.")) continue;
                        DirectItem di = new DirectItem(candidate);
                        String id = di.getItemId();
                        String ctx = di.getClientContext();
                        if ((!isBlank(serverId) && serverId.equals(id))
                                || (!isBlank(clientContext) && clientContext.equals(ctx))) {
                            return candidate;
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    private static String extractThreadIdFromKey(Object threadKey) {
        if (threadKey == null) return null;
        for (Class<?> c = threadKey.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) && f.getType() == String.class) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(threadKey);
                        if (v instanceof String && !((String) v).isEmpty()) return (String) v;
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return null;
    }

    private static String resolveDeletedBadge() {
        try {
            String res = str("piko_deleted_in_chat_badge");
            if (!isBlank(res)) return res;
        } catch (Throwable ignored) {
        }
        return "[Deleted]";
    }

    private static void dispatchThreadItemUpdated(Object store, Object threadKey, Object itemObj) {
        if (store == null || threadKey == null || itemObj == null) return;
        String spec = threadEventSpec();
        if (spec == null || spec.startsWith("threadEvent")) return;
        String[] parts = spec.split("\\|", -1);
        if (parts.length < 6) return;
        try {
            ClassLoader cl = store.getClass().getClassLoader();
            Class<?> enumCls = Class.forName(parts[0], false, cl);
            Class<?> eventCls = Class.forName(parts[1], false, cl);
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object updateEnum = Enum.valueOf((Class) enumCls, "MESSAGE_UPDATED");
            java.util.List<?> updatedList = Collections.singletonList(itemObj);
            java.lang.reflect.Constructor<?> ctor = eventCls.getDeclaredConstructor(
                    enumCls,
                    Class.forName("com.instagram.model.direct.DirectThreadKey", false, cl),
                    java.util.List.class,
                    java.util.List.class,
                    java.util.List.class,
                    boolean.class);
            ctor.setAccessible(true);
            Object event = ctor.newInstance(updateEnum, threadKey, null, null, updatedList, true);

            Field busAField = findField(store.getClass(), parts[2]);
            if (busAField != null) {
                Object busA = busAField.get(store);
                if (busA != null) {
                    for (java.lang.reflect.Method m : busA.getClass().getMethods()) {
                        if (m.getName().equals(parts[3]) && m.getParameterCount() == 1) {
                            m.invoke(busA, event);
                            break;
                        }
                    }
                }
            }
            Field busBField = findField(store.getClass(), parts[4]);
            if (busBField != null) {
                Object busB = busBField.get(store);
                if (busB != null) {
                    for (java.lang.reflect.Method m : busB.getClass().getMethods()) {
                        if (m.getName().equals(parts[5]) && m.getParameterCount() == 1) {
                            m.invoke(busB, event);
                            break;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean onMessageHiddenFromDb(String serverId, String clientContext) {
        return onMessageHiddenFromDb(serverId, clientContext, null);
    }

    public static boolean onMessageHiddenFromDb(String serverId, String clientContext, UserSession session) {
        if (!Pref.saveDeletedMessages()) return false;
        if (isBlank(serverId) && isBlank(clientContext)) return false;
        String sessionUid = null;
        try {
            if (session != null) sessionUid = session.getUserId();
        } catch (Throwable ignored) {
        }
        if (isBypassLocalDelete(sessionUid, serverId, clientContext)) {
            pikoDm("DbHide bypass viewer=" + sessionUid + " srv=" + serverId + " ctx=" + clientContext);
            return false;
        }
        final String finalSessionUid = sessionUid;
        // Always mark/notify on background worker (matches upstream main behavior), even when
        // "Show deleted messages in chat" is off or local-delete suppression does not apply.
        getWorker().post(() -> processMessageHiddenFromDb(serverId, clientContext, finalSessionUid));
        boolean keepInChat = Pref.showDeletedMessagesInChat();
        if (!keepInChat || shouldAllowLocalDelete(sessionUid, serverId, clientContext, false)) {
            pikoDm("DbHide allowDelete viewer=" + sessionUid + " keep=" + keepInChat + " srv=" + serverId);
            return false;
        }
        markDeletedAndKeptIfNew(sessionUid, serverId, clientContext);
        pikoDm("DbHide keep viewer=" + sessionUid + " srv=" + serverId + " ctx=" + clientContext);
        return true;
    }

    /** Hooked at return of Compose DM row bind (LX/09Ls.A0J) to render a minimal outside-right "Deleted" tag. */
    public static void onBindComposeMessageRow(final Object holder) {
        if (holder == null) return;
        try {
            String spec = composeRowSpec();
            if (spec == null || spec.startsWith("composeRow")) return;
            ComposeHolderMeta meta = getComposeMeta(holder.getClass(), spec);
            if (meta == null || meta.viewField == null || meta.stateField == null) return;
            Object rawView = meta.viewField.get(holder);
            if (!(rawView instanceof View)) return;
            View hostView = (View) rawView;
            Object rowModel = null;
            Object uiModel = null;
            Object stateObj = meta.stateField.get(holder);
            if (stateObj != null) {
                if (meta.stateGetValue == null) {
                    meta.stateGetValue = stateObj.getClass().getMethod("getValue");
                    meta.stateGetValue.setAccessible(true);
                }
                rowModel = meta.stateGetValue.invoke(stateObj);
                if (rowModel != null && meta.brbMethod != null) {
                    Method m = meta.brbMethodRef;
                    if (m == null) {
                        m = rowModel.getClass().getMethod(meta.brbMethod);
                        m.setAccessible(true);
                        meta.brbMethodRef = m;
                    }
                    uiModel = m.invoke(rowModel);
                }
            }
            syncComposeBulkSelectPadding(hostView, uiModel, rowModel);
            if (!Pref.saveDeletedMessages() || !Pref.showDeletedMessagesInChat()) {
                detachDeletedOverlay(hostView);
                return;
            }
            ensureDeletedIdsPreloaded();
            String matchedId = findDeletedIdInModels(meta.modelIdField, uiModel, rowModel);
            if (matchedId != null) {
                pikoDm("rowBind compose matched=" + matchedId + " viewW=" + hostView.getWidth());
                attachDeletedOverlay(hostView, holder, meta.ckxMethod, null);
            } else {
                if (uiModel != null && !DELETED_CHAT_IDS.isEmpty()
                        && LOGGED_BIND_MISS_CLASSES.add("compose:" + uiModel.getClass().getName())) {
                    pikoDm("rowBind compose sample cls=" + uiModel.getClass().getName()
                            + " preferred=" + readNamedStringField(uiModel, meta.modelIdField)
                            + " ids=" + sampleModelIds(uiModel, rowModel));
                }
                detachDeletedOverlay(hostView);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Hooked at Compose DM row unbind (LX/09Ls.A0I) to prevent recycled row badge bleed. */
    public static void onUnbindComposeMessageRow(final Object holder) {
        if (holder == null) return;
        try {
            String spec = composeRowSpec();
            if (spec == null || spec.startsWith("composeRow")) return;
            ComposeHolderMeta meta = getComposeMeta(holder.getClass(), spec);
            if (meta == null || meta.viewField == null) return;
            Object rawView = meta.viewField.get(holder);
            if (rawView instanceof View) {
                View hostView = (View) rawView;
                syncComposeBulkSelectPadding(hostView, null, null);
                detachDeletedOverlay(hostView);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Hooked at return of legacy DM row bind (LX/09c4.A04) to render an outside-right "Deleted" tag. */
    public static void onBindLegacyMessageRow(final Object first, final Object second) {
        if (first == null || second == null) return;
        try {
            Object holder = first;
            Object uiModel = second;
            View hostView = extractHolderView(first);
            if (hostView == null) {
                hostView = extractHolderView(second);
                if (hostView == null) return;
                holder = second;
                uiModel = first;
            }
            if (!Pref.saveDeletedMessages() || !Pref.showDeletedMessagesInChat()) {
                detachDeletedOverlay(hostView);
                return;
            }
            ensureDeletedIdsPreloaded();
            String idFieldName = legacyModelIdFieldName();
            if (idFieldName != null && idFieldName.startsWith("legacyModel")) idFieldName = null;
            String matchedId = findDeletedIdInModels(idFieldName, uiModel, holder);
            if (matchedId != null) {
                pikoDm("rowBind legacy matched=" + matchedId + " viewW=" + hostView.getWidth());
                View bubbleChild = findLegacyBubbleView(hostView);
                attachDeletedOverlay(hostView, null, null, bubbleChild);
            } else {
                if (!DELETED_CHAT_IDS.isEmpty()
                        && LOGGED_BIND_MISS_CLASSES.add("legacy:" + uiModel.getClass().getName())) {
                    pikoDm("rowBind legacy sample cls=" + uiModel.getClass().getName()
                            + " preferred=" + readNamedStringField(uiModel, idFieldName)
                            + " ids=" + sampleModelIds(uiModel, holder));
                }
                detachDeletedOverlay(hostView);
            }
        } catch (Throwable ignored) {
        }
    }

    private static String readNamedStringField(Object model, String fieldName) {
        if (model == null || isBlank(fieldName)) return null;
        try {
            Field f = findField(model.getClass(), fieldName);
            if (f != null) {
                Object val = f.get(model);
                if (val instanceof String) return (String) val;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static java.util.List<Field> getStringFields(Class<?> cls) {
        java.util.List<Field> cached = STRING_FIELDS_CACHE.get(cls);
        if (cached != null) return cached;
        java.util.List<Field> list = new java.util.ArrayList<>();
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) && f.getType() == String.class) {
                    f.setAccessible(true);
                    list.add(f);
                }
            }
        }
        STRING_FIELDS_CACHE.put(cls, list);
        return list;
    }

    private static java.util.List<Field> getIdentifierObjectFields(Class<?> cls) {
        java.util.List<Field> cached = NESTED_OBJ_FIELDS_CACHE.get(cls);
        if (cached != null) return cached;
        java.util.List<Field> list = new java.util.ArrayList<>();
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                Class<?> ft = f.getType();
                if (ft.isPrimitive() || ft == String.class || ft.getName().startsWith("java.")
                        || ft.getName().startsWith("android.") || ft == UserSession.class) {
                    continue;
                }
                String name = ft.getName();
                if (name.contains("Identifier") || name.contains("MessageId") || name.startsWith("X.")) {
                    f.setAccessible(true);
                    list.add(f);
                }
            }
        }
        NESTED_OBJ_FIELDS_CACHE.put(cls, list);
        return list;
    }

    private static String matchInSingleObject(Object obj, int depth) {
        if (obj == null) return null;
        for (Field f : getStringFields(obj.getClass())) {
            try {
                Object val = f.get(obj);
                if (val instanceof String && isDeletedItemId((String) val)) {
                    return (String) val;
                }
            } catch (Throwable ignored) {
            }
        }
        if (depth < 2) {
            for (Field nf : getIdentifierObjectFields(obj.getClass())) {
                try {
                    Object nested = nf.get(obj);
                    if (nested != null && nested != obj) {
                        String m = matchInSingleObject(nested, depth + 1);
                        if (m != null) return m;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    static String findDeletedIdInModels(String preferredField, Object primary, Object secondary) {
        if (DELETED_CHAT_IDS.isEmpty() && RECENT_CACHE.isEmpty()) return null;
        String prefVal = readNamedStringField(primary, preferredField);
        if (isDeletedItemId(prefVal)) return prefVal;
        String m1 = matchInSingleObject(primary, 0);
        if (m1 != null) return m1;
        return matchInSingleObject(secondary, 0);
    }

    private static String sampleModelIds(Object primary, Object secondary) {
        StringBuilder sb = new StringBuilder();
        for (Object model : new Object[]{primary, secondary}) {
            if (model == null) continue;
            for (Field f : getStringFields(model.getClass())) {
                try {
                    Object v = f.get(model);
                    if (v instanceof String && !((String) v).isEmpty()) {
                        sb.append(f.getName()).append('=').append(v).append(';');
                    }
                } catch (Throwable ignored) {
                }
            }
            for (Field nf : getIdentifierObjectFields(model.getClass())) {
                try {
                    Object nested = nf.get(model);
                    if (nested == null) continue;
                    String n = nested.getClass().getName();
                    if (!n.contains("Identifier") && !n.contains("MessageId")) continue;
                    for (Field sf : getStringFields(nested.getClass())) {
                        Object v = sf.get(nested);
                        if (v instanceof String && !((String) v).isEmpty()) {
                            sb.append(nf.getName()).append('.').append(sf.getName()).append('=').append(v).append(';');
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return sb.toString();
    }

    private static ComposeHolderMeta getComposeMeta(Class<?> holderCls, String spec) {
        ComposeHolderMeta existing = COMPOSE_META_CACHE.get(holderCls);
        if (existing != null) return existing;
        String[] parts = spec.split("\\|", -1);
        if (parts.length < 5) return null;
        ComposeHolderMeta meta = new ComposeHolderMeta();
        meta.viewField = findField(holderCls, parts[0]);
        meta.stateField = findField(holderCls, parts[1]);
        try {
            if (!parts[2].isEmpty()) {
                meta.ckxMethod = holderCls.getMethod(parts[2]);
                meta.ckxMethod.setAccessible(true);
            }
        } catch (Throwable ignored) {
        }
        meta.brbMethod = parts[3];
        meta.modelIdField = parts[4];
        COMPOSE_META_CACHE.put(holderCls, meta);
        return meta;
    }

    private static java.util.List<Field> getViewFields(Class<?> holderCls) {
        java.util.List<Field> cached = HOLDER_VIEW_FIELDS_CACHE.get(holderCls);
        if (cached != null) return cached;
        java.util.List<Class<?>> chain = new java.util.ArrayList<>();
        for (Class<?> c = holderCls; c != null && c != Object.class; c = c.getSuperclass()) {
            chain.add(c);
        }
        java.util.Collections.reverse(chain);
        java.util.List<Field> itemViewNamed = new java.util.ArrayList<>();
        java.util.List<Field> exactViews = new java.util.ArrayList<>();
        java.util.List<Field> subViews = new java.util.ArrayList<>();
        for (Class<?> c : chain) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                Class<?> ft = f.getType();
                if (!View.class.isAssignableFrom(ft)) continue;
                f.setAccessible(true);
                if ("itemView".equals(f.getName())) {
                    itemViewNamed.add(f);
                } else if (ft == View.class) {
                    exactViews.add(f);
                } else {
                    subViews.add(f);
                }
            }
        }
        java.util.List<Field> all = new java.util.ArrayList<>(
                itemViewNamed.size() + exactViews.size() + subViews.size());
        all.addAll(itemViewNamed);
        all.addAll(exactViews);
        all.addAll(subViews);
        HOLDER_VIEW_FIELDS_CACHE.put(holderCls, all);
        return all;
    }

    static View extractHolderView(Object holder) {
        if (holder == null) return null;
        if (holder instanceof View) return (View) holder;
        View firstNonNull = null;
        for (Field f : getViewFields(holder.getClass())) {
            try {
                Object val = f.get(holder);
                if (val instanceof ViewGroup) {
                    return (View) val;
                }
                if (val instanceof View && firstNonNull == null) {
                    firstNonNull = (View) val;
                }
            } catch (Throwable ignored) {
            }
        }
        return firstNonNull;
    }

    private static final class BulkSelectMeta {
        static final BulkSelectMeta NONE = new BulkSelectMeta();
        Field selectorField;
        Field visibilityField;
    }

    private static BulkSelectMeta getBulkSelectMeta(Class<?> modelCls) {
        if (modelCls == null) return BulkSelectMeta.NONE;
        BulkSelectMeta cached = BULK_SELECT_META_CACHE.get(modelCls);
        if (cached != null) return cached;
        for (Class<?> c = modelCls; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                Class<?> ft = f.getType();
                String ftName = ft.getName();
                if (ft.isPrimitive() || ftName.startsWith("java.") || ftName.startsWith("android.")
                        || ftName.startsWith("androidx.") || ftName.startsWith("kotlin.")) {
                    continue;
                }
                Field intField = null;
                boolean hasLong = false;
                boolean hasBool = false;
                boolean hasMsgId = false;
                boolean hasString = false;
                int fieldCount = 0;
                for (Field sf : ft.getDeclaredFields()) {
                    if (Modifier.isStatic(sf.getModifiers())) continue;
                    fieldCount++;
                    Class<?> sft = sf.getType();
                    if (sft == int.class && intField == null) {
                        intField = sf;
                    } else if (sft == long.class) {
                        hasLong = true;
                    } else if (sft == boolean.class) {
                        hasBool = true;
                    } else if (sft == String.class) {
                        hasString = true;
                    } else if (sft.getName().contains("MessageId") || sft.getName().contains("Identifier")) {
                        hasMsgId = true;
                    }
                }
                if (!hasString && hasMsgId && hasLong && hasBool && intField != null && fieldCount <= 6) {
                    f.setAccessible(true);
                    intField.setAccessible(true);
                    BulkSelectMeta meta = new BulkSelectMeta();
                    meta.selectorField = f;
                    meta.visibilityField = intField;
                    BULK_SELECT_META_CACHE.put(modelCls, meta);
                    return meta;
                }
            }
        }
        BULK_SELECT_META_CACHE.put(modelCls, BulkSelectMeta.NONE);
        return BulkSelectMeta.NONE;
    }

    static boolean isBulkSelectVisible(Object uiModel, Object rowModel) {
        for (Object model : new Object[]{uiModel, rowModel}) {
            if (model == null) continue;
            BulkSelectMeta meta = getBulkSelectMeta(model.getClass());
            if (meta == BulkSelectMeta.NONE || meta.selectorField == null || meta.visibilityField == null) {
                continue;
            }
            try {
                Object selector = meta.selectorField.get(model);
                if (selector != null && meta.visibilityField.getInt(selector) == View.VISIBLE) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    /**
     * Aligns Compose multi-select checkboxes (`[0..67]`) with legacy `bulk_selector` (`[50..116]`)
     * by applying matching 18dp start padding only while bulk selection is active on the row.
     */
    static void syncComposeBulkSelectPadding(View hostView, Object uiModel, Object rowModel) {
        if (hostView == null) return;
        Integer baseStartObj = BASE_COMPOSE_PAD_START.get(hostView);
        if (baseStartObj == null) {
            baseStartObj = hostView.getPaddingStart();
            BASE_COMPOSE_PAD_START.put(hostView, baseStartObj);
        }
        int baseStart = baseStartObj;
        boolean bulkVisible = (uiModel != null || rowModel != null) && isBulkSelectVisible(uiModel, rowModel);
        int extraStart = bulkVisible ? Math.round(18f * hostView.getResources().getDisplayMetrics().density) : 0;
        int targetStart = baseStart + extraStart;
        if (hostView.getPaddingStart() != targetStart) {
            hostView.setPaddingRelative(
                    targetStart,
                    hostView.getPaddingTop(),
                    hostView.getPaddingEnd(),
                    hostView.getPaddingBottom()
            );
        }
    }

    private static String resourceEntryName(View v) {
        try {
            int id = v.getId();
            if (id != View.NO_ID && id != 0) {
                return v.getResources().getResourceEntryName(id);
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static View findLegacyBubbleView(View root) {
        if (!(root instanceof ViewGroup)) return null;
        ViewGroup vg = (ViewGroup) root;
        int rootW = vg.getWidth();
        View inner = findLargestVisibleBubbleChild(vg, rootW, 0);
        if (inner != null) return inner;
        View best = null;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            String name = resourceEntryName(child);
            if (name.contains("avatar") || name.contains("shortcut")) continue;
            if (child.getWidth() > 0 && (rootW <= 0 || child.getWidth() < rootW * 0.85f)) {
                if (best == null || child.getWidth() > best.getWidth()) best = child;
            }
        }
        return best;
    }

    private static View findLargestVisibleBubbleChild(ViewGroup group, int rootW, int depth) {
        if (depth > 5) return null;
        float density = group.getResources().getDisplayMetrics().density;
        int minW = Math.max(24, (int) (24f * density));
        int minH = Math.max(20, (int) (20f * density));
        View best = null;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            String resName = resourceEntryName(child);
            if (resName.contains("shortcut") || resName.contains("avatar") || resName.contains("reply")) {
                continue;
            }
            if ("media_container".equals(resName) && child.getWidth() > 0 && child.getHeight() > 0) {
                return child;
            }
            int w = child.getWidth();
            int h = child.getHeight();
            if (child instanceof ViewGroup && (resName.contains("horizontal_placeholder")
                    || (w > 0 && rootW > 0 && w >= rootW * 0.85f))) {
                View deeper = findLargestVisibleBubbleChild((ViewGroup) child, rootW, depth + 1);
                if (deeper != null) return deeper;
            }
            if (w >= minW && h >= minH && (rootW <= 0 || w < rootW * 0.82f)) {
                if (best == null || (w * (long) h) > (best.getWidth() * (long) best.getHeight())) {
                    best = child;
                }
            }
        }
        return best;
    }

    private static void attachDeletedOverlay(View hostView, Object holder, Method ckxMethod, View bubbleChild) {
        if (hostView == null) return;
        DeletedTagDrawable drawable = ACTIVE_BADGE_OVERLAYS.get(hostView);
        if (drawable == null) {
            drawable = new DeletedTagDrawable(hostView);
            ACTIVE_BADGE_OVERLAYS.put(hostView, drawable);
        }
        drawable.bind(holder, ckxMethod, bubbleChild);
        ViewOverlay overlay = hostView.getOverlay();
        overlay.remove(drawable);
        overlay.add(drawable);
        drawable.setBounds(0, 0, Math.max(1, hostView.getWidth()), Math.max(1, hostView.getHeight()));
        hostView.postInvalidate();
        final DeletedTagDrawable retryRef = drawable;
        hostView.post(() -> {
            if (retryRef.active && hostView.getWidth() > 0) {
                retryRef.setBounds(0, 0, hostView.getWidth(), Math.max(1, hostView.getHeight()));
                hostView.invalidate();
            }
        });
    }

    private static void detachDeletedOverlay(View hostView) {
        if (hostView == null) return;
        DeletedTagDrawable drawable = ACTIVE_BADGE_OVERLAYS.remove(hostView);
        if (drawable != null) {
            drawable.detach();
            try {
                hostView.getOverlay().remove(drawable);
                hostView.invalidate();
            } catch (Throwable ignored) {
            }
        }
    }

    private static final class ComposeHolderMeta {
        Field viewField;
        Field stateField;
        Method ckxMethod;
        Method stateGetValue;
        String brbMethod;
        volatile Method brbMethodRef;
        String modelIdField;
    }

    private static final class DeletedTagDrawable extends Drawable implements View.OnLayoutChangeListener {
        private final View hostView;
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String label = "Deleted";
        private final float density;
        private final int[] winLoc = new int[2];
        private final int[] childLoc = new int[2];
        volatile boolean active;
        private Object holder;
        private Method ckxMethod;
        private View bubbleChild;
        private int retries;
        private boolean layoutListening;

        DeletedTagDrawable(View hostView) {
            this.hostView = hostView;
            this.density = hostView.getResources().getDisplayMetrics().density;
            this.textPaint.setTextSize(9.5f * this.density);
            this.textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
        }

        void bind(Object holder, Method ckxMethod, View bubbleChild) {
            this.active = true;
            this.holder = holder;
            this.ckxMethod = ckxMethod;
            this.bubbleChild = bubbleChild;
            this.retries = 0;
            if (!layoutListening && hostView != null) {
                layoutListening = true;
                hostView.addOnLayoutChangeListener(this);
            }
        }

        void detach() {
            this.active = false;
            if (layoutListening && hostView != null) {
                layoutListening = false;
                try {
                    hostView.removeOnLayoutChangeListener(this);
                } catch (Throwable ignored) {
                }
            }
        }

        @Override
        public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
            if (active && v != null) {
                setBounds(0, 0, Math.max(1, r - l), Math.max(1, b - t));
                v.postInvalidate();
            }
        }

        @Override
        public void draw(Canvas canvas) {
            if (!active || hostView == null || canvas == null) return;
            try {
                int hostW = hostView.getWidth();
                int hostH = hostView.getHeight();
                if (hostW <= 0 || hostH <= 0) return;

                boolean dark = (hostView.getResources().getConfiguration().uiMode
                        & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                        == android.content.res.Configuration.UI_MODE_NIGHT_YES;
                textPaint.setColor(dark ? 0x99A6B0BC : 0x885C646E);

                float textW = textPaint.measureText(label);
                Paint.FontMetrics fm = textPaint.getFontMetrics();
                float textH = fm.descent - fm.ascent;
                float gap = 6f * density;
                float edgePad = 8f * density;

                float localLeft = -1f;
                float localRight = -1f;
                float localBottom = -1f;

                if (holder != null && ckxMethod != null) {
                    try {
                        Object res = ckxMethod.invoke(holder);
                        if (res instanceof RectF) {
                            RectF r = (RectF) res;
                            if (r.width() > 0 && r.height() > 0 && r.width() < hostW * 0.85f
                                    && hostView.isAttachedToWindow()) {
                                hostView.getLocationInWindow(winLoc);
                                if (r.width() < hostW * 0.85f) {
                                    if (winLoc[1] > hostH && r.top >= winLoc[1] - 4f
                                            && r.bottom <= winLoc[1] + hostH + 4f) {
                                        localLeft = r.left - winLoc[0];
                                        localRight = r.right - winLoc[0];
                                        localBottom = r.bottom - winLoc[1];
                                    } else if (r.top >= -4f && r.bottom <= hostH + 4f && r.right <= hostW) {
                                        int childOffsetX = 0;
                                        if (hostView instanceof ViewGroup && ((ViewGroup) hostView).getChildCount() > 0) {
                                            childOffsetX = ((ViewGroup) hostView).getChildAt(0).getLeft();
                                        }
                                        localLeft = r.left + childOffsetX;
                                        localRight = r.right + childOffsetX;
                                        localBottom = r.bottom;
                                    } else {
                                        localLeft = r.left - winLoc[0];
                                        localRight = r.right - winLoc[0];
                                        localBottom = r.bottom - winLoc[1];
                                    }
                                } else if (LOGGED_BIND_MISS_CLASSES.add("ckx:" + holder.getClass().getName())) {
                                    pikoDm("overlay ckx wide r=" + r + " host=" + hostW + "x" + hostH
                                            + " winY=" + winLoc[1]);
                                }
                            } else if (LOGGED_BIND_MISS_CLASSES.add("ckx:" + holder.getClass().getName())) {
                                pikoDm("overlay ckx empty r=" + r + " host=" + hostW + "x" + hostH);
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
                if (localRight < 0f) {
                    View fallbackBubble = bubbleChild != null ? bubbleChild : findLegacyBubbleView(hostView);
                    if (fallbackBubble != null && hostView.isAttachedToWindow()
                            && fallbackBubble.isAttachedToWindow() && fallbackBubble.getWidth() > 0) {
                        hostView.getLocationInWindow(winLoc);
                        fallbackBubble.getLocationInWindow(childLoc);
                        localLeft = (childLoc[0] - winLoc[0]);
                        localRight = localLeft + fallbackBubble.getWidth();
                        localBottom = (childLoc[1] - winLoc[1]) + fallbackBubble.getHeight();
                    }
                }
                if (localRight < 0f && retries < 4) {
                    retries++;
                    hostView.postInvalidateDelayed(24L);
                    return;
                }

                float left;
                float baseline;
                if (localRight > 0f && localBottom > 0f) {
                    left = localRight + gap;
                    if (left + textW > hostW - edgePad) {
                        if (localLeft > textW + gap + edgePad) {
                            left = localLeft - gap - textW;
                        } else {
                            left = hostW - textW - edgePad;
                        }
                    }
                    float bottom = Math.max(textH + 2f * density, Math.min(localBottom - 3f * density, hostH - 3f * density));
                    baseline = bottom - fm.descent;
                } else {
                    left = hostW - textW - edgePad;
                    float bottom = Math.max(textH + 2f * density, hostH - 4f * density);
                    baseline = bottom - fm.descent;
                }

                canvas.drawText(label, left, baseline, textPaint);
            } catch (Throwable ignored) {
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static void processMessageHiddenFromDb(String serverId, String clientContext, String sessionUid) {
        try {
            if (!Pref.saveDeletedMessages()) return;
            PikoMessageDb db = PikoMessageDb.getInstance(PikoUtils.getContext());
            String messageId = db.resolveAndMergeMessageId(serverId, clientContext);
            if (messageId == null) {
                pikoDm("DbHide worker miss srv=" + serverId + " ctx=" + clientContext);
                return;
            }
            if (isBlank(sessionUid)) {
                try {
                    UserSession session = sLastSession.get();
                    if (session != null) sessionUid = session.getUserId();
                } catch (Throwable ignored) {
                }
            }
            String dbSender = db.getSenderId(messageId);
            if (!shouldCaptureStored(dbSender, sessionUid)) {
                pikoDm("DbHide worker skipOwn sender=" + dbSender + " viewer=" + sessionUid);
                return;
            }
            pikoDm("DbHide worker markDeleted id=" + messageId);
            markDeletedAndNotify(db, messageId);
        } catch (Exception e) {
            piko("SavedMessagesHook.processMessageHiddenFromDb: " + e);
        }
    }
}
