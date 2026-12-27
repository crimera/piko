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
    public void separatesProvenQualityDifferencesButKeepsEquivalentFrameRatesTogether() throws Exception {
        VideoVariant cinema = variant("cinema", Map.of(), 24);
        VideoVariant unknown = variant("unknown", Map.of());
        VideoVariant normal = variant("normal", Map.of(), 30);
        VideoVariant smooth = variant("smooth", Map.of(1080, 4.1), 60000.0 / 1001);
        VideoVariant peer = variant("peer", Map.of(1080, 4.1), 60);
        VideoVariant lowerScore = variant("lowerScore", Map.of(1080, 3.8), 60);
        VideoResolution size = VideoResolution.group(List.of(cinema, unknown, normal, lowerScore, smooth, peer)).get(0);

        assertEquals(List.of(List.of(smooth, peer), List.of(lowerScore), List.of(cinema, unknown, normal)),
                size.qualityTiers(true));
    }

    @Test
    public void preservesLegacyOrderWhenOnlySomeScoresCanBeCompared() throws Exception {
        VideoVariant best = variant("best", Map.of(720, 4.0));
        VideoVariant second = variant("second", Map.of(720, 3.0));
        VideoVariant unknown = variant("unknown", Map.of());
        List<VideoVariant> originals = List.of(best, second, unknown);
        VideoResolution group = VideoResolution.group(originals).get(0);
        assertEquals(originals, group.getCandidates());
        assertEquals(List.of(originals), group.qualityTiers(false));
    }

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
        return variant(name, scores, 0);
    }

    private static VideoVariant variant(String name, Map<Integer, Double> scores, double frameRate) {
        return new VideoVariant() {
            @Override public double getFrameRate() { return frameRate; }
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
