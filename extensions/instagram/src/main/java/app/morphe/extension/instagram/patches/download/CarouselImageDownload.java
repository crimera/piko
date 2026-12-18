/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.download;

import com.instagram.common.session.UserSession;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.morphe.extension.crimera.legacydownloader.DownloadRequest;
import app.morphe.extension.instagram.constants.PostType;
import app.morphe.extension.instagram.entity.ImageResolution;
import app.morphe.extension.instagram.entity.MediaData;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.utils.Pref;

public final class CarouselImageDownload {
    private static final int DOWNLOAD_SIZE = 4096;
    private final UserSession session;
    private final String postId;
    private Map<String, List<ImageResolution>> images;
    private List<?> posts;

    private CarouselImageDownload(UserSession session, String postId) {
        this.session = session;
        this.postId = postId;
    }

    static CarouselImageDownload forPost(MediaData post) {
        try {
            if (post == null || post.getUserSession() == null || !SettingsStatus.improveImageViewing
                    || Pref.userAgentScreenSize(0) == 0) return null;
            if (post.getCarouselSize() <= 1 && (post.getKnownPostType() != PostType.POST || post.isVideo())) return null;
            String id = post.getPostID();
            if (!id.isEmpty() && !"0".equals(id)) return new CarouselImageDownload(post.getUserSession(), id);
        } catch (Exception | LinkageError ignored) {
            // The feed URL is sufficient when the parent post cannot be read.
        }
        return null;
    }

    // The patch binds this instance to Instagram's request callback and inline scheduler.
    private static String currentUserAgent() { return null; }
    private void fetch(UserSession session, String id, String userAgent) {}
    public void onResult(Object result) {}

    private static String downloadUserAgent(String original) {
        int size = Pref.userAgentScreenSize(0);
        if (size == 0 || original == null) return null;
        String screen = "dpi; " + size + "x" + size + ";";
        if (!original.contains(screen)) return null;
        return original.replace(screen, "dpi; " + DOWNLOAD_SIZE + "x" + DOWNLOAD_SIZE + ";");
    }

    void prepare(DownloadRequest request, String childId, Integer width, Integer height) {
        if (childId.isEmpty() || "0".equals(childId) || width == null || height == null
                || width <= 0 || height <= 0 || Math.max(width, height) >= DOWNLOAD_SIZE) return;
        // Instagram may update shared feed objects during fetch. Capture the original size and ID now.
        request.prepareQualitySources = () ->
                DownloadSources.preferLargerImage(request, width, height, imageFor(childId));
    }

    private synchronized List<ImageResolution> imageFor(String childId) {
        // Refresh once on the download worker, even if the request fails or some items are missing.
        if (images == null) {
            images = Collections.emptyMap();
            try {
                String agent = downloadUserAgent(currentUserAgent());
                if (agent == null) return null;
                fetch(session, postId, agent);
                if (posts == null) return null;
                for (Object item : posts) {
                    MediaData post = new MediaData(item);
                    if (!postId.equals(post.getPostID())) continue;
                    images = photosById(post.getCarouselMediaData());
                    break;
                }
            } catch (Exception | LinkageError ignored) {
                // Keep the original download sources when the refresh is unavailable.
            } finally {
                posts = null;
            }
        }
        return images.get(childId);
    }

    static Map<String, List<ImageResolution>> photosById(List<MediaData> items) {
        Map<String, List<ImageResolution>> photos = new HashMap<>();
        for (MediaData media : items) {
            try {
                if (media.isVideo()) continue;
                String id = media.getPostID();
                if (id.isEmpty() || "0".equals(id)) continue;
                List<ImageResolution> sizes = ImageResolution.group(media.getImageVariants());
                if (!sizes.isEmpty()) photos.put(id, sizes);
            } catch (Exception | LinkageError ignored) {
                // An unreadable child must not hide the remaining photos.
            }
        }
        return photos;
    }
}
