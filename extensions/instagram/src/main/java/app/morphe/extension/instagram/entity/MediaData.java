/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.entity;

import java.util.List;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import android.content.Context;
import android.net.Uri;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.crimera.legacydownloader.MediaType;
import app.morphe.extension.crimera.legacydownloader.DownloadRequest.DashIndex;
import app.morphe.extension.instagram.constants.PostType;

import com.instagram.api.schemas.MusicInfo;
import com.instagram.common.session.UserSession;

public class MediaData extends Entity {
    private final Object obj;
    /** Picture sizes within this fraction of each other differ only by rounding. */
    public static final double ROUNDING_TOLERANCE = 0.02;
    private static final Pattern FRAME_RATE = Pattern.compile("frameRate=\"(\\d+)(?:/(\\d+))?\"");
    private final UserSession userSession;

    public MediaData(Object obj) {
        super(obj);
        this.obj = obj;
        this.userSession = null;
    }

    public MediaData(Object obj, UserSession userSession) {
        super(obj);
        this.obj = obj;
        this.userSession = userSession;
    }

    public UserSession getUserSession() {
        return userSession;
    }

    private Class<?> getHelperClass() throws Exception {
        return Class.forName("className");
    }

    public String getShortcode() {
        long instaId = Long.valueOf(this.getPostID());

        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";

        // Handle the edge case where the ID is 0
        if (instaId == 0) {
            return String.valueOf(alphabet.charAt(0));
        }

        StringBuilder shortCode = new StringBuilder();

        while (instaId > 0) {
            int remainder = (int) (instaId % 64);
            shortCode.append(alphabet.charAt(remainder));
            instaId = instaId / 64;
        }

        return shortCode.reverse().toString();
    }

    public String getPostID() {
        try {
            String postId_ts = (String) modelValue("id");
            return postId_ts.split("_")[0];
        } catch (Exception e) {
        }
        return "0";
    }

    public PostType getPostType() {
        PostType type = getKnownPostType();
        return type == null ? PostType.POST : type;
    }

    /** Links and filenames default to a post, but a download must not request an unknown media type. */
    public PostType getKnownPostType() {
        try {
            String postType = getPostTypeKey();
            if (postType == null) return null;
            postType = postType.toLowerCase(Locale.ROOT);
            if (postType.equals("feed")) return PostType.POST;
            if (postType.equals("clips")) return PostType.REEL;
            if (postType.equals("story")) return PostType.STORY;
            if (postType.contains("carousel")) return PostType.CAROUSEL;
        } catch (Exception | LinkageError ignored) {
        }
        return null;
    }

    private String getPostTypeKey() throws Exception {
        return (String) modelValue("product_type");
    }

    public List<MediaData> getCarouselMediaData() throws Exception {
        List<MediaData> carouselMediaData = new ArrayList<>();
        List<Object> mediaList = this.getMediaList();
        if (mediaList.isEmpty()){
            carouselMediaData.add(new MediaData(this.obj, this.userSession));
        } else {
            mediaList.forEach(item->{
                carouselMediaData.add(new MediaData(item, this.userSession));
            });
        }
        return carouselMediaData;
    }

    public String getMediaPkId() throws Exception {
        return (String) super.getMethod("methodName");
    }

    public Long getTakenAtSeconds() throws Exception {
        return (Long) modelValue("taken_at");
    }

    public boolean isVideo() throws Exception {
        return (boolean) super.getMethod(this.obj, "methodName");
    }

    public boolean hasAudio() throws Exception {
        return this.getAudioMedia() != null;
    }

    private String getMediaExtension(MediaType mediaType) throws Exception {
        String imageExtension = ".jpg";
        String videoExtension = ".mp4";
        String audioExtension = ".m4a";

        if (mediaType.equals(MediaType.ANY)) {
            if (this.isVideo()) {
                return videoExtension;
            }
            return imageExtension;
        }

        if (mediaType.equals(MediaType.IMAGE)) return imageExtension;
        if (mediaType.equals(MediaType.VIDEO)) return videoExtension;
        if (mediaType.equals(MediaType.AUDIO)) return audioExtension;

        // Default fallback just in case.
        return imageExtension;
    }

