/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.dm;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.content.Context;
import android.net.Uri;
import android.text.format.DateFormat;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.morphe.extension.instagram.db.PikoMessageDb.DeletedMessage;
import app.morphe.extension.instagram.utils.MediaUrls;

/** Pure grouping, classification, and formatting helpers for deleted DM history. */
final class DeletedMessageSupport {

    static final String FILTER_ALL = "all";
    static final String FILTER_MEDIA = "media";
    static final String FILTER_REELS = "reels";
    static final String FILTER_TEXT = "text";

    enum MediaKind {
        TEXT,
        IMAGE,
        VIDEO,
        REEL,
        POST,
        VOICE,
        GIF,
        STORY,
        LINK
    }

    static final class ChatThread {
        final String threadKey;
        final String threadId;
        final String title;
        final String subtitle;
        final String avatarUrl;
        final boolean isGroup;
        final long latestTimestampMs;
        final DeletedMessage latestMessage;
        final List<DeletedMessage> messages;

        ChatThread(
                String threadKey,
                String threadId,
                String title,
                String subtitle,
                String avatarUrl,
                boolean isGroup,
                long latestTimestampMs,
                DeletedMessage latestMessage,
                List<DeletedMessage> messages
        ) {
            this.threadKey = threadKey;
            this.threadId = threadId;
            this.title = title;
            this.subtitle = subtitle;
            this.avatarUrl = avatarUrl;
            this.isGroup = isGroup;
            this.latestTimestampMs = latestTimestampMs;
            this.latestMessage = latestMessage;
            this.messages = messages;
        }
    }

    private DeletedMessageSupport() {}

    static String threadKeyOf(DeletedMessage msg) {
        if (msg == null) return "unknown";
        if (!isBlank(msg.threadId)) return "thread:" + msg.threadId.trim();
        if (!isBlank(msg.senderId)) return "sender:" + msg.senderId.trim();
        if (!isBlank(msg.senderUsername)) return "user:" + msg.senderUsername.trim().toLowerCase(Locale.ROOT);
        return "msg:" + msg.messageId;
    }

    static String senderHandle(DeletedMessage msg) {
        if (msg == null) return str("piko_unknown");
        if (!isBlank(msg.senderUsername)) return "@" + msg.senderUsername;
        if (!isBlank(msg.senderId)) return "@" + msg.senderId;
        return str("piko_unknown");
    }

    static String senderDisplayTitle(DeletedMessage msg) {
        if (msg == null) return str("piko_unknown");
        if (!isBlank(msg.senderFullName)) return msg.senderFullName;
        return senderHandle(msg);
    }

    static MediaKind classify(DeletedMessage msg) {
        if (msg == null) return MediaKind.TEXT;
        String url = msg.effectiveMediaUrl();
        String type = msg.messageType != null ? msg.messageType.trim().toLowerCase(Locale.ROOT) : "";

        if ("voice_media".equals(type) || "audio".equals(type) || isAudioUrl(url)) {
            return MediaKind.VOICE;
        }
        if ("animated_media".equals(type) || isGifUrl(url)) {
            return MediaKind.GIF;
        }
        if ("clip".equals(type) || "xma_clip".equals(type) || "reel_share".equals(type)
                || (url != null && (url.contains("instagram.com/reel/") || url.contains("instagram.com/reels/")))) {
            return MediaKind.REEL;
        }
        if ("story_share".equals(type)) {
            return MediaKind.STORY;
        }
        if ("media_share".equals(type) || "xma_media_share".equals(type)
                || (url != null && (url.contains("instagram.com/p/") || url.contains("instagram.com/tv/")))) {
            return MediaKind.POST;
        }
        if ("video".equals(type) || MediaUrls.isVideo(url)) {
            return MediaKind.VIDEO;
        }
        if ("media".equals(type) || "image".equals(type) || "raven_media".equals(type)
                || "visual_media".equals(type) || isImageUrl(url)) {
            return MediaKind.IMAGE;
        }
        if ("link".equals(type) || type.startsWith("xma") || (url != null && url.startsWith("http"))) {
            return MediaKind.LINK;
        }
        return MediaKind.TEXT;
    }

    static boolean isInstagramPermalink(String url) {
        if (url == null) return false;
        return url.contains("instagram.com/reel/")
                || url.contains("instagram.com/reels/")
                || url.contains("instagram.com/p/")
                || url.contains("instagram.com/tv/");
    }

