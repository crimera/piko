/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.entity;

/**
 * Wrapper around a single Instagram DM (DirectItem).
 *
 * <p>All placeholder names below (e.g. {@code "fieldName"}) are rewritten at patch time by
 * {@code directItemEntity}, so at runtime this class only does plain reflection on names
 * already correct for the installed app version. See {@code MediaData} for the reference pattern.
 *
 * <p>Reads go through the base class because the MQTT subclass shadows several base fields with
 * same-named fields of a different type. Reading off the (patched) base class avoids that mix-up.
 */
public class DirectItem extends Entity {
    private final Object obj;

    public DirectItem(Object obj) {
        super(obj);
        this.obj = obj;
    }

    // getBaseClassName()/mediaClassName() are patch-time constants, the same for every instance,
    // so the classes they name are resolved once per name and reused across all DirectItems -
    // every reflective read below (one per message, per field, in every open chat) otherwise
    // repeated Class.forName() for a class already resolved.
    private static final java.util.concurrent.ConcurrentHashMap<String, Class<?>> CLASS_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static Class<?> resolveClass(String className) throws ClassNotFoundException {
        Class<?> cached = CLASS_CACHE.get(className);
        if (cached != null) return cached;

        Class<?> resolved = Class.forName(className);
        CLASS_CACHE.putIfAbsent(className, resolved);
        return CLASS_CACHE.get(className);
    }

    /** Binary name of the DirectItem base class (patched, e.g. {@code X.9ZA}). */
    private String getBaseClassName() {
        return "className";
    }

    /** Loads the base class via the app classloader. */
    private Class<?> baseClass() throws Exception {
        return resolveClass(this.getBaseClassName());
    }

    /** Reads a base-class field, bypassing MQTT subclass field shadowing. */
    private Object readBaseField(String fieldName) throws Exception {
        return super.getField(this.baseClass(), this.obj, fieldName);
    }

    public String getItemId() {
        try {
            Object v = this.readBaseField("itemIdField");
            return v instanceof String ? (String) v : null;
        } catch (Exception e) {
            return null;
        }
    }

    public String getClientContext() {
        try {
            Object v = this.readBaseField("clientContextField");
            return v instanceof String ? (String) v : null;
        } catch (Exception e) {
            return null;
        }
    }

    public String getUserId() {
        try {
            Object v = this.readBaseField("fieldName");
            return v instanceof String ? (String) v : null;
        } catch (Exception e) {
            return null;
        }
    }

