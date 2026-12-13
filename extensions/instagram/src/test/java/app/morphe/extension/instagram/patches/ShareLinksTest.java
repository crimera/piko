/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class ShareLinksTest {
    @Before
    public void setUp() {
        Utils.setContext(RuntimeEnvironment.getApplication());
        SettingsStatus.sanitizeShareLinks = true;
        SettingsStatus.customSharingDomain = true;
        SharedPref.setBooleanPref(Settings.SANITIZE_SHARE_LINKS.key, true);
        SharedPref.setStringPref(Settings.CUSTOM_SHARING_DOMAIN.key, "share.example.invalid");
    }

    @After
    public void tearDown() {
        SettingsStatus.sanitizeShareLinks = false;
        SettingsStatus.customSharingDomain = false;
        ReflectionHelpers.setField(ReflectionHelpers.getStaticField(SharedPref.class, "INSTANCE"), "sp", null);
    }

    @Test
    public void cleansInstagramBeforeChangingDomainsAndKeepsTheSelectedImageAndComment() {
        // An unknown parameter would survive if the custom domain were applied first.
        String url = "https://www.instagram.com/p/post/?igsh=abc&img_index=3&unknown=1"
                + "&comment_id=42&open_comments=1&utm_source=share#reply";
        assertEquals("https://share.example.invalid/p/post/?img_index=3&comment_id=42&open_comments=1#reply",
                Links.processSharedUrl(url));
    }

    @Test
    public void cleaningAndDomainReplacementWorkIndependently() {
        assertEquals("https://www.instagram.com/author/",
                Links.sanitizeSharedUrl("https://www.instagram.com/author/?igsh=abc"));

        String url = "https://instagram.com/stories/author/42/?igsh=abc&story_media_id=42";
        SettingsStatus.customSharingDomain = false;
        assertEquals("https://instagram.com/stories/author/42/?story_media_id=42",
                Links.processSharedUrl(url));

        SettingsStatus.sanitizeShareLinks = false;
        assertEquals(url, Links.processSharedUrl(url));

        SettingsStatus.customSharingDomain = true;
        String changed = "https://share.example.invalid/stories/author/42/?igsh=abc&story_media_id=42";
        assertEquals(changed, Links.processSharedUrl(url));

        SettingsStatus.sanitizeShareLinks = true;
        SharedPref.setBooleanPref(Settings.SANITIZE_SHARE_LINKS.key, false);
        assertEquals(changed, Links.processSharedUrl(url));
    }

    @Test
    public void externalLinksKeepTheirHostAndEncodedParameters() {
        String url = "https://instagram.com.example.invalid/watch?obrf=a&item=1%262"
                + "&vrfl=b&rpxt=c&item=3#part";
        assertEquals("https://instagram.com.example.invalid/watch?item=1%262&item=3#part",
                Links.processSharedUrl(url));
    }
}
