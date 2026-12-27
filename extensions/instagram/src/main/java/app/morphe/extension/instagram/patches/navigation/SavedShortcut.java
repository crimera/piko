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

import app.morphe.extension.instagram.patches.navigation.NavigationBarPatch.Tab;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;

/**
 * Keep Saved out of Instagram's page list. Only native tab buttons are ViewGroups with a main tab tag.
 */
@SuppressWarnings("unused")
public final class SavedShortcut {
    private static final String TAG = "piko_saved_shortcut";
    private static final String ICON_FALLBACK = "instagram_save_pano_outline_24";
    private static final long TAP_DEBOUNCE_MS = 800;

    // Resolved once; 0 means unresolved.
    private static int tabBarId;
    private static int tabIconId;
    private static int feedSwitcherId;
    private static int dynamicTabId;
    private static int iconDrawableId;
    private static long lastTapTime;

    private SavedShortcut() { }

    private static void resolveIds() {
        if (tabBarId == 0) tabBarId = ResourceUtils.getIdentifier(ResourceType.ID, "tab_bar");
        if (tabIconId == 0) tabIconId = ResourceUtils.getIdentifier(ResourceType.ID, "tab_icon");
        if (feedSwitcherId == 0) feedSwitcherId = ResourceUtils.getIdentifier(ResourceType.ID, "feed_switcher");
        if (dynamicTabId == 0) dynamicTabId = ResourceUtils.getIdentifier(ResourceType.ID, "dynamic_tab");
        if (iconDrawableId == 0) {
            iconDrawableId = ResourceUtils.getIdentifier(ResourceType.DRAWABLE, Tab.SAVED.iconName());
            if (iconDrawableId == 0) {
                iconDrawableId = ResourceUtils.getIdentifier(ResourceType.DRAWABLE, ICON_FALLBACK);
            }
        }
    }

    // The selected background is sized before the shortcut is attached to the bar.
    public static int buttonCountForWidth(int nativeCount) {
        try {
            if (nativeCount > 0 && NavigationBarPatch.savedShortcutIndex() >= 0) return nativeCount + 1;
        } catch (Throwable t) {
            Logger.printException(() -> "SavedShortcut.buttonCountForWidth failed", t);
        }
        return nativeCount;
    }

    /** Called after Instagram creates the tabs or moves them between navigation bars. */
    public static void onTabBarLaidOut(Activity activity, ViewGroup bar) {
        try {
            if (activity == null || bar == null) return;

            resolveIds();
            if (bar.getId() != tabBarId) return;

            int index = NavigationBarPatch.savedShortcutIndex();
            View existing = bar.findViewWithTag(TAG);
            if (index < 0) {
                if (existing != null) bar.removeView(existing);
                return;
            }

            int target = insertionIndex(bar, existing, index);
            if (existing == null) {
                ViewGroup template = templateOf(bar);
                if (template == null) return;
                existing = newShortcut(activity, template);
            } else {
                if (bar.indexOfChild(existing) == target) return;
                bar.removeView(existing);
            }
            bar.addView(existing, target);
        } catch (Throwable t) {
            Logger.printException(() -> "SavedShortcut.onTabBarLaidOut failed", t);
        }
    }

    // Instagram can keep extra tabs that have no row in the editor. Count them only in the bar.
    private static int insertionIndex(ViewGroup bar, View existing, int tabsBeforeSaved) {
        if (tabsBeforeSaved == 0) return 0;
        int position = 0;
        for (int i = 0; i < bar.getChildCount(); i++) {
            View child = bar.getChildAt(i);
            if (child == existing) continue;
            int id = child.getId();
            boolean extra = id != 0 && (id == feedSwitcherId || id == dynamicTabId);
            if (!extra) {
                if (tabsBeforeSaved == 0) break;
                tabsBeforeSaved--;
            }
            position++;
        }
        return position;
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

    private static ColorStateList primaryIconTint(Activity activity) {
        int attr = ResourceUtils.getAttrIdentifier("igds_color_primary_icon");
        TypedValue value = new TypedValue();
        if (attr == 0 || !activity.getTheme().resolveAttribute(attr, value, true)) {
            if (!activity.getTheme().resolveAttribute(android.R.attr.textColorPrimary, value, true)) return null;
        }
        return value.resourceId != 0
                ? activity.getColorStateList(value.resourceId)
                : ColorStateList.valueOf(value.data);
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
        String label = str(Tab.SAVED.labelName());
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

        // A profile-only bar has an avatar but no tab icon to copy.
        ColorStateList themedTint = primaryIconTint(activity);
        ViewTreeObserver.OnPreDrawListener tintSync = new ViewTreeObserver.OnPreDrawListener() {
            private ImageView source;

            @Override
            public boolean onPreDraw() {
                try {
                    if (source == null || !source.isAttachedToWindow()) {
                        source = view.getParent() instanceof ViewGroup ? tintSourceOf((ViewGroup) view.getParent()) : null;
                    }
                    ColorStateList tint = source == null ? null : source.getImageTintList();
                    PorterDuff.Mode mode = tint == null ? PorterDuff.Mode.SRC_IN : source.getImageTintMode();
                    if (tint == null) tint = themedTint;
                    if (tint != view.getImageTintList()) view.setImageTintList(tint);
                    if (mode != view.getImageTintMode()) view.setImageTintMode(mode);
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

        view.setOnClickListener(v -> open(activity));
        return view;
    }

    public static boolean canOpen(Activity activity) {
        return activity != null && activitySession(activity) != null;
    }

    // Resolve the session again on tap because the account may have changed since binding the header.
    public static void open(Activity activity) {
        try {
            long now = SystemClock.elapsedRealtime();
            if (activity == null || now - lastTapTime < TAP_DEBOUNCE_MS) return;
            if (activity.isFinishing() || activity.isDestroyed()) return;
            Object session = activitySession(activity);
            if (session == null) return;
            lastTapTime = now;
            openSavedBridge(activity, session);
        } catch (Throwable t) {
            Logger.printException(() -> "SavedShortcut open failed", t);
        }
    }

    private static Object activitySession(Object activity) {
        // Replaced by the patch: returns the user session of the main activity, or null for any other.
        return null;
    }

    private static void openSavedBridge(Object activity, Object session) {
        // Replaced by the patch: opens the Saved screen.
    }
}
