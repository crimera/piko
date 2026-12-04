package app.morphe.extension.newx.misc;

import android.app.Activity;
import android.content.Context;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.crimera.settings.SettingsUi;
import app.morphe.extension.crimera.theme.PikoTheme;
import app.morphe.extension.crimera.ui.TrayView;
import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.newx.translation.PostTranslator;
import app.morphe.extension.newx.utils.NewXUtils;
import app.morphe.extension.shared.Utils;

/**
 * Handles the "Select text" post-menu option in NewX.
 *
 * <p>It opens the post text in a bottom sheet whose TextView is selectable, so part of the
 * text can be drag-selected and copied — for example just a link inside the post. This is
 * partial selection on purpose: there is deliberately no "copy all" button here, copying
 * the whole post is not the goal.
 *
 * <p>The sheet shows the post's visible text (display range, with t.co links replaced by
 * their display URLs), read through {@link PostTranslator#visiblePostText(Object)}.
 */
public final class SelectablePostTextHandler {
    private static final String OPTION_NAME = NewXPostOptionActions.SELECTABLE_TEXT_ACTION;
    private static final String MENU_SETTING_ID = "newx.content.selectable_post_text";
    private static final String URT_POST_CLASS = "com.x.models.timelines.items.UrtTimelinePost";
    private static final String OPTION_LABEL = "Select text";

    private SelectablePostTextHandler() {
    }

    public static List<?> addOption(List<?> groups) {
        return NewXPostOptions.addOption(groups, OPTION_NAME, isEnabled());
    }

    public static String labelFor(Object action, Object originalLabel) {
        if (isSelectableTextAction(action)) return OPTION_LABEL;
        return originalLabel instanceof String ? (String) originalLabel : null;
    }

    public static boolean usesIcon(Object action) {
        return isSelectableTextAction(action);
    }

    public static boolean handleOptionAction(Object presenter, Object action) {
        if (!isSelectableTextAction(action)) return false;

        try {
            NewXUtils.PresenterData presenterData = NewXUtils.findPresenterData(presenter, URT_POST_CLASS);
            Context context = presenterData.getContext();
            Object post = presenterData.getValue();
            if (context == null || post == null) {
                Utils.showToastShort("Could not find the selected post");
                return true;
            }

            Activity activity = NewXUtils.findUsableActivity(context);
            if (activity == null) {
                Utils.showToastShort("Could not find the active screen");
                return true;
            }

            String text = PostTranslator.visiblePostText(post);
            if (text == null || text.trim().isEmpty()) {
                Utils.showToastShort("This post has no text to select");
                return true;
            }

            NewXUtils.runOnUiThread(() -> showSheet(activity, text));
            return true;
        } catch (Exception exception) {
            NewXLogger.printException(() -> "Failed to open selectable post text", exception);
            Utils.showToastShort("Could not open post text");
            return true;
        }
    }

    private static void showSheet(Activity activity, String text) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        TrayView sheet = new TrayView(activity);
        sheet.setTitle("Post text");
        sheet.setSubtitle("Long-press the text to select part of it, then copy.");

        // Selectable, like the translation sheet's body: the user drag-selects only the
        // part they want (for example just a link) and copies that part.
        TextView body = SettingsUi.titleText(activity);
        body.setText(text);
        body.setTextIsSelectable(true);
        // Align with the tray header's 24dp inset.
        int inset = PikoTheme.dpToPx(activity, 24f);
        body.setPadding(inset, PikoTheme.dpToPx(activity, 12f), inset, 0);
        // Measure selectable text at its full content height rather than letting it
        // consume the ScrollView's viewport hint and scroll internally.
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.addView(body, new LinearLayout.LayoutParams(-1, -2));
        sheet.setScrollableBodyView(content);

        sheet.show();
    }

    private static boolean isEnabled() {
        return SettingsRegistry.getBooleanOrDefault(MENU_SETTING_ID, true);
    }

    private static boolean isSelectableTextAction(Object action) {
        return NewXPostOptions.isAction(action, OPTION_NAME);
    }
}
