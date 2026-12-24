/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.utils;

import static app.morphe.extension.instagram.utils.IgStr.str;
import static app.morphe.extension.shared.requests.Route.Method.GET;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import java.io.File;
import java.net.HttpURLConnection;
import java.util.function.Function;

import app.morphe.extension.crimera.PikoUtils;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.entity.DeveloperOptions;
import app.morphe.extension.instagram.patches.comment.CopyMediaImage;
import app.morphe.extension.instagram.patches.customise.appicon.AppIcons;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.requests.Requester;
import app.morphe.extension.shared.requests.Route;

public final class InstaUtils {
    private InstaUtils() {}

    public static void setClipboard(CharSequence text) {
        Utils.setClipboard(text);
        CopyMediaImage.cancelPending();
    }

    public static void exportExperiments(boolean asJson) {
        String appVersionName = Utils.getAppVersionName();
        DeveloperOptions developerOptions = new DeveloperOptions();
        String fileName = appVersionName + " Experiments" + (asJson ? ".json" : ".txt");
        String data = asJson ? developerOptions.toJSONObject().toString() : developerOptions.toString();
        boolean written = PikoUtils.pikoWriteFile(fileName, Constants.DEFAULT_PIKO_FOLDER, data, false);
        PikoUtils.toast(fileName + (written ? " created" : " failed"));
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

    public static void downloadFile(String host, String endpoint, File outputFile, Runnable onComplete) {
        downloadFile(host, endpoint, outputFile.getName(),
                data -> PikoUtils.writeFile(outputFile, data.getBytes(), false), onComplete);
    }

    public static void downloadFile(String host, String endpoint, String fileName,
                                    Function<String, Boolean> save, Runnable onComplete) {
        if (!Utils.isNetworkConnected()) {
            PikoUtils.toast(str("piko_no_internet"));
            return;
        }
        Utils.runOnBackgroundThread(() -> {
            try {
                Route route = new Route(GET, endpoint);
                HttpURLConnection connection = Requester.getConnectionFromRoute(host, route);
                String response = Requester.parseString(connection);

                boolean fileWritten = save.apply(response);

                new Handler(Looper.getMainLooper()).post(() -> {
                    if (!fileWritten) {
                        PikoUtils.toast(str("piko_download_failed_media") + fileName);
                        return;
                    }
                    PikoUtils.toast(str("piko_downloaded_media") + fileName);

                    if (onComplete != null) {
                        onComplete.run();
                    }
                });

            } catch (Exception e) {
                PikoUtils.logger(e);
                PikoUtils.toast(str("piko_download_failed_media") + fileName);
            }
        });
    }
}
