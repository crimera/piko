package app.morphe.extension.newx.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import app.morphe.extension.crimera.sheet.IconView;
import app.morphe.extension.crimera.sheet.MediaThumbnailLoader;
import app.morphe.extension.newx.misc.UpdateFont;

/**
 * Reusable flat X-timeline-styled post preview row built with NewX UI primitives
 * ({@link Theme}, {@link IconView}, {@link UpdateFont}) and {@link MediaThumbnailLoader}.
 */
public final class PostPreviewCard extends LinearLayout {
    private static final Pattern TRAILING_TCO_LINK =
            Pattern.compile("(?:\\s+|^)https?://t\\.co/[A-Za-z0-9]+\\s*$");

    public static final class MediaPreview {
        public final String url;
        public final boolean isVideo;
        public final boolean isGif;

        public MediaPreview(String url, boolean isVideo, boolean isGif) {
            this.url = url;
            this.isVideo = isVideo;
            this.isGif = isGif;
        }
    }

    public interface OnMediaClickListener {
        void onMediaClick(int index);
    }

    private final Theme.SettingsSnapshot themeSettings;
    private final TextView avatarInitialView;
    private final ImageView avatarImageView;
    private final TextView authorHeaderView;
    private final View moreButton;
    private final TextView bodyView;
    private final FrameLayout mediaSlot;
    private final LinearLayout tagsRow;
    @Nullable private OnMediaClickListener mediaClickListener;
    @Nullable private String boundMediaKey;
    private int mediaBindGeneration;

    public PostPreviewCard(Context context) {
        this(context, Theme.snapshot());
    }

    public PostPreviewCard(Context context, Theme.SettingsSnapshot themeSettings) {
        super(context);
        this.themeSettings = themeSettings != null ? themeSettings : Theme.snapshot();

        setOrientation(LinearLayout.HORIZONTAL);
        setGravity(Gravity.TOP);

        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.BLACK);
        setBackground(new RippleDrawable(
                ColorStateList.valueOf(this.themeSettings.rippleColor(context)),
                null,
                mask
        ));
        setPadding(dp(12f), dp(10f), dp(12f), dp(12f));
        setClickable(true);
        setFocusable(true);

        // 1. Circular avatar with monogram fallback
        int avatarSize = dp(40f);
        FrameLayout avatarContainer = new FrameLayout(context);
        GradientDrawable avatarBg = new GradientDrawable();
        avatarBg.setShape(GradientDrawable.OVAL);
        avatarBg.setColor(this.themeSettings.primaryContainer(context));
        avatarContainer.setBackground(avatarBg);
        avatarContainer.setClipToOutline(true);

        avatarInitialView = new TextView(context);
        avatarInitialView.setGravity(Gravity.CENTER);
        avatarInitialView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        avatarInitialView.setTypeface(UpdateFont.customTypefaceOr(Typeface.DEFAULT_BOLD));
        avatarInitialView.setTextColor(this.themeSettings.onPrimaryContainer(context));
        avatarContainer.addView(avatarInitialView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        avatarImageView = new ImageView(context);
        avatarImageView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatarImageView.setVisibility(View.GONE);
        avatarContainer.addView(avatarImageView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        LinearLayout.LayoutParams avatarParams = new LinearLayout.LayoutParams(avatarSize, avatarSize);
        avatarParams.setMarginEnd(dp(10f));
        avatarParams.topMargin = dp(2f);
        addView(avatarContainer, avatarParams);

        // 2. Content column
        LinearLayout contentCol = new LinearLayout(context);
        contentCol.setOrientation(LinearLayout.VERTICAL);
        addView(contentCol, new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        ));

        // Single-line X-style header: Bold Name  @handle · 11h   ⋮
        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        authorHeaderView = new TextView(context);
        authorHeaderView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        authorHeaderView.setTypeface(UpdateFont.customTypefaceOr(authorHeaderView.getTypeface()));
        authorHeaderView.setTextColor(this.themeSettings.secondaryText(context));
        authorHeaderView.setSingleLine(true);
        authorHeaderView.setEllipsize(TextUtils.TruncateAt.END);
        headerRow.addView(authorHeaderView, new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        ));

