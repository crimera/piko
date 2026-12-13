package app.morphe.extension.newx.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import app.morphe.extension.crimera.sheet.IconView;
import app.morphe.extension.newx.misc.UpdateFont;

/**
 * Lightweight anchored popup menu styled with NewX {@link Theme} and {@link IconView}.
 * Automatically flips above or below the anchor view to stay within visible screen bounds.
 */
public final class PopupMenuView {
    private static final int DESTRUCTIVE_COLOR = Color.rgb(244, 33, 46);

    private final Context context;
    private final Theme.SettingsSnapshot themeSettings;
    private final LinearLayout itemsContainer;
    private final ScrollView scrollView;
    @Nullable private PopupWindow popupWindow;
    private boolean hasItems = false;

    public PopupMenuView(Context context) {
        this(context, Theme.snapshot());
    }

    public PopupMenuView(Context context, Theme.SettingsSnapshot themeSettings) {
        this.context = context;
        this.themeSettings = themeSettings != null ? themeSettings : Theme.snapshot();

        this.itemsContainer = new LinearLayout(context);
        this.itemsContainer.setOrientation(LinearLayout.VERTICAL);
        int verticalPad = dp(6f);
        this.itemsContainer.setPadding(0, verticalPad, 0, verticalPad);

        this.scrollView = new ScrollView(context);
        this.scrollView.setVerticalScrollBarEnabled(false);
        this.scrollView.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        this.scrollView.addView(itemsContainer, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        GradientDrawable surface = new GradientDrawable();
        surface.setColor(this.themeSettings.surfaceContainerHigh(context));
        surface.setCornerRadius(dp(14f));
        surface.setStroke(Math.max(1, dp(1f)), this.themeSettings.dividerColor(context));
        this.scrollView.setBackground(surface);
        this.scrollView.setClipToOutline(true);
    }

    public PopupMenuView addItem(
            CharSequence title,
            @Nullable IconView.IconType icon,
            Runnable onClick
    ) {
        return addItem(title, null, icon, null, onClick);
    }

    public PopupMenuView addDestructiveItem(
            CharSequence title,
            @Nullable IconView.IconType icon,
            Runnable onClick
    ) {
        return addItem(title, null, icon, DESTRUCTIVE_COLOR, onClick);
    }

    public PopupMenuView addItem(
            CharSequence title,
            @Nullable CharSequence subtitle,
            @Nullable IconView.IconType icon,
            @Nullable Integer tintColor,
            Runnable onClick
    ) {
        int textColor = tintColor != null ? tintColor : themeSettings.primaryText(context);
        int iconColor = tintColor != null ? tintColor : themeSettings.secondaryText(context);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48f));
        int padH = dp(16f);
        int padV = dp(10f);
        row.setPadding(padH, padV, padH, padV);

        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.BLACK);
        row.setBackground(new RippleDrawable(
                ColorStateList.valueOf(themeSettings.rippleColor(context)),
                null,
                mask
        ));
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(ignored -> {
            dismiss();
            if (onClick != null) {
                onClick.run();
            }
        });

        if (icon != null) {
            IconView iconView = new IconView(context, icon, iconColor);
            int iconSize = dp(20f);
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(iconSize, iconSize);
            iconParams.setMarginEnd(dp(14f));
            row.addView(iconView, iconParams);
        }

        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextColor(textColor);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        titleView.setTypeface(UpdateFont.customTypefaceOr(titleView.getTypeface()));
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(titleView);

        if (!TextUtils.isEmpty(subtitle)) {
            TextView subtitleView = new TextView(context);
            subtitleView.setText(subtitle);
            subtitleView.setTextColor(themeSettings.secondaryText(context));
            subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            subtitleView.setTypeface(UpdateFont.customTypefaceOr(subtitleView.getTypeface()));
            subtitleView.setMaxLines(2);
            subtitleView.setEllipsize(TextUtils.TruncateAt.END);
            subtitleView.setPadding(0, dp(2f), 0, 0);
            textCol.addView(subtitleView);
        }

        row.addView(textCol, new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        ));

        itemsContainer.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        hasItems = true;
        return this;
    }

    public PopupMenuView addDivider() {
        if (!hasItems) return this;
        View divider = new View(context);
        divider.setBackgroundColor(themeSettings.dividerColor(context));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(1, dp(1f))
        );
        int marginV = dp(4f);
        params.setMargins(0, marginV, 0, marginV);
        itemsContainer.addView(divider, params);
        return this;
    }

    public PopupMenuView show(View anchor) {
        if (!hasItems || anchor == null || !anchor.isAttachedToWindow()) return this;
        dismiss();

        Rect displayFrame = new Rect();
        anchor.getWindowVisibleDisplayFrame(displayFrame);
        int screenWidth = displayFrame.width() > 0
                ? displayFrame.width()
                : context.getResources().getDisplayMetrics().widthPixels;
        int screenHeight = displayFrame.height() > 0
                ? displayFrame.height()
                : context.getResources().getDisplayMetrics().heightPixels;

        int edgeMargin = dp(12f);
        int minWidth = dp(200f);
        int maxWidth = Math.max(minWidth, Math.min(dp(280f), screenWidth - edgeMargin * 2));
        int maxHeight = Math.max(dp(120f), screenHeight - dp(96f));

        scrollView.measure(
                View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST)
        );
        int popupWidth = Math.max(minWidth, Math.min(scrollView.getMeasuredWidth(), maxWidth));
        // Re-measure with exact final width so multi-line subtitles compute true height.
        scrollView.measure(
                View.MeasureSpec.makeMeasureSpec(popupWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST)
        );
        int popupHeight = Math.min(scrollView.getMeasuredHeight(), maxHeight);

        int[] anchorLoc = new int[2];
        anchor.getLocationOnScreen(anchorLoc);
        int anchorLeft = anchorLoc[0];
        int anchorTop = anchorLoc[1];
        int anchorRight = anchorLeft + anchor.getWidth();
        int anchorBottom = anchorTop + anchor.getHeight();

        int gap = dp(4f);
        int minX = displayFrame.left + edgeMargin;
        int maxX = Math.max(minX, displayFrame.right - popupWidth - edgeMargin);
        int x = Math.max(minX, Math.min(anchorRight - popupWidth, maxX));

        int spaceBelow = displayFrame.bottom - anchorBottom - edgeMargin;
        int spaceAbove = anchorTop - displayFrame.top - edgeMargin;
        boolean showAbove = spaceBelow < popupHeight && spaceAbove > spaceBelow;

        int minY = displayFrame.top + edgeMargin;
        int maxY = Math.max(minY, displayFrame.bottom - popupHeight - edgeMargin);
        int rawY = showAbove ? (anchorTop - popupHeight - gap) : (anchorBottom + gap);
        int y = Math.max(minY, Math.min(rawY, maxY));

        PopupWindow window = new PopupWindow(scrollView, popupWidth, popupHeight, true);
        window.setOutsideTouchable(true);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setElevation(dp(10f));
        window.setClippingEnabled(true);
        window.setOnDismissListener(() -> {
            if (popupWindow == window) {
                popupWindow = null;
            }
        });

        scrollView.setPivotX(Math.max(0f, Math.min(popupWidth, anchorRight - x)));
        scrollView.setPivotY(showAbove ? popupHeight : 0f);
        scrollView.setAlpha(0f);
        scrollView.setScaleX(0.94f);
        scrollView.setScaleY(0.94f);

        popupWindow = window;
        window.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y);

        scrollView.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(140L)
                .setInterpolator(new DecelerateInterpolator())
                .start();
        return this;
    }

    public void dismiss() {
        PopupWindow window = popupWindow;
        popupWindow = null;
        if (window != null && window.isShowing()) {
            try {
                window.dismiss();
            } catch (Throwable ignored) {
            }
        }
    }

    private int dp(float value) {
        return Theme.dpToPx(context, value);
    }
}
