/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.constants;

import app.morphe.extension.instagram.utils.InstaUtils;
import static app.morphe.extension.instagram.utils.IgStr.str;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import java.util.ArrayList;

import app.morphe.extension.crimera.PikoUtils;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.instagram.entity.InstagramDialogBox;
import app.morphe.extension.instagram.settings.preference.fragments.FragmentHook;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.crimera.constants.TooltipHelper;
import app.morphe.extension.instagram.entity.InstagramButton;
import app.morphe.extension.instagram.entity.InstagramButtonStyleEnum;

public class UI {

    public static final String DRAWABLE_DOWNLOAD_ICON = "instagram_download_outline_24";
    public static final String DRAWABLE_LOCK_ICON = "instagram_lock_pano_outline_24";
    public static final String DRAWABLE_INFO_ICON = "instagram_info_outline_24";
    public static final String DRAWABLE_DEBUG_ICON = "instagram_app_instagram_pano_outline_24";
    public static final String DRAWABLE_BLUB_ICON = "instagram_bulb_outline_24";
    public static final String DRAWABLE_GEAR_ICON = "threads_icons_cotton_gear_outline_24";
    public static final String DRAWABLE_ADS_ICON = "instagram_ads_outline_24";
    public static final String DRAWABLE_GHOST_ICON = "piko_ghost_icon";
    public static final String DRAWABLE_NAVIGATION_ICON = "piko_navigation_bar_icon";
    public static final String DRAWABLE_HISTORY_ICON = "instagram_history_outline_24";
    public static final String DRAWABLE_STORY_ICON = "instagram_story_outline_24";
    public static final String DRAWABLE_APPEARANCE_ICON = "instagram_palette_outline_24";
    public static final String DRAWABLE_PROFILE_ICON = "instagram_user_outline_24";
    public static final String DRAWABLE_USER_UNFOLLOW_ICON = "instagram_user_unfollow_outline_24";
    public static final String DRAWABLE_POSTS_ICON = "instagram_text_post_outline_24";
    public static final String DRAWABLE_REELS_ICON = "instagram_reels_prism_outline_24";
    public static final String DRAWABLE_TARGET_ICON = "instagram_target_outline_24";
    public static final String DRAWABLE_LINK_ICON = "instagram_link_outline_24";
    public static final String DRAWABLE_COLLECTIONS_ICON = "instagram_collections_pano_outline_24";
    public static final String DRAWABLE_EYE_STROKE_ICON = "design_ic_visibility_off";
    public static final String DRAWABLE_EYE_ICON = "design_ic_visibility";
    public static final String DRAWABLE_INSTANTS_ICON = "instagram_app_instants_outline_24";
    public static final String DRAWABLE_DM_ICON = "instagram_direct_prism_outline_24";
    public static final String DRAWABLE_FILTER_ICON = "instagram_sliders_outline_24";
    public static final String DRAWABLE_ARROW_BACK =
            "instagram_arrow_left_pano_outline_24";
    public static final String DRAWABLE_SEARCH = "instagram_search_outline_24";
    public static final String DRAWABLE_CLEAR = "instagram_x_outline_24";
    public static final String DRAWABLE_CHEVRON_RIGHT =
            "instagram_chevron_right_outline_16";
    public static final String DRAWABLE_CHEVRON_RIGHT_RTL =
            "instagram_chevron_right_outline_rtl_16";

