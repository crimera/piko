/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.comment;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.SystemClock;
import android.preference.PreferenceActivity;
import android.preference.PreferenceScreen;
import android.webkit.MimeTypeMap;

import androidx.core.content.FileProvider;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowContentResolver;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.entity.CommentData;
import app.morphe.extension.instagram.patches.comment.copyMediaButton.CopyMediaButton;
import app.morphe.extension.instagram.patches.comment.saveMediaButton.SaveMediaButton;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.settings.preference.PreferenceHelper;
import app.morphe.extension.instagram.settings.preference.ScreenBuilder;
import app.morphe.extension.instagram.settings.preference.screens.DownloadScreen;
import app.morphe.extension.instagram.utils.InstaUtils;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 30, manifest = Config.NONE)
public class CopyMediaCommentTest {
    private static final byte[] GIF = Base64.getDecoder().decode(
            "R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==");

    public static class Host extends PreferenceActivity {}

    @After
    public void resetCommentButtons() {
        SettingsStatus.copyCommentButton = false;
        SettingsStatus.copyMediaCommentButton = false;
        SettingsStatus.saveMediaCommentButton = false;
    }

    private static PreferenceScreen settingsScreen(String fragment) {
        PreferenceActivity host = Robolectric.buildActivity(Host.class).create().get();
        Utils.setContext(host.getApplicationContext());
        host.getPreferenceManager().setSharedPreferencesName(Constants.PIKO_SETTINGS);
        PreferenceScreen screen = host.getPreferenceManager().createPreferenceScreen(host);
        new ScreenBuilder(host, screen, new PreferenceHelper(host)).buildFragment(fragment);
        return screen;
    }

    @Test
    public void mediaCopyAloneShowsPostsWithoutDownloads() {
        SettingsStatus.copyMediaCommentButton = true;
        assertTrue(SettingsStatus.postsSection());
        assertFalse(DownloadScreen.isAvailable());
        PreferenceScreen posts = settingsScreen(Constants.PIKO_FRAGMENT_POSTS);
        assertNotNull(posts.findPreference(Settings.COMMENT_COPY_MEDIA_BUTTON.key));
        assertNull(posts.findPreference(Settings.COMMENT_SAVE_MEDIA_BUTTON.key));
    }

    @Test
    public void mediaSaveAloneShowsPostsAndKeepsDownloadFolder() {
        SettingsStatus.saveMediaCommentButton = true;
        assertTrue(SettingsStatus.postsSection());
        assertTrue(DownloadScreen.isAvailable());
        PreferenceScreen posts = settingsScreen(Constants.PIKO_FRAGMENT_POSTS);
        assertNotNull(posts.findPreference(Settings.COMMENT_SAVE_MEDIA_BUTTON.key));
        assertNull(posts.findPreference(Settings.COMMENT_COPY_MEDIA_BUTTON.key));
        PreferenceScreen downloads = settingsScreen(Constants.PIKO_FRAGMENT_DOWNLOAD_MEDIA);
        assertNotNull(downloads.findPreference("piko_download_set_path"));
    }

    @Test
    public void commentSwitchesAppearTogetherOnlyInPosts() {
        SettingsStatus.copyCommentButton = true;
        SettingsStatus.copyMediaCommentButton = true;
        SettingsStatus.saveMediaCommentButton = true;
        PreferenceScreen posts = settingsScreen(Constants.PIKO_FRAGMENT_POSTS);
        assertEquals(3, posts.getPreferenceCount());
        assertEquals(Settings.COMMENT_COPY_BUTTON.key, posts.getPreference(0).getKey());
        assertEquals(Settings.COMMENT_COPY_MEDIA_BUTTON.key, posts.getPreference(1).getKey());
        assertEquals(Settings.COMMENT_SAVE_MEDIA_BUTTON.key, posts.getPreference(2).getKey());
        PreferenceScreen downloads = settingsScreen(Constants.PIKO_FRAGMENT_DOWNLOAD_MEDIA);
        assertNull(downloads.findPreference(Settings.COMMENT_COPY_MEDIA_BUTTON.key));
        assertNull(downloads.findPreference(Settings.COMMENT_SAVE_MEDIA_BUTTON.key));
    }

