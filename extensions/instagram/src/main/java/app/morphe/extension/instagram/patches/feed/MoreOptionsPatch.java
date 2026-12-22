/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.patches.feed;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.content.Context;
import android.content.DialogInterface;
import java.util.ArrayList;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.Logger;

import app.morphe.extension.instagram.patches.download.DownloadUtils;
import app.morphe.extension.instagram.entity.InstagramDialogBox;
import app.morphe.extension.instagram.entity.MediaData;
import app.morphe.extension.instagram.entity.UserData;
import app.morphe.extension.instagram.utils.InstaUtils;
import app.morphe.extension.instagram.utils.Pref;

import com.instagram.common.session.UserSession;

public class MoreOptionsPatch {

    public static void postMoreOptions(Context context, UserSession userSession, Object mediaObject, int currentMediaIndex) {
        showOptions(context, userSession, mediaObject, currentMediaIndex, false, null);
    }

    public static void storyMoreOptions(Context context, UserSession userSession, Object mediaObject,
                                        DialogInterface.OnDismissListener onDismiss) {
        showOptions(context, userSession, mediaObject, 0, true, onDismiss);
    }

    private static void showOptions(Context context, UserSession userSession, Object mediaObject,
                                    int currentMediaIndex, boolean story, DialogInterface.OnDismissListener onDismiss) {
        try {
            MediaData mediaData = new MediaData(mediaObject, userSession);
            InstagramDialogBox dialog = new InstagramDialogBox(context);

            ArrayList<String> options = new ArrayList<>();
            if (!story) {
                options.add(str("piko_copy_post_description"));
            }
            options.add(str("piko_copy_post_owner_username"));
            options.add(str("piko_copy_post_owner_fullname"));
            if (!story && Pref.enableDownload()) {
                options.add(str("piko_download_options"));
            }
            CharSequence[] items = options.toArray(new CharSequence[0]);

            dialog.addDialogMenuItems(items, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int which) {
                    try {
                        String selectedOption = options.get(which);
                        String stringToCopy = null;

                        if (selectedOption.equals(str("piko_copy_post_description"))) {
                            stringToCopy = mediaData.getDescriptionText();

                        } else if (selectedOption.equals(str("piko_copy_post_owner_username"))) {
                            UserData userData = mediaData.getUserData();
                            stringToCopy = userData == null ? null : userData.getUsername();

                        } else if (selectedOption.equals(str("piko_copy_post_owner_fullname"))) {
                            UserData userData = mediaData.getUserData();
                            stringToCopy = userData == null ? null : userData.getFullName();

                        } else if (Pref.enableDownload() && selectedOption.equals(str("piko_download_options"))) {
                            DownloadUtils.showDownloadOptions(context, userSession, mediaObject, currentMediaIndex);

                        }
                        if (stringToCopy != null && !stringToCopy.isEmpty()) {
                            InstaUtils.setClipboard(stringToCopy);
                            Utils.showToastShort(str("piko_copied"));
                        } else if (story) {
                            Utils.showToastShort(str("piko_comment_copied_failed"));
                        }
                    } catch (Exception e) {
                        Logger.printException(() -> "Could not handle more options selection", e);
                        Utils.showToastShort(story ? str("piko_comment_copied_failed") : e.getMessage());
                    }
                }
            });

            if (onDismiss != null) dialog.setOnDismissListener(onDismiss);
            dialog.setTitle(str(story ? "piko_more_options" : "piko_post_options"));
            dialog.setNegativeButton(str("piko_close"), (d, which) -> d.dismiss());
            dialog.setCancelable(true);
            dialog.setCanceledOnTouchOutside(true);

            dialog.getDialog().show();
        } catch (Exception e) {
            Logger.printException(() -> "Could not show more options", e);
            if (onDismiss != null) onDismiss.onDismiss(null);
        }
    }

}