    public String getDownloadFilename(MediaType mediaType) throws Exception {
        String mediaPkId = this.getMediaPkId();
        String extension = this.getMediaExtension(mediaType);
        return mediaPkId + extension;
    }

    public String getVariantFileName(MediaInterface mediaIntfData) throws Exception {
        String mediaPkId = this.getMediaPkId();
        String variantTag = mediaIntfData.getVariantTag();
        String extension = this.getMediaExtension(mediaIntfData.getMediaType());
        return mediaPkId + "_" +variantTag + extension;
    }

    public UserData getUserDataWithoutUserSession() throws Exception {
        Object userData = modelValue("user");
        return new UserData(userData);
    }

    public UserData getUserDataWithUserSession() throws Exception {
        Class<?> helperClass = this.getHelperClass();
        Object result = super.getMethod(helperClass, "methodname", this.userSession, this.obj);
        return result != null ? new UserData(result) : null;
    }

    public UserData getUserData() throws Exception {
        UserSession userSession = this.userSession;
        if(userSession!=null){
            return this.getUserDataWithUserSession();
        }
        return this.getUserDataWithoutUserSession();
    }

    public HashSet<UserData> getMentionSet() throws Exception {
        Object result = modelValue("reel_mentions");
        if (result != null) {
            List userInteractionList = (List) result;
            HashSet<UserData> userDataHashSet = new HashSet<>();
            for(Object data:userInteractionList){
                Object userData = new Entity(data).modelValue("user");
                userDataHashSet.add(new UserData(userData));
            }
            return userDataHashSet;
        }
        return null;
    }

    public List<Object> getMediaList() throws Exception {
        List mediaList = (List) modelValue("carousel_media");
        if (mediaList != null) {
            return mediaList;
        }
        return Arrays.asList(this.obj);
    }

    public int getCarouselSize() throws Exception {
        return this.getMediaList().size();
    }

    public MediaData getMediaAt(int position) throws Exception {
        List<MediaData> mediaList = this.getCarouselMediaData();

        int safePosition = Math.max(0, Math.min(position, mediaList.size() - 1));
        return mediaList.get(safePosition);
    }

    public List<VideoData> getVideoVariants() throws Exception {
        List<?> variants = (List<?>) modelValue("video_versions");
        if (variants == null) return null;
        List<VideoData> videoList = new ArrayList<>();
        variants.forEach(item -> videoList.add(new VideoData(item)));
        return videoList;
    }

    public List<ImageData> getImageVariants() throws Exception {
        Object imageInfoObject = modelValue("image_versions2");
        List variantList = (List) super.getMethod(imageInfoObject, "methodName");

        List<ImageData> imageList = new ArrayList<>();
        variantList.forEach(item -> imageList.add(new ImageData(item)));
        return imageList;
    }

    private Object[] getAdditionalImageCandidates() throws Exception {
        Object imageInfo = modelValue("image_versions2");
        if (imageInfo == null) return new Object[0];
        Class<?> imageInfoType = Class.forName("com.instagram.model.mediasize.ImageInfo");
        Object additional = imageInfoType.getMethod("additionalMethod").invoke(imageInfo);
        if (additional == null) return new Object[0];
        Class<?> additionalType = Class.forName("com.instagram.model.mediasize.AdditionalCandidates");
        return new Object[]{additionalType.getMethod("firstFrameMethod").invoke(additional),
                additionalType.getMethod("igtvFrameMethod").invoke(additional),
                additionalType.getMethod("smartFrameMethod").invoke(additional)};
    }

