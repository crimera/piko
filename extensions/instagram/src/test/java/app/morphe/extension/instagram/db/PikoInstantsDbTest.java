/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.List;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.patches.instants.InstantsDownloadHook;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class PikoInstantsDbTest {
    private PikoInstantsDb db;

    @Before
    public void openDatabase() {
        db = PikoInstantsDb.getInstance(RuntimeEnvironment.getApplication());
    }

    @After
    public void closeDatabase() {
        db.close();
        ReflectionHelpers.setStaticField(PikoInstantsDb.class, "sInstance", null);
        ReflectionHelpers.setStaticField(InstantsDownloadHook.class, "sLastCapturedId", null);
        ReflectionHelpers.setField(ReflectionHelpers.getStaticField(SharedPref.class, "INSTANCE"), "sp", null);
    }

    @Test
    public void captureSkipsOnlyNewSampleInstants() {
        Utils.setContext(RuntimeEnvironment.getApplication());
        SharedPref.setBooleanPref(Settings.INSTANTS_DOWNLOAD.key, true);
        db.insertOrIgnore("instantssample-existing", null, null, null, null, false, null, null);

        // Before patching, MediaData looks up Instagram's media ID via methodName().
        record Media(String methodName) {}
        InstantsDownloadHook.noteInstantMedia(new Media("instantssample-ec7ec78d-5852-4a94-aba8-a696f7a1bed3"));
        InstantsDownloadHook.noteInstantMedia(new Media("123456789"));
        InstantsDownloadHook.noteInstantMedia(new Media("instantssample-6a59fc98-7431-4411-bee0-589545a0fea0"));

        assertTrue(db.has("instantssample-existing"));
        assertTrue(db.has("123456789"));
        assertEquals(2, db.getAll().size());
    }

    @Test
    public void duplicateCaptureKeepsOriginal() {
        String image = "https://example.invalid/first.jpg";
        String video = "https://example.invalid/first.mp4";
        db.insertOrIgnore("first", "author", "42", image, video, true, 1234L, "original");
        db.insertOrIgnore("first", "author", "42", "https://example.invalid/other.jpg",
                "https://example.invalid/other.mp4", true, 5678L, "replacement");
        db.close();

        List<PikoInstantsDb.SavedInstant> saved = db.getAll();
        assertEquals(1, saved.size());
        PikoInstantsDb.SavedInstant instant = saved.get(0);
        assertEquals("first", instant.mediaId);
        assertEquals(image, instant.imageUrl);
        assertEquals(video, instant.videoUrl);
        assertEquals("1234", instant.takenAtMillis);
        assertEquals("original", instant.shortcode);

        db.insertOrIgnore("second", "author", "42", image, null, false, null, null);
        db.delete("first");
        assertFalse(db.has("first"));
        assertTrue(db.has("second"));
    }

    @Test
    public void purgeUsesPlaybackExpiry() {
        String future = Long.toHexString(System.currentTimeMillis() / 1000 + 86_400);
        String image = "https://example.invalid/thumbnail.jpg";
        String video = "https://example.invalid/video.mp4";
        db.insertOrIgnore("valid-video", "author", "42", image + "?oe=1",
                video + "?oe=" + future, true, null, null);
        db.insertOrIgnore("expired-video", "author", "42", image + "?oe=" + future,
                video + "?oe=1", true, null, null);
        db.insertOrIgnore("expired-image-fallback", "author", "42", image + "?oe=1",
                "", true, null, null);
        db.insertOrIgnore("unknown-expiry", "author", "42", image, null, false, null, null);
        assertEquals(4, db.getAll().size());

        assertEquals(2, db.purgeExpired());
        assertTrue(db.has("valid-video"));
        assertTrue(db.has("unknown-expiry"));
        assertFalse(db.has("expired-video"));
        assertFalse(db.has("expired-image-fallback"));
        assertEquals(0, db.purgeExpired());
    }
}
