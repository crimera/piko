/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import app.morphe.extension.crimera.legacydownloader.DownloadRequest;
import app.morphe.extension.crimera.legacydownloader.DownloadRequest.Source;
import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.entity.ImageData;
import app.morphe.extension.instagram.entity.ImageResolution;
import app.morphe.extension.instagram.entity.MediaData;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class DownloadMediaTest {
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
    public void prefersLargerCarouselPhotoBeforeCachedFeedAlternatives() {
        String feed = "https://example.invalid/feed.jpg";
        Source cached = new Source("https://example.invalid/cached.jpg", null);
        String full = "https://example.invalid/full.jpg";
        String backup = "https://example.invalid/backup.jpg";
        DownloadRequest request = new DownloadRequest(feed, null, "photo.jpg");
        request.fallbackSources.add(cached);
        request.sameResolutionFallbacks = 1;

        ImageResolution larger = ImageResolution.group(List.of(
                image(full, 4096, 2730), image(backup, 4096, 2730))).get(0);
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
        for (ImageResolution size : ImageResolution.group(List.of(
                image("https://example.invalid/square.jpg", 4096, 4096),
                image("https://example.invalid/same.jpg", 1080, 720),
                image("https://example.invalid/small.jpg", 540, 360)))) {
            DownloadSources.preferLargerImage(request, 1080, 720, size);
        }
        assertEquals(feed, request.url);
        assertEquals(1, request.sameResolutionFallbacks);
        assertEquals(List.of(cached), request.fallbackSources);

        String full = "https://example.invalid/full.jpg";
        DownloadSources.preferLargerImage(request, 1080, 720,
                ImageResolution.group(List.of(image(full, 4096, 2730))).get(0));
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
