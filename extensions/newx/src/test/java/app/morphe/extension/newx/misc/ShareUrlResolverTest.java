package app.morphe.extension.newx.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ShareUrlResolverTest {
    private static final String POST = "https://x.com/user/status/2137619374592901587";

    private static String clean(String url) {
        return ShareUrlResolver.rewriteSharedUrl(url, true, "");
    }

    @Test
    public void removesServerTokenFromPostLinksWhateverItsName() {
        assertEquals(POST, clean(POST + "?5F=gSNBBjlzeE6pzVoTDpY"));
        assertEquals(POST, clean(POST + "?5F=gSNBBjlzeE6pzVoTDpY&s=08"));
        assertEquals(POST, clean(POST + "?a=eg16tSzqPXxtDf8B7mc&s=20"));
        assertEquals(POST + "/photo/1", clean(POST + "/photo/1?5F=token&s=19"));
        assertEquals("https://x.com/i/status/1", clean("https://x.com/i/status/1?5F=token"));
    }

    @Test
    public void keepsPostLinksWithoutQueryAndFragments() {
        assertEquals(POST, clean(POST));
        assertEquals(POST + "#m", clean(POST + "?5F=token#m"));
    }

    @Test
    public void keepsMeaningfulParametersOfOtherLinks() {
        assertEquals("https://x.com/search?q=cats&f=live", clean("https://x.com/search?q=cats&f=live&s=20"));
        assertEquals("https://example.com/user/status/1?5F=token", clean("https://example.com/user/status/1?5F=token"));
    }

    @Test
    public void removesTokenBeforeApplyingCustomDomain() {
        assertEquals(
                "https://fxtwitter.com/user/status/1",
                ShareUrlResolver.rewriteSharedUrl("https://x.com/user/status/1?5F=token&s=08", true, "fxtwitter.com")
        );
    }

    @Test
    public void leavesQueryWhenRemovalIsDisabled() {
        String url = POST + "?5F=token&s=08";
        assertEquals(url, ShareUrlResolver.rewriteSharedUrl(url, false, ""));
    }

    @Test
    public void validatesNormalizedCustomDomains() {
        assertTrue(ShareUrlResolver.isValidCustomDomain(""));
        assertTrue(ShareUrlResolver.isValidCustomDomain("   "));
        assertTrue(ShareUrlResolver.isValidCustomDomain("fxtwitter.com"));
        assertTrue(ShareUrlResolver.isValidCustomDomain("https://fxtwitter.com/"));
        assertTrue(ShareUrlResolver.isValidCustomDomain("HTTPS://fxtwitter.com/"));
        assertTrue(ShareUrlResolver.isValidCustomDomain("HTTP://fixupx.com///"));
        assertTrue(ShareUrlResolver.isValidCustomDomain("  https://vxtwitter.com/  "));

        assertFalse(ShareUrlResolver.isValidCustomDomain(null));
        assertFalse(ShareUrlResolver.isValidCustomDomain("https://"));
        assertFalse(ShareUrlResolver.isValidCustomDomain("///"));
        assertFalse(ShareUrlResolver.isValidCustomDomain("fxtwitter.com/foo"));
        assertFalse(ShareUrlResolver.isValidCustomDomain("user@fxtwitter.com"));
        assertFalse(ShareUrlResolver.isValidCustomDomain("fxtwitter.com?a=1"));
        assertFalse(ShareUrlResolver.isValidCustomDomain("fxtwitter.com#frag"));
        assertFalse(ShareUrlResolver.isValidCustomDomain("https://HTTP://fxtwitter.com"));
    }

    @Test
    public void rewritesWithCaseInsensitiveSchemeTrailingSlashesAndXSubdomains() {
        assertEquals(
                "https://fxtwitter.com/user/status/1",
                ShareUrlResolver.rewriteSharedUrl("https://x.com/user/status/1?s=20", true, "  HTTPS://fxtwitter.com///  ")
        );
        assertEquals(
                "https://fixupx.com/user/status/1",
                ShareUrlResolver.rewriteSharedUrl("https://www.x.com/user/status/1?s=20", true, "HTTP://fixupx.com/")
        );
        assertEquals(
                "https://fixupx.com/user/status/1",
                ShareUrlResolver.rewriteSharedUrl("https://mobile.x.com/user/status/1?5F=tok", true, "fixupx.com")
        );
        assertEquals(
                "https://fxtwitter.com/user/status/1",
                ShareUrlResolver.rewriteSharedUrl("https://www.twitter.com/user/status/1?s=08", true, "fxtwitter.com")
        );
        assertEquals(
                "https://fxtwitter.com/user/status/1",
                ShareUrlResolver.rewriteSharedUrl("https://mobile.twitter.com/user/status/1?s=08", true, "fxtwitter.com")
        );
        assertEquals(
                "https://x.com.evil.example/user/status/1?s=08",
                ShareUrlResolver.rewriteSharedUrl("https://x.com.evil.example/user/status/1?s=08", true, "fxtwitter.com")
        );
    }
}
