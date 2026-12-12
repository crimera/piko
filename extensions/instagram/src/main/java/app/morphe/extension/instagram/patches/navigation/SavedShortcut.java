/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.navigation;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;

import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;

/**
 * A "Saved" button at the end of the bottom navigation bar.
 *
 * It is a plain ImageView, never a ViewGroup: Instagram casts the tag of every ViewGroup child of the bar.
 */
@SuppressWarnings("unused")
public final class SavedShortcut {
    private static final String TAG = "piko_saved_shortcut";
    private static final String ICON = "tab_dynamic_saved_drawable";
    private static final String ICON_FALLBACK = "instagram_save_pano_outline_24";
    private static final long TAP_DEBOUNCE_MS = 800;

    // Resolved once; 0 means unresolved.
    private static int tabBarId;
    private static int tabIconId;
    private static int iconDrawableId;
    private static long lastTapTime;

    private SavedShortcut() { }

    private static void resolveIds() {
        if (tabBarId == 0) tabBarId = ResourceUtils.getIdentifier(ResourceType.ID, "tab_bar");
        if (tabIconId == 0) tabIconId = ResourceUtils.getIdentifier(ResourceType.ID, "tab_icon");
        if (iconDrawableId == 0) {
            iconDrawableId = ResourceUtils.getIdentifier(ResourceType.DRAWABLE, ICON);
            if (iconDrawableId == 0) {
                iconDrawableId = ResourceUtils.getIdentifier(ResourceType.DRAWABLE, ICON_FALLBACK);
            }
        }
    }

    /** Called when the bottom bar is about to be laid out, after its tab buttons were added. */
    public static void onTabBarLaidOut(Activity activity, ViewGroup bar) {
        try {
            if (activity == null || bar == null) return;

            boolean enabled = Pref.navigationSavedShortcut();
            View existing = bar.findViewWithTag(TAG);
            if (!enabled) {
                if (existing != null) bar.removeView(existing);
                return;
            }

            resolveIds();
            if (bar.getId() != tabBarId) return;

            if (existing != null) {
                int last = bar.getChildCount() - 1;
                if (bar.indexOfChild(existing) != last) {
                    bar.removeView(existing);
                    bar.addView(existing);
                }
                return;
            }

            ViewGroup template = templateOf(bar);
            if (template == null) return;
            bar.addView(newShortcut(activity, template));
        } catch (Throwable t) {
            Logger.printException(() -> "SavedShortcut.onTabBarLaidOut failed", t);
        }
    }

    /** The first tab button: layout and background template. */
    private static ViewGroup templateOf(ViewGroup bar) {
        for (int i = 0; i < bar.getChildCount(); i++) {
            View child = bar.getChildAt(i);
            if (child instanceof ViewGroup) return (ViewGroup) child;
        }
        return null;
    }

    /** The first tab button that has a tab_icon image (the profile button has an avatar instead). */
    private static ImageView tintSourceOf(ViewGroup bar) {
        if (tabIconId == 0) return null;
        for (int i = 0; i < bar.getChildCount(); i++) {
            View child = bar.getChildAt(i);
            if (!(child instanceof ViewGroup)) continue;
            View icon = child.findViewById(tabIconId);
            if (icon instanceof ImageView) return (ImageView) icon;
        }
        return null;
    }

    private static Drawable backgroundOf(Activity activity, ViewGroup template) {
        Drawable background = template.getBackground();
        Drawable.ConstantState state = background == null ? null : background.getConstantState();
        if (state != null) return state.newDrawable(activity.getResources()).mutate();

        TypedValue value = new TypedValue();
        if (activity.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, value, true) && value.resourceId != 0) {
            return activity.getResources().getDrawable(value.resourceId, activity.getTheme());
        }
        return null;
    }

    private static ImageView newShortcut(Activity activity, ViewGroup template) {
        ImageView view = new ImageView(activity);
        view.setTag(TAG);

        ViewGroup.LayoutParams source = template.getLayoutParams();
        if (source instanceof LinearLayout.LayoutParams) {
            view.setLayoutParams(new LinearLayout.LayoutParams((LinearLayout.LayoutParams) source));
        } else if (source != null) {
            int width = source.width == 0 ? ViewGroup.LayoutParams.WRAP_CONTENT : source.width;
            view.setLayoutParams(new ViewGroup.LayoutParams(width, source.height));
        }
        view.setPadding(template.getPaddingLeft(), template.getPaddingTop(),
                template.getPaddingRight(), template.getPaddingBottom());

        Drawable background = backgroundOf(activity, template);
        if (background != null) view.setBackground(background);

        view.setScaleType(ImageView.ScaleType.CENTER);
        if (iconDrawableId != 0) view.setImageResource(iconDrawableId);
        String label = str("piko_navigation_saved_shortcut_label");
        view.setContentDescription(label);
        view.setTooltipText(label);
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
            }
        });
        view.setClickable(true);
        view.setFocusable(true);

        // Copies the tab icon tint, which Instagram sets through setImageTintList (never a color filter).
        // Runs before every frame of the window, so the source icon is searched again only after a rebuild detaches it.
        ViewTreeObserver.OnPreDrawListener tintSync = new ViewTreeObserver.OnPreDrawListener() {
            private ImageView source;

            @Override
            public boolean onPreDraw() {
                try {
                    if (source == null || !source.isAttachedToWindow()) {
                        source = view.getParent() instanceof ViewGroup ? tintSourceOf((ViewGroup) view.getParent()) : null;
                    }
                    if (source != null) {
                        ColorStateList tint = source.getImageTintList();
                        if (tint != view.getImageTintList()) view.setImageTintList(tint);
                        PorterDuff.Mode mode = source.getImageTintMode();
                        if (mode != view.getImageTintMode()) view.setImageTintMode(mode);
                    }
                } catch (Throwable t) {
                    Logger.printException(() -> "SavedShortcut tint failed", t);
                }
                return true;
            }
        };
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                try {
                    ViewTreeObserver observer = v.getViewTreeObserver();
                    if (observer.isAlive()) observer.addOnPreDrawListener(tintSync);
                } catch (Throwable t) {
                    Logger.printException(() -> "SavedShortcut attach failed", t);
                }
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                try {
                    ViewTreeObserver observer = v.getViewTreeObserver();
                    if (observer.isAlive()) observer.removeOnPreDrawListener(tintSync);
                } catch (Throwable t) {
                    Logger.printException(() -> "SavedShortcut detach failed", t);
                }
            }
        });

        view.setOnClickListener(v -> {
            try {
                long now = SystemClock.elapsedRealtime();
                if (now - lastTapTime < TAP_DEBOUNCE_MS) return;
                if (activity.isFinishing() || activity.isDestroyed()) return;
                Object session = activitySession(activity);
                if (session == null) return;
                lastTapTime = now;
                openSavedBridge(activity, session);
            } catch (Throwable t) {
                Logger.printException(() -> "SavedShortcut click failed", t);
            }
        });
        return view;
    }

    private static Object activitySession(Object activity) {
        // Replaced by the patch: returns the user session of the activity.
        return null;
    }

    private static void openSavedBridge(Object activity, Object session) {
        // Replaced by the patch: opens the Saved screen.
    }
}