    public static int getThemedColour(String attrName) {
        Context context = Utils.getContext();
        boolean dark = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int fallback = themedColourFallback(attrName, dark);
        TypedValue typedValue = new TypedValue();
        try {
            int attrId = ResourceUtils.getAttrIdentifier(attrName);
            boolean resolved = attrId != 0
                    && context.getTheme().resolveAttribute(attrId, typedValue, true);
            if (!resolved) return fallback;
            if (typedValue.resourceId != 0) return context.getColor(typedValue.resourceId);
            if (typedValue.type >= TypedValue.TYPE_FIRST_COLOR_INT
                    && typedValue.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                return typedValue.data;
            }
            return fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static int themedColourFallback(String attrName, boolean dark) {
        if (attrName != null && attrName.contains("secondary_background")) {
            return dark ? 0xff262626 : 0xfff2f2f2;
        }
        if (attrName != null && attrName.contains("background")) {
            return dark ? Color.BLACK : Color.WHITE;
        }
        if (attrName != null && attrName.contains("separator")) {
            return dark ? 0xff363636 : 0xffdbdbdb;
        }
        if (attrName != null && attrName.contains("secondary_text")) {
            return dark ? 0xffb3b3b3 : 0xff737373;
        }
        return dark ? Color.WHITE : Color.BLACK;
    }

    public static int getBackgroundColor() {
        int primaryBackground = getThemedColour("igds_color_primary_background");
        return isDarkMode()
                ? ResourceUtils.getColor("camera_settings_background", primaryBackground)
                : primaryBackground;
    }

    public static boolean isDarkMode() {
        return Color.luminance(getThemedColour("igds_color_primary_background")) < 0.5;
    }

    public static void setThemedIcon(ImageView imageView, String drawableAttr) {
        setThemedIcon(imageView, drawableAttr, "igds_color_primary_icon");
    }

    public static void setThemedIcon(
            ImageView imageView,
            String drawableAttr,
            String colorAttr
    ) {
        try {
            Drawable drawable = ResourceUtils.getDrawable(drawableAttr);
            imageView.setImageDrawable(drawable);
            imageView.setColorFilter(new PorterDuffColorFilter(
                    getThemedColour(colorAttr),
                    PorterDuff.Mode.SRC_ATOP
            ));

        } catch (Exception ex) {
            Logger.printException(() -> "Failed setThemedIcon: ", ex);
        }
    }

    public static ImageView addImageViewToViewGroup(ViewGroup viewGroup, String iconDrawable, Runnable action) {
        try {
            if (viewGroup == null) {
                return null;
            }

            Context context = viewGroup.getContext();
            ImageView imageView = new ImageView(context);

            setThemedIcon(imageView, iconDrawable);
            ViewGroup.LayoutParams params = new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            imageView.setLayoutParams(params);
            if(action!=null) {
                imageView.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        try {
                            action.run();
                        } catch (Exception ex) {
                            Logger.printException(() -> "addImageViewToViewGroup click failed: ", ex);
                        }
                    }
                });
            }
            int padding = Dim.dp16;
            imageView.setPadding(padding, padding, padding, padding);

            int count = viewGroup.getChildCount();
            int insertIndex = count - 1;
            if (insertIndex < 0) {
                insertIndex = 0;
            }

            viewGroup.addView(imageView, insertIndex);
            return imageView;
        } catch (Exception e) {
            Logger.printException(() -> "Failed addImageViewToViewGroup: ", e);
        }
        return null;
    }

    public static void pikoSettingsGear(ViewGroup viewGroup) {
        try {
            if (viewGroup == null) {
                return;
            }

            ImageView imageView = UI.addImageViewToViewGroup(viewGroup, UI.DRAWABLE_GEAR_ICON, FragmentHook::startSettings);
            if (imageView == null) {
                return;
            }
            imageView.setContentDescription(str("piko_title_settings"));

            Context context = viewGroup.getContext();
            boolean isFirstTime = Pref.firstTimePiko();
            if(isFirstTime) {
                TooltipHelper.showPersistentTooltip(context, imageView, str("piko_tap_here"));
                Pref.setFirstTimePiko(false);
            }
        } catch (Exception e) {
            Logger.printException(() -> "Failed pikoSettingsGear: ", e);
        }
    }

    public static void restartDialogBox(Context context) {
        InstagramDialogBox dialog = new InstagramDialogBox(context);

        ArrayList<String> options = new ArrayList<>();
        options.add(str("piko_ok"));
        CharSequence[] items = options.toArray(new CharSequence[0]);

        dialog.addDialogMenuItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                try {
                    // Doing like this because options are dynamic.
                    String selectedOption = options.get(which);

                    if (selectedOption.equals(str("piko_ok"))) {
                        InstaUtils.restartApp(context);

                    }
                } catch (Exception e) {
                    Logger.printException(() -> "Error at restartDialogBox", e);
                    Utils.showToastShort(e.getMessage());
                }
            }
        });


        dialog.setTitle(str("piko_restart_app"));
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);

        Dialog dlg = dialog.getDialog();
        dlg.show();
    }

    public static void welcomeDialogBox(Context context) {
        InstagramDialogBox dialog = new InstagramDialogBox(context);

        ArrayList<String> options = new ArrayList<>();
        options.add(str("piko_goto_piko_settings"));
        CharSequence[] items = options.toArray(new CharSequence[0]);

        dialog.addDialogMenuItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                try {
                    // Doing like this because options are dynamic.
                    String selectedOption = options.get(which);

                    if (selectedOption.equals(str("piko_goto_piko_settings"))) {
                        PikoUtils.openUrl("instagram://profile",true);
                    }

                } catch (Exception e) {
                    Logger.printException(() -> "Error at welcomeDialogBox", e);
                    Utils.showToastShort(e.getMessage());
                }
            }
        });

        dialog.setTitle(str("piko_welcome_title"));
        dialog.setMessage(str("piko_welcome_message"));
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);

        Dialog dlg = dialog.getDialog();
        dlg.show();
    }

    public static void pikoSettingsButton(ViewGroup viewGroup, int bottomMargin) throws Exception {
        boolean isFirstTime = Pref.firstTimePiko();

        Context context = viewGroup.getContext();
        InstagramButton button = new InstagramButton(context);
        button.setText(str("piko_title_settings"));
        button.setStyle(InstagramButtonStyleEnum.SECONDARY);
        button.setOnClickListener(FragmentHook::startSettings);

        int marginPx = Dim.dp12;
        button.setMargins(marginPx, Dim.dp8, marginPx, bottomMargin);

        viewGroup.addView(button.getIgdsButton());
        if(isFirstTime){
            button.startPulseAnimation();
            Pref.setFirstTimePiko(false);
        }
    }
}