    static boolean isAudioUrl(String url) {
        if (url == null) return false;
        String path = Uri.parse(url).getPath();
        return path != null && path.matches("(?i).*\\.(m4a|aac|mp3|ogg|opus|wav)$");
    }

    static boolean isGifUrl(String url) {
        if (url == null) return false;
        String path = Uri.parse(url).getPath();
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(".gif");
    }

    static boolean isImageUrl(String url) {
        if (url == null) return false;
        String path = Uri.parse(url).getPath();
        return path != null && path.matches("(?i).*\\.(jpg|jpeg|png|webp|heic|heif|avif)$");
    }

    static String guessExtension(String url, String type) {
        if (url != null) {
            String path = Uri.parse(url).getPath();
            Matcher m = Pattern
                    .compile("(?i)\\.(jpg|jpeg|webp|heic|png|mp4|mov|m4a|aac|mp3|ogg|gif)$")
                    .matcher(path != null ? path : "");
            if (m.find()) return "." + m.group(1).toLowerCase(Locale.ROOT);
        }
        if ("voice_media".equals(type) || "audio".equals(type)) return ".m4a";
        if ("video".equals(type) || "clip".equals(type) || "xma_clip".equals(type)) return ".mp4";
        if ("animated_media".equals(type)) return ".gif";
        return ".jpg";
    }

    static String mediaKindName(DeletedMessage msg) {
        MediaKind kind = classify(msg);
        String type = msg != null && msg.messageType != null ? msg.messageType.trim().toLowerCase(Locale.ROOT) : "";
        switch (kind) {
            case IMAGE:
                return "raven_media".equals(type)
                        ? str("piko_media_disappearing_photo")
                        : str("piko_media_photo");
            case VIDEO: return str("piko_media_video");
            case REEL:  return str("piko_media_reel");
            case POST:  return str("piko_media_post");
            case VOICE: return str("piko_media_voice");
            case GIF:   return str("piko_media_gif");
            case STORY: return str("piko_media_story");
            case LINK:  return str("piko_media_link");
            case TEXT:
            default:
                return !type.isEmpty() && !"text".equals(type) && !"unknown".equals(type)
                        ? type : str("piko_media_unknown");
        }
    }

    static String mediaLabel(DeletedMessage msg) {
        return "[" + mediaKindName(msg) + "]";
    }

    static String snippetForInbox(DeletedMessage msg) {
        if (msg == null) return "";
        String text = msg.effectiveText();
        MediaKind kind = classify(msg);
        if (kind == MediaKind.TEXT) {
            if (!isBlank(text)) return text;
            return !isBlank(msg.messageType) && !"text".equalsIgnoreCase(msg.messageType)
                    ? "[" + msg.messageType + "]"
                    : str("piko_media_deleted_generic");
        }
        String label = mediaKindName(msg);
        if (!isBlank(text)) {
            return label + " · " + text;
        }
        return label;
    }

    static boolean matchesFilter(DeletedMessage msg, String filterTab) {
        if (filterTab == null || FILTER_ALL.equals(filterTab)) return true;
        MediaKind kind = classify(msg);
        if (FILTER_TEXT.equals(filterTab)) return kind == MediaKind.TEXT;
        if (FILTER_REELS.equals(filterTab)) return kind == MediaKind.REEL || kind == MediaKind.POST || kind == MediaKind.VIDEO;
        if (FILTER_MEDIA.equals(filterTab)) return kind != MediaKind.TEXT;
        return true;
    }

    static boolean matchesQuery(DeletedMessage msg, String lowerQuery) {
        if (lowerQuery == null || lowerQuery.isEmpty()) return true;
        return containsIgnoreCase(msg.senderUsername, lowerQuery)
                || containsIgnoreCase(msg.senderFullName, lowerQuery)
                || containsIgnoreCase(msg.senderId, lowerQuery)
                || containsIgnoreCase(msg.threadTitle, lowerQuery)
                || containsIgnoreCase(msg.threadId, lowerQuery)
                || containsIgnoreCase(msg.content, lowerQuery)
                || containsIgnoreCase(msg.mediaUrl, lowerQuery)
                || containsIgnoreCase(mediaKindName(msg), lowerQuery);
    }

    static List<ChatThread> buildThreads(List<DeletedMessage> allMessages, String query, String filterTab) {
        return buildThreads(allMessages, query, filterTab, null);
    }

