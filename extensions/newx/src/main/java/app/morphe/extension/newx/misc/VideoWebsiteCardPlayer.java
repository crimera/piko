/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

import app.morphe.extension.crimera.settings.SettingsRegistry;

/**
 * Promotes single-video unified cards (e.g. {@code video_website}) into standard post media
 * so they render and behave identically to normal media tweets:
 * no browser launch on tap, normal embedded controls, native fullscreen viewer with full
 * seek/progress/duration/play-pause controls, and long-press Copy Video Link support.
 *
 * <p>All obfuscated model class, field, and method names are resolved semantically at patch time
 * and injected via {@link #initConfig()} so this class contains no release-specific R8 names.
 */
@SuppressWarnings("unused")
public final class VideoWebsiteCardPlayer {
    private static final String SETTING_KEY = "newx.post_actions_media.native_player_for_video_website_cards";

    private static final Set<String> SINGLE_VIDEO_CARD_TYPES = Set.of(
        "video_website",
        "video_app",
        "video_and_button",
        "video_and_urls",
        "video",
        "video_playable_app",
        "video_playable_web"
    );

    private static volatile Config config;
    private static volatile BooleanSupplier settingSupplier =
        () -> SettingsRegistry.getBooleanOrDefault(SETTING_KEY);

    private static volatile Method addAllMethod;
    private static volatile Class<?> cachedListClass;
    private static volatile boolean addAllLookupFailed;

    private VideoWebsiteCardPlayer() {
    }

    /** Resolved runtime schema for unified card promotion. */
    public static final class Config {
        public final String legacyCardBindingsField;
        public final String bindingKeyField;
        public final String bindingValueField;
        public final String unifiedCardTypeNameField;
        public final String unifiedCardValueField;
        public final String unifiedCardDataClass;
        public final String layoutField;
        public final String layoutComponentsMethod;
        public final String mediaComponentClass;
        public final String mediaComponentMediaField;
        public final String unifiedVideoClass;
        public final String unifiedVideoMediaField;
        public final String mediaContentVideoClass;
        public final String sourcePostIdField;
        public final String mediaListInterface;
        public final String videoMediaIdField;
        public final String postIdField;
        public final String postIdValueField;
        public final String entityListField;
        public final String entityListMediaField;
        public final String mediaEntityClass;
        public final String mediaEntityIdField;

        public Config(
            String legacyCardBindingsField,
            String bindingKeyField,
            String bindingValueField,
            String unifiedCardTypeNameField,
            String unifiedCardValueField,
            String unifiedCardDataClass,
            String layoutField,
            String layoutComponentsMethod,
            String mediaComponentClass,
            String mediaComponentMediaField,
            String unifiedVideoClass,
            String unifiedVideoMediaField,
            String mediaContentVideoClass,
            String sourcePostIdField,
            String mediaListInterface,
            String videoMediaIdField,
            String postIdField,
            String postIdValueField,
            String entityListField,
            String entityListMediaField,
            String mediaEntityClass,
            String mediaEntityIdField
        ) {
            this.legacyCardBindingsField = legacyCardBindingsField;
            this.bindingKeyField = bindingKeyField;
            this.bindingValueField = bindingValueField;
            this.unifiedCardTypeNameField = unifiedCardTypeNameField;
            this.unifiedCardValueField = unifiedCardValueField;
            this.unifiedCardDataClass = unifiedCardDataClass;
            this.layoutField = layoutField;
            this.layoutComponentsMethod = layoutComponentsMethod;
            this.mediaComponentClass = mediaComponentClass;
            this.mediaComponentMediaField = mediaComponentMediaField;
            this.unifiedVideoClass = unifiedVideoClass;
            this.unifiedVideoMediaField = unifiedVideoMediaField;
            this.mediaContentVideoClass = mediaContentVideoClass;
            this.sourcePostIdField = sourcePostIdField;
            this.mediaListInterface = mediaListInterface;
            this.videoMediaIdField = videoMediaIdField;
            this.postIdField = postIdField;
            this.postIdValueField = postIdValueField;
            this.entityListField = entityListField;
            this.entityListMediaField = entityListMediaField;
            this.mediaEntityClass = mediaEntityClass;
            this.mediaEntityIdField = mediaEntityIdField;
        }
    }

    /**
     * Bridge method populated by {@code NativePlayerForVideoWebsiteCardsPatch} at patch time
     * with a {@code |}-delimited schema string. Returns {@code null} in unpatched builds / unit tests
     * unless {@link #configure(Config)} is called.
     */
    private static String initConfig() {
        return null;
    }

    /** Explicitly configures the resolved model schema (intended for unit tests). */
    public static void configure(Config newConfig) {
        config = newConfig;
        addAllMethod = null;
        cachedListClass = null;
        addAllLookupFailed = false;
    }

    /** Overrides the setting check (intended for unit tests). */
    public static void setSettingSupplier(BooleanSupplier supplier) {
        settingSupplier = supplier != null
            ? supplier
            : () -> SettingsRegistry.getBooleanOrDefault(SETTING_KEY);
    }

