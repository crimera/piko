/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public final class VideoWebsiteCardPlayerTest {
    static final class FakePostId {
        final long id;

        FakePostId(long id) {
            this.id = id;
        }
    }

    static final class FakeMediaEntity {
        final String id;
        final String displayUrl;
        final String expandedUrl;
        final String url;
        final int startIdx;
        final int endIdx;
        final String ext;

        public FakeMediaEntity(
            int startIdx,
            int endIdx,
            String id,
            String displayUrl,
            String expandedUrl,
            String url,
            String ext
        ) {
            this.startIdx = startIdx;
            this.endIdx = endIdx;
            this.id = id;
            this.displayUrl = displayUrl;
            this.expandedUrl = expandedUrl;
            this.url = url;
            this.ext = ext;
        }
    }

    static final class FakeEntityList {
        List<Object> media;

        FakeEntityList(List<Object> media) {
            this.media = media;
        }
    }

    static final class FakeCanonicalPost {
        final FakePostId id;
        final FakeEntityList entityList;

        FakeCanonicalPost(FakePostId id, FakeEntityList entityList) {
            this.id = id;
            this.entityList = entityList;
        }
    }

    static final class FakeImmutableList extends AbstractList<Object> {
        private final List<Object> items;

        FakeImmutableList(List<Object> items) {
            this.items = items;
        }

        @Override
        public Object get(int index) {
            return items.get(index);
        }

        @Override
        public int size() {
            return items.size();
        }

        @SuppressWarnings("unused")
        public FakeImmutableList addAllImmutable(Collection<?> values) {
            List<Object> next = new ArrayList<>(items);
            next.addAll(values);
            return new FakeImmutableList(next);
        }
    }

    static final class FakeListWithDecoy extends AbstractList<Object> {
        private final List<Object> items;

        FakeListWithDecoy(List<Object> items) {
            this.items = items;
        }

        @Override
        public Object get(int index) {
            return items.get(index);
        }

        @Override
        public int size() {
            return items.size();
        }

        @SuppressWarnings("unused")
        public List<Object> decoyReturningJdkList(Collection<?> values) {
            return List.copyOf(values);
        }

        @SuppressWarnings("unused")
        public FakeImmutableList addAllImmutable(Collection<?> values) {
            List<Object> next = new ArrayList<>(items);
            next.addAll(values);
            return new FakeImmutableList(next);
        }
    }

    static final class FakeLegacyCard {
        final List<FakeBinding> bindings;

        FakeLegacyCard(List<FakeBinding> bindings) {
            this.bindings = bindings;
        }
    }

    static final class FakeBinding {
        final String key;
        final Object value;

        FakeBinding(String key, Object value) {
            this.key = key;
            this.value = value;
        }
    }

    static final class FakeUnifiedCardValue {
        final String typeName;
        final Object cardData;

        FakeUnifiedCardValue(String typeName, Object cardData) {
            this.typeName = typeName;
            this.cardData = cardData;
        }
    }

    static final class FakeUnifiedCardData {
        final FakeLayout layout;

        FakeUnifiedCardData(FakeLayout layout) {
            this.layout = layout;
        }
    }

    static final class FakeLayout {
        private final List<Object> components;

        FakeLayout(List<Object> components) {
            this.components = components;
        }

        @SuppressWarnings("unused")
        public List<Object> components() {
            return components;
        }
    }

    static final class FakeMediaComponent {
        final Object media;

        FakeMediaComponent(Object media) {
            this.media = media;
        }
    }

    static final class FakeUnifiedVideo {
        final Object mediaVideo;

        FakeUnifiedVideo(Object mediaVideo) {
            this.mediaVideo = mediaVideo;
        }
    }

    static final class FakeMediaContentVideo {
        final String mediaId;
        Object sourcePostId;

        FakeMediaContentVideo(String mediaId, Object sourcePostId) {
            this.mediaId = mediaId;
            this.sourcePostId = sourcePostId;
        }
    }

    @Before
    public void setUp() {
        VideoWebsiteCardPlayer.configure(new VideoWebsiteCardPlayer.Config(
            "bindings",
            "key",
            "value",
            "typeName",
            "cardData",
            FakeUnifiedCardData.class.getName(),
            "layout",
            "components",
            FakeMediaComponent.class.getName(),
            "media",
            FakeUnifiedVideo.class.getName(),
            "mediaVideo",
            FakeMediaContentVideo.class.getName(),
            "sourcePostId",
            FakeImmutableList.class.getName(),
            "mediaId",
            "id",
            "id",
            "entityList",
            "media",
            FakeMediaEntity.class.getName(),
            "id"
        ));
        VideoWebsiteCardPlayer.setSettingSupplier(() -> true);
    }

    @After
    public void tearDown() {
        VideoWebsiteCardPlayer.configure(null);
        VideoWebsiteCardPlayer.setSettingSupplier(null);
    }

    @Test
    public void promotesSingleVideoWebsiteCardAndBackfillsIdsAndMediaEntity() {
        FakeCanonicalPost post = new FakeCanonicalPost(new FakePostId(123456L), new FakeEntityList(List.of()));
        FakeMediaContentVideo video = new FakeMediaContentVideo("vid-1", null);
        FakeLegacyCard card = cardOf("video_website", List.of(
            new FakeMediaComponent(new FakeUnifiedVideo(video))
        ));

        Object result = VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeImmutableList(List.of()),
            card,
            post
        );

        assertNotNull(result);
        List<?> promoted = (List<?>) result;
        assertEquals(1, promoted.size());
        assertSame(video, promoted.get(0));
        assertSame(post.id, video.sourcePostId);
        assertEquals(1, post.entityList.media.size());
        FakeMediaEntity entity = (FakeMediaEntity) post.entityList.media.get(0);
        assertEquals("vid-1", entity.id);
        assertEquals("https://x.com/i/status/123456/video/1", entity.expandedUrl);
    }

    @Test
    public void preservesExistingSourcePostIdAndMatchingMediaEntity() {
        FakePostId existingId = new FakePostId(999L);
        FakeMediaEntity existingEntity = new FakeMediaEntity(0, 0, "vid-1", "disp", "https://example.com/v", "https://example.com/v", null);
        FakeCanonicalPost post = new FakeCanonicalPost(new FakePostId(123456L), new FakeEntityList(List.of(existingEntity)));
        FakeMediaContentVideo video = new FakeMediaContentVideo("vid-1", existingId);
        FakeLegacyCard card = cardOf("video_website", List.of(
            new FakeMediaComponent(new FakeUnifiedVideo(video))
        ));

        Object result = VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeImmutableList(List.of()),
            card,
            post
        );

        assertNotNull(result);
        assertSame(existingId, video.sourcePostId);
        assertEquals(1, post.entityList.media.size());
        assertSame(existingEntity, post.entityList.media.get(0));
    }

    @Test
    public void returnsNullWhenSettingDisabled() {
        VideoWebsiteCardPlayer.setSettingSupplier(() -> false);
        FakeCanonicalPost post = new FakeCanonicalPost(new FakePostId(123L), new FakeEntityList(List.of()));
        FakeLegacyCard card = cardOf("video_website", List.of(
            new FakeMediaComponent(new FakeUnifiedVideo(new FakeMediaContentVideo("vid-1", null)))
        ));

        assertNull(VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeImmutableList(List.of()),
            card,
            post
        ));
    }

    @Test
    public void returnsNullWhenPostAlreadyHasMedia() {
        FakeCanonicalPost post = new FakeCanonicalPost(new FakePostId(123L), new FakeEntityList(List.of()));
        FakeLegacyCard card = cardOf("video_website", List.of(
            new FakeMediaComponent(new FakeUnifiedVideo(new FakeMediaContentVideo("vid-1", null)))
        ));

        assertNull(VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeImmutableList(List.of(new Object())),
            card,
            post
        ));
    }

    @Test
    public void skipsUnsupportedCardType() {
        FakeCanonicalPost post = new FakeCanonicalPost(new FakePostId(123L), new FakeEntityList(List.of()));
        FakeLegacyCard card = cardOf("image_website", List.of(
            new FakeMediaComponent(new FakeUnifiedVideo(new FakeMediaContentVideo("vid-1", null)))
        ));

        assertNull(VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeImmutableList(List.of()),
            card,
            post
        ));
    }

    @Test
    public void skipsMultiVideoCards() {
        FakeCanonicalPost post = new FakeCanonicalPost(new FakePostId(123L), new FakeEntityList(List.of()));
        FakeLegacyCard card = cardOf("video_website", List.of(
            new FakeMediaComponent(new FakeUnifiedVideo(new FakeMediaContentVideo("vid-1", null))),
            new FakeMediaComponent(new FakeUnifiedVideo(new FakeMediaContentVideo("vid-2", null)))
        ));

        assertNull(VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeImmutableList(List.of()),
            card,
            post
        ));
    }

    @Test
    public void skipsNonVideoUnifiedComponents() {
        FakeCanonicalPost post = new FakeCanonicalPost(new FakePostId(123L), new FakeEntityList(List.of()));
        FakeLegacyCard card = cardOf("video_website", List.of(
            new FakeMediaComponent(new Object())
        ));

        assertNull(VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeImmutableList(List.of()),
            card,
            post
        ));
    }

    @Test
    public void skipsNonImmutableListReturnTypeWhenInterfaceSpecified() {
        FakeCanonicalPost post = new FakeCanonicalPost(new FakePostId(123L), new FakeEntityList(List.of()));
        FakeMediaContentVideo video = new FakeMediaContentVideo("vid-1", null);
        FakeLegacyCard card = cardOf("video_website", List.of(
            new FakeMediaComponent(new FakeUnifiedVideo(video))
        ));

        Object result = VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeListWithDecoy(List.of()),
            card,
            post
        );

        assertNotNull(result);
        assertSame(video, ((List<?>) result).get(0));
    }

    private static FakeLegacyCard cardOf(String typeName, List<Object> components) {
        return new FakeLegacyCard(List.of(
            new FakeBinding("unified_card", new FakeUnifiedCardValue(
                typeName,
                new FakeUnifiedCardData(new FakeLayout(components))
            ))
        ));
    }
}
