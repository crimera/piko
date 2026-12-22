/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.patches.download;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.app.Dialog;
import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.constants.PostType;
import app.morphe.extension.instagram.ui.InstagramUi;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.instagram.utils.InstaUtils;
import app.morphe.extension.instagram.utils.MediaUrls;
import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.entity.Entity;
import app.morphe.extension.instagram.entity.MediaData;
import app.morphe.extension.instagram.entity.UserData;
import app.morphe.extension.instagram.entity.VideoData;
import app.morphe.extension.instagram.entity.VideoResolution;
import app.morphe.extension.instagram.entity.VideoVariant;
import app.morphe.extension.instagram.entity.ImageResolution;
import app.morphe.extension.instagram.entity.InstagramDialogBox;
import app.morphe.extension.instagram.entity.AudioMediaInterface;
import app.morphe.extension.instagram.entity.MediaInterface;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.instagram.settings.ActivityHook;
import app.morphe.extension.instagram.patches.Links;
import app.morphe.extension.instagram.patches.story.StoryButton;
import app.morphe.extension.crimera.legacydownloader.DownloadMetadata;
import app.morphe.extension.crimera.legacydownloader.DownloadRequest;
import app.morphe.extension.crimera.legacydownloader.MediaType;
import app.morphe.extension.crimera.PikoUtils;

import com.instagram.common.session.UserSession;

import instagram.features.stories.fragment.ReelViewerFragment;

public class DownloadUtils {

    public static String getSubfolderName(String username){
        boolean SPLIT_BY_USERNAME = Pref.downloadUsernameFolder() && SettingsStatus.downloadMedia;
        return SPLIT_BY_USERNAME ? username : null;
    }

    private static List<? extends MediaInterface> menuResolutions(MediaData media, MediaType type) {
        try {
            return type == MediaType.VIDEO ? DownloadSources.videoResolutions(media) : ImageResolution.group(media.getImageVariants());
        } catch (Exception | LinkageError e) {
            Logger.printException(() -> "Could not read download resolutions for " + type, e);
            return Collections.emptyList();
        }
    }

