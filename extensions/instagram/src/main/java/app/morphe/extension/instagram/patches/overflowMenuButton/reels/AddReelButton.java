/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
*/

package app.morphe.extension.instagram.patches.overflowMenuButton.reels;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.content.Context;
import android.view.View;

import java.lang.reflect.Method;

import app.morphe.extension.crimera.ObjectBrowser;
import app.morphe.extension.instagram.ui.InstagramUi;
import app.morphe.extension.instagram.entity.MediaData;
import app.morphe.extension.instagram.patches.download.DownloadUtils;
import app.morphe.extension.instagram.patches.download.ReelDownload;
import app.morphe.extension.instagram.patches.feed.MoreOptionsPatch;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;

public class AddReelButton {
    // The patch replaces the first string in this method with Instagram's button builder method name.
    private static void addReelButton(Context context, Object helperObject, String iconName,
                                      String label, View.OnClickListener onClick) {
        try {
            int icon = ResourceUtils.getIdentifier(ResourceType.DRAWABLE, iconName);
            Method method = helperObject.getClass().getDeclaredMethod(
                    "A01", Context.class, View.OnClickListener.class, String.class, int.class);
            method.setAccessible(true);
            method.invoke(helperObject, context, onClick, label, icon);
        } catch (Exception e) {
            Logger.printException(() -> "Error at addReelButton", e);
        }
    }

    public static void includeCustomReelOverflowButtons(Context context, Object helperObject,
                                                        Object mediaObject, int currentMediaIndex, Object viewer) {
        if (Pref.pikoDebug()) {
            addReelButton(context, helperObject, InstagramUi.DRAWABLE_DEBUG_ICON, str("piko_debug"),
                    view -> ObjectBrowser.browseObject(context, new MediaData(mediaObject)));
        }

        if (Pref.enableDownload()) {
            addReelButton(context, helperObject, InstagramUi.DRAWABLE_DOWNLOAD_ICON, str("piko_download_options"),
                    view -> DownloadUtils.showDownloadOptions(context, null, mediaObject, currentMediaIndex,
                            ReelDownload.pauseForDialog(viewer)));
        }
        if (Pref.downloadWithExternalDownloader()) {
            addReelButton(context, helperObject, InstagramUi.DRAWABLE_DOWNLOAD_ICON, str("piko_download_with_external_downloader"),
                    view -> DownloadUtils.externalDownloader(mediaObject, currentMediaIndex));
        }
        if (Pref.moreOptionsOnPost()) {
            addReelButton(context, helperObject, InstagramUi.DRAWABLE_MORE_OPTIONS_ICON, str("piko_more_options"),
                    view -> MoreOptionsPatch.reelMoreOptions(context, mediaObject, currentMediaIndex,
                            ReelDownload.pauseForDialog(viewer)));
        }
    }
}
