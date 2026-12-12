/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

public final class HlsTransferTest {
    @Test
    public void identifiesHlsUrls() {
        assertTrue(HlsTransfer.isHlsUrl("https://video.twimg.com/live/master.m3u8"));
        assertTrue(HlsTransfer.isHlsUrl("https://api.twitter.com/1.1/live_video_stream/status/28_1.json"));
        assertFalse(HlsTransfer.isHlsUrl("https://video.twimg.com/ext_tw_video/1/pu/vid/1280x720/a.mp4"));
        assertFalse(HlsTransfer.isHlsUrl(null));
    }

    @Test
    public void skipsBlankAndCommentLinesWhenFindingMasterVariantUrl() {
        String masterUrl = "https://video.twimg.com/live/master.m3u8";
        String playlist = "#EXTM3U\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=1000000,RESOLUTION=1280x720\n"
                + "\n"
                + "#comment\n"
                + "variant/index.m3u8\n";

        assertEquals(
                "https://video.twimg.com/live/variant/index.m3u8",
                HlsTransfer.findMasterVariantUrl(masterUrl, playlist)
        );
    }

    @Test
    public void parsesRelativeSegmentUrlsAndAllowsMethodNoneKey() throws IOException {
        String mediaUrl = "https://video.twimg.com/live/720p/index.m3u8";
        String playlist = "#EXTM3U\n"
                + "#EXT-X-KEY:METHOD=NONE\n"
                + "#EXTINF:4.0,\n"
                + "seg0.ts\n"
                + "\n"
                + "#EXTINF:4.0,\n"
                + "https://cdn.example.com/seg1.ts\n";

        List<String> segments = HlsTransfer.parseSegmentUrls(mediaUrl, playlist);
        assertEquals(
                Arrays.asList(
                        "https://video.twimg.com/live/720p/seg0.ts",
                        "https://cdn.example.com/seg1.ts"
                ),
                segments
        );
    }

    @Test
    public void rejectsEncryptedStreams() {
        String mediaUrl = "https://video.twimg.com/live/720p/index.m3u8";
        String playlist = "#EXTM3U\n"
                + "#EXT-X-KEY:METHOD=AES-128,URI=\"https://example.com/key\"\n"
                + "#EXTINF:4.0,\n"
                + "seg0.ts\n";

        IOException error = assertThrows(
                IOException.class,
                () -> HlsTransfer.parseSegmentUrls(mediaUrl, playlist)
        );
        assertTrue(error.getMessage().contains("Encrypted HLS"));
    }

    @Test
    public void splitsSegmentsOnDiscontinuityMarkers() throws IOException {
        String mediaUrl = "https://video.twimg.com/live/720p/index.m3u8";
        String playlist = "#EXTM3U\n"
                + "#EXTINF:2.0,\n"
                + "chunk_25.ts\n"
                + "#EXT-X-DISCONTINUITY\n"
                + "#EXT-X-DISCONTINUITY\n"
                + "#EXTINF:3.7,\n"
                + "chunk_29.ts\n"
                + "#EXTINF:0.8,\n"
                + "chunk_30.ts\n";

        List<List<String>> groups = HlsTransfer.parseSegmentGroups(mediaUrl, playlist);
        assertEquals(2, groups.size());
        assertEquals(
                Arrays.asList("https://video.twimg.com/live/720p/chunk_25.ts"),
                groups.get(0)
        );
        assertEquals(
                Arrays.asList(
                        "https://video.twimg.com/live/720p/chunk_29.ts",
                        "https://video.twimg.com/live/720p/chunk_30.ts"
                ),
                groups.get(1)
        );
    }

    @Test
    public void keepsVideoBFramesButSkipsNonMonotonicAudioAndInvalidSamples() {
        // Video B-frame with PTS moving backward (120ms -> 40ms) must be kept.
        assertFalse(HlsTransfer.shouldSkipSample(false, 4096, 40_000L, 40_000L, 120_000L));
        // Duplicate or backward audio PTS must be skipped to prevent MediaMuxer -1007 errors.
        assertTrue(HlsTransfer.shouldSkipSample(true, 512, 120_000L, 120_000L, 120_000L));
        assertTrue(HlsTransfer.shouldSkipSample(true, 512, 100_000L, 100_000L, 120_000L));
        // Strictly increasing audio PTS is kept.
        assertFalse(HlsTransfer.shouldSkipSample(true, 512, 143_220L, 143_220L, 120_000L));
        // Invalid negative size or timestamp is skipped on both tracks.
        assertTrue(HlsTransfer.shouldSkipSample(false, -1, 40_000L, 40_000L, null));
        assertTrue(HlsTransfer.shouldSkipSample(false, 4096, -1L, 0L, null));
    }

    @Test
    public void rebasesTimestampsAcrossDiscontinuityReset() {
        // Group 0: starts at 98.814s and ends at 149.721s (duration 50.907s)
        long g0Start = 98_814_000L;
        long g0End = 149_721_000L;
        long runningOffset = 0L;
        assertEquals(0L, HlsTransfer.remapTimestampUs(g0Start, g0Start, runningOffset));
        assertEquals(50_907_000L, HlsTransfer.remapTimestampUs(g0End, g0Start, runningOffset));

        // Advance offset after group 0 by duration + one frame gap (33,333us)
        runningOffset += (g0End - g0Start) + 33_333L;

        // Group 1 after #EXT-X-DISCONTINUITY resets raw PTS backward to 60.908s
        long g1Start = 60_908_000L;
        long g1Next = 61_033_000L;
        assertEquals(50_940_333L, HlsTransfer.remapTimestampUs(g1Start, g1Start, runningOffset));
        assertEquals(51_065_333L, HlsTransfer.remapTimestampUs(g1Next, g1Start, runningOffset));

        // Raw PTS slightly earlier than groupFirstPtsUs (e.g. initial B-frame) clamps to runningOffset
        assertEquals(runningOffset, HlsTransfer.remapTimestampUs(g1Start - 41_667L, g1Start, runningOffset));
    }

    @Test
    public void rejectsFmp4MapDirective() {
        String mediaUrl = "https://video.twimg.com/live/720p/index.m3u8";
        String playlist = "#EXTM3U\n"
                + "#EXT-X-MAP:URI=\"init.mp4\"\n"
                + "#EXTINF:4.0,\n"
                + "seg0.m4s\n";

        IOException error = assertThrows(
                IOException.class,
                () -> HlsTransfer.parseSegmentUrls(mediaUrl, playlist)
        );
        assertTrue(error.getMessage().contains("#EXT-X-MAP"));
    }
}