    private static Config getConfig() {
        Config current = config;
        if (current != null) {
            return current;
        }
        String raw = initConfig();
        if (raw == null) {
            return null;
        }
        String[] p = raw.split("\\|", -1);
        if (p.length != 22) {
            return null;
        }
        current = new Config(
            p[0], p[1], p[2], p[3], p[4], p[5], p[6], p[7], p[8], p[9], p[10],
            p[11], p[12], p[13], p[14], p[15], p[16], p[17], p[18], p[19], p[20], p[21]
        );
        config = current;
        return current;
    }

    /**
     * If the setting is enabled, {@code existingMedia} is empty, and {@code legacyCard} is a
     * single-video unified card, returns a new immutable media list containing the extracted
     * video entity. Also backfills {@code sourcePostIdentifier} and {@code entityList.media}
     * when absent so post-linked actions (such as Copy Video Link) work natively.
     * Otherwise returns {@code null}.
     */
    public static Object promoteUnifiedCardMedia(Object existingMedia, Object legacyCard, Object canonicalPost) {
        if (legacyCard == null || existingMedia == null || canonicalPost == null) {
            return null;
        }
        if (!settingSupplier.getAsBoolean()) {
            return null;
        }
        if (!(existingMedia instanceof List<?> list) || !list.isEmpty()) {
            return null;
        }

        Config cfg = getConfig();
        if (cfg == null) {
            return null;
        }

        Object video = extractSingleVideo(legacyCard, cfg);
        if (video == null) {
            return null;
        }

        Object result = appendToImmutableList(existingMedia, video, cfg);
        if (result == null) {
            return null;
        }

        Object postId = getFieldValueQuietly(canonicalPost, cfg.postIdField);
        ensureSourcePostIdentifier(video, postId, cfg);
        ensureMediaEntity(canonicalPost, video, postId, cfg);
        return result;
    }

    private static void ensureSourcePostIdentifier(Object video, Object postId, Config cfg) {
        if (postId == null || cfg.sourcePostIdField == null || cfg.sourcePostIdField.isEmpty()) {
            return;
        }
        try {
            Field sourcePostIdField = findField(video.getClass(), cfg.sourcePostIdField);
            if (sourcePostIdField == null) {
                return;
            }
            sourcePostIdField.setAccessible(true);
            if (sourcePostIdField.get(video) == null) {
                sourcePostIdField.set(video, postId);
            }
        } catch (Throwable ignored) {
            // Best-effort only; video promotion still succeeds without it.
        }
    }

    /**
     * Populates {@code entityList.media} with a {@code MediaEntity} matching {@code video.mediaId}
     * when absent, because X's long-press menu builder only adds Copy Video Link if a matching
     * {@code MediaEntity} with an {@code expandedUrl} exists in {@code CanonicalPost.entityList}.
     */
    private static void ensureMediaEntity(Object canonicalPost, Object video, Object postId, Config cfg) {
        if (postId == null
            || cfg.entityListField == null || cfg.entityListField.isEmpty()
            || cfg.entityListMediaField == null || cfg.entityListMediaField.isEmpty()
            || cfg.mediaEntityClass == null || cfg.mediaEntityClass.isEmpty()
            || cfg.videoMediaIdField == null || cfg.videoMediaIdField.isEmpty()
            || cfg.postIdValueField == null || cfg.postIdValueField.isEmpty()
        ) {
            return;
        }
        try {
            Object mediaIdObj = getFieldValue(video, cfg.videoMediaIdField);
            if (!(mediaIdObj instanceof String mediaId) || mediaId.isEmpty()) {
                return;
            }
            Object postIdVal = getFieldValue(postId, cfg.postIdValueField);
            if (postIdVal == null) {
                return;
            }
            Object entityList = getFieldValue(canonicalPost, cfg.entityListField);
            if (entityList == null) {
                return;
            }
            Field mediaListField = findField(entityList.getClass(), cfg.entityListMediaField);
            if (mediaListField == null) {
                return;
            }
            mediaListField.setAccessible(true);
            Object currentMediaObj = mediaListField.get(entityList);
            List<Object> updated = new ArrayList<>();
            if (currentMediaObj instanceof List<?> existing) {
                for (Object entry : existing) {
                    if (entry != null) {
                        Object entryId = getFieldValue(entry, cfg.mediaEntityIdField);
                        if (mediaId.equals(entryId)) {
                            return; // Already present.
                        }
                    }
                    updated.add(entry);
                }
            }

            String fullUrl = "https://x.com/i/status/" + postIdVal + "/video/1";
            String displayUrl = "x.com/i/status/" + postIdVal + "/video/1";
            Class<?> mediaEntityCls = Class.forName(
                cfg.mediaEntityClass,
                false,
                entityList.getClass().getClassLoader()
            );
            Constructor<?> ctor = mediaEntityCls.getConstructor(
                int.class, int.class,
                String.class, String.class, String.class, String.class, String.class
            );
            Object mediaEntity = ctor.newInstance(0, 0, mediaId, displayUrl, fullUrl, fullUrl, null);
            updated.add(mediaEntity);
            mediaListField.set(entityList, Collections.unmodifiableList(updated));
        } catch (Throwable ignored) {
            // Best-effort only; video playback promotion still succeeds without it.
        }
    }

