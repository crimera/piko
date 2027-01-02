/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.download;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.morphe.extension.crimera.PikoUtils;
import app.morphe.extension.crimera.legacydownloader.DownloadRequest;
import app.morphe.extension.instagram.entity.DashVideoData;
import app.morphe.extension.instagram.entity.ImageResolution;
import app.morphe.extension.instagram.entity.MediaData;
import app.morphe.extension.instagram.entity.MediaInterface;
import app.morphe.extension.instagram.entity.VideoData;
import app.morphe.extension.instagram.entity.VideoResolution;
import app.morphe.extension.instagram.entity.VideoVariant;
import app.morphe.extension.instagram.utils.Pref;

final class DownloadSources {
    private DownloadSources() {}

    static List<VideoResolution> videoResolutions(MediaData media) throws Exception {
        List<VideoVariant> videos = new ArrayList<>();
        if (Pref.preferDashFormat()) videos.addAll(media.getDashVideos());
        List<VideoData> progressive = media.getVideoVariants();
        if (progressive != null) videos.addAll(progressive);
        return VideoResolution.group(videos);
    }

    static void addBestImageFallbacks(DownloadRequest request, MediaData media) {
        addBestImageFallbacks(request, media, null);
    }

    static void addBestImageFallbacks(DownloadRequest request, MediaData media, CarouselImageDownload carousel) {
        try {
            MediaInterface image = media.getBestImage();
            if (image != null && request.url != null && request.url.equals(image.getUrl())) {
                Integer width = image.getWidth();
                Integer height = image.getHeight();
                addImageFallbacks(request, media, width, height);
                request.sameResolutionFallbacks = request.fallbackSources.size();
                if (carousel != null) carousel.prepare(request, media.getPostID(), width, height);
            }
        } catch (Exception | LinkageError ignored) {
            // The download can still use the selected image URL if fallback lookup fails.
        }
    }

    static void preferLargerImage(DownloadRequest request, int width, int height, List<ImageResolution> sizes) {
        if (sizes == null) return;
        for (ImageResolution larger : sizes) {
            if (larger.getWidth() <= width || larger.getHeight() <= height) continue;
            double expected = (double) larger.getHeight() * width;
            if (Math.abs((double) larger.getWidth() * height - expected) > expected * MediaData.ROUNDING_TOLERANCE) continue;

            List<String> urls = larger.getCandidateUrls();
            if (urls.contains(request.url)) continue;
            // Only peers of the new size may be selected from cache before trying the network.
            request.fallbackSources.add(0, new DownloadRequest.Source(request.url, null));
            for (int i = 1; i < urls.size(); i++) {
                request.fallbackSources.add(i - 1, new DownloadRequest.Source(urls.get(i), null));
            }
            request.url = larger.getUrl();
            request.sameResolutionFallbacks = urls.size() - 1;
            return;
        }
    }

    static void addFinalImageFallbacks(DownloadRequest request, MediaData mediaData,
                                              MediaInterface image) {
        if (image == null || request.fallbackUrl == null) return;
        try {
            if (!request.fallbackUrl.equals(image.getUrl())) return;
            DownloadRequest fallback = new DownloadRequest(request.fallbackUrl, request.subFolder, request.fileName);
            addImageFallbacks(fallback, mediaData, image.getWidth(), image.getHeight());
            Set<String> seen = new HashSet<>();
            seen.add(request.url);
            seen.add(request.fallbackUrl);
            for (DownloadRequest.Source source : request.fallbackSources) seen.add(source.url);
            fallback.fallbackSources.removeIf(source -> !seen.add(source.url));
            if (fallback.fallbackSources.isEmpty()) return;
            // Sources run before fallbackUrl, so move the original cover ahead of its new peers.
            request.fallbackSources.add(new DownloadRequest.Source(request.fallbackUrl, null));
            request.fallbackSources.addAll(fallback.fallbackSources);
            request.fallbackUrl = null;
        } catch (Exception | LinkageError ignored) {
            // Keep the legacy fallback if its dimensions or optional peers cannot be read.
        }
    }

    private static void addImageFallbacks(DownloadRequest request, MediaData mediaData,
                                          Integer width, Integer height) {
        if (request.url != null && request.url.equals(request.fallbackUrl)) request.fallbackUrl = null;
        if (width == null || height == null || width <= 0 || height <= 0) return;
        try {
            Set<String> seen = new HashSet<>();
            seen.add(request.url);
            seen.add(request.fallbackUrl);
            for (ImageResolution resolution : ImageResolution.group(mediaData.getImageVariants())) {
                if (!width.equals(resolution.getWidth()) || !height.equals(resolution.getHeight())) continue;
                for (String url : resolution.getCandidateUrls()) {
                    if (seen.add(url)) request.fallbackSources.add(new DownloadRequest.Source(url, null));
                }
                break;
            }
        } catch (Exception | LinkageError ignored) {
            // Keep the initial image and legacy fallback when alternatives cannot be read.
        }
    }

    static void addVideoSources(DownloadRequest request, MediaData post, MediaData media, MediaInterface selected) {
        boolean allowDash = Pref.preferDashFormat();
        boolean preferQuality = allowDash && post.getKnownPostType() != null;
        try {
            List<VideoVariant> videos = new ArrayList<>();
            if (selected instanceof VideoResolution) {
                videos.addAll(((VideoResolution) selected).getCandidates());
                if (!allowDash) {
                    for (DashVideoData dash : media.getDashVideos()) {
                        if (dash.shortSide() == selected.shortSide()) videos.add(dash);
                    }
                }
            } else if (selected instanceof VideoVariant) {
                videos.add((VideoVariant) selected);
            } else {
                List<VideoData> progressive = media.getVideoVariants();
                if (progressive != null) videos.addAll(progressive);
                videos.addAll(media.getDashVideos());
            }
            for (VideoVariant video : videos) {
                if (video instanceof DashVideoData) request.dashVideoUrls.add(video.getUrl());
            }
            List<VideoResolution> resolutions = VideoResolution.group(videos);
            request.prepareQualitySources = () -> {
                int rank = 0;
                for (VideoResolution resolution : resolutions) {
                    List<VideoVariant> candidates = resolution.getCandidates();
                    if (candidates.size() > 1) {
                        for (VideoVariant candidate : candidates) {
                            if (!(candidate instanceof VideoData)) continue;
                            try (InputStream cached = request.localSource.open(candidate.getUrl())) {
                                ((VideoData) candidate).readCachedQuality(cached);
                            } catch (Exception | LinkageError ignored) {
                                // Quality is optional. Keep the URL even if its local header disappeared.
                            }
                        }
                    }
                    for (List<VideoVariant> tier : resolution.qualityTiers(preferQuality)) {
                        for (VideoVariant candidate : tier) {
                            try {
                                DownloadRequest.Source source = new DownloadRequest.Source(candidate.getUrl(),
                                        candidate.getAudioUrl(), !allowDash && candidate instanceof DashVideoData);
                                if (preferQuality) request.addQualitySource(source, rank);
                                else request.qualitySources.add(source);
                            } catch (Exception | LinkageError ignored) {
                                // An unreadable rendition must not hide the other candidates.
                            }
                        }
                        rank++;
                    }
                }
                // Some posts expose a playable URL without a readable rendition list.
                if (request.url != null && !request.url.isEmpty()) {
                    request.qualitySources.add(new DownloadRequest.Source(request.url, request.audioUrl));
                }
            };
        } catch (Exception | LinkageError e) {
            PikoUtils.logger(e);
        }
    }
}
