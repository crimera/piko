package app.morphe.extension.newx.timeline;

import java.util.List;

/** Admission for the ordinary native grid. Special media surfaces keep their own renderer. */
public final class TimelinePhotoMosaic {
    private static volatile Class<?>[] supported;

    private TimelinePhotoMosaic() {}

    /** These three types are resolved from the pinned host media renderer at patch time. */
    public static void registerGridMediaTypes(Class<?> photo, Class<?> video, Class<?> gif) {
        if (photo == null || video == null || gif == null
                || photo == video || photo == gif || video == gif) {
            supported = null;
            return;
        }
        supported = new Class<?>[]{photo, video, gif};
    }

    public static boolean supportsGrid(List<?> media) {
        Class<?>[] types = supported;
        if (types == null || media == null || media.size() < 2 || media.size() > 4) return false;
        for (Object item : media) {
            if (!types[0].isInstance(item) && !types[1].isInstance(item) && !types[2].isInstance(item)) return false;
        }
        return true;
    }
}
