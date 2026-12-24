/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContextWrapper;
import android.content.Intent;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import app.morphe.extension.crimera.legacydownloader.DownloadRequest;
import app.morphe.extension.crimera.legacydownloader.DownloadRequest.Source;
import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.entity.ImageData;
import app.morphe.extension.instagram.entity.ImageResolution;
import app.morphe.extension.instagram.entity.MediaData;
import app.morphe.extension.instagram.entity.VideoData;
import app.morphe.extension.instagram.entity.VideoResolution;
import app.morphe.extension.instagram.settings.ActivityHook;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class DownloadMediaTest {
    @Test
    public void opensVideoFromTheCurrentScreenWithoutForcingAChooser() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        String url = "https://example.invalid/reel.mp4?token=a%2Bb&dl=1";

        ActivityHook.openMediaExternally(new ContextWrapper(activity), url, true);

        Intent intent = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(Intent.ACTION_VIEW, intent.getAction());
        assertEquals("video/*", intent.getType());
        assertEquals(url, intent.getDataString());
        assertEquals(0, intent.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    @Test
    public void opensImagesFromTheApplicationContextOnlyForWebUrls() {
        var app = RuntimeEnvironment.getApplication();
        Utils.setContext(app);
        ActivityHook.openMediaExternally(app, null, false);
        ActivityHook.openMediaExternally(app, "http-custom://example.invalid/photo.jpg", false);
        assertNull(Shadows.shadowOf(app).getNextStartedActivity());

        String url = "https://example.invalid/photo.jpg?size=large";
        ActivityHook.openMediaExternally(app, url, false);
        Intent intent = Shadows.shadowOf(app).getNextStartedActivity();
        assertEquals(Intent.ACTION_VIEW, intent.getAction());
        assertEquals("image/*", intent.getType());
        assertEquals(url, intent.getDataString());
        assertTrue((intent.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
    }

    @Test
    public void fallsBackToTheSameMediaInTheChooserWhenNoViewerIsFound() {
        var app = RuntimeEnvironment.getApplication();
        Utils.setContext(app);
        ContextWrapper context = new ContextWrapper(app) {
            @Override public void startActivity(Intent intent) {
                if (Intent.ACTION_VIEW.equals(intent.getAction())) throw new ActivityNotFoundException();
                super.startActivity(intent);
            }
        };
        String url = "https://example.invalid/photo.jpg?token=a%2Fb";
        ActivityHook.openMediaExternally(context, url, false);

        Intent chooser = Shadows.shadowOf(app).getNextStartedActivity();
        assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
        Intent view = chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertEquals(Intent.ACTION_VIEW, view.getAction());
        assertEquals("image/*", view.getType());
        assertEquals(url, view.getDataString());
    }

    @Test
    public void rebindingClearsLongPress() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        Utils.setContext(activity.getApplicationContext());
        View button = new View(activity);
        activity.setContentView(button);
        AtomicInteger downloads = new AtomicInteger();
        View.OnLongClickListener listener = view -> {
            downloads.incrementAndGet();
            return true;
        };

        SettingsStatus.downloadMedia = true;
        SharedPref.setBooleanPref(Settings.ENABLE_DIRECT_DOWNLOAD.key, true);
        DownloadUtils.bindDownloadLongClick(button, listener);
        assertTrue(button.isLongClickable());
        assertTrue(button.performLongClick());
        assertEquals(1, downloads.get());

        SharedPref.setBooleanPref(Settings.ENABLE_DIRECT_DOWNLOAD.key, false);
        DownloadUtils.bindDownloadLongClick(button, listener);
        assertFalse(button.isLongClickable());
        assertFalse(button.performLongClick());
        assertEquals(1, downloads.get());

        SharedPref.setBooleanPref(Settings.ENABLE_DIRECT_DOWNLOAD.key, true);
        DownloadUtils.bindDownloadLongClick(button, listener);
        assertTrue(button.isLongClickable());
        SettingsStatus.downloadMedia = false;
        DownloadUtils.bindDownloadLongClick(button, listener);
        assertFalse(button.isLongClickable());
        assertFalse(button.performLongClick());
        assertEquals(1, downloads.get());
    }

    @Test
    public void keepsOnlySameSizeImageAlternatives() {
        String original = "https://example.invalid/selected.jpg";
        String alternative = "https://example.invalid/alternative.jpg";
        ImageData selected = image(original, 1080, 1350);
        MediaData media = new MediaData(null) {
            @Override public ImageData getBestImage() { return selected; }

            @Override
            public List<ImageData> getImageVariants() {
                return List.of(selected, image(null, 1080, 1350),
                        image("https://example.invalid/square.jpg", 1080, 1080),
                        image(alternative, 1080, 1350), image(alternative, 1080, 1350));
            }
        };

        DownloadRequest request = new DownloadRequest(original, null, "photo.jpg");
        DownloadSources.addBestImageFallbacks(request, media);
        assertEquals(original, request.url);
        assertEquals(1, request.sameResolutionFallbacks);
        assertEquals(List.of(new Source(alternative, null)), request.fallbackSources);
    }

    @Test
    public void refreshesSingleFeedPhotosButNotStoriesOrUnidentifiedItems() throws Exception {
        Utils.setContext(RuntimeEnvironment.getApplication());
        SettingsStatus.improveImageViewing = true;
        SharedPref.setBooleanPref(Settings.IMPROVE_IMAGE_VIEWING.key, true);
        try {
            assertNotNull(CarouselImageDownload.forPost(post("feed", false)));
            assertNull(CarouselImageDownload.forPost(post("story", false)));
            assertNull(CarouselImageDownload.forPost(post("clips", false)));
            assertNull(CarouselImageDownload.forPost(post("feed", true)));
            assertNull(CarouselImageDownload.forPost(post(null, false)));
            assertNull(CarouselImageDownload.forPost(post("unknown", false)));
            SharedPref.setBooleanPref(Settings.IMPROVE_IMAGE_VIEWING.key, false);
            assertNull(CarouselImageDownload.forPost(post("feed", false)));
        } finally {
            SettingsStatus.improveImageViewing = false;
        }
    }

    private static MediaData post(String type, boolean video) throws Exception {
        MediaData post = new MediaData(new Object()) {
            @Override public boolean isVideo() { return video; }
            @Override public String getPostID() { return "123"; }
            @Override protected Object modelValue(String key) {
                return "product_type".equals(key) ? type : null;
            }
        };
        Class<?> session = Class.forName("com.instagram.common.session.UserSession");
        ReflectionHelpers.setField(post, "userSession", session.getConstructor().newInstance());
        return post;
    }

    @Test
    public void matchesRefreshedPhotosByIdAcrossReorderedMixedPosts() throws Exception {
        String first = "https://example.invalid/first.jpg";
        String second = "https://example.invalid/second.jpg";
        Map<String, List<ImageResolution>> photos = CarouselImageDownload.photosById(List.of(
                photo("23", second), post("carousel_item", true), photo("17", first), photo("0", first)));
        assertEquals(Set.of("17", "23"), photos.keySet());
        assertEquals(first, photos.get("17").get(0).getUrl());
        assertEquals(second, photos.get("23").get(0).getUrl());
        assertNull(photos.get("absent"));
    }

    private static MediaData photo(String id, String url) {
        return new MediaData(null) {
            @Override public String getPostID() { return id; }
            @Override public boolean isVideo() { return false; }
            @Override public List<ImageData> getImageVariants() { return List.of(image(url, 4096, 2730)); }
        };
    }

    @Test
    public void prefersLargerCarouselPhotoBeforeCachedFeedAlternatives() {
        String feed = "https://example.invalid/feed.jpg";
        Source cached = new Source("https://example.invalid/cached.jpg", null);
        String full = "https://example.invalid/full.jpg";
        String backup = "https://example.invalid/backup.jpg";
        DownloadRequest request = new DownloadRequest(feed, null, "photo.jpg");
        request.fallbackSources.add(cached);
        request.sameResolutionFallbacks = 1;

        List<ImageResolution> larger = ImageResolution.group(List.of(
                image("https://example.invalid/crop.jpg", 4096, 4096),
                image(full, 4096, 2730), image(backup, 4096, 2730)));
        DownloadSources.preferLargerImage(request, 1080, 720, larger);

        assertEquals(full, request.url);
        assertEquals(1, request.sameResolutionFallbacks);
        assertEquals(List.of(new Source(backup, null), new Source(feed, null), cached), request.fallbackSources);
        assertTrue(request.qualitySources.isEmpty());
    }

    @Test
    public void keepsFeedSourcesWhenRefreshFailsOrChangesCrop() {
        String feed = "https://example.invalid/feed.jpg";
        Source cached = new Source("https://example.invalid/cached.jpg", null);
        DownloadRequest request = new DownloadRequest(feed, null, "photo.jpg");
        request.fallbackSources.add(cached);
        request.sameResolutionFallbacks = 1;

        DownloadSources.preferLargerImage(request, 1080, 720, null);
        DownloadSources.preferLargerImage(request, 1080, 720, ImageResolution.group(List.of(
                image("https://example.invalid/square.jpg", 4096, 4096),
                image("https://example.invalid/same.jpg", 1080, 720),
                image("https://example.invalid/small.jpg", 540, 360))));
        assertEquals(feed, request.url);
        assertEquals(1, request.sameResolutionFallbacks);
        assertEquals(List.of(cached), request.fallbackSources);

        String full = "https://example.invalid/full.jpg";
        DownloadSources.preferLargerImage(request, 1080, 720,
                ImageResolution.group(List.of(image(full, 4096, 2730))));
        assertEquals(full, request.url);
        assertEquals(0, request.sameResolutionFallbacks);
        assertEquals(List.of(new Source(feed, null), cached), request.fallbackSources);
    }

    private static ImageData image(String url, int width, int height) {
        return new ImageData(null) {
            @Override public Integer getWidth() { return width; }
            @Override public Integer getHeight() { return height; }

            @Override
            public String getUrl() throws IOException {
                if (url == null) throw new IOException("Unreadable image");
                return url;
            }
        };
    }

    @Test
    public void prefersHighFrameRateAtSelectedResolutionBeforeCachedAlternatives() throws Exception {
        Utils.setContext(RuntimeEnvironment.getApplication());
        SharedPref.setBooleanPref(Settings.PREFER_DASH_FORMAT.key, true);
        MediaData video = new MediaData(null) {
            @Override protected Object modelValue(String key) {
                if (!"video_dash_manifest".equals(key)) return null;
                return "<MPD><Period><AdaptationSet mimeType=\"video/mp4\" codecs=\"avc1\" frameRate=\"60000/1001\">"
                        + "<Representation width=\"1080\" height=\"1920\" frameRate=\"30\" bandwidth=\"3000\"><BaseURL>standard</BaseURL></Representation>"
                        + "<Representation width=\"1080\" height=\"1920\" bandwidth=\"2000\"><BaseURL>smooth</BaseURL></Representation>"
                        + "<Representation width=\"720\" height=\"1280\"><BaseURL>small</BaseURL></Representation>"
                        + "</AdaptationSet><AdaptationSet mimeType=\"audio/mp4\" codecs=\"mp4a.40.2\">"
                        + "<Representation><BaseURL>sound</BaseURL></Representation></AdaptationSet></Period></MPD>";
            }
            @Override public List<VideoData> getVideoVariants() {
                return List.of(regularVideo("cached", 1080, 1920));
            }
        };
        List<VideoResolution> sizes = DownloadSources.videoResolutions(video);
        assertEquals(2, sizes.size());
        assertEquals(1080, sizes.get(0).shortSide());
        Source smooth = new Source("smooth", "sound");
        Source standard = new Source("standard", "sound");
        Source cached = new Source("cached", null);
        for (String type : List.of("feed", "carousel_container", "clips", "story")) {
            MediaData root = post(type, true);
            assertEquals(type, List.of(smooth, cached, standard), videoSources(root, video, sizes.get(0)));
            assertEquals(List.of(new Source("small", "sound")), videoSources(root, video, sizes.get(1)));
        }
        assertEquals(List.of(cached, standard, smooth), videoSources(post(null, true), video, sizes.get(0)));
    }

    private static VideoData regularVideo(String url, int width, int height) {
        return new VideoData(null) {
            @Override public Integer getWidth() { return width; }
            @Override public Integer getHeight() { return height; }
            @Override public double getFrameRate() { return 30; }
            @Override public String getUrl() { return url; }
        };
    }

    private static List<Source> videoSources(MediaData root, MediaData media, VideoResolution selected) throws Exception {
        DownloadRequest request = new DownloadRequest(selected.getUrl(), null, "video.mp4");
        request.audioUrl = selected.getAudioUrl();
        request.localSource = url -> url.equals("cached") ? new ByteArrayInputStream(new byte[1]) : null;
        DownloadSources.addVideoSources(request, root, media, selected);
        request.prepareQualitySources.run();
        return request.sourcesByNetworkCost();
    }

    @Test
    public void disablingDashKeepsUncachedTracksOutOfTheDownload() throws Exception {
        Utils.setContext(RuntimeEnvironment.getApplication());
        SharedPref.setBooleanPref(Settings.PREFER_DASH_FORMAT.key, false);
        MediaData video = new MediaData(null) {
            @Override protected Object modelValue(String key) {
                if ("product_type".equals(key)) return "feed";
                if (!"video_dash_manifest".equals(key)) return null;
                return "<MPD><Period><AdaptationSet mimeType=\"video/mp4\" codecs=\"avc1\">"
                        + "<Representation width=\"720\" height=\"1280\" frameRate=\"60\"><BaseURL>remote</BaseURL></Representation>"
                        + "</AdaptationSet><AdaptationSet mimeType=\"audio/mp4\" codecs=\"mp4a.40.2\">"
                        + "<Representation><BaseURL>sound</BaseURL></Representation></AdaptationSet></Period></MPD>";
            }

            @Override public List<VideoData> getVideoVariants() {
                return List.of(regularVideo("regular", 720, 1280));
            }
        };
        try {
            assertEquals(List.of(new Source("regular", null)),
                    videoSources(video, video, DownloadSources.videoResolutions(video).get(0)));
        } finally {
            SharedPref.setBooleanPref(Settings.PREFER_DASH_FORMAT.key, true);
        }
    }

    @Test
    public void keepsUsableVideosWhenOptionalFrameRatesAreInvalid() {
        assertTrue(videoWithoutSoundTrack(null).getDashVideos().isEmpty());
        assertTrue(videoWithoutSoundTrack(true).getDashVideos().isEmpty());
        var videos = videoWithoutSoundTrack(false).getDashVideos();
        assertEquals(3, videos.size());
        assertEquals(0, videos.get(0).getFrameRate(), 0);
        assertEquals(0, videos.get(1).getFrameRate(), 0);
        assertEquals(59.94, videos.get(2).getFrameRate(), 0.001);
    }

    private static MediaData videoWithoutSoundTrack(Boolean hasAudio) {
        return new MediaData(null) {
            @Override protected Object modelValue(String key) {
                if ("has_audio".equals(key)) return hasAudio;
                if (!"video_dash_manifest".equals(key)) return null;
                return "<MPD><Period><AdaptationSet mimeType=\"video/mp4\" codecs=\"avc1\">"
                        + "<Representation frameRate=\"60/0\"><BaseURL>a</BaseURL></Representation>"
                        + "<Representation frameRate=\"bad\"><BaseURL>b</BaseURL></Representation>"
                        + "<Representation frameRate=\"59.94\"><BaseURL>c</BaseURL></Representation>"
                        + "</AdaptationSet></Period></MPD>";
            }
        };
    }

    @Test
    public void keepsBestRankForDuplicateTracksAndUsesCacheWithinTies() {
        Source pair = new Source("video", "audio");
        Source peer = new Source("other", "audio");
        Source cached = new Source("cached", null);
        DownloadRequest request = new DownloadRequest(pair.url, null, "video.mp4");
        request.addQualitySource(pair, 0);
        request.addQualitySource(peer, 0);
        request.addQualitySource(cached, 1);
        request.addQualitySource(new Source("video", "audio", true), 2);
        request.qualitySources.add(new Source("video", "audio"));
        request.localSource = url -> url.equals("other") || url.equals("cached")
                ? new ByteArrayInputStream(new byte[1]) : null;

        assertEquals(List.of(peer, pair, cached), request.sourcesByNetworkCost());
        request.qualitySources.remove(peer);
        assertEquals(List.of(pair, cached), request.sourcesByNetworkCost());
    }

    @Test
    public void requiresBothTracksForLocalVideo() {
        Source cachedPair = new Source("video", "audio", true);
        Source regular = new Source("regular", null);
        Source backup = new Source("backup", null);
        DownloadRequest request = new DownloadRequest(regular.url, null, "video.mp4");
        request.qualitySources.addAll(List.of(regular, cachedPair, backup));

        request.localSource = url -> url.equals("video") ? new ByteArrayInputStream(new byte[1]) : null;
        assertEquals(List.of(regular, backup), request.sourcesByNetworkCost());

        request.localSource = url -> url.equals("video") || url.equals("audio")
                ? new ByteArrayInputStream(new byte[1]) : null;
        assertEquals(List.of(cachedPair, regular, backup), request.sourcesByNetworkCost());
    }
}
