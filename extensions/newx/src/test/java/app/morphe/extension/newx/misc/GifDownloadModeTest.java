package app.morphe.extension.newx.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class GifDownloadModeTest {
    private static final String GIF_URL =
            "https://video.twimg.com/tweet_video/GabcDEFghiJ.mp4";

    @Test
    public void onlyXGifMp4sConvertAndOnlyWhenEnabled() {
        assertTrue(GifDownloadMode.converts(true, GIF_URL, "video/mp4"));
        assertTrue(GifDownloadMode.converts(true, GIF_URL, null));
        assertFalse(GifDownloadMode.converts(false, GIF_URL, "video/mp4"));

        // Regular videos and photos keep their own format.
        assertFalse(GifDownloadMode.converts(true,
                "https://video.twimg.com/ext_tw_video/1/pu/vid/avc1/720x1280/a.mp4", "video/mp4"));
        assertFalse(GifDownloadMode.converts(true,
                "https://pbs.twimg.com/media/abc.jpg?name=orig", "image/jpeg"));
        assertFalse(GifDownloadMode.converts(true, GIF_URL, "image/jpeg"));
        assertFalse(GifDownloadMode.converts(true, "https://example.com/tweet_video/a.mp4", "video/mp4"));
        assertFalse(GifDownloadMode.converts(true, null, "video/mp4"));
    }

    @Test
    public void fallbackNameSwapsTheExtension() {
        assertEquals("user_123.mp4", GifDownloadConverter.withExtension("user_123.gif", "mp4"));
        assertEquals("user_123 (1).mp4", GifDownloadConverter.withExtension("user_123 (1).gif", "MP4"));
        assertEquals("noext.mp4", GifDownloadConverter.withExtension("noext", "mp4"));
    }
}