    private static void buildVariantDialogBox(
            Context context,
            MediaData mediaInfo,
            int position,
            int filenameIndex,
            String title,
            List<? extends MediaInterface> variantList,
            DialogInterface.OnDismissListener onDismiss
    ) throws Exception {
        MediaData currentMediaData = mediaInfo.getMediaAt(position);
        String username = mediaInfo.getUserData().getUsername();

        InstagramDialogBox dialog = new InstagramDialogBox(context);
        ArrayList<String> options = new ArrayList<>();
        for (MediaInterface item : variantList) {
            String label = item.getLabel();
            if (item instanceof VideoResolution) {
                label = item.shortSide() > 0 ? label : str("piko_unknown");
            }
            options.add(label);
        }
        CharSequence[] items = options.toArray(new CharSequence[0]);

        dialog.addDialogMenuItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                MediaInterface data = variantList.get(which);

                try {
                    String subFolder = getSubfolderName(username);
                    String fileName = username + "_" + currentMediaData.getVariantFileName(data);
                    DownloadRequest request = buildMediaRequest(
                            mediaInfo,
                            currentMediaData,
                            position,
                            filenameIndex,
                            data.getMediaType(),
                            subFolder,
                            fileName,
                            data,
                            null,
                            System.currentTimeMillis()
                    );
                    enqueueDownload(context, request);
                } catch (Exception e) {
                    PikoUtils.logger(e);
                    Logger.printException(() -> "Error at buildVariantDialogBox", e);
                    Utils.showToastShort(e.getMessage());
                }

            }
        });

        dialog.setOnDismissListener(onDismiss);
        dialog.setTitle(title);
        dialog.setNegativeButton(str("piko_close"), (d, which) -> d.dismiss());
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);

        Dialog dlg = dialog.getDialog();
        dlg.show();

    }

    private static void downloadDialogBox(Context context, MediaData mediaInfo, int position, DownloadMediaGroup group,
                                          DialogInterface.OnDismissListener onDismiss) throws Exception {
        MediaData currentMediaData = mediaInfo.getMediaAt(position);
        int filenameIndex = group.currentFilenameIndex(position);
        Boolean isCurrentMediaVideo = currentMediaData.isVideo();
        Boolean currentMediaHasAudio = currentMediaData.hasAudio();
        List<? extends MediaInterface> images = menuResolutions(currentMediaData, MediaType.IMAGE);
        List<? extends MediaInterface> videos = isCurrentMediaVideo
                ? menuResolutions(currentMediaData, MediaType.VIDEO) : Collections.emptyList();

        InstagramDialogBox dialog = new InstagramDialogBox(context);

        ArrayList<String> options = new ArrayList<>();
        options.add(str("piko_download_current_media"));
        if (isCurrentMediaVideo) options.add(str("piko_download_as_image"));
        if (currentMediaHasAudio) options.add(str("piko_download_audio"));
        options.add(str("piko_copy_media_link"));
        if (!images.isEmpty()) options.add(str("piko_image_variants"));
        if (isCurrentMediaVideo) {
            if (!videos.isEmpty()) options.add(str("piko_video_variants"));
            options.add(str("piko_open_video_externally"));
        } else {
            options.add(str("piko_open_image_externally"));
        }

        if (group.size() > 1) {
            options.add(str("piko_select_media_download"));
            options.add(str("piko_download_all"));
        }

        CharSequence[] items = options.toArray(new CharSequence[0]);
        boolean[] childDialogShown = {false};

        dialog.addDialogMenuItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                try {
                    // Doing like this because options are dynamic.
                    String selectedOption = options.get(which);

                    if (selectedOption.equals(str("piko_download_current_media"))) {
                        downloadMedia(context, mediaInfo, position, filenameIndex, MediaType.ANY,
                                CarouselImageDownload.forPost(group.carouselParent));

                    } else if (selectedOption.equals(str("piko_download_as_image"))) {
                        downloadMedia(context, mediaInfo, position, filenameIndex, MediaType.IMAGE, null);

                    } else if (selectedOption.equals(str("piko_copy_media_link"))) {
                        InstaUtils.setClipboard(MediaUrls.forViewing(currentMediaData.getMediaLink()));
                        Utils.showToastShort(str("piko_copied_media_link"));

                    } else if (selectedOption.equals(str("piko_open_video_externally"))
                            || selectedOption.equals(str("piko_open_image_externally"))) {
                        ActivityHook.openMediaExternally(
                                context, currentMediaData.getMediaLink(), isCurrentMediaVideo);

                    } else if (selectedOption.equals(str("piko_select_media_download"))) {
                        DownloadSelectionSheet.show(context, group, onDismiss);
                        childDialogShown[0] = true;

                    } else if (selectedOption.equals(str("piko_download_all"))) {
                        downloadAllMedia(context, group);

                    } else if (selectedOption.equals(str("piko_download_audio"))) {
                        downloadMedia(context, mediaInfo, position, MediaType.AUDIO);

                    } else if (selectedOption.equals(str("piko_video_variants"))) {
                        buildVariantDialogBox(context, mediaInfo, position, filenameIndex, selectedOption, videos, onDismiss);
                        childDialogShown[0] = true;

                    } else if (selectedOption.equals(str("piko_image_variants"))) {
                        buildVariantDialogBox(context, mediaInfo, position, filenameIndex, selectedOption, images, onDismiss);
                        childDialogShown[0] = true;

                    }
                } catch (Exception e) {
                    PikoUtils.logger(e);
                    Logger.printException(() -> "Error at downloadDialogBox", e);
                    Utils.showToastShort(e.getMessage());
                }
            }
        });


        // A replacement dialog owns the dismissal until the user finishes there.
        dialog.setOnDismissListener(d -> {
            if (!childDialogShown[0] && onDismiss != null) onDismiss.onDismiss(d);
        });
        dialog.setTitle(str("piko_download_options"));
        dialog.setNegativeButton(str("piko_close"), (d, which) -> d.dismiss());
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);

        Dialog dlg = dialog.getDialog();
        dlg.show();
    }


    public static void downloadPost(Context context, UserSession userSession, Object mediaObject, int position) {
        downloadPost(context, userSession, mediaObject, position, null, false);
    }

    static void downloadPost(Context context, UserSession userSession, Object mediaObject, int position,
                             View reelButton, boolean longPress) {
        try {
            position = Math.max(0, position);
            MediaData mediaInfo = new MediaData(mediaObject, userSession);
            if (!longPress && directDownloadEnabled()) {
                downloadMedia(context, mediaInfo, position, MediaType.ANY);
            } else {
                downloadAllOrShowOptions(context, mediaInfo, position, DownloadMediaGroup.carousel(mediaInfo),
                        reelButton, longPress);
            }
        } catch (Exception e) {
            PikoUtils.logger(e);
            Logger.printException(() -> "Error at downloadPost", e);
            Utils.showToastShort(str("piko_download_failed_media"));
        }
    }

    static boolean directDownloadEnabled() {
        return SettingsStatus.downloadMedia && Pref.enableDirectDownload();
    }

    static void bindDownloadLongClick(View button, View.OnLongClickListener listener) {
        if (directDownloadEnabled()) {
            button.setOnLongClickListener(listener);
        } else {
            button.setOnLongClickListener(null);
            // Clearing the listener alone leaves a reused View long-clickable.
            button.setLongClickable(false);
        }
    }

    static boolean onPostDownloadLongClick(Context context, UserSession session, Object mediaObject, int position) {
        downloadPost(context, session, mediaObject, position, null, true);
        return true;
    }

    public static void showDownloadOptions(Context context, UserSession userSession, Object mediaObject, int position) {
        showDownloadOptions(context, userSession, mediaObject, position, null);
    }

    public static void showDownloadOptions(Context context, UserSession userSession, Object mediaObject, int position,
                                           DialogInterface.OnDismissListener onDismiss) {
        try {
            MediaData media = new MediaData(mediaObject, userSession);
            downloadDialogBox(context, media, Math.max(0, position), DownloadMediaGroup.carousel(media), onDismiss);
        } catch (Exception e) {
            Logger.printException(() -> "Could not show download options", e);
            Utils.showToastShort(str("piko_download_failed_media"));
            if (onDismiss != null) onDismiss.onDismiss(null);
        }
    }

    public static void showStoryDownloadOptions(Context context, UserSession session, Object media, Object reel,
                                                DialogInterface.OnDismissListener onDismiss) {
        try {
            MediaData current = new MediaData(media, session);
            downloadDialogBox(context, current, 0, DownloadMediaGroup.stories(current, reel, session), onDismiss);
        } catch (Exception e) {
            Logger.printException(() -> "Could not show story download options", e);
            Utils.showToastShort(str("piko_download_failed_media"));
            if (onDismiss != null) onDismiss.onDismiss(null);
        }
    }

    private static void downloadAllMedia(Context context, DownloadMediaGroup group) throws Exception {
        int total = group.size();
        List<Integer> indexes = new ArrayList<>(total);
        for (int index = 0; index < total; index++) indexes.add(index);
        downloadSelectedMedia(context, group, indexes);
    }

    private static void downloadAllOrShowOptions(Context context, MediaData current, int position,
                                                DownloadMediaGroup group, View button, boolean longPress) throws Exception {
        if (longPress && group.size() > 1) {
            downloadAllMedia(context, group);
            return;
        }

        DialogInterface.OnDismissListener resume = pauseForDownload(button);
        try {
            downloadDialogBox(context, current, position, group, resume);
        } catch (Exception e) {
            if (resume != null) resume.onDismiss(null);
            throw e;
        }
    }

    private static DialogInterface.OnDismissListener pauseForDownload(View button) {
        if (button == null) return null;
        int tag = ResourceUtils.getIdentifier(button.getContext(), ResourceType.ID, "fragment_container_view_tag");
        if (tag == 0) return null;
        // AndroidX tags the fragment's root view. Only pause the viewer containing this button.
        for (View view = button; view != null; ) {
            Object fragment = view.getTag(tag);
            if (fragment instanceof ReelViewerFragment) return StoryButton.pauseForDialog(fragment, null);
            if (fragment != null) return ReelDownload.pauseForDialog(fragment);
            ViewParent parent = view.getParent();
            view = parent instanceof View ? (View) parent : null;
        }
        return null;
    }

    static void downloadSelectedMedia(Context context, DownloadMediaGroup group, List<Integer> indexes) throws Exception {
        if (indexes.isEmpty()) return;
        int total = group.size();
        String username = group.username();
        String subFolder = getSubfolderName(username);
        List<DownloadRequest> requests = new ArrayList<>(indexes.size());
        CarouselImageDownload carousel = CarouselImageDownload.forPost(group.carouselParent);
        long downloadTimestampMillis = System.currentTimeMillis();
        for (int index : new TreeSet<>(indexes)) {
            if (index < 0 || index >= total) throw new IllegalArgumentException("Invalid media index");
            MediaData child = group.itemAt(index);
            MediaData root = group.carouselParent == null ? child : group.carouselParent;
            requests.add(buildMediaRequest(root, child, group.carouselParent == null ? 0 : index, index, MediaType.ANY,
                    subFolder, username + "_" + child.getDownloadFilename(MediaType.ANY), null, carousel, downloadTimestampMillis));
        }
        InstagramDownloadBatch.enqueue(context, requests);
    }

    public static void downloadMedia(Context context, MediaData mediaInfo, int position, MediaType mediaType) throws Exception {
        downloadMedia(context, mediaInfo, position, position, mediaType,
                mediaType == MediaType.ANY ? CarouselImageDownload.forPost(mediaInfo) : null);
    }

    private static void downloadMedia(Context context, MediaData mediaInfo, int position, int filenameIndex,
                                      MediaType mediaType, CarouselImageDownload photos) throws Exception {
        String username = mediaInfo.getUserData().getUsername();
        String subFolder = getSubfolderName(username);

        MediaData mediaData = mediaInfo.getMediaAt(position);
        if (mediaType.equals(MediaType.AUDIO)) {
            AudioMediaInterface audioMedia = mediaData.getAudioMedia();
            String audioUrl = audioMedia.getAudioUrl();
            String fileName = DownloadFileNameFormatter.safeFilename(audioMedia.getDownloadName(), ".m4a");
            DownloadRequest request = createDownloadRequest(audioUrl, Constants.DEFAULT_AUDIO_FOLDER, fileName);
            request.readDashIndexes = mediaData.getDashIndexReader(audioUrl);
            audioMedia.prepareDownload(request);
            enqueueDownload(context, request);

        } else {
            String fileName = username + "_" + mediaData.getDownloadFilename(mediaType);
            DownloadRequest request = buildMediaRequest(
                    mediaInfo,
                    mediaData,
                    position,
                    filenameIndex,
                    mediaType,
                    subFolder,
                    fileName,
                    null,
                    photos,
                    System.currentTimeMillis()
            );
            if (mediaType == MediaType.IMAGE && mediaData.isVideo()) {
                request.readDashIndexes = mediaData.getDashIndexReader();
                request.firstFrameVideo = () -> openCachedCoverVideo(mediaData, request);
            }
            enqueueDownload(context, request);
        }
    }

    private static InputStream openCachedCoverVideo(MediaData media, DownloadRequest request) throws Exception {
        if (!media.isFirstFrameCover()) return null;
        MediaInterface cover = media.getBestImage();
        if (cover == null) return null;
        long coverPixels = (long) cover.getWidth() * cover.getHeight();
        if (coverPixels <= 0) return null;
        request.firstFrameMinPixels = coverPixels;

        List<VideoVariant> variants = new ArrayList<>();
        List<VideoData> progressive = media.getVideoVariants();
        if (progressive != null) variants.addAll(progressive);
        variants.addAll(media.getDashVideos());
        long threshold = (long) (coverPixels * (1 + MediaData.ROUNDING_TOLERANCE));
        Set<String> seen = new HashSet<>();
        for (VideoResolution resolution : VideoResolution.group(variants)) {
            for (VideoVariant candidate : resolution.getCandidates()) {
                Integer width = candidate.getWidth(), height = candidate.getHeight();
                if (width == null || height == null || (long) width * height <= threshold) continue;
                String url = candidate.getUrl();
                if (!seen.add(url)) continue;
                InputStream video = InstagramVideoCache.openTrack(url, request.dashIndex(url));
                if (video != null) return video;
            }
        }
        return null;
    }

    private static DownloadRequest buildMediaRequest(
            MediaData rootMediaData,
            MediaData childMediaData,
            int postPosition,
            int filenameIndex,
            MediaType mediaType,
            String subFolder,
            String fallbackFileName,
            MediaInterface variant,
            CarouselImageDownload carousel,
            long downloadTimestampMillis
    ) throws Exception {
        boolean isVideo = mediaType.equals(MediaType.VIDEO)
                || (mediaType.equals(MediaType.ANY) && childMediaData.isVideo());
        String fileName = fallbackFileName;
        String variantTag = variant == null ? null : variant.getVariantTag();
        if (isVideo && variant == null) {
            List<VideoResolution> resolutions = DownloadSources.videoResolutions(childMediaData);
            if (!resolutions.isEmpty()) variant = resolutions.get(0);
        }
        String mediaUrl = variant != null ? variant.getUrl()
                : mediaType == MediaType.IMAGE ? childMediaData.getImageLink() : childMediaData.getMediaLink();

        boolean embedMetadata = isVideo && Pref.embedDownloadMetadata();
        String caption = null;
        try {
            String template = Pref.downloadFileNameTemplate();
            if (embedMetadata || template.contains(DownloadFileNameFormatter.Token.CAPTION.placeholder())) {
                try {
                    caption = rootMediaData.getDescriptionText();
                } catch (Exception | LinkageError e) {
                    Logger.printException(() -> "Could not read download caption", e);
                }
            }
            String postType = null;
            if (template.contains(DownloadFileNameFormatter.Token.POST_TYPE.placeholder())) {
                PostType kind = rootMediaData.getObject() == childMediaData.getObject()
                        ? rootMediaData.getPostType() : PostType.CAROUSEL;
                postType = kind.name().toLowerCase(Locale.ROOT);
            }
            String username = rootMediaData.getUserData().getUsername();
            Long takenAtSeconds = rootMediaData.getTakenAtSeconds();
            Long uploadTimestampMillis = takenAtSeconds == null
                    ? null
                    : takenAtSeconds * 1000L;
            String variantSuffix = variantTag == null || variantTag.trim().isEmpty()
                    ? ""
                    : variantTag;
            DownloadFileNameFormatter.Values fileNameValues =
                    new DownloadFileNameFormatter.Values(
                            username,
                            childMediaData.getMediaPkId(),
                            rootMediaData.getShortcode(),
                            uploadTimestampMillis,
                            downloadTimestampMillis,
                            isVideo ? "video" : "image",
                            postType,
                            caption,
                            filenameIndex,
                            variantSuffix
                    );
            fileName = DownloadFileNameFormatter.format(
                    template,
                    fileNameValues,
                    isVideo ? ".mp4" : ".jpg",
                    ZoneId.systemDefault()
            );
        } catch (Exception | LinkageError fileNameException) {
            PikoUtils.logger(fileNameException);
            Logger.printException(
                    () -> "Could not format download filename",
                    fileNameException
            );
        }

        DownloadRequest request = createDownloadRequest(mediaUrl, subFolder, fileName);
        if (isVideo) {
            request.audioUrl = variant == null ? null : variant.getAudioUrl();
            request.readDashIndexes = childMediaData.getDashIndexReader();
            request.audioToAacLc = Pref.dashAudioAacLc();
            DownloadSources.addVideoSources(request, rootMediaData, childMediaData, variant);
        } else if (variant instanceof ImageResolution) {
            List<String> urls = ((ImageResolution) variant).getCandidateUrls();
            for (int i = 1; i < urls.size(); i++) {
                request.fallbackSources.add(new DownloadRequest.Source(urls.get(i), null));
            }
            request.sameResolutionFallbacks = request.fallbackSources.size();
        }
        MediaInterface originalImage = null;
        if (!isVideo && variant == null && mediaType == MediaType.IMAGE && childMediaData.isVideo()) {
            originalImage = childMediaData.getBestOriginalImage();
            if (originalImage != null && !originalImage.getUrl().equals(mediaUrl)) request.fallbackUrl = originalImage.getUrl();
        }
        if (!isVideo && variant == null && (mediaType == MediaType.ANY || mediaType == MediaType.IMAGE)) {
            DownloadSources.addBestImageFallbacks(request, childMediaData, carousel);
        }
        if (originalImage != null) {
            DownloadSources.addFinalImageFallbacks(request, childMediaData, originalImage);
        }
        if (!embedMetadata) {
            return request;
        }

        try {
            String username = rootMediaData.getUserData().getUsername();
            Long takenAtSeconds = rootMediaData.getTakenAtSeconds();
            Long uploadTimestampMillis = takenAtSeconds == null
                    ? null
                    : takenAtSeconds * 1000L;
            request.metadata = new DownloadMetadata(
                    caption,
                    Links.generatePostLink(rootMediaData, postPosition),
                    username,
                    uploadTimestampMillis
            );
            return request;
        } catch (Exception | LinkageError metadataException) {
            PikoUtils.logger(metadataException);
            Logger.printException(
                    () -> "Could not collect download metadata",
                    metadataException
            );
            return request;
        }
    }

    public static void downloadCommentMedia(Context context, MediaData media, String subFolder, String fileName) throws Exception {
        DownloadRequest request = createDownloadRequest(media.getMediaLink(), subFolder, fileName);
        if (!media.isVideo()) DownloadSources.addBestImageFallbacks(request, media);
        enqueueDownload(context, request);
    }

    public static void downloadMediaUrl(Context context, String mediaUrl, String subFolder, String fileName) throws Exception {
        enqueueDownload(context, createDownloadRequest(mediaUrl, subFolder, fileName));
    }

    private static final Object FEED_DOWNLOAD_BUTTON_TAG = new Object();

    /** Shared by the injected Litho component and the view holder hook. */
    public static boolean isFeedDownloadButtonEnabled() {
        return Boolean.TRUE.equals(SharedPref.getBooleanPref(Settings.ENABLE_DOWNLOAD))
                && Boolean.TRUE.equals(SharedPref.getBooleanPref(Settings.FEED_DOWNLOAD_BUTTON));
    }

    public static String feedDownloadButtonDescription() {
        return str("piko_download_current_media");
    }

    // Placeholders the patch rewrites inside `currentMediaIndex` with the live-index field names.
    static final String FEED_VIEW_STATE_FIELD = "feedViewStateField";
    static final String FEED_CURRENT_MEDIA_FIELD = "feedCurrentMediaField";

    /** Adds a download button beside the save button; called from the patched row binder on every bind. */
    public static void addFeedDownloadButton(
            View rootView, Object media, UserSession userSession, Object mediaState) {
        try {
            if (rootView == null || media == null) return;
            if (!isFeedDownloadButtonEnabled()) {
                removeFeedDownloadButton(rootView);
                return;
            }

            Context context = rootView.getContext();
            int saveButtonId = ResourceUtils.getIdentifier(context, ResourceType.ID, "row_feed_button_save");
            View saveButton = saveButtonId == 0 ? null : rootView.findViewById(saveButtonId);
            if (saveButton == null || !(saveButton.getParent() instanceof ViewGroup)) return;

            // Litho hosts reject added views; their button is built into the component instead.
            ViewGroup buttonGroup = (ViewGroup) saveButton.getParent();
            if (buttonGroup.getClass().getName().startsWith("com.facebook.litho.")) return;

            ImageView button = buttonGroup.findViewWithTag(FEED_DOWNLOAD_BUTTON_TAG);
            if (button == null) {
                button = createFeedDownloadButton(context, saveButton, buttonGroup);
            }
            button.setOnClickListener(
                    v -> downloadPost(context, userSession, media, currentMediaIndex(mediaState)));
            bindDownloadLongClick(button,
                    v -> onPostDownloadLongClick(context, userSession, media, currentMediaIndex(mediaState)));
        } catch (Exception e) {
            Logger.printException(() -> "addFeedDownloadButton failure", e);
        }
    }

    /** Reads the live carousel index at click time, so the download follows a swipe. */
    static int currentMediaIndex(Object mediaState) {
        if (mediaState == null) return 0;
        try {
            Object viewState = new Entity(mediaState).getField(FEED_VIEW_STATE_FIELD);
            if (viewState == null) return 0;
            Object index = new Entity(viewState).getField(FEED_CURRENT_MEDIA_FIELD);
            if (index instanceof Integer) return (Integer) index;
        } catch (Exception e) {
            Logger.printException(() -> "Could not read the current media index", e);
        }
        return 0;
    }

    /** Unwraps a feed row state to the single `Media` it holds; anything else is returned as is. */
    static Object extractMedia(Object source) {
        String mediaClass = "mediaClass";
        if (source == null || mediaClass.equals(source.getClass().getName())) return source;
        try {
            for (Field field : source.getClass().getDeclaredFields()) {
                if (!mediaClass.equals(field.getType().getName())) continue;
                field.setAccessible(true);
                Object media = field.get(source);
                if (media != null) return media;
            }
        } catch (Exception e) {
            Logger.printException(() -> "Could not extract the media from the feed row state", e);
        }
        return source;
    }

    /** Drops the button on rebind so turning the toggle off takes effect without recreating the row. */
    private static void removeFeedDownloadButton(View rootView) {
        View existing = rootView.findViewWithTag(FEED_DOWNLOAD_BUTTON_TAG);
        if (existing == null) return;
        ViewParent parent = existing.getParent();
        if (parent instanceof ViewGroup) ((ViewGroup) parent).removeView(existing);
    }

    private static ImageView createFeedDownloadButton(Context context, View saveButton, ViewGroup buttonGroup) {
        ImageView button = new ImageView(context);
        button.setTag(FEED_DOWNLOAD_BUTTON_TAG);
        button.setContentDescription(feedDownloadButtonDescription());
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        applyFeedDownloadIcon(button, context);
        button.setPadding(
                saveButton.getPaddingLeft(),
                saveButton.getPaddingTop(),
                saveButton.getPaddingRight(),
                saveButton.getPaddingBottom());
        buttonGroup.addView(button, buttonGroup.indexOfChild(saveButton), cloneLayoutParams(saveButton));
        return button;
    }

    /** Copies the save button's slot so the download icon matches its size and spacing. */
    private static ViewGroup.LayoutParams cloneLayoutParams(View saveButton) {
        ViewGroup.LayoutParams saveParams = saveButton.getLayoutParams();
        if (saveParams instanceof LinearLayout.LayoutParams) {
            return new LinearLayout.LayoutParams((LinearLayout.LayoutParams) saveParams);
        }
        if (saveParams instanceof ViewGroup.MarginLayoutParams) {
            return new ViewGroup.MarginLayoutParams((ViewGroup.MarginLayoutParams) saveParams);
        }
        if (saveParams != null) {
            return new ViewGroup.LayoutParams(saveParams.width, saveParams.height);
        }
        return new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /** Uses the row context: the application context cannot resolve activity scoped theme attributes. */
    private static void applyFeedDownloadIcon(ImageView button, Context context) {
        int drawableId = ResourceUtils.getIdentifier(context, ResourceType.DRAWABLE, InstagramUi.DRAWABLE_DOWNLOAD_ICON);
        if (drawableId == 0) return;
        button.setImageDrawable(context.getDrawable(drawableId));

        int attrId = ResourceUtils.getAttrIdentifier("igds_color_primary_icon");
        TypedValue typedValue = new TypedValue();
        if (attrId != 0
                && context.getTheme().resolveAttribute(attrId, typedValue, true)
                && typedValue.resourceId != 0) {
            button.setColorFilter(context.getColor(typedValue.resourceId));
        }
    }

    private static final Object STORY_DOWNLOAD_BUTTON_TAG = new Object();

    public static void addStoryDownloadButton(View buttonsContainer, Object media, UserSession userSession, Object reel) {
        try {
            if (!(buttonsContainer instanceof ViewGroup)) return;
            ViewGroup row = (ViewGroup) buttonsContainer;
            ImageView button = row.findViewWithTag(STORY_DOWNLOAD_BUTTON_TAG);
            if (media == null || !SettingsStatus.storyDownloadButton || !Pref.enableDownload()
                    || !SharedPref.getBooleanPref(Settings.STORY_DOWNLOAD_BUTTON) || isOwnStory(media, userSession)) {
                if (button != null) row.removeView(button);
                return;
            }

            if (button == null) {
                button = createStoryDownloadButton(row);
                if (button == null) return;
            }
            // Reset before the native binder applies any story-specific tint.
            button.getDrawable().setTint(Color.WHITE);
            button.setOnClickListener(v -> downloadStory(v, userSession, media, reel, false));
            bindDownloadLongClick(button, v -> {
                downloadStory(v, userSession, media, reel, true);
                return true;
            });
        } catch (Exception e) {
            Logger.printException(() -> "addStoryDownloadButton failure", e);
        }
    }

    private static boolean isOwnStory(Object media, UserSession userSession) {
        if (userSession == null) return false;
        try {
            String viewerId = userSession.getUserId();
            if (viewerId == null || viewerId.isEmpty()) return false;
            UserData owner = new MediaData(media, userSession).getUserData();
            return owner != null && viewerId.equals(owner.getUserId());
        } catch (Exception e) {
            Logger.printException(() -> "Could not determine story ownership", e);
            return false;
        }
    }

    private static ImageView createStoryDownloadButton(ViewGroup row) {
        Context context = row.getContext();
        int likeId = ResourceUtils.getIdentifier(context, ResourceType.ID, "toolbar_like_container");
        View model = likeId == 0 ? null : row.findViewById(likeId);
        if (model == null || model.getParent() != row) {
            model = row.getChildCount() == 0 ? null : row.getChildAt(0);
        }
        if (model == null) return null;
        int drawableId = ResourceUtils.getIdentifier(context, ResourceType.DRAWABLE, InstagramUi.DRAWABLE_DOWNLOAD_ICON);
        if (drawableId == 0) return null;

        ImageView button = new ImageView(context);
        button.setTag(STORY_DOWNLOAD_BUTTON_TAG);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setImageDrawable(context.getDrawable(drawableId).mutate());
        button.setContentDescription(str("piko_download_current_media"));
        button.setPadding(model.getPaddingLeft(), model.getPaddingTop(), model.getPaddingRight(), model.getPaddingBottom());
        row.addView(button, row.indexOfChild(model), cloneLayoutParams(model));
        return button;
    }

    private static void downloadStory(View anchor, UserSession userSession, Object media, Object reel, boolean longPress) {
        try {
            Activity activity = storyActivity(anchor);
            MediaData current = new MediaData(media, userSession);
            if (!longPress && directDownloadEnabled()) {
                String template = Pref.downloadFileNameTemplate();
                int filenameIndex = template != null && template.contains(DownloadFileNameFormatter.Token.CAROUSEL_INDEX.placeholder())
                        ? DownloadMediaGroup.stories(current, reel, userSession).currentFilenameIndex(0)
                        : 0;
                downloadMedia(activity, current, 0, filenameIndex, MediaType.ANY, null);
                return;
            }
            downloadAllOrShowOptions(activity, current, 0, DownloadMediaGroup.stories(current, reel, userSession),
                    anchor, longPress);
        } catch (Exception e) {
            Logger.printException(() -> "Error at story download", e);
            Utils.showToastShort(str("piko_download_failed_media"));
        }
    }

    // The toolbar uses an application context wrapper; its ancestors carry the hosting Activity.
    private static Activity storyActivity(View view) {
        for (View current = view; current != null; ) {
            Context context = current.getContext();
            while (context instanceof ContextWrapper) {
                if (context instanceof Activity) return (Activity) context;
                Context base = ((ContextWrapper) context).getBaseContext();
                if (base == context) break;
                context = base;
            }
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        throw new IllegalStateException("No activity found above the story download button");
    }

    private static DownloadRequest createDownloadRequest(String url, String subFolder, String fileName) {
        DownloadRequest request = new DownloadRequest(url, subFolder, fileName);
        String policy = SharedPref.getStringPref(Settings.DOWNLOAD_CONFLICT_POLICY);
        if ("skip".equals(policy)) {
            request.conflictPolicy = DownloadRequest.ConflictPolicy.SKIP;
        } else if ("overwrite".equals(policy)) {
            request.conflictPolicy = DownloadRequest.ConflictPolicy.OVERWRITE;
        }
        return request;
    }

    private static void enqueueDownload(Context context, DownloadRequest request) {
        InstagramDownloadBatch.enqueue(context, Collections.singletonList(request));
    }

    public static void externalDownloader(Object mediaObject, int currentMediaIndex){
        try {
            String packageName = Pref.externalDownloaderPackageName();
            packageName = packageName == null ? "" : packageName.trim();
            if(packageName.isEmpty()){
                PikoUtils.toast(str("piko_external_downloader_package_name_not_set"));
                return;
            }
            if(!PikoUtils.isAppInstalledAndEnabled(packageName)){
                PikoUtils.toast(str("piko_external_downloader_package_name_not_found"));
                return;
            }
            String link = Links.generatePostLink(mediaObject, currentMediaIndex);
            PikoUtils.shareTextToPackageName(link, packageName);
        } catch (Exception e){
            PikoUtils.logger(e);
            Logger.printException(() -> "Error at externalDownloader", e);
        }
    }
}
