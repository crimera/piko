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
    private static final Object POST_ID = new Object();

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
        Object sourcePostId;

        FakeMediaContentVideo(Object sourcePostId) {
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
            "sourcePostId"
        ));
        VideoWebsiteCardPlayer.setSettingSupplier(() -> true);
    }

    @After
    public void tearDown() {
        VideoWebsiteCardPlayer.configure(null);
        VideoWebsiteCardPlayer.setSettingSupplier(null);
    }

    @Test
    public void promotesSingleVideoWebsiteCardAndBackfillsSourcePostId() {
        FakeMediaContentVideo video = new FakeMediaContentVideo(null);
        FakeLegacyCard card = cardOf("video_website", List.of(
            new FakeMediaComponent(new FakeUnifiedVideo(video))
        ));

        Object result = VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeImmutableList(List.of()),
            card,
            POST_ID
        );

        assertNotNull(result);
        List<?> promoted = (List<?>) result;
        assertEquals(1, promoted.size());
        assertSame(video, promoted.get(0));
        assertSame(POST_ID, video.sourcePostId);
    }

    @Test
    public void preservesExistingSourcePostId() {
        Object existingId = new Object();
        FakeMediaContentVideo video = new FakeMediaContentVideo(existingId);
        FakeLegacyCard card = cardOf("video_website", List.of(
            new FakeMediaComponent(new FakeUnifiedVideo(video))
        ));

        Object result = VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeImmutableList(List.of()),
            card,
            POST_ID
        );

        assertNotNull(result);
        assertSame(existingId, video.sourcePostId);
    }

    @Test
    public void returnsNullWhenSettingDisabled() {
        VideoWebsiteCardPlayer.setSettingSupplier(() -> false);
        FakeLegacyCard card = cardOf("video_website", List.of(
            new FakeMediaComponent(new FakeUnifiedVideo(new FakeMediaContentVideo(null)))
        ));

        assertNull(VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeImmutableList(List.of()),
            card,
            POST_ID
        ));
    }

    @Test
    public void returnsNullWhenPostAlreadyHasMedia() {
        FakeLegacyCard card = cardOf("video_website", List.of(
            new FakeMediaComponent(new FakeUnifiedVideo(new FakeMediaContentVideo(null)))
        ));

        assertNull(VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeImmutableList(List.of(new Object())),
            card,
            POST_ID
        ));
    }

    @Test
    public void skipsUnsupportedCardType() {
        FakeLegacyCard card = cardOf("image_website", List.of(
            new FakeMediaComponent(new FakeUnifiedVideo(new FakeMediaContentVideo(null)))
        ));

        assertNull(VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeImmutableList(List.of()),
            card,
            POST_ID
        ));
    }

    @Test
    public void skipsMultiVideoCards() {
        FakeLegacyCard card = cardOf("video_website", List.of(
            new FakeMediaComponent(new FakeUnifiedVideo(new FakeMediaContentVideo(null))),
            new FakeMediaComponent(new FakeUnifiedVideo(new FakeMediaContentVideo(null)))
        ));

        assertNull(VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeImmutableList(List.of()),
            card,
            POST_ID
        ));
    }

    @Test
    public void skipsNonVideoUnifiedComponents() {
        FakeLegacyCard card = cardOf("video_website", List.of(
            new FakeMediaComponent(new Object())
        ));

        assertNull(VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeImmutableList(List.of()),
            card,
            POST_ID
        ));
    }

    @Test
    public void skipsNonImmutableListReturnTypeWhenInterfaceSpecified() {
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
            FakeImmutableList.class.getName()
        ));
        FakeMediaContentVideo video = new FakeMediaContentVideo(null);
        FakeLegacyCard card = cardOf("video_website", List.of(
            new FakeMediaComponent(new FakeUnifiedVideo(video))
        ));

        Object result = VideoWebsiteCardPlayer.promoteUnifiedCardMedia(
            new FakeListWithDecoy(List.of()),
            card,
            POST_ID
        );

        assertNotNull(result);
        assertSame(video, ((List<?>) result).get(0));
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

    private static FakeLegacyCard cardOf(String typeName, List<Object> components) {
        return new FakeLegacyCard(List.of(
            new FakeBinding("unified_card", new FakeUnifiedCardValue(
                typeName,
                new FakeUnifiedCardData(new FakeLayout(components))
            ))
        ));
    }
}
