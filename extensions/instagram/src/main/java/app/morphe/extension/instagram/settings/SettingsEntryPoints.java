/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.ImageView;

import app.morphe.extension.crimera.constants.TooltipHelper;
import app.morphe.extension.instagram.entity.InstagramButton;
import app.morphe.extension.instagram.entity.InstagramButtonStyleEnum;
import app.morphe.extension.instagram.settings.preference.fragments.FragmentHook;
import app.morphe.extension.instagram.ui.InstagramUi;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ui.Dim;

public final class SettingsEntryPoints {
    private SettingsEntryPoints() {}

    public static ImageView addSettingsGear(ViewGroup viewGroup) {
        ImageView imageView = null;
        try {
            if (viewGroup == null) return null;

            imageView = InstagramUi.addImageViewToViewGroup(
                    viewGroup, InstagramUi.DRAWABLE_GEAR_ICON, FragmentHook::startSettings);
            if (imageView == null) return null;
            imageView.setContentDescription(str("piko_title_settings"));

            Context context = viewGroup.getContext();
            boolean isFirstTime = Pref.firstTimePiko();
            if (isFirstTime) {
                TooltipHelper.showPersistentTooltip(context, imageView, str("piko_tap_here"));
                Pref.setFirstTimePiko(false);
            }
        } catch (Exception e) {
            Logger.printException(() -> "Failed addSettingsGear: ", e);
        }
        return imageView;
    }

    public static void addSettingsButton(ViewGroup viewGroup, int bottomMargin) throws Exception {
        boolean isFirstTime = Pref.firstTimePiko();

        Context context = viewGroup.getContext();
        InstagramButton button = new InstagramButton(context);
        button.setText(str("piko_title_settings"));
        button.setStyle(InstagramButtonStyleEnum.SECONDARY);
        button.setOnClickListener(FragmentHook::startSettings);

        int marginPx = Dim.dp12;
        button.setMargins(marginPx, Dim.dp8, marginPx, bottomMargin);

        viewGroup.addView(button.getIgdsButton());
        if (isFirstTime) {
            button.startPulseAnimation();
            Pref.setFirstTimePiko(false);
        }
    }
}
