package app.morphe.extension.newx.misc;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.crimera.sheet.MediaPickerDialog;
import app.morphe.extension.shared.settings.Setting;
import app.morphe.extension.shared.settings.StringSetting;

/**
 * NewX binding of the shared {@link MediaPickerDialog} options: reads the NewX media picker settings
 * and saves the chosen layout back to its setting.
 */
final class NewXMediaPicker {
    private static final String COPY_LINK_SETTING_ID = "newx.content.media_picker_copy_link";
    private static final String RESOLUTION_BUTTON_SETTING_ID = "newx.content.media_picker_resolution_button";
    private static final String THUMBNAILS_SETTING_ID = "newx.content.media_picker_thumbnails";
    private static final String LAYOUT_SETTING_ID = "newx.content.media_picker_layout";
    private static final String GRID_COLUMNS_SETTING_ID = "newx.content.media_picker_grid_columns";
    private static final String MERGE_BUTTON_SETTING_ID = "newx.content.media_picker_merge_button";
    private static final String LAYOUT_DEFAULT = "staggered";
    private static final String GRID_COLUMNS_DEFAULT = "auto";

    private NewXMediaPicker() {
    }

    static MediaPickerDialog.Options options() {
        MediaPickerDialog.Options options = new MediaPickerDialog.Options();
        options.copyLink = SettingsRegistry.getBooleanOrDefault(COPY_LINK_SETTING_ID, true);
        options.resolutionButton = SettingsRegistry.getBooleanOrDefault(RESOLUTION_BUTTON_SETTING_ID, true);
        options.thumbnails = SettingsRegistry.getBooleanOrDefault(THUMBNAILS_SETTING_ID, true);
        options.merge = SettingsRegistry.getBooleanOrDefault(MERGE_BUTTON_SETTING_ID, true);
        options.layoutMode = SettingsRegistry.getStringOrDefault(LAYOUT_SETTING_ID, LAYOUT_DEFAULT);
        options.gridColumns = SettingsRegistry.getStringOrDefault(GRID_COLUMNS_SETTING_ID, GRID_COLUMNS_DEFAULT);
        options.layoutStore = NewXMediaPicker::saveLayoutMode;
        return options;
    }

    private static void saveLayoutMode(String layoutKey) {
        if (!SettingsRegistry.isLoaded()) {
            SettingsRegistry.load();
        }
        Setting<?> setting = SettingsRegistry.settingOrNull(LAYOUT_SETTING_ID);
        if (setting instanceof StringSetting text) {
            text.save(layoutKey);
        }
    }
}