    public boolean isFirstFrameCover() {
        try {
            if (this.isStillVideo()) return true;
            ImageData cover = this.getBestImage();
            if (cover == null) return false;
            Object[] candidates = this.getAdditionalImageCandidates();
            for (int i = 0; i < Math.min(2, candidates.length); i++) {
                if (candidates[i] != null && sameCover(cover, new ImageData(candidates[i]))) return true;
            }
        } catch (Exception | LinkageError ignored) {
        }
        return false;
    }

    private static boolean sameCover(ImageData cover, ImageData candidate) throws Exception {
        String asset = imageAsset(cover.getUrl());
        int width = cover.getWidth();
        int height = cover.getHeight();
        int cw = candidate.getWidth();
        int ch = candidate.getHeight();
        // Additional frames may show a different image or aspect ratio.
        return asset != null && width > 0 && height > 0 && cw > 0 && ch > 0
                && asset.equals(imageAsset(candidate.getUrl()))
                && Math.abs((double) cw * height - (double) ch * width) <= (double) ch * width * ROUNDING_TOLERANCE;
    }

    private static String imageAsset(String url) {
        if (url == null) return null;
        String file = Uri.parse(url).getLastPathSegment();
        if (file == null) return null;
        int dot = file.lastIndexOf('.');
        return dot > 0 ? file.substring(0, dot) : null;
    }

    /**
     * Whether the video shows one picture throughout, as a photo with music does: every DASH
     * rendition plays at one frame a second or slower, written as 16384/16384.
     */
    private boolean isStillVideo() throws Exception {
        String manifest = getVideoDashManifest();
        if (manifest == null) return false;
        Matcher rate = FRAME_RATE.matcher(manifest);
        boolean found = false;
        while (rate.find()) {
            long frames = Long.parseLong(rate.group(1));
            long seconds = rate.group(2) == null ? 1 : Long.parseLong(rate.group(2));
            if (frames > seconds) return false;
            found = true;
        }
        return found;
    }

    // Through the app's getter, not the dict field it caches into: that field can stay null until
    // the getter has run once.
    private String getVideoDashManifest() throws Exception {
        return (String) modelValue("video_dash_manifest");
    }

    public Supplier<Map<String, DashIndex>> getDashIndexReader() {
        return getDashIndexReader(null);
    }

    public Supplier<Map<String, DashIndex>> getDashIndexReader(String selectedAudioUrl) {
        String manifest;
        try {
            manifest = getVideoDashManifest();
        } catch (Exception | LinkageError e) {
            return null;
        }
        if (manifest == null || manifest.isEmpty()) return null;
        // A queued save can outlive the displayed post. Parse the captured manifest on the download worker.
        return () -> {
            try {
                Map<String, DashIndex> indexes = DashSegmentManifest.read(manifest);
                if (selectedAudioUrl == null) return indexes;
                DashIndex audio = indexes.get(selectedAudioUrl);
                return audio != null && audio.audioRepresentation
                        ? Collections.singletonMap(selectedAudioUrl, audio) : Collections.emptyMap();
            } catch (Exception e) {
                return Collections.emptyMap();
            }
        };
    }

    /** Whether the video has a sound track, by the app's has_audio flag; true when the flag is missing. */
    public boolean hasAudioTrack() throws Exception {
        Boolean hasAudio = (Boolean) modelValue("has_audio");
        return hasAudio == null || hasAudio;
    }

    /**
     * The media's DASH video renditions (see {@link DashVideoData}) that keep its sound: empty
     * when the manifest lists no audio for a video that has some, since that would save it
     * silent, and without a manifest or on any failure.
     */
    public List<DashVideoData> getDashVideos() {
        try {
            List<DashVideoData> videos = DashVideoData.parse(this.getVideoDashManifest());
            boolean silent = !videos.isEmpty() && videos.get(0).getAudioUrl() == null && this.hasAudioTrack();
            return silent ? new ArrayList<>() : videos;
        } catch (Exception e) {
            Logger.printException(() -> "Could not read the DASH manifest", e);
            return new ArrayList<>();
        }
    }