    @Test
    public void mediaButtonRespectsTheSwitchAndCoexistsWithSave() {
        Utils.setContext(RuntimeEnvironment.getApplication());
        SettingsStatus.copyMediaCommentButton = true;
        SettingsStatus.saveMediaCommentButton = true;
        // Names before the patch replaces CommentData's fields with Instagram's names.
        class Comment {
            final String A0N = "comment";
            Object fieldName;
        }
        Comment comment = new Comment();
        List<Object> buttons = new ArrayList<>();
        HandleCommentButton.addButtons(buttons, comment);
        assertTrue(buttons.isEmpty());

        comment.fieldName = new Object() {
            final Object fieldName2 = new Object();
        };
        HandleCommentButton.addButtons(buttons, comment);
        assertEquals(List.of(SaveMediaButton.A00, CopyMediaButton.A00), buttons);

        SharedPref.setBooleanPref(Settings.COMMENT_COPY_MEDIA_BUTTON.key, false);
        buttons.clear();
        HandleCommentButton.addButtons(buttons, comment);
        assertEquals(List.of(SaveMediaButton.A00), buttons);
    }

    private static void installFileProvider(Context context) {
        Utils.setContext(context);
        ProviderInfo provider = new ProviderInfo();
        provider.packageName = context.getPackageName();
        provider.name = "androidx.core.content.FileProvider";
        provider.authority = "test.clone_provider";
        provider.grantUriPermissions = true;
        provider.applicationInfo = context.getApplicationInfo();
        shadowOf(context.getPackageManager()).addOrUpdateProvider(provider);
        FileProvider files = new FileProvider() {
            @Override
            public String getType(Uri uri) {
                String extension = MimeTypeMap.getFileExtensionFromUrl(uri.toString());
                return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
            }
        };
        files.attachInfo(context, provider);
        ShadowContentResolver.registerProviderInternal(provider.authority, files);
    }

