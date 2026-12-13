package app.morphe.extension.crimera.sheet;

import java.util.List;

/**
 * One media entry offered by {@link MediaPickerDialog}. Accessors return null when the host has
 * no value for an optional field.
 */
public interface MediaPickerItem {
    String url();

    String extension();

    String mimeType();

    String label();

    String thumbnailUrl();

    String thumbnailCacheUrl();

    String resolution();

    List<? extends MediaPickerItem> resolutionOptions();
}