    static List<ChatThread> buildThreads(List<DeletedMessage> allMessages, String query,
                                         String filterTab, String viewerIdFilter) {
        if (allMessages == null || allMessages.isEmpty()) return Collections.emptyList();
        String lowerQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String cleanViewerFilter = isBlank(viewerIdFilter) ? null : viewerIdFilter.trim();

        Map<String, List<DeletedMessage>> grouped = new LinkedHashMap<>();
        for (DeletedMessage msg : allMessages) {
            if (cleanViewerFilter != null && !isBlank(msg.viewerId)
                    && !cleanViewerFilter.equals(msg.viewerId.trim())) {
                continue;
            }
            if (!matchesFilter(msg, filterTab)) continue;
            String key = threadKeyOf(msg);
            List<DeletedMessage> bucket = grouped.get(key);
            if (bucket == null) {
                bucket = new ArrayList<>();
                grouped.put(key, bucket);
            }
            bucket.add(msg);
        }

        List<ChatThread> threads = new ArrayList<>(grouped.size());
        for (Map.Entry<String, List<DeletedMessage>> entry : grouped.entrySet()) {
            List<DeletedMessage> list = entry.getValue();
            if (!lowerQuery.isEmpty()) {
                boolean anyMatches = false;
                for (DeletedMessage m : list) {
                    if (matchesQuery(m, lowerQuery)) {
                        anyMatches = true;
                        break;
                    }
                }
                if (!anyMatches) continue;
            }

            // Sort oldest-to-newest inside each chat so it reads naturally top-to-bottom like a chat.
            Collections.sort(list, (a, b) -> {
                int cmp = Long.compare(a.timestampMs, b.timestampMs);
                if (cmp != 0) return cmp;
                return String.valueOf(a.messageId).compareTo(String.valueOf(b.messageId));
            });

            DeletedMessage latest = list.get(list.size() - 1);
            Set<String> viewerIds = new LinkedHashSet<>();
            if (cleanViewerFilter != null) viewerIds.add(cleanViewerFilter);
            for (DeletedMessage m : list) {
                if (!isBlank(m.viewerId)) viewerIds.add(m.viewerId.trim());
            }

            Set<String> handles = new LinkedHashSet<>();
            Set<String> otherHandles = new LinkedHashSet<>();
            String bestName = null;
            String otherBestName = null;
            String avatarUrl = null;
            String otherAvatarUrl = null;
            String threadAvatarUrl = null;
            String groupTitle = null;
            boolean groupFlag = false;
            String rawThreadId = latest.threadId;
            for (int i = list.size() - 1; i >= 0; i--) {
                DeletedMessage m = list.get(i);
                boolean isViewerSender = !isBlank(m.senderId) && viewerIds.contains(m.senderId.trim());
                if (bestName == null && !isBlank(m.senderFullName)) bestName = m.senderFullName;
                if (avatarUrl == null && !isBlank(m.senderAvatarUrl)) avatarUrl = m.senderAvatarUrl;
                if (threadAvatarUrl == null && !isBlank(m.threadAvatarUrl)) threadAvatarUrl = m.threadAvatarUrl;
                if (groupTitle == null && !isBlank(m.threadTitle)) groupTitle = m.threadTitle;
                if (m.isGroup) groupFlag = true;
                String handle = !isBlank(m.senderUsername) ? "@" + m.senderUsername
                        : (!isBlank(m.senderId) ? "@" + m.senderId : null);
                if (handle != null) handles.add(handle);
                if (!isViewerSender) {
                    if (otherBestName == null && !isBlank(m.senderFullName)) otherBestName = m.senderFullName;
                    if (otherAvatarUrl == null && !isBlank(m.senderAvatarUrl)) otherAvatarUrl = m.senderAvatarUrl;
                    if (handle != null) otherHandles.add(handle);
                }
                if (isBlank(rawThreadId) && !isBlank(m.threadId)) rawThreadId = m.threadId;
            }

            Set<String> displayHandles = !otherHandles.isEmpty() ? otherHandles : handles;
            if (displayHandles.size() > 1 || !isBlank(groupTitle)) {
                groupFlag = true;
            }
            if (isBlank(otherBestName)) otherBestName = bestName;
            if (isBlank(otherAvatarUrl)) otherAvatarUrl = avatarUrl;
            if (groupFlag && !isBlank(threadAvatarUrl)) {
                avatarUrl = threadAvatarUrl;
            } else {
                avatarUrl = !isBlank(otherAvatarUrl) ? otherAvatarUrl : threadAvatarUrl;
            }

            String title;
            String subtitle;
            if (!isBlank(groupTitle)) {
                title = groupTitle.trim();
                subtitle = displayHandles.isEmpty() ? "" : String.join(", ", displayHandles);
            } else if (groupFlag && displayHandles.size() > 1) {
                title = String.join(", ", displayHandles);
                subtitle = "";
            } else {
                String fallbackHandle = displayHandles.isEmpty() ? senderHandle(latest) : displayHandles.iterator().next();
                String chosenName = otherBestName;
                title = !isBlank(chosenName) ? chosenName : fallbackHandle;
                subtitle = !isBlank(chosenName) && !chosenName.equals(fallbackHandle) ? fallbackHandle : "";
            }

            threads.add(new ChatThread(
                    entry.getKey(),
                    rawThreadId,
                    title,
                    subtitle,
                    avatarUrl,
                    groupFlag,
                    latest.timestampMs,
                    latest,
                    list
            ));
        }

        Collections.sort(threads, Comparator.comparingLong((ChatThread t) -> t.latestTimestampMs).reversed());
        return threads;
    }

