package app.morphe.extension.newx.misc;

import static org.junit.Assert.assertEquals;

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
}
