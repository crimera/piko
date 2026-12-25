package app.morphe.extension.newx.timeline;

import org.junit.Before;
import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class TimelinePhotoMosaicTest {
    private static final class Photo {}
    private static final class Video {}
    private static final class Gif {}
    private static final class Unknown {}
    private final Photo photo = new Photo();
    private final Video video = new Video();
    private final Gif gif = new Gif();

    @Before public void bindHostModels() {
        TimelinePhotoMosaic.registerGridMediaTypes(Photo.class, Video.class, Gif.class);
    }
    @Test public void acceptsTwoThreeAndFourPhotos() {
        assertTrue(TimelinePhotoMosaic.supportsGrid(List.of(photo, photo)));
        assertTrue(TimelinePhotoMosaic.supportsGrid(List.of(photo, photo, photo)));
        assertTrue(TimelinePhotoMosaic.supportsGrid(List.of(photo, photo, photo, photo)));
    }
    @Test public void acceptsTwoThreeAndFourMixedOrPlayerItemsRegardlessOfOrder() {
        assertTrue(TimelinePhotoMosaic.supportsGrid(List.of(photo, video)));
        assertTrue(TimelinePhotoMosaic.supportsGrid(List.of(gif, photo)));
        assertTrue(TimelinePhotoMosaic.supportsGrid(List.of(video, video)));
        assertTrue(TimelinePhotoMosaic.supportsGrid(List.of(gif, gif)));
        assertTrue(TimelinePhotoMosaic.supportsGrid(List.of(video, gif, photo)));
        assertTrue(TimelinePhotoMosaic.supportsGrid(List.of(gif, video, gif, video)));
    }
    @Test public void keepsSingleOversizeUnresolvedAndUnknownMediaNative() {
        assertFalse(TimelinePhotoMosaic.supportsGrid(null));
        assertFalse(TimelinePhotoMosaic.supportsGrid(List.of()));
        for (Object single : List.of(photo, video, gif)) assertFalse(TimelinePhotoMosaic.supportsGrid(List.of(single)));
        assertFalse(TimelinePhotoMosaic.supportsGrid(List.of(photo, photo, photo, video, gif)));
        assertFalse(TimelinePhotoMosaic.supportsGrid(List.of(photo, new Unknown())));
        assertFalse(TimelinePhotoMosaic.supportsGrid(Arrays.asList(photo, null)));
    }
    @Test public void missingOrDuplicateRegistrationFailsClosed() {
        TimelinePhotoMosaic.registerGridMediaTypes(Photo.class, Video.class, null);
        assertFalse(TimelinePhotoMosaic.supportsGrid(List.of(photo, video)));
        TimelinePhotoMosaic.registerGridMediaTypes(Photo.class, Video.class, Video.class);
        assertFalse(TimelinePhotoMosaic.supportsGrid(List.of(photo, video)));
    }
}