        moreButton = buildOverflowButton(context);
        headerRow.addView(moreButton);
        contentCol.addView(headerRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        // Body text
        bodyView = new TextView(context);
        bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        bodyView.setLineSpacing(0f, 1.15f);
        bodyView.setTypeface(UpdateFont.customTypefaceOr(bodyView.getTypeface()));
        bodyView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        bodyParams.topMargin = dp(2f);
        contentCol.addView(bodyView, bodyParams);

        // Media grid container
        mediaSlot = new FrameLayout(context);
        mediaSlot.setVisibility(View.GONE);
        LinearLayout.LayoutParams mediaParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        mediaParams.topMargin = dp(8f);
        contentCol.addView(mediaSlot, mediaParams);

        // Folder chips row
        tagsRow = new LinearLayout(context);
        tagsRow.setOrientation(LinearLayout.HORIZONTAL);
        tagsRow.setGravity(Gravity.CENTER_VERTICAL);
        tagsRow.setVisibility(View.GONE);
        LinearLayout.LayoutParams tagsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        tagsParams.topMargin = dp(8f);
        contentCol.addView(tagsRow, tagsParams);
    }

    public View getMoreButton() {
        return moreButton;
    }

    public void setMoreContentDescription(CharSequence description) {
        moreButton.setContentDescription(description);
    }

    public void setOnMoreClickListener(@Nullable OnClickListener listener) {
        moreButton.setOnClickListener(listener);
    }

    public void setOnMediaClickListener(@Nullable OnMediaClickListener listener) {
        this.mediaClickListener = listener;
    }

    public void setAuthor(
            @Nullable String displayName,
            @Nullable String handle,
            @Nullable String avatarUrl,
            @Nullable String compactTime,
            String fallbackTitle
    ) {
        Context context = getContext();
        String cleanName = trimToNull(displayName);
        String cleanHandle = trimToNull(handle);
        if (cleanHandle != null && cleanHandle.startsWith("@")) {
            cleanHandle = cleanHandle.substring(1);
        }
        String handleText = cleanHandle != null ? "@" + cleanHandle : null;
        String cleanTime = trimToNull(compactTime);

        SpannableStringBuilder header = new SpannableStringBuilder();
        String primaryLabel = cleanName != null ? cleanName : (handleText != null ? handleText : fallbackTitle);
        int nameStart = 0;
        header.append(primaryLabel);
        header.setSpan(
                new StyleSpan(Typeface.BOLD),
                nameStart,
                header.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        );
        header.setSpan(
                new ForegroundColorSpan(themeSettings.primaryText(context)),
                nameStart,
                header.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        );

        int mutedStart = header.length();
        if (cleanName != null && handleText != null) {
            header.append(' ').append(handleText);
        }
        if (cleanTime != null) {
            header.append(" · ").append(cleanTime);
        }
        if (header.length() > mutedStart) {
            header.setSpan(
                    new ForegroundColorSpan(themeSettings.secondaryText(context)),
                    mutedStart,
                    header.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            );
        }
        authorHeaderView.setText(header);

        avatarInitialView.setText(initialLetter(cleanName != null ? cleanName : cleanHandle));
        loadAvatar(trimToNull(avatarUrl));
    }

    public void setBody(@Nullable String text, String fallbackUrl, boolean hasMedia) {
        String clean = trimToNull(text);
        if (clean != null && hasMedia) {
            clean = trimToNull(TRAILING_TCO_LINK.matcher(clean).replaceFirst(""));
        }
        if (clean != null) {
            clean = unescapePostEntities(clean);
            bodyView.setText(clean);
            bodyView.setTextColor(themeSettings.primaryText(getContext()));
            bodyView.setMaxLines(6);
            bodyView.setVisibility(View.VISIBLE);
        } else if (hasMedia) {
            bodyView.setVisibility(View.GONE);
        } else {
            bodyView.setText(fallbackUrl);
            bodyView.setTextColor(themeSettings.secondaryText(getContext()));
            bodyView.setMaxLines(1);
            bodyView.setVisibility(View.VISIBLE);
        }
    }

