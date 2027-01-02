/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.download;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import app.morphe.extension.crimera.constants.ExtensionStrings;
import app.morphe.extension.crimera.legacydownloader.DownloadRequest;
import app.morphe.extension.crimera.legacydownloader.MediaDownloader;
import app.morphe.extension.crimera.legacydownloader.StorageUtils;
import app.morphe.extension.instagram.entity.MediaData;
import app.morphe.extension.instagram.entity.VideoData;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class DownloadFolderTest {
    private final Folder folder = new Folder();
    private final ByteArrayOutputStream saved = new ByteArrayOutputStream();
    private MediaDownloader downloader;
    private ExecutorService queue;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        Utils.setContext(context);
        ProviderInfo info = new ProviderInfo();
        info.authority = "test.downloads";
        folder.attachInfo(context, info);
        ShadowContentResolver.registerProviderInternal(info.authority, folder);
        Uri tree = DocumentsContract.buildTreeDocumentUri(info.authority, "root");
        ContentResolver resolver = context.getContentResolver();
        resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        StorageUtils.saveCustomTreeUri(tree);
        shadowOf(resolver).registerOutputStream(DocumentsContract.buildDocumentUriUsingTree(tree, "saved"), saved);
        downloader = MediaDownloader.shared(context);
        queue = ReflectionHelpers.getField(downloader, "executor");
    }

    @After
    public void tearDown() {
        queue.shutdownNow();
        ReflectionHelpers.setStaticField(MediaDownloader.class, "shared", null);
    }

    private void download(DownloadRequest request) throws Exception {
        request.cachedMedia = new ByteArrayInputStream(new byte[]{1, 2, 3});
        downloader.enqueue(request);
        queue.submit(() -> {}).get(5, TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void savesWithANewNameEvenWhenTheListingStaysPartial() throws Exception {
        DownloadRequest request = new DownloadRequest("photo", null, "photo.jpg");
        download(request);
        assertEquals(ShadowToast.getTextOfLatestToast(), "photo (1).jpg", folder.createdName);
        assertArrayEquals(new byte[]{1, 2, 3}, saved.toByteArray());
    }

    @Test
    public void reportsTheNameAssignedByTheProviderForAnUnlistedConflict() throws Exception {
        folder.assignedName = "clip (1).mp4";
        download(new DownloadRequest("video", "account", "clip.mp4"));
        assertEquals("account-id", folder.createdIn);
        assertArrayEquals(new byte[]{1, 2, 3}, saved.toByteArray());
        assertEquals(ExtensionStrings.DOWNLOAD_COMPLETED + "clip (1).mp4", ShadowToast.getTextOfLatestToast());
    }

    @Test
    public void skipsVideoThatOnlyAppearsAfterTheFolderNotifies() throws Exception {
        folder.finishOnNotification = true;
        DownloadRequest request = new DownloadRequest("video", null, "clip.mp4");
        request.conflictPolicy = DownloadRequest.ConflictPolicy.SKIP;
        download(request);
        assertEquals(ExtensionStrings.DOWNLOAD_MEDIA_EXISTS, ShadowToast.getTextOfLatestToast());
        assertNull(folder.createdName);
    }

    @Test
    public void doesNotCreateAFolderOrOverwriteBasedOnAnIncompleteList() throws Exception {
        folder.exhaustTimeout = true;
        DownloadRequest request = new DownloadRequest("video", null, "clip.mp4");
        request.conflictPolicy = DownloadRequest.ConflictPolicy.OVERWRITE;
        download(request);
        assertEquals(ExtensionStrings.DOWNLOAD_ERROR + "Download folder is still loading", ShadowToast.getTextOfLatestToast());
        assertNull(folder.createdName);

        download(new DownloadRequest("photo", "missing", "photo.jpg"));
        assertNull(folder.createdName);
    }

    @Test
    public void renameStillRejectsAnExplicitProviderError() throws Exception {
        folder.error = "read failed";
        download(new DownloadRequest("photo", null, "photo.jpg"));
        assertEquals(ExtensionStrings.DOWNLOAD_ERROR + "read failed", ShadowToast.getTextOfLatestToast());
        assertNull(folder.createdName);
    }

    @Test
    public void rewritesSilentDashVideosInsteadOfCopyingThem() throws Exception {
        MediaData video = new MediaData(null) {
            @Override protected Object modelValue(String key) {
                if ("has_audio".equals(key)) return false;
                if (!"video_dash_manifest".equals(key)) return null;
                return "<MPD><Period><AdaptationSet mimeType=\"video/mp4\" codecs=\"avc1\">"
                        + "<Representation width=\"1080\" height=\"1920\"><BaseURL>track</BaseURL></Representation>"
                        + "</AdaptationSet></Period></MPD>";
            }

            @Override public List<VideoData> getVideoVariants() {
                return List.of(new VideoData(null) {
                    @Override public Integer getWidth() { return 720; }
                    @Override public Integer getHeight() { return 1280; }
                    @Override public String getUrl() { return "regular"; }
                });
            }
        };
        DownloadRequest request = new DownloadRequest("track", null, "clip.mp4");
        // Robolectric's extractor finds no tracks, so rewriting the DASH file fails.
        request.localSource = url -> new ByteArrayInputStream(url.getBytes());
        DownloadSources.addVideoSources(request, video, video, null);
        downloader.enqueueBatch(List.of(request), ready -> {
            ready.prepareQualitySources.run();
            return true;
        });
        queue.submit(() -> {}).get(5, TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(ShadowToast.getTextOfLatestToast(), "regular", saved.toString());
    }

    private static final class Folder extends ContentProvider {
        String createdName;
        String createdIn;
        String assignedName;
        String error;
        boolean exhaustTimeout;
        boolean finishOnNotification;
        boolean loading = true;

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sortOrder) {
            if ("saved".equals(DocumentsContract.getDocumentId(uri))) {
                MatrixCursor result = new MatrixCursor(projection);
                result.newRow().add(Document.COLUMN_DISPLAY_NAME, assignedName);
                return result;
            }
            if (exhaustTimeout) SystemClock.sleep(16_000);
            MatrixCursor cursor = new MatrixCursor(projection) {
                @Override
                public void registerContentObserver(ContentObserver observer) {
                    super.registerContentObserver(observer);
                    if (finishOnNotification && loading) {
                        loading = false;
                        onChange(false);
                    }
                }
            };
            cursor.newRow().add(Document.COLUMN_DISPLAY_NAME, "photo.jpg")
                    .add(Document.COLUMN_DOCUMENT_ID, "existing").add(Document.COLUMN_MIME_TYPE, "image/jpeg");
            cursor.newRow().add(Document.COLUMN_DISPLAY_NAME, "account")
                    .add(Document.COLUMN_DOCUMENT_ID, "account-id").add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR);
            if (!loading) {
                cursor.newRow().add(Document.COLUMN_DISPLAY_NAME, "clip.mp4")
                        .add(Document.COLUMN_DOCUMENT_ID, "clip").add(Document.COLUMN_MIME_TYPE, "video/mp4");
            }
            Bundle extras = new Bundle();
            extras.putBoolean(DocumentsContract.EXTRA_LOADING, loading);
            extras.putString(DocumentsContract.EXTRA_ERROR, error);
            cursor.setExtras(extras);
            return cursor;
        }

        @Override
        public Bundle call(String method, String arg, Bundle extras) {
            assertEquals("android:createDocument", method);
            createdName = extras.getString(Document.COLUMN_DISPLAY_NAME);
            Uri parent = extras.getParcelable("uri");
            createdIn = DocumentsContract.getDocumentId(parent);
            Bundle result = new Bundle();
            result.putParcelable("uri", DocumentsContract.buildDocumentUriUsingTree(parent, "saved"));
            return result;
        }

        @Override
        public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            return ParcelFileDescriptor.open(new File(getContext().getCacheDir(), "saved"),
                    ParcelFileDescriptor.parseMode(mode));
        }

        @Override public boolean onCreate() { return true; }
        @Override public String getType(Uri uri) { return "image/jpeg"; }
        @Override public Uri insert(Uri uri, ContentValues values) { throw new AssertionError(); }
        @Override public int update(Uri uri, ContentValues values, String s, String[] args) { throw new AssertionError(); }
        @Override public int delete(Uri uri, String s, String[] args) { throw new AssertionError(); }
    }
}
