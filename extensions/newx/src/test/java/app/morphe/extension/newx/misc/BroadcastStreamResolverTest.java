/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class BroadcastStreamResolverTest {
    private static String legacyCard(String cardType, String bindings) {
        return "LegacyCard(cardPlatform=null, cardType=" + cardType
                + ", bindings=[" + bindings + "], userRefs=[], url=https://t.co/abc, restId=123)";
    }

    @Test
    public void detectsBroadcastCardsOnlyWhenMediaKeyIsPresent() {
        String valid = legacyCard(
                "Broadcast",
                "CardBinding(key=broadcast_media_key, value=StringValue(value=28_12345))"
        );
        assertTrue(BroadcastStreamResolver.isBroadcast(valid));

        String withoutKey = legacyCard(
                "Broadcast",
                "CardBinding(key=broadcast_title, value=StringValue(value=Test))"
        );
        assertFalse(BroadcastStreamResolver.isBroadcast(withoutKey));

        String otherCard = legacyCard(
                "Summary",
                "CardBinding(key=title, value=StringValue(value=Hello))"
        );
        assertFalse(BroadcastStreamResolver.isBroadcast(otherCard));
        assertFalse(BroadcastStreamResolver.isBroadcast(null));
    }

    @Test
    public void parsesStringThumbnailAndParenthesesInTitle() {
        String thumbUrl = "https://pbs.twimg.com/media/full_thumb.jpg";
        String card = legacyCard(
                "Broadcast",
                "CardBinding(key=broadcast_media_key, value=StringValue(value=28_999)), "
                        + "CardBinding(key=broadcast_id, value=StringValue(value=1vOxwabc)), "
                        + "CardBinding(key=broadcast_title, value=StringValue(value=Launch Stream (Part 2))), "
                        + "CardBinding(key=broadcast_state, value=StringValue(value=ENDED)), "
                        + "CardBinding(key=full_size_thumbnail_url, value=StringValue(value=" + thumbUrl + "))"
        );

        BroadcastStreamResolver.BroadcastMetadata meta = BroadcastStreamResolver.parseMetadata(card);
        assertNotNull(meta);
        assertEquals("28_999", meta.mediaKey);
        assertEquals("1vOxwabc", meta.broadcastId);
        assertEquals("Launch Stream (Part 2)", meta.title);
        assertEquals("ENDED", meta.state);
        assertFalse(meta.isLive());
        assertEquals(thumbUrl, meta.thumbnailUrl);
    }

    @Test
    public void fallsBackToImageValueThumbnailAndDetectsLiveState() {
        String imageThumb = "https://pbs.twimg.com/media/large_thumb.jpg";
        String card = legacyCard(
                "Broadcast",
                "CardBinding(key=broadcast_media_key, value=StringValue(value=28_777)), "
                        + "CardBinding(key=broadcast_state, value=StringValue(value=RUNNING)), "
                        + "CardBinding(key=broadcast_thumbnail_large, value=ImageValue(height=720, width=1280, url="
                        + imageThumb + ", alt=null))"
        );

        BroadcastStreamResolver.BroadcastMetadata meta = BroadcastStreamResolver.parseMetadata(card);
        assertNotNull(meta);
        assertEquals("28_777", meta.mediaKey);
        assertTrue(meta.isLive());
        assertEquals(imageThumb, meta.thumbnailUrl);
    }

    @Test
    public void returnsNullMetadataWhenMediaKeyMissing() {
        String card = legacyCard(
                "Broadcast",
                "CardBinding(key=broadcast_title, value=StringValue(value=No key))"
        );
        assertNull(BroadcastStreamResolver.parseMetadata(card));
        assertNull(BroadcastStreamResolver.parseMetadata(null));
    }

    @Test
    public void parsesAndSortsMasterPlaylistVariantsRegardlessOfAttributeOrder() {
        String masterUrl = "https://video.twimg.com/live/master_playlist.m3u8";
        String playlist = "#EXTM3U\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360\n"
                + "360p/playlist.m3u8\n"
                + "#EXT-X-STREAM-INF:RESOLUTION=1920x1080,BANDWIDTH=5000000\n"
                + "1080p/playlist.m3u8\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720\n"
                + "https://cdn.example.com/720p.m3u8\n";

        BroadcastStreamResolver.BroadcastMetadata meta = new BroadcastStreamResolver.BroadcastMetadata(
                "28_1", "1id", "My Replay", "ENDED", "https://pbs.twimg.com/t.jpg"
        );
        InlineDownloadButton.DownloadItem item =
                BroadcastStreamResolver.parseMasterPlaylistContent(masterUrl, playlist, meta);

        assertEquals("https://video.twimg.com/live/1080p/playlist.m3u8", item.url);
        assertEquals("1920x1080", item.resolution);
        assertEquals(3, item.resolutionOptions.size());
        assertEquals("1920x1080", item.resolutionOptions.get(0).resolution);
        assertEquals("5.0 Mbps", item.resolutionOptions.get(0).detail);
        assertEquals("1280x720", item.resolutionOptions.get(1).resolution);
        assertEquals("2.4 Mbps", item.resolutionOptions.get(1).detail);
        assertEquals("640x360", item.resolutionOptions.get(2).resolution);
        assertEquals("800 kbps", item.resolutionOptions.get(2).detail);
    }

    @Test
    public void fallsBackToMasterUrlWhenPlaylistContentUnavailable() {
        String masterUrl = "https://video.twimg.com/live/master_playlist.m3u8";
        BroadcastStreamResolver.BroadcastMetadata meta = new BroadcastStreamResolver.BroadcastMetadata(
                "28_1", "1id", null, "ENDED", null
        );
        InlineDownloadButton.DownloadItem item =
                BroadcastStreamResolver.parseMasterPlaylistContent(masterUrl, null, meta);

        assertEquals(masterUrl, item.url);
        assertEquals("Live Replay", item.label);
        assertTrue(item.resolutionOptions.isEmpty());
    }
}
