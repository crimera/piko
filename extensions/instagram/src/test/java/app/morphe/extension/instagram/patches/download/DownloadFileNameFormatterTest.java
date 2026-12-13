package app.morphe.extension.instagram.patches.download;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.Instant;
import java.time.ZoneId;

public class DownloadFileNameFormatterTest {
    private static final ZoneId TOKYO = ZoneId.of("Asia/Tokyo");
    private static final long UPLOADED = Instant.parse("2026-11-28T00:30:00Z").toEpochMilli();
    private static final long DOWNLOADED = Instant.parse("2026-12-02T15:04:09Z").toEpochMilli();

    private static DownloadFileNameFormatter.Values photo(Long uploaded, String caption) {
        return new DownloadFileNameFormatter.Values(
                "alice", "123", "ABC", uploaded, DOWNLOADED, "image", "carousel", caption, 1, "");
    }

    @Test
    public void previewAndFilenameUseTheSamePostAndDownloadFields() {
        String template = "{post_type}_{type}_{carousel_index}_{upload_timestamp}_"
                + "{download_date}_{download_time}_{download_timestamp}_{caption}";
        DownloadFileNameFormatter.Values values = photo(UPLOADED, "  Autumn\r\n  leaves/night  ");
        assertTrue(DownloadFileNameFormatter.isValidTemplate(template, values, ".jpg", TOKYO));
        assertEquals("carousel_image_2_20261128093000_2026-12-03_00-04-09_20261203000409_Autumn leaves_night.jpg",
                DownloadFileNameFormatter.format(template, values, ".jpg", TOKYO));
    }

    @Test
    public void missingPostDateAndCaptionLeaveTheDownloadDateAndExistingFieldsIntact() {
        DownloadFileNameFormatter.Values values = photo(null, " \n\u3000 ");
        assertEquals("2026-12-03_123.jpg", DownloadFileNameFormatter.format(
                "{upload_date}_{download_date}_{caption}_{media_id}", values, ".jpg", TOKYO));
        assertEquals("alice_123.jpg", DownloadFileNameFormatter.format(
                DownloadFileNameFormatter.DEFAULT_TEMPLATE, values, ".jpg", TOKYO));
        assertEquals("alice_123.jpg", DownloadFileNameFormatter.format("{caption}", values, ".jpg", TOKYO));
    }

    @Test
    public void captionKeepsTheBeginningAndDoesNotSplitAnEmoji() {
        String prefix = "123456789012345678901234567890123456789";
        assertEquals(prefix + "🌸_123.jpg", DownloadFileNameFormatter.format("{caption}_{media_id}",
                photo(UPLOADED, prefix + "🌸more text"), ".jpg", TOKYO));
    }

    @Test
    public void leadingCaptionDotsDoNotHideTheDownload() {
        assertEquals("Sunset_123.jpg", DownloadFileNameFormatter.format("{caption}_{media_id}",
                photo(UPLOADED, ".\n... Sunset"), ".jpg", TOKYO));
        assertEquals("123.jpg", DownloadFileNameFormatter.format("{caption}_{media_id}",
                photo(UPLOADED, "..."), ".jpg", TOKYO));
    }
}
