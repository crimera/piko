/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.download;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.net.Uri;
import android.system.Os;
import android.system.StructStat;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.NavigableSet;
import java.util.TreeSet;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE, shadows = InstagramVideoCacheTest.SizeOnlyOs.class)
public class InstagramVideoCacheTest {
    private static final String KEY = "123_t.456v.mp4";
    private static final String LISTED = "https://a.cdninstagram.com/o1/v/story.mp4?_nc_gid=one&oh=00_A";
    private static final String LISTED_AGAIN = "https://b.cdninstagram.com/o1/v/story.mp4?_nc_gid=two&oh=00_B";
    private static final String OTHER_FILE = "https://a.cdninstagram.com/o1/v/other.mp4?_nc_gid=one&oh=00_A";
    private static final String FALLBACK = "https://i.instagram.com/api/v1/direct_v2/media_fallback/?entity_id=111";
    private static final String OTHER_FALLBACK = "https://i.instagram.com/api/v1/direct_v2/media_fallback/?entity_id=222";
    private static final byte[] VIDEO = {1, 2, 3, 4, 5};
    private static final byte[] START = {1, 2};

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final FakeManager manager = new FakeManager();

    @Before
    public void setUp() {
        InstagramVideoCache.clear();
    }

    @Test
    public void bothLinksOfAFileListedTwiceAreServed() throws IOException {
        play(LISTED, KEY, VIDEO);
        play(LISTED_AGAIN, KEY, VIDEO);

        assertServed(InstagramVideoCache.open(LISTED_AGAIN));
        assertServed(InstagramVideoCache.open(LISTED));
    }

    @Test
    public void twoFilesUnderOneKeyAreNotServed() throws IOException {
        play(LISTED, KEY, VIDEO);
        play(OTHER_FILE, KEY, VIDEO);

        assertNull(InstagramVideoCache.open(LISTED));
        assertNull(InstagramVideoCache.open(OTHER_FILE));
    }

    @Test
    public void aVideoNamedByTheQueryIsNotServedForAnotherOne() throws IOException {
        play(FALLBACK, KEY, VIDEO);

        assertServed(InstagramVideoCache.open(FALLBACK));
        assertNull(InstagramVideoCache.open(OTHER_FALLBACK));
    }

    @Test
    public void anIncompleteFallbackDoesNotUseAnotherCachedVideo() throws IOException {
        play(FALLBACK, KEY, VIDEO);
        play(OTHER_FALLBACK, "2.456v.mp4", START);

        assertNull(InstagramVideoCache.open(OTHER_FALLBACK));
    }

    @Test
    public void anEncodedSlashIsNotAPathSeparator() throws IOException {
        play("https://a.cdninstagram.com/video/a%2Fb.mp4?oh=one", KEY, VIDEO);

        assertServed(InstagramVideoCache.open("https://b.fbcdn.net/video/a%2Fb.mp4?oh=two"));
        assertNull(InstagramVideoCache.open("https://a.cdninstagram.com/video/a/b.mp4?oh=one"));
    }

    // The incomplete copies come before and after the complete one, so neither the first nor the last key is enough.
    @Test
    public void theCompleteCopyOfAFileUnderSeveralKeysIsServed() throws IOException {
        play(LISTED, "1.456v.mp4", START);
        play(LISTED, "2.456v.mp4", VIDEO);
        play(LISTED_AGAIN, "3.456v.mp4", START);

        assertServed(InstagramVideoCache.open(LISTED));
        assertServed(InstagramVideoCache.open(LISTED_AGAIN));
    }

    @Test
    public void anOpenCopyStaysReadableWhenTheFileIsPlayedUnderAnotherKey() throws IOException {
        play(LISTED, "1.456v.mp4", VIDEO);
        InputStream opened = InstagramVideoCache.open(LISTED);
        play(LISTED_AGAIN, "2.456v.mp4", START);

        assertServed(opened);
    }

    private void play(String url, String key, byte[] cached) throws IOException {
        File span = folder.newFile();
        Files.write(span.toPath(), cached);
        manager.videoCacheField.spans.put(key, new FakeSpan(span));
        InstagramVideoCache.remember(manager, Uri.parse(url), key);
    }

    private static void assertServed(InputStream video) throws IOException {
        assertNotNull(video);
        try (InputStream input = video) {
            assertArrayEquals(VIDEO, input.readAllBytes());
        }
    }

    public static final class FakeManager {
        public final FakeCache videoCacheField = new FakeCache();
    }

    public static final class FakeCache {
        private final Map<String, FakeSpan> spans = new HashMap<>();

        public long videoContentLengthMethod(String key) {
            return VIDEO.length;
        }

        public NavigableSet<FakeSpan> videoSpansMethod(String key) {
            return new TreeSet<>(Collections.singleton(spans.get(key)));
        }
    }

    public static final class FakeSpan implements Comparable<FakeSpan> {
        public final File videoSpanFile;
        public final long videoSpanPosition = 0;
        public final long videoSpanLength;

        FakeSpan(File file) {
            videoSpanFile = file;
            videoSpanLength = file.length();
        }

        @Override
        public int compareTo(FakeSpan other) {
            return Long.compare(videoSpanPosition, other.videoSpanPosition);
        }
    }

    /** Robolectric's fstat reports size 0 for every file, and the cache would then refuse to read any span. */
    @Implements(Os.class)
    public static final class SizeOnlyOs {
        @Implementation
        protected static StructStat stat(String path) {
            return ofSize(new File(path).length());
        }

        @Implementation
        protected static StructStat fstat(FileDescriptor descriptor) throws IOException {
            return ofSize(new FileInputStream(descriptor).getChannel().size());
        }

        private static StructStat ofSize(long size) {
            return new StructStat(0, 0, 0, 0, 0, 0, 0, size, 0, 0, 0, 0, 0);
        }
    }
}
