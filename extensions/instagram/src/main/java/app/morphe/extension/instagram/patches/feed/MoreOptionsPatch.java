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
import app.morphe.extension.instagram.settings.ActivityHook;
import app.morphe.extension.instagram.utils.InstaUtils;
import app.morphe.extension.instagram.utils.MediaUrls;
import app.morphe.extension.instagram.utils.Pref;

import com.instagram.common.session.UserSession;

public class MoreOptionsPatch {

    public static void postMoreOptions(Context context, UserSession userSession, Object mediaObject, int currentMediaIndex) {
        showOptions(context, userSession, mediaObject, currentMediaIndex, false, null);
    }

    public static void reelMoreOptions(Context context, Object mediaObject, int currentMediaIndex,
                                       DialogInterface.OnDismissListener onDismiss) {
        showOptions(context, null, mediaObject, currentMediaIndex, false, onDismiss);
    }

    public static void storyMoreOptions(Context context, UserSession userSession, Object mediaObject,
                                        DialogInterface.OnDismissListener onDismiss) {
        showOptions(context, userSession, mediaObject, 0, true, onDismiss);
    }

    private static MediaData addMediaOptions(ArrayList<String> options, MediaData post, int index) {
        try {
            MediaData current = post.getMediaAt(index);
            boolean video = current.isVideo();
            options.add(str("piko_copy_media_link"));
            options.add(str(video ? "piko_open_video_externally" : "piko_open_image_externally"));
            return current;
        } catch (Exception | LinkageError e) {
            // The caption and author can still be copied when the current item is unavailable.
            Logger.printException(() -> "Could not read media for more options", e);
            return null;
        }
    }

    private static void handleMediaOption(Context context, MediaData media, boolean copyLink) {
        try {
            String link = media.getMediaLink();
            if (link != null && !link.isEmpty()) {
                if (copyLink) {
                    InstaUtils.setClipboard(MediaUrls.forViewing(link));
                    Utils.showToastShort(str("piko_copied_media_link"));
                } else {
                    ActivityHook.openMediaExternally(context, link, media.isVideo());
                }
                return;
            }
        } catch (Exception | LinkageError e) {
            Logger.printException(() -> "Could not handle media link", e);
        }
        Utils.showToastShort(str("piko_media_link_unavailable"));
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
            MediaData currentMedia = addMediaOptions(options, mediaData, currentMediaIndex);
            if (!story && Pref.enableDownload()) {
                options.add(str("piko_download_options"));
            }
            CharSequence[] items = options.toArray(new CharSequence[0]);
            boolean[] downloadHandlesDismissal = {false};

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

                        } else if (selectedOption.equals(str("piko_copy_media_link"))) {
                            handleMediaOption(context, currentMedia, true);
                            return;

                        } else if (selectedOption.equals(str("piko_open_video_externally"))
                                || selectedOption.equals(str("piko_open_image_externally"))) {
                            handleMediaOption(context, currentMedia, false);
                            return;

                        } else if (!story && Pref.enableDownload()
                                && selectedOption.equals(str("piko_download_options"))) {
                            DownloadUtils.showDownloadOptions(
                                    context, userSession, mediaObject, currentMediaIndex, onDismiss);
                            downloadHandlesDismissal[0] = true;
                            return;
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

            if (onDismiss != null) {
                // The download flow also calls onDismiss if its first dialog fails to open.
                dialog.setOnDismissListener(d -> {
                    if (!downloadHandlesDismissal[0]) onDismiss.onDismiss(d);
                });
            }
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
