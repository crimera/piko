package app.morphe.extension.newx.misc;

import java.util.List;

import app.morphe.extension.crimera.settings.SettingsRegistry;

public final class ShareSheetItems {
    private static final String SCREENSHOT_FIRST = "newx.post_actions_media.share_sheet_screenshot_first";

    private ShareSheetItems() {
    }

    /** Called right after the app appends the screenshot item to the action row being built. */
    public static void moveScreenshotFirst(List<Object> items, Object screenshotItem) {
        if (!SettingsRegistry.getBooleanOrDefault(SCREENSHOT_FIRST, true)) return;

        items.remove(items.size() - 1);
        items.add(0, screenshotItem);
    }
}
