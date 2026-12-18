package app.morphe.extension.newx.misc;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import app.morphe.extension.crimera.settings.SettingsActionHandler;
import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.shared.StringRef;
import app.morphe.extension.shared.Utils;

/** Opens the beginner relay setup guide from Piko Settings -> Content -> Withheld bypass. */
public final class WithheldTutorialAction implements SettingsActionHandler {
    static final String TUTORIAL_URL =
            "https://github.com/crimera/piko/blob/dev/docs/withheld_bypass_relay.md";

    @Override
    public void run(Activity activity) {
        if (activity == null) {
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(TUTORIAL_URL));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (RuntimeException exception) {
            NewXLogger.printException(() -> "Failed to open withheld bypass tutorial", exception);
            Utils.showToastShort(StringRef.str("piko_newx_withheld_tutorial_open_failed"));
        }
    }
}
