/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.utils;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Environment;
import android.util.Log;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import java.io.File;
import java.net.HttpURLConnection;

import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.entity.DeveloperOptions;
import app.morphe.extension.instagram.patches.comment.CopyMediaImage;
import app.morphe.extension.instagram.patches.customise.appicon.AppIcons;
import app.morphe.extension.instagram.patches.customise.font.FontStorage;
import app.morphe.extension.instagram.settings.preference.widgets.InstagramPreferenceStyle;
import app.morphe.extension.crimera.PikoUtils;
import app.morphe.extension.instagram.patches.dm.InboxLock;
import app.morphe.extension.instagram.patches.focusLock.FocusLock;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.requests.Requester;
import app.morphe.extension.shared.requests.Route;
import app.morphe.extension.shared.Logger;
import static app.morphe.extension.shared.requests.Route.Method.GET;

public class InstaUtils {

    public static void setClipboard(CharSequence text) {
        Utils.setClipboard(text);
        CopyMediaImage.cancelPending();
    }

    public static void decompileExperiments(boolean asJson) {
        String appVersionName = Utils.getAppVersionName();
        DeveloperOptions developerOptions = new DeveloperOptions();

        String fileName = appVersionName + " Experiments";
        boolean fileDone = false;
        String data = "";
        String fileDoneTxt = " failed";

        if (asJson) {
            fileName += ".json";
            data = developerOptions.toJSONObject().toString();
        } else {
            fileName += ".txt";
            data = developerOptions.toString();
        }
        fileDone = PikoUtils.pikoWriteFile(fileName, Constants.DEFAULT_PIKO_FOLDER, data, false);
        fileDoneTxt = fileDone ? " created" : fileDoneTxt;
        PikoUtils.toast(fileName + fileDoneTxt);
    }

    public static void showResetSettingsDialog(Context context) {
        if (FocusLock.isActive()) {
            PikoUtils.toast(str("piko_focus_lock_blocked_action"));
            return;
        }
        // A reset would also turn Inbox lock off, so it has to be confirmed first while the lock is up.
        if (InboxLock.mustConfirmToDisable() && context instanceof Activity) {
            InboxLock.confirmIfLocked((Activity) context, () -> showResetSettingsDialog(context), null);
            return;
        }
        new AlertDialog.Builder(InstagramPreferenceStyle.dialogContext(context))
                .setTitle(str("piko_reset_pref_confirm"))
                .setNegativeButton(str("piko_cancel"), null)
                .setPositiveButton(
                        str("piko_ok"),
                        (dialogInterface, which) -> deletePref()
                )
                .show();
    }

    /**
     * Restarts the app. Not {@code Utils.restartApp}: that ends in {@code System.exit}, whose exit
     * hooks include Instagram's crash reporter (breakpad), which waits on a child process and so
     * blocks the main thread until the system reports an ANR. A killed process skips the exit
     * hooks, and the launch queued just before starts the app again in a new process.
     */
    public static void restartApp(Context context) {
        try {
            Intent intent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                context.startActivity(AppIcons.mainActivityIntent(context, intent));
            }
        } catch (RuntimeException e) {
            Logger.printException(() -> "Failed to relaunch the app", e);
        }
        Process.killProcess(Process.myPid());
    }

    public static void deletePref(){
        // The font file lives outside the preferences, so a reset removes it separately.
        FontStorage.delete();
        if(Pref.clearAllPreferences()){
            PikoUtils.toast(str("piko_reset_pref_success"));
            restartApp(Utils.getContext());
        }else{
            PikoUtils.toast(str("piko_reset_pref_failed"));
        }
    }

    public static void downloadFile(String host, String endpoint, File outputFile, Runnable onComplete) {
        Context context = Utils.getContext();

        if (!Utils.isNetworkConnected()) {
            PikoUtils.toast(str("piko_no_internet"));
            return;
        }
        Utils.runOnBackgroundThread(() -> {
            try {
                Route route = new Route(GET, endpoint);
                HttpURLConnection connection = Requester.getConnectionFromRoute(host, route);
                String response = Requester.parseString(connection);

                boolean fileWritten = PikoUtils.writeFile(outputFile, response.getBytes(), false);

                new Handler(Looper.getMainLooper()).post(() -> {
                    if (!fileWritten) {
                        PikoUtils.toast(str("piko_download_failed_media") + outputFile.getName());
                        return;
                    }
                    PikoUtils.toast(str("piko_downloaded_media") + outputFile.getName());

                    if (onComplete != null) {
                        onComplete.run();
                    }
                });

            } catch (Exception e) {
                PikoUtils.logger(e);
                PikoUtils.toast(str("piko_download_failed_media") + outputFile.getName());
            }
        });
    }
}