    private static Object extractSingleVideo(Object legacyCard, Config cfg) {
        try {
            Object bindingsObj = getFieldValue(legacyCard, cfg.legacyCardBindingsField);
            if (!(bindingsObj instanceof List<?> bindings)) {
                return null;
            }

            for (Object binding : bindings) {
                if (binding == null) {
                    continue;
                }
                Object key = getFieldValue(binding, cfg.bindingKeyField);
                if (!"unified_card".equals(key)) {
                    continue;
                }
                Object value = getFieldValue(binding, cfg.bindingValueField);
                if (value == null) {
                    continue;
                }
                Object typeNameObj = getFieldValue(value, cfg.unifiedCardTypeNameField);
                if (!(typeNameObj instanceof String typeName) || !SINGLE_VIDEO_CARD_TYPES.contains(typeName)) {
                    return null;
                }
                Object cardData = getFieldValue(value, cfg.unifiedCardValueField);
                if (cardData == null) {
                    return null;
                }
                if (cfg.unifiedCardDataClass != null && !cfg.unifiedCardDataClass.equals(cardData.getClass().getName())) {
                    return null;
                }
                Object layout = getFieldValue(cardData, cfg.layoutField);
                if (layout == null) {
                    return null;
                }
                Object componentsObj = layout.getClass().getMethod(cfg.layoutComponentsMethod).invoke(layout);
                if (!(componentsObj instanceof List<?> components)) {
                    return null;
                }

                Object foundVideo = null;
                for (Object component : components) {
                    if (component == null) {
                        continue;
                    }
                    Object media = findMediaVideo(component, cfg);
                    if (media != null) {
                        if (foundVideo != null) {
                            // More than one video component; don't flatten multi-video cards.
                            return null;
                        }
                        foundVideo = media;
                    }
                }
                return foundVideo;
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }

    private static Object findMediaVideo(Object component, Config cfg) {
        try {
            if (!cfg.mediaComponentClass.equals(component.getClass().getName())) {
                return null;
            }
            Object mediaObj = getFieldValue(component, cfg.mediaComponentMediaField);
            if (mediaObj == null || !cfg.unifiedVideoClass.equals(mediaObj.getClass().getName())) {
                return null;
            }
            Object video = getFieldValue(mediaObj, cfg.unifiedVideoMediaField);
            if (video != null && cfg.mediaContentVideoClass.equals(video.getClass().getName())) {
                return video;
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }

    private static Object appendToImmutableList(Object existingList, Object item, Config cfg) {
        try {
            Class<?> cls = existingList.getClass();
            Class<?> requiredInterface = null;
            if (cfg.mediaListInterface != null && !cfg.mediaListInterface.isEmpty()) {
                requiredInterface = Class.forName(cfg.mediaListInterface, false, cls.getClassLoader());
            }
            Method method = addAllMethod;
            if (method != null && cachedListClass == cls) {
                Object result = method.invoke(existingList, Collections.singletonList(item));
                if (isSingleElementResult(result, item, requiredInterface)) {
                    return result;
                }
                return null;
            }
            if (addAllLookupFailed && cachedListClass == cls) {
                return null;
            }
            List<Object> singleton = Collections.singletonList(item);
            for (Method candidate : cls.getMethods()) {
                Class<?>[] params = candidate.getParameterTypes();
                if (params.length != 1 || params[0] != Collection.class) {
                    continue;
                }
                Class<?> ret = candidate.getReturnType();
                if (!List.class.isAssignableFrom(ret)) {
                    continue;
                }
                if (requiredInterface != null && !requiredInterface.isAssignableFrom(ret)) {
                    continue;
                }
                Object result = candidate.invoke(existingList, singleton);
                if (isSingleElementResult(result, item, requiredInterface)) {
                    cachedListClass = cls;
                    addAllMethod = candidate;
                    addAllLookupFailed = false;
                    return result;
                }
            }
            cachedListClass = cls;
            addAllLookupFailed = true;
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isSingleElementResult(Object result, Object expectedItem, Class<?> requiredInterface) {
        if (requiredInterface != null && !requiredInterface.isInstance(result)) {
            return false;
        }
        if (!(result instanceof List<?> list) || list.size() != 1) {
            return false;
        }
        return list.get(0) == expectedItem;
    }

    private static Object getFieldValueQuietly(Object obj, String name) {
        if (obj == null || name == null || name.isEmpty()) {
            return null;
        }
        try {
            return getFieldValue(obj, name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object getFieldValue(Object obj, String name) throws Exception {
        Field f = findField(obj.getClass(), name);
        if (f == null) {
            return null;
        }
        f.setAccessible(true);
        return f.get(obj);
    }

    private static Field findField(Class<?> cls, String name) {
        Class<?> current = cls;
        while (current != null && current != Object.class) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }
}
