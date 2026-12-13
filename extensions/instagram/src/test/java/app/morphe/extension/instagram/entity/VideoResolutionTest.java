/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.entity;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import app.morphe.extension.crimera.legacydownloader.MediaType;

public class VideoResolutionTest {
    @Test
    public void keepsUsableAlternatives() throws Exception {
        VideoVariant low = variant("low", Map.of(720, 3.0, 1080, 4.5));
        VideoVariant high = variant("high", Map.of(720, 4.0));
        VideoVariant unreadable = variant(null, Map.of());
        List<VideoResolution> groups = VideoResolution.group(List.of(low, unreadable, high));

        assertEquals(1, groups.size());
        assertEquals(List.of(high, low), groups.get(0).getCandidates());
        assertEquals(high.getUrl(), groups.get(0).getUrl());

        VideoVariant first = variant("first", Map.of());
        VideoVariant second = variant("second", Map.of());
        VideoResolution group = VideoResolution.group(List.of(first, second)).get(0);
        assertEquals(List.of(first, second), group.getCandidates());
    }

    private static VideoVariant variant(String name, Map<Integer, Double> scores) {
        return new VideoVariant() {
            @Override public Integer getWidth() { return 1080; }
            @Override public Integer getHeight() { return 1920; }
            @Override public String getVariantTag() { return name; }
            @Override public MediaType getMediaType() { return MediaType.VIDEO; }
            @Override public Map<Integer, Double> getQualityScores() { return scores; }

            @Override
            public String getUrl() throws IOException {
                if (name == null) throw new IOException("Unreadable video");
                return "https://example.invalid/" + name + ".mp4";
            }
        };
    }
}