    @Test
    public void laterTextCopyDiscardsPendingImage() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        installFileProvider(context);
        ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
        for (String text : List.of("Post description", "https://example.invalid/photo.jpg")) {
            CopyMediaImage request = CopyMediaImage.begin(context);
            InstaUtils.setClipboard(text);
            File image = CopyMediaImage.cacheImage(context, new ByteArrayInputStream(GIF));
            request.publish(image);

            assertEquals(text, clipboard.getPrimaryClip().getItemAt(0).getText());
            assertFalse(image.exists());
        }
    }

    @Test
    public void nativeLinkCopyDiscardsPendingImage() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        installFileProvider(context);
        ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
        for (String link : List.of("https://example.invalid/first", "https://example.invalid/second")) {
            CopyMediaImage request = CopyMediaImage.begin(context);
            SystemClock.sleep(10);
            clipboard.setPrimaryClip(ClipData.newPlainText("Link", link));
            File image = CopyMediaImage.cacheImage(context, new ByteArrayInputStream(GIF));
            request.publish(image);

            assertEquals(link, clipboard.getPrimaryClip().getItemAt(0).getText());
            assertFalse(image.exists());
        }
    }

    @Test
    public void emptyClipboardRequiresFocusBeforePublishing() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        installFileProvider(context);
        ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
        var host = Robolectric.buildActivity(Host.class).setup().windowFocusChanged(true);
        Utils.setActivity(host.get());

        CopyMediaImage pending = CopyMediaImage.begin(context);
        host.windowFocusChanged(false);
        File discarded = CopyMediaImage.cacheImage(context, new ByteArrayInputStream(GIF));
        pending.publish(discarded);
        assertFalse(discarded.exists());
        assertNull(clipboard.getPrimaryClip());

        host.windowFocusChanged(true);
        CopyMediaImage next = CopyMediaImage.begin(context);
        File image = CopyMediaImage.cacheImage(context, new ByteArrayInputStream(GIF));
        next.publish(image);
        assertTrue(image.exists());
        assertTrue(clipboard.getPrimaryClipDescription().hasMimeType("image/gif"));
    }

    @Test
    public void onlyLatestCopyPublishesToTheInstalledProvider() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        installFileProvider(context);
        ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
        clipboard.setPrimaryClip(ClipData.newPlainText("Link", "https://example.invalid/old"));

        CopyMediaImage first = CopyMediaImage.begin(context);
        CopyMediaImage second = CopyMediaImage.begin(context);
        File slow = CopyMediaImage.cacheImage(context, new ByteArrayInputStream(GIF));
        File fast = CopyMediaImage.cacheImage(context, new ByteArrayInputStream(GIF));
        second.publish(fast);
        first.publish(slow);

        assertTrue(clipboard.getPrimaryClipDescription().hasMimeType("image/gif"));
        Uri uri = clipboard.getPrimaryClip().getItemAt(0).getUri();
        assertEquals("test.clone_provider", uri.getAuthority());
        assertEquals("/cache/" + fast.getParentFile().getName() + "/" + fast.getName(), uri.getPath());
        assertFalse(slow.exists());
        assertTrue(fast.exists());
    }

    @Test
    public void missingProviderDiscardsTheFile() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        Utils.setContext(context);
        File file = CopyMediaImage.cacheImage(context, new ByteArrayInputStream(GIF));
        CopyMediaImage.begin(context).publish(file);
        assertFalse(file.exists());
    }

    @Test
    public void missingPhotoWrapperStillAllowsGifComments() throws Exception {
        Object comment = new Object() {
            final Object fieldName = null;
        };
        assertFalse(new CommentData(comment).hasMedia());
        assertTrue(new CommentData(comment) {
            @Override public boolean hasGifMedia() { return true; }
        }.hasMedia());
    }

    @Test
    public void preservesPhotoBytesAndUsesTheActualImageFormat() throws Exception {
        shadowOf(MimeTypeMap.getSingleton()).addExtensionMimeTypeMapping("webp", "image/webp");
        Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        for (Bitmap.CompressFormat format : new Bitmap.CompressFormat[]{
                Bitmap.CompressFormat.JPEG, Bitmap.CompressFormat.PNG, Bitmap.CompressFormat.WEBP}) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            assertTrue(bitmap.compress(format, 95, bytes));
            File image = CopyMediaImage.cacheImage(RuntimeEnvironment.getApplication(),
                    new ByteArrayInputStream(bytes.toByteArray()));
            assertArrayEquals(bytes.toByteArray(), Files.readAllBytes(image.toPath()));
            String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                    MimeTypeMap.getFileExtensionFromUrl(image.getName()));
            assertEquals("image/" + format.name().toLowerCase(Locale.ROOT), mime);
        }
        bitmap.recycle();
    }

    @Test
    public void keepsOriginalGifAndCleansUpOnlyExpiredClipboardFiles() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        File old = CopyMediaImage.cacheImage(context, new ByteArrayInputStream(GIF));
        File fresh = CopyMediaImage.cacheImage(context, new ByteArrayInputStream(GIF));
        File unrelated = File.createTempFile("piko_clipboard_", ".gif", context.getCacheDir());
        long expired = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(25);
        assertTrue(old.setLastModified(expired));
        assertTrue(unrelated.setLastModified(expired));

        CopyMediaImage.cleanup(context);

        assertFalse(old.exists());
        assertTrue(unrelated.exists());
        assertTrue(fresh.getName().endsWith(".gif"));
        assertArrayEquals(GIF, Files.readAllBytes(fresh.toPath()));
    }

    @Test
    public void accepts32MiBAndRejectsOneExtraByteWithoutLeavingAPartialFile() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        int limit = 32 * 1024 * 1024;
        File image = CopyMediaImage.cacheImage(context, gifOfSize(limit));
        assertEquals(limit, image.length());

        assertThrows(IOException.class, () -> CopyMediaImage.cacheImage(context, gifOfSize(limit + 1)));
        assertArrayEquals(new File[]{image}, image.getParentFile().listFiles());
    }

    private static ByteArrayInputStream gifOfSize(int size) {
        // Pad the 1x1 GIF with a comment so both inputs are valid images.
        byte[] bytes = Arrays.copyOf(GIF, size);
        bytes[GIF.length - 1] = 0x21;
        bytes[GIF.length] = (byte) 0xfe;
        for (int i = GIF.length + 1; i < size - 2; i += 256) {
            bytes[i] = (byte) Math.min(255, size - i - 3);
        }
        bytes[size - 1] = 0x3b;
        return new ByteArrayInputStream(bytes);
    }

    @Test
    public void rejectsEmptyHtmlAndTruncatedImagesWithoutLeavingFiles() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        File sample = CopyMediaImage.cacheImage(context, new ByteArrayInputStream(GIF));
        File directory = sample.getParentFile();
        assertTrue(sample.delete());
        for (byte[] invalid : new byte[][]{ {}, "<html>error</html>".getBytes(),
                Arrays.copyOf(GIF, GIF.length - 1) }) {
            assertThrows(IOException.class, () ->
                    CopyMediaImage.cacheImage(context, new ByteArrayInputStream(invalid)));
        }
        assertArrayEquals(new String[0], directory.list());
    }
}
