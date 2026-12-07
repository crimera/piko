/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.navigation;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.app.Activity;
import android.graphics.ColorFilter;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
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

    private SavedShortcut() { }

    /** Called after the bottom bar has been laid out. */
    public static void onTabBarLaidOut(Activity activity, ViewGroup bar) {
        try {
            if (activity == null || bar == null) return;
            if (bar.getId() != ResourceUtils.getIdentifier(ResourceType.ID, "tab_bar")) return;

            View existing = bar.findViewWithTag(TAG);
            if (existing != null && existing.getParent() != bar) existing = null;
            if (!Pref.navigationSavedShortcut()) {
                if (existing != null) bar.removeView(existing);
                return;
            }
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

    private static ViewGroup templateOf(ViewGroup bar) {
        for (int i = 0; i < bar.getChildCount(); i++) {
            View child = bar.getChildAt(i);
            if (child instanceof ViewGroup) return (ViewGroup) child;
        }
        return null;
    }

    private static ImageView newShortcut(Activity activity, ViewGroup template) {
        ImageView view = new ImageView(activity);
        view.setTag(TAG);

        ViewGroup.LayoutParams source = template.getLayoutParams();
        if (source instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams from = (LinearLayout.LayoutParams) source;
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(from.width, from.height);
            params.weight = from.weight;
            view.setLayoutParams(params);
        } else if (source != null) {
            view.setLayoutParams(new ViewGroup.LayoutParams(source.width, source.height));
        }

        Drawable.ConstantState state = template.getBackground() == null
                ? null : template.getBackground().getConstantState();
        if (state != null) view.setBackground(state.newDrawable(activity.getResources()).mutate());

        view.setScaleType(ImageView.ScaleType.CENTER);
        int iconId = ResourceUtils.getIdentifier(ResourceType.DRAWABLE, ICON);
        if (iconId == 0) iconId = ResourceUtils.getIdentifier(ResourceType.DRAWABLE, ICON_FALLBACK);
        if (iconId != 0) view.setImageResource(iconId);
        view.setContentDescription(str("piko_navigation_saved_shortcut_label"));
        view.setClickable(true);
        view.setFocusable(true);

        view.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                try {
                    if (view.getParent() instanceof ViewGroup) {
                        ViewGroup current = templateOf((ViewGroup) view.getParent());
                        View icon = current == null ? null
                                : current.findViewById(ResourceUtils.getIdentifier(ResourceType.ID, "tab_icon"));
                        if (icon instanceof ImageView) {
                            ColorFilter filter = ((ImageView) icon).getColorFilter();
                            if (filter != view.getColorFilter()) view.setColorFilter(filter);
                        }
                    }
                } catch (Throwable t) {
                    Logger.printException(() -> "SavedShortcut tint failed", t);
                }
                return true;
            }
        });

        view.setOnClickListener(v -> {
            try {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                Object session = activitySession(activity);
                if (session == null) return;
                openSavedBridge(activity, session);
            } catch (Throwable t) {
                Logger.printException(() -> "SavedShortcut click failed", t);
            }
        });
        return view;
    }

    /** Replaced by the patch: returns the user session of the activity. */
    private static Object activitySession(Object activity) {
        return null;
    }

    /** Replaced by the patch: opens the Saved screen. */
    private static void openSavedBridge(Object activity, Object session) {
    }
}