    private static <T extends MediaInterface> T highestResolution(List<T> variants) throws Exception {
        T best = null;
        long bestResolution = -1;
        long bestPixels = -1;
        if (variants == null) return null;
        for (T variant : variants) {
            if (variant == null) continue;
            String url = variant.getUrl();
            if (url == null || url.trim().isEmpty()) continue;
            Integer width = variant.getWidth();
            Integer height = variant.getHeight();
            boolean known = width != null && height != null && width > 0 && height > 0;
            long pixels = known ? (long) width * height : 0;
            long resolution = variant.getMediaType() == MediaType.VIDEO
                    ? known ? Math.min(width, height) : 0
                    : pixels;
            if (resolution > bestResolution || (resolution == bestResolution && pixels > bestPixels)) {
                best = variant;
                bestResolution = resolution;
                bestPixels = pixels;
            }
        }
        return best;
    }

    public VideoData getBestVideo() throws Exception {
        return highestResolution(this.getVideoVariants());
    }

    public ImageData getBestOriginalImage() throws Exception {
        return highestResolution(this.getImageVariants());
    }

    public ImageData getBestImage() throws Exception {
        ImageData original = this.getBestOriginalImage();
        ImageData best = original;
        if (original == null) return null;
        try {
            if (!this.isVideo()) return original;
            long bestPixels = (long) original.getWidth() * original.getHeight();
            for (Object value : this.getAdditionalImageCandidates()) {
                if (value == null) continue;
                ImageData candidate = new ImageData(value);
                long pixels = (long) candidate.getWidth() * candidate.getHeight();
                if (pixels > bestPixels && sameCover(original, candidate)) {
                    best = candidate;
                    bestPixels = pixels;
                }
            }
        } catch (Exception | LinkageError ignored) {
        }
        return best;
    }

    public String getVideoLink() throws Exception {
        VideoData video = this.getBestVideo();
        return video == null ? null : video.getUrl();
    }

    public String getImageLink() throws Exception {
        ImageData image = this.getBestImage();
        return image == null ? null : image.getUrl();
    }

    public String getMediaLink() throws Exception {
        return this.isVideo() ? this.getVideoLink() : this.getImageLink();
    }

    private OriginalSoundDataIntf getOriginalSoundDataIntf() throws Exception {
        Class<?> helperClass = this.getHelperClass();
        Object result = super.getMethod(helperClass, "A06", this.obj);
        if (result != null) {
            return new OriginalSoundDataIntf(result);
        }
        return null;
    }

    private TrackDataIntf getTrackDataIntf() throws Exception {
        Object metadata = modelValue("clips_metadata");
        Object result;
        if (metadata != null) {
            result = super.getMethod(metadata, "clipsMusicInfo");
        } else {
            metadata = modelValue("music_metadata");
            if (metadata == null) return null;
            result = super.getMethod(metadata, "musicInfo");
        }
        if (result != null) {
            return new TrackDataIntf((MusicInfo) result);
        }
        return null;
    }

    public AudioMediaInterface getAudioMedia() throws Exception {
        AudioMediaInterface originalSoundDataIntf = this.getOriginalSoundDataIntf();
        if (originalSoundDataIntf != null) {
            return originalSoundDataIntf;
        }

        AudioMediaInterface TrackDataIntf = this.getTrackDataIntf();
        if (TrackDataIntf != null) {
            return TrackDataIntf;
        }
        return null;
    }

    public String getDescriptionText() throws Exception {
        Object caption = modelValue("caption");
        return caption != null ? (String) new Entity(caption).modelValue("text") : null;
    }

    public String getMessageAudioUrl() throws Exception {
        Object audioIntfObject = modelValue("audio");
        return audioIntfObject != null ? (String) super.getMethod(audioIntfObject, "BAj") : null;
    }

}