    public String getText() {
        // REST stores text on the base class; MQTT leaves it null and uses a subclass payload field.
        try {
            Object v = this.readBaseField("baseTextField");
            if (v instanceof CharSequence) return v.toString();
        } catch (Exception ignored) {
        }
        try {
            Object v = super.getField(this.obj, "subTextField");
            if (v instanceof CharSequence) return v.toString();
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Raw server timestamp string (microseconds). */
    private String getTimestampRaw() {
        try {
            Object v = this.readBaseField("fieldName");
            return v instanceof String ? (String) v : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Timestamp in milliseconds, or {@code now} when unavailable. */
    public long getTimestampMs() {
        String raw = this.getTimestampRaw();
        if (raw != null && !raw.isEmpty()) {
            try {
                return Long.parseLong(raw) / 1000L; // microseconds -> milliseconds
            } catch (NumberFormatException ignored) {
            }
        }
        return System.currentTimeMillis();
    }

    /** True when the sender has unsent (hidden) this message. */
    public boolean isHideInThread() {
        try {
            Object v = this.readBaseField("fieldName");
            return v instanceof Boolean && (Boolean) v;
        } catch (Exception e) {
            return false;
        }
    }

    /** True when sent by the logged-in user. */
    public boolean isSentByViewer() {
        try {
            Object v = this.readBaseField("fieldName");
            return v instanceof Boolean && (Boolean) v;
        } catch (Exception e) {
            return false;
        }
    }

    /** Clears/sets the hide_in_thread flag (anti-revoke). */
    public void setHideInThread(boolean hidden) {
        try {
            java.lang.reflect.Field f = this.baseClass().getDeclaredField("fieldName");
            f.setAccessible(true);
            f.set(this.obj, hidden);
        } catch (Exception ignored) {
        }
    }

    private String cachedRenderBoolField() { return "cachedRenderBoolField"; }
    private String renderDirtyFlagField() { return "renderDirtyFlagField"; }

    /**
     * Restores the text on the base field (and MQTT subTextField only when it is null/text,
     * never clobbering Media payloads stored there) and marks the item dirty for re-render.
     */
    public void setText(String text) {
        try {
            java.lang.reflect.Field f = this.baseClass().getDeclaredField("baseTextField");
            f.setAccessible(true);
            f.set(this.obj, text);
        } catch (Exception ignored) {
        }
        try {
            java.lang.reflect.Field f = this.obj.getClass().getDeclaredField("subTextField");
            f.setAccessible(true);
            Object current = f.get(this.obj);
            if (current == null || current instanceof CharSequence) {
                f.set(this.obj, text);
            }
        } catch (Exception ignored) {
        }
        try {
            String cachedField = this.cachedRenderBoolField();
            if (!"cachedRenderBoolField".equals(cachedField)) {
                java.lang.reflect.Field f = this.obj.getClass().getDeclaredField(cachedField);
                f.setAccessible(true);
                f.set(this.obj, null);
            }
        } catch (Exception ignored) {
        }
        try {
            String dirtyField = this.renderDirtyFlagField();
            if (!"renderDirtyFlagField".equals(dirtyField)) {
                java.lang.reflect.Field f = this.obj.getClass().getDeclaredField(dirtyField);
                f.setAccessible(true);
                f.setBoolean(this.obj, true);
            }
        } catch (Exception ignored) {
        }
    }

    /** item_type as a stable token (enum {@code toString()}), or null. */
    public String getItemType() {
        try {
            Object v = this.readBaseField("fieldName");
            return v != null ? v.toString() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** The DirectThreadKey object, or null. */
    private Object getThreadKey() throws Exception {
        return this.readBaseField("fieldName");
    }

    /** The numeric thread id this message belongs to, or null. */
    public String getThreadId() {
        try {
            Object key = this.getThreadKey();
            if (key == null) return null;
            Object v = super.getField(key, "fieldName");
            return v instanceof String ? (String) v : null;
        } catch (Exception e) {
            return null;
        }
    }

    // Media URL resolution. Every supported shape carries an unobfuscated Media object (the stable
    // anchor); field names below are placeholders rewritten at patch time by directItemEntity.
    //   * DIRECT  — a Media field (media, media_share, raven_media).
    //   * WRAPPED — a reshare/voice wrapper holding a Media (clip, reel_share, voice_media).
    // Not resolved (no stable type anchor): animated_media, story_share, xma, link -> "[type]" label.

    /** Binary name of the concrete item class (e.g. X/6fW) that declares the media fields. */
    private String mediaClassName() { return "mediaClassName"; }

    private Class<?> mediaClass() throws Exception { return resolveClass(this.mediaClassName()); }

    // Field-name providers — one placeholder each, rewritten at patch time via changeFirstString.
    private String fieldMedia()        { return "fieldName"; } // media        -> Media
    private String fieldMediaShare()   { return "fieldName"; } // media_share  -> Media
    private String fieldRavenMedia()   { return "fieldName"; } // raven_media  -> Media
    private String fieldClip()         { return "fieldName"; } // clip         -> wrapper
    private String fieldClipMedia()    { return "fieldName"; } //   wrapper.Media (by type)
    private String fieldReel()         { return "fieldName"; } // reel_share   -> wrapper
    private String fieldReelMedia()    { return "fieldName"; } //   wrapper.Media (by type)
    private String fieldVoice()        { return "fieldName"; } // voice_media  -> wrapper
    private String fieldVoiceMedia()   { return "fieldName"; } //   wrapper.Media (by type)
    private String fieldVisual()       { return "fieldName"; } // visual_media -> wrapper
    private String fieldVisualMedia()  { return "fieldName"; } //   wrapper.Media (by type)

    /** Captured media URL, optional thumbnail/cover URL, and video flag from a Media object. */
    public static final class MediaCapture {
        public final String mediaUrl;
        public final String thumbUrl;
        public final boolean isVideo;

        public MediaCapture(String mediaUrl, String thumbUrl, boolean isVideo) {
            this.mediaUrl = mediaUrl;
            this.thumbUrl = thumbUrl;
            this.isVideo = isVideo;
        }
    }

    private static MediaCapture captureFromMedia(Object media) {
        if (media == null) return null;
        try {
            MediaData data = new MediaData(media);
            boolean isVideo = false;
            try {
                isVideo = data.isVideo();
            } catch (Exception ignored) {
            }
            String mediaUrl = null;
            try {
                mediaUrl = data.getMediaLink();
            } catch (Exception ignored) {
            }
            if ((mediaUrl == null || !mediaUrl.startsWith("http")) && isVideo) {
                try {
                    mediaUrl = data.getVideoLink();
                } catch (Exception ignored) {
                }
            }
            if ((mediaUrl == null || !mediaUrl.startsWith("http")) && isVideo) {
                try {
                    java.util.List<DashVideoData> dashList = data.getDashVideos();
                    if (dashList != null && !dashList.isEmpty()) {
                        for (DashVideoData dv : dashList) {
                            String u = dv != null ? dv.getUrl() : null;
                            if (u != null && u.startsWith("http")) {
                                mediaUrl = u;
                                break;
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            String thumbUrl = null;
            try {
                ImageData orig = data.getBestOriginalImage();
                if (orig != null) {
                    String preview = orig.getPreviewUrl();
                    if (preview != null && preview.startsWith("http")) thumbUrl = preview;
                }
            } catch (Exception ignored) {
            }
            if (thumbUrl == null || !thumbUrl.startsWith("http")) {
                try {
                    thumbUrl = data.getImageLink();
                } catch (Exception ignored) {
                }
            }
            if ((mediaUrl == null || !mediaUrl.startsWith("http")) && isVideo) {
                mediaUrl = scanVideoUrl(media, 0, new java.util.IdentityHashMap<>());
            }
            if ((mediaUrl == null || !mediaUrl.startsWith("http")) && thumbUrl != null && thumbUrl.startsWith("http")) {
                mediaUrl = thumbUrl;
            }
            if (mediaUrl != null && mediaUrl.startsWith("http")) {
                if (thumbUrl == null || !thumbUrl.startsWith("http")) {
                    thumbUrl = isVideo ? null : mediaUrl;
                }
                return new MediaCapture(mediaUrl, thumbUrl, isVideo);
            }
            String fallbackVideo = isVideo ? scanVideoUrl(media, 0, new java.util.IdentityHashMap<>()) : null;
            String fallbackThumb = scanPreviewUrl(media, 0, new java.util.IdentityHashMap<>());
            if (fallbackVideo != null) return new MediaCapture(fallbackVideo, fallbackThumb, true);
            if (fallbackThumb != null) return new MediaCapture(fallbackThumb, fallbackThumb, false);
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Capture from a Media field declared directly on the item class. */
    private MediaCapture directMediaCapture(String fieldName) {
        try {
            Object media = super.getField(this.mediaClass(), this.obj, fieldName);
            return captureFromMedia(media);
        } catch (Exception e) {
            return null;
        }
    }

    /** Capture from a Media nested one level inside an obfuscated reshare/voice wrapper. */
    private MediaCapture wrappedMediaCapture(String wrapperField, String innerMediaField) {
        try {
            Object wrapper = super.getField(this.mediaClass(), this.obj, wrapperField);
            if (wrapper == null) return null;
            Object media = super.getField(wrapper.getClass(), wrapper, innerMediaField);
            return captureFromMedia(media);
        } catch (Exception e) {
            return null;
        }
    }

    /** Audio URL for a voice note (Media.getMessageAudioUrl; no image/video candidate). */
    private String wrappedAudioUrl(String wrapperField, String innerMediaField) {
        try {
            Object wrapper = super.getField(this.mediaClass(), this.obj, wrapperField);
            if (wrapper == null) return null;
            Object media = super.getField(wrapper.getClass(), wrapper, innerMediaField);
            if (media == null) return null;
            return new MediaData(media).getMessageAudioUrl();
        } catch (Exception e) {
            return null;
        }
    }

    /** Captures Media directly or wrapped inside a Media-holder object (e.g. A0n / LX/06Ci). */
    private MediaCapture captureFromPayloadObject(Object payload) {
        if (payload == null || payload instanceof CharSequence) return null;
        if ("com.instagram.feed.media.Media".equals(payload.getClass().getName())) {
            return captureFromMedia(payload);
        }
        for (Class<?> c = payload.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(payload);
                    if (v != null && "com.instagram.feed.media.Media".equals(v.getClass().getName())) {
                        MediaCapture mc = captureFromMedia(v);
                        if (mc != null) return mc;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    /** Best media attachment (media URL, thumbnail URL, video flag) across supported DM shapes. */
    public MediaCapture getMediaCapture() {
        MediaCapture[] candidates = {
            directMediaCapture(this.fieldMedia()),
            directMediaCapture(this.fieldMediaShare()),
            directMediaCapture(this.fieldRavenMedia()),
            wrappedMediaCapture(this.fieldVisual(), this.fieldVisualMedia()),
            wrappedMediaCapture(this.fieldClip(),  this.fieldClipMedia()),
            wrappedMediaCapture(this.fieldReel(),  this.fieldReelMedia()),
        };
        for (MediaCapture c : candidates) {
            if (c != null && c.mediaUrl != null && c.mediaUrl.startsWith("http")) return c;
        }
        try {
            Object subPayload = super.getField(this.obj, "subTextField");
            MediaCapture subCapture = captureFromPayloadObject(subPayload);
            if (subCapture != null && subCapture.mediaUrl != null && subCapture.mediaUrl.startsWith("http")) {
                return subCapture;
            }
        } catch (Exception ignored) {
        }
        String audio = wrappedAudioUrl(this.fieldVoice(), this.fieldVoiceMedia());
        if (audio != null && audio.startsWith("http")) {
            return new MediaCapture(audio, null, false);
        }
        return scanItemMediaFallback();
    }

    /** First usable media URL (image/video/audio) across all supported DM shapes. */
    public String getMediaUrl() {
        MediaCapture capture = getMediaCapture();
        return capture != null ? capture.mediaUrl : null;
    }

    // xma reshare: the item holds a List of xma elements, each with a permalink String
    // (JSON "target_url").
    private String fieldXma()     { return "fieldName"; } // xma List on item
    private String fieldXmaLink() { return "fieldName"; } // permalink on each element

    /** Permalink for a shared post/reel, e.g. https://www.instagram.com/reel/<code>/. */
    public String xmaReshareLink() {
        MediaCapture capture = xmaCapture(true);
        return capture != null ? capture.mediaUrl : null;
    }

    /** Captures an XMA target_url (post/reel permalink or any http(s) target) plus preview thumbnail if present. */
    public MediaCapture xmaCapture(boolean instagramReshareOnly) {
        try {
            Object list = super.getField(this.mediaClass(), this.obj, this.fieldXma());
            if (!(list instanceof java.util.List)) return null;
            for (Object element : (java.util.List<?>) list) {
                if (element == null) continue;
                Object v = super.getField(element.getClass(), element, this.fieldXmaLink());
                if (!(v instanceof String)) continue;
                String s = (String) v;
                boolean isIgPostOrReel = s.startsWith("https://www.instagram.com/")
                        && (s.contains("/p/") || s.contains("/reel/") || s.contains("/reels/") || s.contains("/tv/"));
                if (instagramReshareOnly && !isIgPostOrReel) continue;
                if (!s.startsWith("https://") && !s.startsWith("http://")) continue;

                String url = s;
                if (isIgPostOrReel) {
                    int q = s.indexOf('?');
                    if (q > 0) url = s.substring(0, q);
                }
                String thumbUrl = extractXmaPreviewUrl(element);
                String embeddedVideoUrl = extractXmaVideoUrl(element);
                String primaryUrl = embeddedVideoUrl != null ? embeddedVideoUrl : url;
                if (thumbUrl == null && isCdnPreviewImageUrl(s)) {
                    thumbUrl = s;
                }
                boolean isVideo = embeddedVideoUrl != null
                        || url.contains("/reel/") || url.contains("/reels/") || url.contains("/tv/");
                return new MediaCapture(primaryUrl, thumbUrl, isVideo);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Bounded fallback for item shapes without static field mappings (e.g. story_share, animated_media). */
    private MediaCapture scanItemMediaFallback() {
        try {
            Object target = this.obj;
            if (target == null) return null;
            java.util.IdentityHashMap<Object, Boolean> visited = new java.util.IdentityHashMap<>();
            visited.put(target, Boolean.TRUE);
            String foundThumb = null;
            String foundVideo = null;
            for (Class<?> cls = target.getClass(); cls != null && cls != Object.class; cls = cls.getSuperclass()) {
                for (java.lang.reflect.Field f : cls.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                    f.setAccessible(true);
                    Object val = f.get(target);
                    if (val == null || visited.containsKey(val)) continue;
                    String typeName = val.getClass().getName();
                    if ("com.instagram.feed.media.Media".equals(typeName)) {
                        MediaCapture mc = captureFromMedia(val);
                        if (mc != null && mc.mediaUrl != null) return mc;
                    }
                    if (typeName.startsWith("X.") || typeName.startsWith("com.instagram.")) {
                        if (foundVideo == null) foundVideo = scanVideoUrl(val, 1, new java.util.IdentityHashMap<>());
                        if (foundThumb == null) foundThumb = scanPreviewUrl(val, 1, new java.util.IdentityHashMap<>());
                        if (foundVideo != null && foundThumb != null) {
                            return new MediaCapture(foundVideo, foundThumb, true);
                        }
                    } else if (val instanceof java.util.Collection) {
                        for (Object elem : (java.util.Collection<?>) val) {
                            if (elem == null) continue;
                            if ("com.instagram.feed.media.Media".equals(elem.getClass().getName())) {
                                MediaCapture mc = captureFromMedia(elem);
                                if (mc != null && mc.mediaUrl != null) return mc;
                            }
                            if (foundVideo == null) foundVideo = scanVideoUrl(elem, 2, new java.util.IdentityHashMap<>());
                            if (foundThumb == null) foundThumb = scanPreviewUrl(elem, 2, new java.util.IdentityHashMap<>());
                            if (foundVideo != null && foundThumb != null) {
                                return new MediaCapture(foundVideo, foundThumb, true);
                            }
                        }
                    }
                }
            }
            if (foundVideo != null) return new MediaCapture(foundVideo, foundThumb, true);
            if (foundThumb != null) return new MediaCapture(foundThumb, foundThumb, false);
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Reads any ImageUrl/ExtendedImageUrl/Media/CDN preview image URL inside an XMA element. */
    private static String extractXmaPreviewUrl(Object element) {
        if (element == null) return null;
        java.util.IdentityHashMap<Object, Boolean> visited = new java.util.IdentityHashMap<>();
        return scanPreviewUrl(element, 0, visited);
    }

    private static String extractXmaVideoUrl(Object element) {
        if (element == null) return null;
        java.util.IdentityHashMap<Object, Boolean> visited = new java.util.IdentityHashMap<>();
        return scanVideoUrl(element, 0, visited);
    }

    private static String scanVideoUrl(Object node, int depth, java.util.IdentityHashMap<Object, Boolean> visited) {
        if (node == null || depth > 4 || visited.containsKey(node)) return null;
        visited.put(node, Boolean.TRUE);
        try {
            if ("com.instagram.feed.media.Media".equals(node.getClass().getName())) {
                MediaCapture mc = captureFromMedia(node);
                if (mc != null && mc.isVideo && mc.mediaUrl != null && mc.mediaUrl.startsWith("http")) return mc.mediaUrl;
                return null;
            }
            if (node instanceof String) {
                return isCdnVideoUrl((String) node) ? (String) node : null;
            }
            if (node instanceof java.util.Collection) {
                for (Object item : (java.util.Collection<?>) node) {
                    String found = scanVideoUrl(item, depth + 1, visited);
                    if (found != null) return found;
                }
                return null;
            }
            if (depth >= 4) return null;
            for (Class<?> cls = node.getClass(); cls != null && cls != Object.class; cls = cls.getSuperclass()) {
                for (java.lang.reflect.Field f : cls.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                    f.setAccessible(true);
                    Object val = f.get(node);
                    if (val == null) continue;
                    if (val instanceof String) {
                        if (isCdnVideoUrl((String) val)) return (String) val;
                    } else if ("com.instagram.feed.media.Media".equals(val.getClass().getName())
                            || val instanceof java.util.Collection
                            || val.getClass().getName().startsWith("X.")
                            || val.getClass().getName().startsWith("com.instagram.")) {
                        String found = scanVideoUrl(val, depth + 1, visited);
                        if (found != null) return found;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String scanPreviewUrl(Object node, int depth, java.util.IdentityHashMap<Object, Boolean> visited) {
        if (node == null || depth > 4 || visited.containsKey(node)) return null;
        visited.put(node, Boolean.TRUE);
        try {
            if (node instanceof com.instagram.model.mediasize.ExtendedImageUrl
                    || com.instagram.common.typedurl.ImageUrl.class.isAssignableFrom(node.getClass())) {
                String extracted = UserData.extractImageUrl(node);
                if (extracted != null && extracted.startsWith("http")) return extracted;
            }
            if ("com.instagram.feed.media.Media".equals(node.getClass().getName())) {
                MediaCapture mc = captureFromMedia(node);
                if (mc != null && mc.thumbUrl != null && mc.thumbUrl.startsWith("http")) return mc.thumbUrl;
                return null;
            }
            if (node instanceof String) {
                String s = (String) node;
                if (isCdnPreviewImageUrl(s)) return s;
                return null;
            }
            if (node instanceof java.util.Collection) {
                for (Object item : (java.util.Collection<?>) node) {
                    String found = scanPreviewUrl(item, depth + 1, visited);
                    if (found != null) return found;
                }
                return null;
            }
            if (depth >= 4) return null;
            for (Class<?> cls = node.getClass(); cls != null && cls != Object.class; cls = cls.getSuperclass()) {
                for (java.lang.reflect.Field f : cls.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    Class<?> ft = f.getType();
                    if (ft.isPrimitive()) continue;
                    f.setAccessible(true);
                    Object val = f.get(node);
                    if (val == null) continue;
                    if (val instanceof String) {
                        if (isCdnPreviewImageUrl((String) val)) return (String) val;
                    } else if (val instanceof com.instagram.model.mediasize.ExtendedImageUrl
                            || com.instagram.common.typedurl.ImageUrl.class.isAssignableFrom(val.getClass())
                            || "com.instagram.feed.media.Media".equals(val.getClass().getName())
                            || val instanceof java.util.Collection
                            || val.getClass().getName().startsWith("X.")
                            || val.getClass().getName().startsWith("com.instagram.")) {
                        String found = scanPreviewUrl(val, depth + 1, visited);
                        if (found != null) return found;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean isCdnVideoUrl(String s) {
        if (s == null || (!s.startsWith("https://") && !s.startsWith("http://"))) return false;
        if (!s.contains("cdninstagram.com") && !s.contains("fbcdn.net") && !s.contains("fbsbx.com")) {
            return false;
        }
        String lower = s.toLowerCase(java.util.Locale.ROOT);
        return lower.contains(".mp4") || lower.contains(".mov") || lower.contains("mime_type=video");
    }

    private static boolean isCdnPreviewImageUrl(String s) {
        if (s == null || (!s.startsWith("https://") && !s.startsWith("http://"))) return false;
        if (!s.contains("cdninstagram.com") && !s.contains("fbcdn.net") && !s.contains("fbsbx.com")) {
            return false;
        }
        String lower = s.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains(".mp4") || lower.contains(".mov") || lower.contains(".mpd")
                || lower.contains("mime_type=video")
                || lower.contains(".m4a") || lower.contains(".aac") || lower.contains(".ogg")) {
            return false;
        }
        return lower.contains(".jpg") || lower.contains(".jpeg") || lower.contains(".webp")
                || lower.contains(".png") || lower.contains(".heic")
                || lower.contains("ig_cache_key=") || lower.contains("/t51.") || lower.contains("/t50.")
                || lower.contains("t1.15752") || lower.contains("/v/t39.")
                || lower.contains("ig_messaging_cdn") || lower.contains("lookaside.fbsbx.com");
    }
}
