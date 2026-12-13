package app.morphe.extension.crimera.sheet;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.DoNotInline;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import app.morphe.extension.crimera.ui.ButtonView;

/**
 * Reusable Bottom Sheet / Tray builder and view container for extension UI.
 * Features:
 * - Renders full width, behind the system navigation bar (edge-to-edge).
 * - Dynamic bottom padding based on the system navigation bar height.
 * - Interactive swipe/drag-down-to-dismiss gesture support.
 * - Touch-up only tap outside dismissal (prevents accidental dismissals on touch down/drag).
 * - Pure slide entrance and exit transitions (no alpha fades).
 * - Android Jetpack Compose Material 3 motion interpolation graphs:
 *   * Settle / Expand: EasingEmphasizedDecelerate (CubicBezier 0.05, 0.7, 0.1, 1.0)
 *   * Dismiss / Exit:  EasingEmphasizedAccelerate (CubicBezier 0.3, 0.0, 0.8, 0.15)
 */
public class BottomSheetView {

    private static final float DEFAULT_DIM_AMOUNT = 0.55f;
    private static final float TRAY_EDGE_MARGIN_DP = 8f;

    // Android Compose / Material 3 Motion Tokens
    private static final Interpolator COMPOSE_SETTLE_INTERPOLATOR =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP
                    ? new PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f)
                    : new DecelerateInterpolator();

    private static final Interpolator COMPOSE_DISMISS_INTERPOLATOR =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP
                    ? new PathInterpolator(0.3f, 0.0f, 0.8f, 0.15f)
                    : new AccelerateInterpolator();

    /**
     * Optional interceptor for touch events dispatched to a host {@link Window} while this sheet
     * is presented via {@link #showInWindow(Window, OverlayTouchInterceptor)}. Used to keep an
     * active long-press finger stream alive for hold-and-slide selection.
     */
    public interface OverlayTouchInterceptor {
        boolean onDispatchTouchEvent(MotionEvent event, Window.Callback delegate);
    }

    private final Context context;
    private final BottomSheetDialog dialog;
    private final FrameLayout rootLayout;
    private final SheetContainer mainContainer;
    private final FrameLayout dragHandleContainer;
    private final LinearLayout headerRow;
    private final LinearLayout headerContainer;
    private final FrameLayout headerTrailingContainer;
    private final ImageView closeButton;
    private final TextView titleView;
    private final TextView subtitleView;
    private final FrameLayout bodyContainer;
    private final LinearLayout actionContainer;
    private final View topDivider;
    private final View bottomDivider;
    @Nullable
    private MaxHeightScrollView scrollableBody;
    private boolean dialogContentAttached = false;
    private boolean isDismissing = false;
    private boolean canceledOnTouchOutside = true;
    private boolean floatingTrayStyle = false;
    private int lastBottomInset = 0;
    private boolean overlayMode = false;
    private boolean overlayDetached = false;
    @Nullable
    private View overlayScrim;
    @Nullable
    private Window overlayHostWindow;
    @Nullable
    private Window.Callback overlayOriginalCallback;
    @Nullable
    private Window.Callback overlayCallbackInterceptor;
    @Nullable
    private Object overlayBackCallback;
    @Nullable
    private Activity overlayBackActivity;
    @Nullable
    private Runnable onOverlayCleanup;

    public BottomSheetView(Context context) {
        this.context = context;
        this.dialog = new BottomSheetDialog(context);

        Window window = dialog.getWindow();
        if (window != null) {
            window.requestFeature(Window.FEATURE_NO_TITLE);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(DEFAULT_DIM_AMOUNT);
            window.setWindowAnimations(0); // Disable framework dialog animations
            window.setGravity(Gravity.BOTTOM);

            try {
                window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    window.setDecorFitsSystemWindows(false);
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    window.setNavigationBarColor(Color.TRANSPARENT);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        window.setNavigationBarContrastEnforced(false);
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        // Root backdrop container (fills entire dialog window or host decorView to capture touch outside)
        rootLayout = new FrameLayout(context) {
            @Override
            protected void onDetachedFromWindow() {
                super.onDetachedFromWindow();
                if (overlayMode) {
                    cleanupOverlay();
                }
            }
        };
        rootLayout.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        // Main sheet container with swipe-to-dismiss gesture support
        mainContainer = new SheetContainer(context);
        mainContainer.setOrientation(LinearLayout.VERTICAL);

        float cornerRadius = SheetTheme.dpToPx(context, 24f);
        GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setCornerRadii(new float[]{cornerRadius, cornerRadius, cornerRadius, cornerRadius, 0f, 0f, 0f, 0f});
        sheetBg.setColor(SheetTheme.surfaceContainer(context));
        mainContainer.setBackground(sheetBg);

        FrameLayout.LayoutParams mainParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
        );
        mainContainer.setLayoutParams(mainParams);

        // Tap-up-only dismissal on outside touch (with touch slop tracking to prevent accidental dismissals)
        final int touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        final boolean[] touchDownOutside = new boolean[]{false};
        final float[] touchDownCoords = new float[]{0f, 0f};

        rootLayout.setOnTouchListener((v, event) -> {
            if (!canceledOnTouchOutside || isDismissing) return false;
            int action = event.getActionMasked();
            float rawX = event.getRawX();
            float rawY = event.getRawY();

            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    if (!isTouchInsideView(mainContainer, (int) rawX, (int) rawY)) {
                        touchDownOutside[0] = true;
                        touchDownCoords[0] = rawX;
                        touchDownCoords[1] = rawY;
                        return true;
                    }
                    touchDownOutside[0] = false;
                    break;

                case MotionEvent.ACTION_MOVE:
                    if (touchDownOutside[0]) {
                        float dx = Math.abs(rawX - touchDownCoords[0]);
                        float dy = Math.abs(rawY - touchDownCoords[1]);
                        if (dx > touchSlop || dy > touchSlop) {
                            touchDownOutside[0] = false;
                        }
                        return true;
                    }
                    break;

                case MotionEvent.ACTION_UP:
                    if (touchDownOutside[0]) {
                        touchDownOutside[0] = false;
                        if (!isTouchInsideView(mainContainer, (int) rawX, (int) rawY)) {
                            dismiss();
                            return true;
                        }
                    }
                    break;

                case MotionEvent.ACTION_CANCEL:
                    touchDownOutside[0] = false;
                    break;
            }
            return false;
        });

        // 1. Drag handle indicator (pill shape 36dp x 4dp)
        dragHandleContainer = new FrameLayout(context);
        dragHandleContainer.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        dragHandleContainer.setPadding(0, SheetTheme.dpToPx(context, 10f), 0, SheetTheme.dpToPx(context, 4f));

        View pill = new View(context);
        int pillWidth = SheetTheme.dpToPx(context, 36f);
        int pillHeight = SheetTheme.dpToPx(context, 4f);
        FrameLayout.LayoutParams pillParams = new FrameLayout.LayoutParams(pillWidth, pillHeight, Gravity.CENTER_HORIZONTAL);
        pill.setLayoutParams(pillParams);

        GradientDrawable pillDrawable = new GradientDrawable();
        pillDrawable.setShape(GradientDrawable.RECTANGLE);
        pillDrawable.setCornerRadius(SheetTheme.dpToPx(context, 2f));
        int pillColor = SheetTheme.isDark(context) ? Color.rgb(60, 64, 68) : Color.rgb(207, 217, 222);
        pillDrawable.setColor(pillColor);
        pill.setBackground(pillDrawable);

        dragHandleContainer.addView(pill);
        mainContainer.addView(dragHandleContainer);

        // 2. Header Container (Title & Subtitle + optional trailing action + optional tray close button)
        headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(
                SheetTheme.dpToPx(context, 20f),
                SheetTheme.dpToPx(context, 6f),
                SheetTheme.dpToPx(context, 16f),
                SheetTheme.dpToPx(context, 10f)
        );

        headerContainer = new LinearLayout(context);
        headerContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams headerTextParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        headerTextParams.setMarginEnd(SheetTheme.dpToPx(context, 4f));

        titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        titleView.setTypeface(SheetTheme.typeface(android.graphics.Typeface.DEFAULT_BOLD));
        titleView.setTextColor(SheetTheme.primaryText(context));
        headerContainer.addView(titleView);

        subtitleView = new TextView(context);
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        subtitleView.setTypeface(SheetTheme.typeface(subtitleView.getTypeface()));
        subtitleView.setTextColor(SheetTheme.secondaryText(context));
        subtitleView.setPadding(0, SheetTheme.dpToPx(context, 4f), 0, 0);
        subtitleView.setVisibility(View.GONE);
        headerContainer.addView(subtitleView);

        headerRow.addView(headerContainer, headerTextParams);

        headerTrailingContainer = new FrameLayout(context);
        headerTrailingContainer.setVisibility(View.GONE);
        headerRow.addView(headerTrailingContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        closeButton = new ImageView(context);
        closeButton.setImageDrawable(new CloseDrawable(
                SheetTheme.primaryText(context),
                SheetTheme.dpToPx(context, 2f),
                SheetTheme.dpToPx(context, 14f)
        ));
        closeButton.setScaleType(ImageView.ScaleType.CENTER);
        closeButton.setContentDescription("Close");
        closeButton.setClickable(true);
        closeButton.setFocusable(true);
        closeButton.setVisibility(View.GONE);
        closeButton.setOnClickListener(ignored -> dismiss());
        headerRow.addView(closeButton, new LinearLayout.LayoutParams(
                SheetTheme.dpToPx(context, 48f),
                SheetTheme.dpToPx(context, 48f)
        ));

        mainContainer.addView(headerRow);

        topDivider = createDivider();
        mainContainer.addView(topDivider);

        // 3. Body Container
        bodyContainer = new FrameLayout(context);
        mainContainer.addView(bodyContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        bottomDivider = createDivider();
        mainContainer.addView(bottomDivider);

        // 4. Action Container (initial padding with fallback navbar height)
        actionContainer = new LinearLayout(context);
        actionContainer.setOrientation(LinearLayout.HORIZONTAL);
        actionContainer.setGravity(Gravity.CENTER_VERTICAL);
        actionContainer.setVisibility(View.GONE);
        setActionBottomPadding(getNavigationBarHeight(context));
        mainContainer.addView(actionContainer);

        rootLayout.addView(mainContainer);
        dialog.setCanceledOnTouchOutside(false);
    }

    public BottomSheetView setTitle(CharSequence title) {
        titleView.setText(title);
        return this;
    }

    public BottomSheetView setSubtitle(@Nullable CharSequence subtitle) {
        if (TextUtils.isEmpty(subtitle)) {
            subtitleView.setVisibility(View.GONE);
        } else {
            subtitleView.setText(subtitle);
            subtitleView.setVisibility(View.VISIBLE);
        }
        return this;
    }

    public BottomSheetView setHeaderTrailingView(@Nullable View view) {
        headerTrailingContainer.removeAllViews();
        if (view == null) {
            headerTrailingContainer.setVisibility(View.GONE);
        } else {
            headerTrailingContainer.addView(view);
            headerTrailingContainer.setVisibility(View.VISIBLE);
        }
        return this;
    }

    public BottomSheetView setShowDragHandle(boolean show) {
        dragHandleContainer.setVisibility(show ? View.VISIBLE : View.GONE);
        return this;
    }

    /**
     * Switches this sheet to the floating rounded-card tray style used by Piko Settings
     * ({@code TrayView}): inset 8dp card with 28dp corners on all sides, {@code surfaceContainerHigh}
     * background, bold 17sp title with close button, inset header divider, and pill action buttons.
     */
    public BottomSheetView setFloatingTrayStyle(boolean floating) {
        this.floatingTrayStyle = floating;
        if (floating) {
            float cornerRadius = SheetTheme.dpToPx(context, 28f);
            GradientDrawable sheetBg = new GradientDrawable();
            sheetBg.setCornerRadius(cornerRadius);
            sheetBg.setColor(SheetTheme.surfaceContainerHigh(context));
            mainContainer.setBackground(sheetBg);
            mainContainer.setClipToOutline(true);

            dragHandleContainer.setVisibility(View.GONE);
            headerRow.setPadding(
                    SheetTheme.dpToPx(context, 24f),
                    SheetTheme.dpToPx(context, 12f),
                    SheetTheme.dpToPx(context, 12f),
                    SheetTheme.dpToPx(context, 4f)
            );
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            closeButton.setVisibility(View.VISIBLE);

            int inset = SheetTheme.dpToPx(context, 24f);
            LinearLayout.LayoutParams topDivParams = (LinearLayout.LayoutParams) topDivider.getLayoutParams();
            topDivParams.setMarginStart(inset);
            topDivParams.setMarginEnd(inset);
            topDivider.setLayoutParams(topDivParams);
            topDivider.setVisibility(View.VISIBLE);

            LinearLayout.LayoutParams bottomDivParams = (LinearLayout.LayoutParams) bottomDivider.getLayoutParams();
            bottomDivParams.setMarginStart(inset);
            bottomDivParams.setMarginEnd(inset);
            bottomDivider.setLayoutParams(bottomDivParams);
        } else {
            float cornerRadius = SheetTheme.dpToPx(context, 24f);
            GradientDrawable sheetBg = new GradientDrawable();
            sheetBg.setCornerRadii(new float[]{cornerRadius, cornerRadius, cornerRadius, cornerRadius, 0f, 0f, 0f, 0f});
            sheetBg.setColor(SheetTheme.surfaceContainer(context));
            mainContainer.setBackground(sheetBg);

            dragHandleContainer.setVisibility(View.VISIBLE);
            headerRow.setPadding(
                    SheetTheme.dpToPx(context, 20f),
                    SheetTheme.dpToPx(context, 6f),
                    SheetTheme.dpToPx(context, 16f),
                    SheetTheme.dpToPx(context, 10f)
            );
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
            closeButton.setVisibility(View.GONE);

            LinearLayout.LayoutParams topDivParams = (LinearLayout.LayoutParams) topDivider.getLayoutParams();
            topDivParams.setMarginStart(0);
            topDivParams.setMarginEnd(0);
            topDivider.setLayoutParams(topDivParams);

            LinearLayout.LayoutParams bottomDivParams = (LinearLayout.LayoutParams) bottomDivider.getLayoutParams();
            bottomDivParams.setMarginStart(0);
            bottomDivParams.setMarginEnd(0);
            bottomDivider.setLayoutParams(bottomDivParams);
        }
        setActionBottomPadding(lastBottomInset);
        updateScrollableDividers();
        return this;
    }

    public BottomSheetView setCanceledOnTouchOutside(boolean cancel) {
        this.canceledOnTouchOutside = cancel;
        return this;
    }

    public BottomSheetView setBodyView(View view) {
        scrollableBody = null;
        setDividersVisible(false);
        bodyContainer.removeAllViews();
        bodyContainer.addView(view);
        return this;
    }

    public BottomSheetView setScrollableBodyView(View view) {
        setDividersVisible(false);
        MaxHeightScrollView scrollView = new MaxHeightScrollView(context);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.setOverScrollMode(View.OVER_SCROLL_NEVER);

        int maxScreenHeight = context.getResources().getDisplayMetrics().heightPixels;
        scrollView.setMaxHeightPx((int) (maxScreenHeight * 0.6f));
        scrollView.addView(view);
        scrollView.addOnLayoutChangeListener((changedView, left, top, right, bottom,
                                               oldLeft, oldTop, oldRight, oldBottom) ->
                updateScrollableDividers());

        scrollableBody = scrollView;
        bodyContainer.removeAllViews();
        bodyContainer.addView(scrollView);
        return this;
    }

    public BottomSheetView addButton(ButtonView button) {
        actionContainer.setVisibility(View.VISIBLE);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0,
                floatingTrayStyle ? SheetTheme.dpToPx(context, 48f) : ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        if (actionContainer.getChildCount() > 0) {
            params.setMarginStart(SheetTheme.dpToPx(context, 10f));
        }
        actionContainer.addView(button, params);
        setActionBottomPadding(lastBottomInset);
        return this;
    }

    @Nullable
    public ScrollView getScrollableBody() {
        return scrollableBody;
    }

    public BottomSheetView setOnOverlayCleanup(@Nullable Runnable listener) {
        this.onOverlayCleanup = listener;
        return this;
    }

    public Dialog getDialog() {
        return dialog;
    }

    public void show() {
        if (overlayMode) return;
        if (!dialog.isShowing()) {
            if (!dialogContentAttached) {
                dialog.setContentView(rootLayout);
                dialogContentAttached = true;
            }
            isDismissing = false;
            dialog.show();
            Window window = dialog.getWindow();
            if (window != null) {
                window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                window.setGravity(Gravity.BOTTOM);
                View decorView = window.getDecorView();
                if (decorView != null) {
                    decorView.setPadding(0, 0, 0, 0);
                    decorView.setSystemUiVisibility(
                            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    );
                    applyDynamicNavbarPadding(decorView);
                }
            }

            // Compose Material 3 pure slide-up entrance animation (no alpha fade)
            animateEntrance();
            mainContainer.post(this::updateScrollableDividers);
        }
    }

    /**
     * Mounts this sheet directly into {@code hostWindow}'s decorView instead of creating a new
     * Dialog window. Preserves an active long-press finger stream so hold-and-slide gestures
     * continue uninterrupted into the sheet.
     */
    public void showInWindow(
            Window hostWindow,
            @Nullable OverlayTouchInterceptor touchInterceptor
    ) {
        if (overlayMode || dialog.isShowing() || hostWindow == null) return;
        View decorRaw = hostWindow.getDecorView();
        if (!(decorRaw instanceof ViewGroup decor)) return;

        overlayMode = true;
        overlayDetached = false;
        isDismissing = false;
        overlayHostWindow = hostWindow;

        View scrim = new View(context);
        scrim.setBackgroundColor(Color.argb(140, 0, 0, 0));
        scrim.setAlpha(0f);
        overlayScrim = scrim;
        rootLayout.addView(scrim, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));
        rootLayout.setClickable(true);
        rootLayout.setFocusable(true);
        rootLayout.setElevation(SheetTheme.dpToPx(context, 32f));

        Window.Callback originalCallback = hostWindow.getCallback();
        if (originalCallback != null) {
            overlayOriginalCallback = originalCallback;
            OverlayWindowCallback interceptor = new OverlayWindowCallback(
                    originalCallback,
                    touchInterceptor,
                    event -> {
                        if (overlayDetached || isDismissing) return false;
                        int keyCode = event.getKeyCode();
                        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                                dismiss();
                            }
                            return true;
                        }
                        return false;
                    }
            );
            overlayCallbackInterceptor = interceptor;
            hostWindow.setCallback(interceptor);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Activity activity = SheetUtils.findActivity(context);
            if (activity != null) {
                overlayBackActivity = activity;
                overlayBackCallback = Api33BackHelper.register(activity, this::dismiss);
            }
        }

        applyDynamicNavbarPadding(rootLayout);
        if (decor.getRootWindowInsets() != null) {
            int bottomInset = extractBottomInset(decor.getRootWindowInsets());
            if (bottomInset > 0) {
                setActionBottomPadding(bottomInset);
            }
        }

        decor.addView(rootLayout, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));
        animateEntrance();
        mainContainer.post(this::updateScrollableDividers);
    }

    private void animateEntrance() {
        mainContainer.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                mainContainer.getViewTreeObserver().removeOnPreDrawListener(this);
                int height = mainContainer.getHeight();
                float startY = (height > 0 ? height : 1000) + SheetTheme.dpToPx(context, 100f);
                mainContainer.setTranslationY(startY);
                if (overlayScrim != null) {
                    overlayScrim.animate()
                            .alpha(1f)
                            .setDuration(220)
                            .start();
                }
                mainContainer.animate()
                        .translationY(0f)
                        .setDuration(220)
                        .setInterpolator(COMPOSE_SETTLE_INTERPOLATOR)
                        .setListener(null)
                        .start();
                return true;
            }
        });
    }

    private static int extractBottomInset(android.view.WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Math.max(
                    insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom,
                    insets.getInsets(android.view.WindowInsets.Type.ime()).bottom
            );
        }
        return insets.getSystemWindowInsetBottom();
    }

    private void cleanupOverlay() {
        if (overlayDetached) return;
        overlayDetached = true;
        if (overlayHostWindow != null
                && overlayCallbackInterceptor != null
                && overlayHostWindow.getCallback() == overlayCallbackInterceptor) {
            overlayHostWindow.setCallback(overlayOriginalCallback);
        }
        overlayHostWindow = null;
        overlayOriginalCallback = null;
        overlayCallbackInterceptor = null;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && overlayBackActivity != null
                && overlayBackCallback != null) {
            Api33BackHelper.unregister(overlayBackActivity, overlayBackCallback);
        }
        overlayBackActivity = null;
        overlayBackCallback = null;

        if (onOverlayCleanup != null) {
            Runnable cleanup = onOverlayCleanup;
            onOverlayCleanup = null;
            cleanup.run();
        }

        if (rootLayout.getParent() instanceof ViewGroup parent) {
            parent.removeView(rootLayout);
        }
    }

    private void applyDynamicNavbarPadding(View decorView) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) {
                decorView.setOnApplyWindowInsetsListener((v, insets) -> {
                    try {
                        int bottomInset = 0;
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            bottomInset = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
                        } else {
                            bottomInset = insets.getSystemWindowInsetBottom();
                        }
                        if (bottomInset > 0) {
                            setActionBottomPadding(bottomInset);
                        }
                    } catch (Throwable ignored) {
                    }
                    return insets;
                });

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    android.view.WindowInsets insets = decorView.getRootWindowInsets();
                    if (insets != null) {
                        int bottomInset = 0;
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            bottomInset = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
                        } else {
                            bottomInset = insets.getSystemWindowInsetBottom();
                        }
                        if (bottomInset > 0) {
                            setActionBottomPadding(bottomInset);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private void setActionBottomPadding(int navbarHeightPx) {
        lastBottomInset = Math.max(0, navbarHeightPx);
        ViewGroup.LayoutParams rawParams = mainContainer.getLayoutParams();
        if (floatingTrayStyle) {
            int edgeMargin = SheetTheme.dpToPx(context, TRAY_EDGE_MARGIN_DP);
            if (rawParams instanceof FrameLayout.LayoutParams margins) {
                margins.setMargins(edgeMargin, 0, edgeMargin, edgeMargin + lastBottomInset);
                mainContainer.setLayoutParams(margins);
            }
            if (actionContainer.getVisibility() != View.GONE) {
                int padHoriz = SheetTheme.dpToPx(context, 24f);
                actionContainer.setPadding(
                        padHoriz,
                        SheetTheme.dpToPx(context, 16f),
                        padHoriz,
                        SheetTheme.dpToPx(context, 20f)
                );
                mainContainer.setPadding(0, 0, 0, 0);
            } else {
                mainContainer.setPadding(0, 0, 0, SheetTheme.dpToPx(context, 12f));
            }
            return;
        }

        if (rawParams instanceof FrameLayout.LayoutParams margins) {
            margins.setMargins(0, 0, 0, 0);
            mainContainer.setLayoutParams(margins);
        }
        int padHoriz = SheetTheme.dpToPx(context, 16f);
        int padTop = SheetTheme.dpToPx(context, 8f);
        int baseBottom = SheetTheme.dpToPx(context, 12f);
        if (actionContainer.getVisibility() != View.GONE) {
            actionContainer.setPadding(padHoriz, padTop, padHoriz, baseBottom + lastBottomInset);
            mainContainer.setPadding(0, 0, 0, 0);
        } else {
            mainContainer.setPadding(0, 0, 0, baseBottom + lastBottomInset);
        }
    }

    private static int getNavigationBarHeight(Context context) {
        try {
            int resourceId = context.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
            if (resourceId > 0) {
                return context.getResources().getDimensionPixelSize(resourceId);
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private View createDivider() {
        View divider = new View(context);
        divider.setBackgroundColor(SheetTheme.dividerColor(context));
        divider.setVisibility(View.GONE);
        divider.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                SheetTheme.dpToPx(context, 1f)
        ));
        return divider;
    }

    private void updateScrollableDividers() {
        if (scrollableBody == null) {
            setDividersVisible(false);
            return;
        }

        boolean hasOverflow = scrollableBody.canScrollVertically(1)
                || scrollableBody.canScrollVertically(-1);
        setDividersVisible(hasOverflow);
    }

    private void setDividersVisible(boolean visible) {
        int visibility = visible ? View.VISIBLE : View.GONE;
        topDivider.setVisibility(floatingTrayStyle ? View.VISIBLE : visibility);
        bottomDivider.setVisibility(visibility);
    }

    public void dismiss() {
        dismiss(null);
    }

    public void dismiss(@Nullable Runnable afterDismiss) {
        if (overlayMode) {
            if (isDismissing || overlayDetached) return;
            isDismissing = true;
            int height = mainContainer.getHeight();
            float targetY = (height > 0 ? height : 1000) + SheetTheme.dpToPx(context, 100f);

            if (overlayScrim != null) {
                overlayScrim.animate()
                        .alpha(0f)
                        .setDuration(160)
                        .start();
            }
            mainContainer.animate()
                    .translationY(targetY)
                    .setDuration(160)
                    .setInterpolator(COMPOSE_DISMISS_INTERPOLATOR)
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            cleanupOverlay();
                            if (afterDismiss != null) afterDismiss.run();
                        }
                    })
                    .start();
            return;
        }
        if (dialog.isShowing()) {
            if (isDismissing) return;
            isDismissing = true;
            int height = mainContainer.getHeight();
            float targetY = (height > 0 ? height : 1000) + SheetTheme.dpToPx(context, 100f);

            mainContainer.animate()
                    .translationY(targetY)
                    .setDuration(160)
                    .setInterpolator(COMPOSE_DISMISS_INTERPOLATOR)
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            dialog.superDismiss();
                            if (afterDismiss != null) afterDismiss.run();
                        }
                    })
                    .start();
        }
    }

    public boolean isShowing() {
        return overlayMode ? !overlayDetached : dialog.isShowing();
    }

    private static boolean isTouchInsideView(View view, int rawX, int rawY) {
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        int x = location[0];
        int y = location[1];
        int w = view.getWidth();
        int h = view.getHeight();
        return rawX >= x && rawX <= (x + w) && rawY >= y && rawY <= (y + h);
    }

    /**
     * Custom Dialog that intercepts hardware/gesture back, escape, and backspace keys,
     * ensuring all exit paths trigger the smooth Compose animation.
     */
    private class BottomSheetDialog extends Dialog {
        private boolean isSuperDismissing = false;

        public BottomSheetDialog(Context context) {
            super(context);
        }

        @Override
        public void onBackPressed() {
            BottomSheetView.this.dismiss();
        }

        @Override
        public boolean onKeyDown(int keyCode, KeyEvent event) {
            if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == KeyEvent.KEYCODE_DEL) {
                event.startTracking();
                return true;
            }
            return super.onKeyDown(keyCode, event);
        }

        @Override
        public boolean onKeyUp(int keyCode, KeyEvent event) {
            if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == KeyEvent.KEYCODE_DEL) {
                if (!event.isCanceled()) {
                    BottomSheetView.this.dismiss();
                    return true;
                }
            }
            return super.onKeyUp(keyCode, event);
        }

        @Override
        public void dismiss() {
            if (isSuperDismissing) {
                super.dismiss();
            } else {
                BottomSheetView.this.dismiss();
            }
        }

        void superDismiss() {
            isSuperDismissing = true;
            try {
                super.dismiss();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Custom container with swipe-down-to-dismiss gesture handling.
     */
    private class SheetContainer extends LinearLayout {
        private final int touchSlop;
        private float initialDownX = 0f;
        private float initialDownY = 0f;
        private float lastMotionY = 0f;
        private boolean isDragging = false;
        @Nullable
        private VelocityTracker velocityTracker;

        public SheetContainer(Context context) {
            super(context);
            this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (isDismissing) return true;

            int action = ev.getActionMasked();
            float x = ev.getRawX();
            float y = ev.getRawY();

            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    initialDownX = x;
                    initialDownY = y;
                    lastMotionY = y;
                    isDragging = false;
                    initVelocityTracker();
                    if (velocityTracker != null) {
                        velocityTracker.addMovement(ev);
                    }
                    break;

                case MotionEvent.ACTION_MOVE:
                    float dy = y - initialDownY;
                    float dx = x - initialDownX;

                    if (dy > touchSlop && dy > Math.abs(dx)) {
                        // Check if touch target is a scrollable child that can scroll up
                        if (scrollableBody != null && isTouchInsideView(scrollableBody, (int) ev.getRawX(), (int) ev.getRawY())) {
                            if (!scrollableBody.canScrollVertically(-1)) {
                                isDragging = true;
                                lastMotionY = y;
                                return true;
                            }
                        } else {
                            isDragging = true;
                            lastMotionY = y;
                            return true;
                        }
                    }
                    break;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    isDragging = false;
                    recycleVelocityTracker();
                    break;
            }

            return super.onInterceptTouchEvent(ev);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (isDismissing) return true;

            if (velocityTracker != null) {
                velocityTracker.addMovement(ev);
            }

            int action = ev.getActionMasked();
            float y = ev.getRawY();

            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    initialDownY = y;
                    lastMotionY = y;
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float totalDy = y - initialDownY;
                    if (totalDy >= 0) {
                        setTranslationY(totalDy);
                    } else {
                        // Elastic resistance when pulling up
                        setTranslationY(totalDy * 0.15f);
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    float currentTranslationY = getTranslationY();
                    float yVelocity = 0f;

                    if (velocityTracker != null) {
                        velocityTracker.computeCurrentVelocity(1000);
                        yVelocity = velocityTracker.getYVelocity();
                        recycleVelocityTracker();
                    }

                    int height = getHeight();
                    boolean shouldDismiss = (yVelocity > 1000f) || (currentTranslationY > (height * 0.35f));

                    if (shouldDismiss && height > 0) {
                        animateDismiss(height);
                    } else {
                        animateCancel();
                    }
                    isDragging = false;
                    return true;
            }

            return super.onTouchEvent(ev);
        }

        private void animateDismiss(int height) {
            BottomSheetView.this.dismiss();
        }

        private void animateCancel() {
            animate()
                    .translationY(0f)
                    .setDuration(200)
                    .setInterpolator(COMPOSE_SETTLE_INTERPOLATOR)
                    .setListener(null)
                    .start();
        }

        private void initVelocityTracker() {
            if (velocityTracker == null) {
                velocityTracker = VelocityTracker.obtain();
            }
        }

        private void recycleVelocityTracker() {
            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
        }
    }

    /** ScrollView capped at a maximum height to avoid overflowing screen. */
    private static class MaxHeightScrollView extends ScrollView {
        private int maxHeightPx = Integer.MAX_VALUE;

        MaxHeightScrollView(Context context) {
            super(context);
        }

        void setMaxHeightPx(int maxHeightPx) {
            this.maxHeightPx = maxHeightPx;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int heightSpec = heightMeasureSpec;
            if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) {
                int heightSize = Math.min(MeasureSpec.getSize(heightMeasureSpec), maxHeightPx);
                heightSpec = MeasureSpec.makeMeasureSpec(heightSize, MeasureSpec.AT_MOST);
            }
            super.onMeasure(widthMeasureSpec, heightSpec);
        }
    }

    private interface KeyInterceptor {
        boolean onDispatchKeyEvent(KeyEvent event);
    }

    private static final class OverlayWindowCallback implements Window.Callback {
        private final Window.Callback delegate;
        @Nullable
        private final OverlayTouchInterceptor touchInterceptor;
        private final KeyInterceptor keyInterceptor;

        OverlayWindowCallback(
                Window.Callback delegate,
                @Nullable OverlayTouchInterceptor touchInterceptor,
                KeyInterceptor keyInterceptor
        ) {
            this.delegate = delegate;
            this.touchInterceptor = touchInterceptor;
            this.keyInterceptor = keyInterceptor;
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            if (keyInterceptor.onDispatchKeyEvent(event)) return true;
            return delegate.dispatchKeyEvent(event);
        }

        @Override
        public boolean dispatchKeyShortcutEvent(KeyEvent event) {
            return delegate.dispatchKeyShortcutEvent(event);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            if (touchInterceptor != null && touchInterceptor.onDispatchTouchEvent(event, delegate)) {
                return true;
            }
            return delegate.dispatchTouchEvent(event);
        }

        @Override
        public boolean dispatchTrackballEvent(MotionEvent event) {
            return delegate.dispatchTrackballEvent(event);
        }

        @Override
        public boolean dispatchGenericMotionEvent(MotionEvent event) {
            return delegate.dispatchGenericMotionEvent(event);
        }

        @Override
        public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) {
            return delegate.dispatchPopulateAccessibilityEvent(event);
        }

        @Nullable
        @Override
        public View onCreatePanelView(int featureId) {
            return delegate.onCreatePanelView(featureId);
        }

        @Override
        public boolean onCreatePanelMenu(int featureId, Menu menu) {
            return delegate.onCreatePanelMenu(featureId, menu);
        }

        @Override
        public boolean onPreparePanel(int featureId, @Nullable View view, Menu menu) {
            return delegate.onPreparePanel(featureId, view, menu);
        }

        @Override
        public boolean onMenuOpened(int featureId, Menu menu) {
            return delegate.onMenuOpened(featureId, menu);
        }

        @Override
        public boolean onMenuItemSelected(int featureId, MenuItem item) {
            return delegate.onMenuItemSelected(featureId, item);
        }

        @Override
        public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) {
            delegate.onWindowAttributesChanged(attrs);
        }

        @Override
        public void onContentChanged() {
            delegate.onContentChanged();
        }

        @Override
        public void onWindowFocusChanged(boolean hasFocus) {
            delegate.onWindowFocusChanged(hasFocus);
        }

        @Override
        public void onAttachedToWindow() {
            delegate.onAttachedToWindow();
        }

        @Override
        public void onDetachedFromWindow() {
            delegate.onDetachedFromWindow();
        }

        @Override
        public void onPanelClosed(int featureId, Menu menu) {
            delegate.onPanelClosed(featureId, menu);
        }

        @Override
        public boolean onSearchRequested() {
            return delegate.onSearchRequested();
        }

        @Override
        public boolean onSearchRequested(SearchEvent searchEvent) {
            return delegate.onSearchRequested(searchEvent);
        }

        @Nullable
        @Override
        public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) {
            return delegate.onWindowStartingActionMode(callback);
        }

        @Nullable
        @Override
        public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) {
            return delegate.onWindowStartingActionMode(callback, type);
        }

        @Override
        public void onActionModeStarted(ActionMode mode) {
            delegate.onActionModeStarted(mode);
        }

        @Override
        public void onActionModeFinished(ActionMode mode) {
            delegate.onActionModeFinished(mode);
        }

        @Override
        public void onProvideKeyboardShortcuts(
                java.util.List<android.view.KeyboardShortcutGroup> data,
                @Nullable Menu menu,
                int deviceId
        ) {
            delegate.onProvideKeyboardShortcuts(data, menu, deviceId);
        }

        @Override
        public void onPointerCaptureChanged(boolean hasCapture) {
            delegate.onPointerCaptureChanged(hasCapture);
        }
    }

    /** Cross drawn as two stroked lines, matching {@code TrayView}'s close button. */
    private static final class CloseDrawable extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint paint =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float halfSpan;

        CloseDrawable(int color, int strokeWidth, int span) {
            halfSpan = span / 2f;
            paint.setColor(color);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(strokeWidth);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }

        @Override
        public void draw(android.graphics.Canvas canvas) {
            android.graphics.Rect bounds = getBounds();
            float cx = bounds.exactCenterX();
            float cy = bounds.exactCenterY();
            canvas.drawLine(cx - halfSpan, cy - halfSpan, cx + halfSpan, cy + halfSpan, paint);
            canvas.drawLine(cx - halfSpan, cy + halfSpan, cx + halfSpan, cy - halfSpan, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(@Nullable android.graphics.ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static final class Api33BackHelper {
        @DoNotInline
        static Object register(Activity activity, Runnable onBack) {
            android.window.OnBackInvokedCallback callback = onBack::run;
            try {
                activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY,
                        callback
                );
            } catch (Throwable ignored) {
                return null;
            }
            return callback;
        }

        @DoNotInline
        static void unregister(Activity activity, Object callback) {
            if (callback instanceof android.window.OnBackInvokedCallback backCallback) {
                try {
                    activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
