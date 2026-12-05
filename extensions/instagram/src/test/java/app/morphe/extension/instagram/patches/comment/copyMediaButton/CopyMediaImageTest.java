package app.morphe.extension.instagram.patches.comment.copyMediaButton;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

public class CopyMediaImageTest {

    @Test
    public void mimeTypeForUrlStripsQueryStrings() {
        assertEquals("image/png", CopyMediaImage.mimeTypeForUrl("https://cdn.example/meme.PNG?stp=dst"));
        assertEquals("image/gif", CopyMediaImage.mimeTypeForUrl("https://cdn.example/anim.gif?foo=1"));
        assertEquals("image/webp", CopyMediaImage.mimeTypeForUrl("https://cdn.example/reply.webp"));
        assertEquals("image/jpeg", CopyMediaImage.mimeTypeForUrl("https://cdn.example/photo?format=png"));
        assertEquals("image/jpeg", CopyMediaImage.mimeTypeForUrl(null));
    }

    @Test
    public void detectMimeFromBytesIdentifiesSupportedImageFormats() {
        byte[] gif = "GIF89a...".getBytes(StandardCharsets.US_ASCII);
        byte[] png = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0x00};
        byte[] webp = "RIFF\u0000\u0000\u0000\u0000WEBP".getBytes(StandardCharsets.US_ASCII);
        byte[] jpeg = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};

        assertEquals("image/gif", CopyMediaImage.detectMimeFromBytes(gif));
        assertEquals("image/png", CopyMediaImage.detectMimeFromBytes(png));
        assertEquals("image/webp", CopyMediaImage.detectMimeFromBytes(webp));
        assertEquals("image/jpeg", CopyMediaImage.detectMimeFromBytes(jpeg));
        assertNull(CopyMediaImage.detectMimeFromBytes(new byte[]{1, 2, 3}));
        assertNull(CopyMediaImage.detectMimeFromBytes(null));
    }

    @Test
    public void resolveMimeTypePrefersMagicBytesOverHeaderAndUrl() {
        byte[] webp = "RIFF\u0000\u0000\u0000\u0000WEBP".getBytes(StandardCharsets.US_ASCII);
        assertEquals(
                "image/webp",
                CopyMediaImage.resolveMimeType(
                        webp, "image/jpeg", "image/jpeg", "https://cdn.example/photo.jpg"));

        byte[] unknown = new byte[]{0x00, 0x01, 0x02, 0x03};
        assertEquals(
                "image/jpeg",
                CopyMediaImage.resolveMimeType(
                        unknown, "image/jpg; charset=utf-8", "image/png", "https://cdn.example/a.png"));
        assertEquals(
                "image/png",
                CopyMediaImage.resolveMimeType(
                        unknown, "application/octet-stream", null, "https://cdn.example/a.png"));
    }

    @Test
    public void buildDisplayNameSyncsExtensionAndSanitizesUnsafeNames() {
        assertEquals(
                "piko_clipboard_38472384.webp",
                CopyMediaImage.buildDisplayName("38472384.jpg", "image/webp"));
        assertEquals(
                "piko_clipboard_giphy_cat_dance.gif",
                CopyMediaImage.buildDisplayName("giphy/cat:dance.gif", "image/gif"));

        String generated = CopyMediaImage.buildDisplayName("null_null.gif", "image/gif");
        assertTrue(generated.startsWith("piko_clipboard_"));
        assertTrue(generated.endsWith(".gif"));
        assertTrue(!generated.contains("null_null"));
    }
}