    public void setMedia(@Nullable List<MediaPreview> media) {
        if (media == null || media.isEmpty()) {
            if (boundMediaKey != null || mediaSlot.getChildCount() > 0) {
                mediaBindGeneration++;
                boundMediaKey = null;
                mediaSlot.removeAllViews();
            }
            mediaSlot.setVisibility(View.GONE);
            return;
        }

        String mediaKey = computeMediaKey(media);
        if (mediaKey.equals(boundMediaKey) && mediaSlot.getChildCount() > 0) {
            mediaSlot.setVisibility(View.VISIBLE);
            return;
        }
        int generation = ++mediaBindGeneration;
        boundMediaKey = mediaKey;
        mediaSlot.removeAllViews();

        int count = Math.min(media.size(), 4);
        int gap = dp(2f);
        float radius = dp(12f);

        FrameLayout frame = new FrameLayout(getContext());
        GradientDrawable frameBg = new GradientDrawable();
        frameBg.setCornerRadius(radius);
        frameBg.setColor(themeSettings.surface(getContext()));
        frame.setBackground(frameBg);
        frame.setClipToOutline(true);

        if (count == 1) {
            View tile = buildMediaTile(media.get(0), 0, "medium", 720, generation);
            frame.addView(tile, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(216f)
            ));
        } else if (count == 2) {
            LinearLayout row = horizontalGridRow();
            int height = dp(180f);
            row.addView(buildMediaTile(media.get(0), 0, "small", 480, generation), weightedParams(0, height, 0, gap));
            row.addView(buildMediaTile(media.get(1), 1, "small", 480, generation), weightedParams(0, height, 0, 0));
            frame.addView(row, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    height
            ));
        } else if (count == 3) {
            LinearLayout row = horizontalGridRow();
            int totalH = dp(196f);
            int halfH = (totalH - gap) / 2;

            row.addView(buildMediaTile(media.get(0), 0, "small", 540, generation), weightedParams(0, totalH, 0, gap));

            LinearLayout rightCol = new LinearLayout(getContext());
            rightCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams topTileParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    halfH
            );
            topTileParams.bottomMargin = gap;
            rightCol.addView(buildMediaTile(media.get(1), 1, "small", 420, generation), topTileParams);
            rightCol.addView(buildMediaTile(media.get(2), 2, "small", 420, generation), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    totalH - halfH - gap
            ));
            row.addView(rightCol, weightedParams(0, totalH, 0, 0));

            frame.addView(row, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    totalH
            ));
        } else {
            LinearLayout col = new LinearLayout(getContext());
            col.setOrientation(LinearLayout.VERTICAL);
            int rowH = dp(104f);

            LinearLayout topRow = horizontalGridRow();
            topRow.addView(buildMediaTile(media.get(0), 0, "small", 420, generation), weightedParams(0, rowH, 0, gap));
            topRow.addView(buildMediaTile(media.get(1), 1, "small", 420, generation), weightedParams(0, rowH, 0, 0));
            LinearLayout.LayoutParams topRowParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    rowH
            );
            topRowParams.bottomMargin = gap;
            col.addView(topRow, topRowParams);

            LinearLayout bottomRow = horizontalGridRow();
            bottomRow.addView(buildMediaTile(media.get(2), 2, "small", 420, generation), weightedParams(0, rowH, 0, gap));
            bottomRow.addView(buildMediaTile(media.get(3), 3, "small", 420, generation), weightedParams(0, rowH, 0, 0));
            col.addView(bottomRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    rowH
            ));

            frame.addView(col, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            ));
        }

        View borderOverlay = new View(getContext());
        GradientDrawable border = new GradientDrawable();
        border.setCornerRadius(radius);
        border.setColor(Color.TRANSPARENT);
        border.setStroke(Math.max(1, dp(1f)), themeSettings.dividerColor(getContext()));
        borderOverlay.setBackground(border);
        frame.addView(borderOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        mediaSlot.addView(frame, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        mediaSlot.setVisibility(View.VISIBLE);
    }

    public void setFolderTags(@Nullable List<String> folderNames) {
        tagsRow.removeAllViews();
        if (folderNames == null || folderNames.isEmpty()) {
            tagsRow.setVisibility(View.GONE);
            return;
        }
        int shown = Math.min(folderNames.size(), 3);
        int gap = dp(6f);
        for (int i = 0; i < shown; i++) {
            View chip = buildFolderChip(folderNames.get(i), true);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            if (i > 0) params.setMarginStart(gap);
            tagsRow.addView(chip, params);
        }
        if (folderNames.size() > shown) {
            View extraChip = buildFolderChip("+" + (folderNames.size() - shown), false);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            params.setMarginStart(gap);
            tagsRow.addView(extraChip, params);
        }
        tagsRow.setVisibility(View.VISIBLE);
    }

    private void loadAvatar(@Nullable String avatarUrl) {
        if (avatarUrl != null
                && avatarUrl.equals(avatarImageView.getTag())
                && avatarImageView.getDrawable() != null) {
            avatarImageView.setVisibility(View.VISIBLE);
            return;
        }
        avatarImageView.animate().cancel();
        avatarImageView.setTag(avatarUrl);
        avatarImageView.setImageDrawable(null);
        avatarImageView.setAlpha(1f);
        avatarImageView.setVisibility(View.GONE);
        if (avatarUrl == null) return;

        String fetchUrl = upgradeAvatarUrl(avatarUrl);
        MediaThumbnailLoader.load(
                getContext(),
                fetchUrl,
                fetchUrl,
                160,
                new MediaThumbnailLoader.Callback() {
                    @Override
                    public void onLoaded(Bitmap bitmap) {
                        if (!avatarUrl.equals(avatarImageView.getTag())) return;
                        avatarImageView.setImageBitmap(bitmap);
                        avatarImageView.setAlpha(0f);
                        avatarImageView.setVisibility(View.VISIBLE);
                        avatarImageView.animate().alpha(1f).setDuration(120L).start();
                    }
                }
        );
    }

    private View buildMediaTile(
            MediaPreview item,
            int index,
            String twimgNameParam,
            int targetSizePx,
            int generation
    ) {
        Context context = getContext();
        FrameLayout tile = new FrameLayout(context);
        tile.setBackgroundColor(themeSettings.surfaceVariant(context));
        GradientDrawable rippleMask = new GradientDrawable();
        rippleMask.setColor(Color.BLACK);
        tile.setForeground(new RippleDrawable(
                ColorStateList.valueOf(themeSettings.rippleColor(context)),
                null,
                rippleMask
        ));
        tile.setClickable(true);
        tile.setFocusable(true);
        tile.setOnClickListener(ignored -> {
            OnMediaClickListener listener = mediaClickListener;
            if (listener != null) {
                listener.onMediaClick(index);
            } else {
                performClick();
            }
        });

        IconView.IconType placeholderType = item.isVideo
                ? IconView.IconType.VIDEO
                : (item.isGif ? IconView.IconType.GIF : IconView.IconType.IMAGE);
        IconView placeholder = new IconView(context, placeholderType, themeSettings.secondaryText(context));
        FrameLayout.LayoutParams placeholderParams = new FrameLayout.LayoutParams(dp(24f), dp(24f));
        placeholderParams.gravity = Gravity.CENTER;
        tile.addView(placeholder, placeholderParams);

        ImageView imageView = new ImageView(context);
        imageView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        imageView.setTag(item.url);
        imageView.setVisibility(View.GONE);
        tile.addView(imageView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        if (item.isVideo) {
            FrameLayout playBadge = new FrameLayout(context);
            int badgeSize = dp(42f);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(Color.argb(170, 0, 0, 0));
            circle.setStroke(dp(1.5f), Color.argb(220, 255, 255, 255));
            playBadge.setBackground(circle);

            IconView playIcon = new IconView(context, IconView.IconType.PLAY, Color.WHITE);
            FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(dp(18f), dp(18f));
            iconParams.gravity = Gravity.CENTER;
            iconParams.leftMargin = dp(2f);
            playBadge.addView(playIcon, iconParams);

            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(badgeSize, badgeSize);
            badgeParams.gravity = Gravity.CENTER;
            tile.addView(playBadge, badgeParams);
        } else if (item.isGif) {
            TextView gifBadge = new TextView(context);
            gifBadge.setText("GIF");
            gifBadge.setTextColor(Color.WHITE);
            gifBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            gifBadge.setTypeface(UpdateFont.customTypefaceOr(Typeface.DEFAULT_BOLD));
            gifBadge.setPadding(dp(6f), dp(2f), dp(6f), dp(2f));
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(dp(4f));
            pill.setColor(Color.argb(190, 0, 0, 0));
            gifBadge.setBackground(pill);

            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            badgeParams.gravity = Gravity.BOTTOM | Gravity.START;
            badgeParams.setMargins(dp(8f), 0, 0, dp(8f));
            tile.addView(gifBadge, badgeParams);
        }

        String fetchUrl = thumbnailUrlFor(item.url, twimgNameParam);
        MediaThumbnailLoader.load(
                context,
                fetchUrl,
                fetchUrl,
                targetSizePx,
                new MediaThumbnailLoader.Callback() {
                    @Override
                    public void onLoaded(Bitmap bitmap) {
                        if (generation != mediaBindGeneration || !item.url.equals(imageView.getTag())) {
                            return;
                        }
                        placeholder.setVisibility(View.GONE);
                        imageView.setImageBitmap(bitmap);
                        imageView.setAlpha(0f);
                        imageView.setVisibility(View.VISIBLE);
                        imageView.animate().alpha(1f).setDuration(120L).start();
                    }
                }
        );

        return tile;
    }

    private View buildFolderChip(String label, boolean showIcon) {
        Context context = getContext();
        LinearLayout chip = new LinearLayout(context);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(8f), dp(4f), dp(8f), dp(4f));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10f));
        bg.setColor(themeSettings.surfaceVariant(context));
        chip.setBackground(bg);

        if (showIcon) {
            IconView icon = new IconView(context, IconView.IconType.FOLDER, themeSettings.primaryAccent(context));
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(12f), dp(12f));
            iconParams.setMarginEnd(dp(5f));
            chip.addView(icon, iconParams);
        }

        TextView text = new TextView(context);
        text.setText(label);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        text.setTypeface(UpdateFont.customTypefaceOr(text.getTypeface()));
        text.setTextColor(themeSettings.secondaryText(context));
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setMaxWidth(dp(110f));
        chip.addView(text);
        return chip;
    }

    private View buildOverflowButton(Context context) {
        FrameLayout container = new FrameLayout(context);
        container.setLayoutParams(new LinearLayout.LayoutParams(dp(28f), dp(28f)));
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.BLACK);
        container.setBackground(new RippleDrawable(
                ColorStateList.valueOf(themeSettings.rippleColor(context)),
                null,
                mask
        ));
        container.setClickable(true);
        container.setFocusable(true);

        IconView icon = new IconView(context, IconView.IconType.MORE, themeSettings.secondaryText(context));
        FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(dp(16f), dp(16f));
        iconParams.gravity = Gravity.CENTER;
        container.addView(icon, iconParams);
        return container;
    }

    private LinearLayout horizontalGridRow() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private static LinearLayout.LayoutParams weightedParams(
            int width,
            int height,
            int marginStart,
            int marginEnd
    ) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height, 1f);
        params.setMarginStart(marginStart);
        params.setMarginEnd(marginEnd);
        return params;
    }

    private static String computeMediaKey(List<MediaPreview> media) {
        int count = Math.min(media.size(), 4);
        StringBuilder sb = new StringBuilder(count * 48);
        for (int i = 0; i < count; i++) {
            MediaPreview item = media.get(i);
            if (i > 0) sb.append('|');
            sb.append(item.isVideo ? 'v' : (item.isGif ? 'g' : 'p')).append(':').append(item.url);
        }
        return sb.toString();
    }

    private static String thumbnailUrlFor(String url, String nameParam) {
        if (url == null || !url.contains("pbs.twimg.com/media/") || url.contains("name=")) {
            return url;
        }
        return url + (url.contains("?") ? "&" : "?") + "name=" + nameParam;
    }

    private static String upgradeAvatarUrl(String url) {
        if (url.contains("pbs.twimg.com/profile_images/") && url.contains("_normal.")) {
            return url.replace("_normal.", "_200x200.");
        }
        return url;
    }

    private static String unescapePostEntities(String text) {
        if (!text.contains("&")) return text;
        return text.replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&");
    }

    private static String initialLetter(@Nullable String source) {
        String clean = trimToNull(source);
        if (clean == null) return "X";
        return clean.substring(0, 1).toUpperCase(Locale.ROOT);
    }

    @Nullable
    private static String trimToNull(@Nullable String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private int dp(float value) {
        return Theme.dpToPx(getContext(), value);
    }
}