    static boolean isSameSenderCluster(DeletedMessage first, DeletedMessage second) {
        if (first == null || second == null) return false;
        if (!isSameDay(first.timestampMs, second.timestampMs)) return false;
        if (!isBlank(first.senderId) && !isBlank(second.senderId)) {
            return first.senderId.trim().equals(second.senderId.trim());
        }
        if (!isBlank(first.senderUsername) && !isBlank(second.senderUsername)) {
            return first.senderUsername.trim().equalsIgnoreCase(second.senderUsername.trim());
        }
        return false;
    }

    static boolean isSameDay(long firstMs, long secondMs) {
        if (firstMs <= 0 || secondMs <= 0) return false;
        Calendar a = Calendar.getInstance();
        a.setTimeInMillis(firstMs);
        Calendar b = Calendar.getInstance();
        b.setTimeInMillis(secondMs);
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    static String formatDayHeader(Context context, long timestampMs, long nowMs) {
        if (isSameDay(timestampMs, nowMs)) return str("piko_deleted_today");
        Calendar yesterday = Calendar.getInstance();
        yesterday.setTimeInMillis(nowMs);
        yesterday.add(Calendar.DAY_OF_YEAR, -1);
        if (isSameDay(timestampMs, yesterday.getTimeInMillis())) return str("piko_deleted_yesterday");

        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        String pattern = DateFormat.getBestDateTimePattern(locale, "yMMMd");
        return new SimpleDateFormat(pattern, locale).format(new Date(timestampMs));
    }

    static String formatInboxTime(Context context, long timestampMs, long nowMs) {
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        if (isSameDay(timestampMs, nowMs)) {
            String skeleton = DateFormat.is24HourFormat(context) ? "Hm" : "hm";
            return new SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
                    .format(new Date(timestampMs));
        }
        String pattern = DateFormat.getBestDateTimePattern(locale, "MMMd");
        return new SimpleDateFormat(pattern, locale).format(new Date(timestampMs));
    }

    static String formatMessageTime(Context context, long timestampMs) {
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        String skeleton = DateFormat.is24HourFormat(context) ? "Hm" : "hm";
        return new SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
                .format(new Date(timestampMs));
    }

    static String formatDurationMs(int ms) {
        if (ms <= 0) return "0:00";
        int totalSeconds = ms / 1000;
        int minutes = totalSeconds / 60;
        int seconds = totalSeconds % 60;
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    static int unseenCountForThread(ChatThread thread, int seenCount, long seenTs) {
        if (thread == null || thread.messages == null || thread.messages.isEmpty()) return 0;
        int total = thread.messages.size();
        if (seenTs <= 0L && seenCount <= 0) return total;
        int newerByTs = 0;
        for (int i = 0; i < total; i++) {
            if (thread.messages.get(i).timestampMs > seenTs) {
                newerByTs++;
            }
        }
        return Math.max(newerByTs, Math.max(0, total - seenCount));
    }

    static boolean isExpiredMediaUrl(String url) {
        return MediaUrls.isExpired(url);
    }

    static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static boolean containsIgnoreCase(String haystack, String lowerNeedle) {
        return haystack != null && haystack.toLowerCase(Locale.ROOT).contains(lowerNeedle);
    }
}
