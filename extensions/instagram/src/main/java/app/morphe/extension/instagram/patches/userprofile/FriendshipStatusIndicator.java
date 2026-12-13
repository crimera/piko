/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
*/


package app.morphe.extension.instagram.patches.userprofile;

import static app.morphe.extension.instagram.utils.IgStr.str;

import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Arrays;
import android.widget.TextView;
import android.view.View;
import android.content.Context;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.ViewParent;

import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.entity.UserFriendshipStatus;
import app.morphe.extension.instagram.entity.UserData;
import app.morphe.extension.instagram.entity.Entity;
import app.morphe.extension.instagram.entity.ProfileInfo;
import app.morphe.extension.instagram.entity.InstagramDialogBox;
import app.morphe.extension.instagram.constants.UI;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.ui.Dim;

import com.instagram.common.session.UserSession;

public class FriendshipStatusIndicator {

    private static final String STATUS_TAG = "piko_friendship_status_textview";

    private static void friendshipStatusDialogBox(Context context, UserFriendshipStatus userFriendshipStatus) {
        InstagramDialogBox dialog = new InstagramDialogBox(context);

        dialog.setPositiveButton(str("piko_ok"), null);
        dialog.setTitle(str("piko_friendship_status"));
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);

        Map<String, Boolean> friendshipMap = userFriendshipStatus.getMappings();

        StringBuilder content = new StringBuilder();
        content.append("\n\n");
        for (Map.Entry<String, Boolean> entry : friendshipMap.entrySet()) {
            String tag = entry.getKey();
            Object sts = entry.getValue();
            if(sts!=null){
                tag = tag.replace("_"," ");
                content.append(tag+": "+sts.toString().toUpperCase()+"\n\n");
            }

        }
        // Removes last \n
        if(content.length()>2)  content.deleteCharAt(content.length() - 2);
        dialog.setMessage(content.toString());



        Dialog dlg = dialog.getDialog();
        dlg.show();
    }

    public static TextView createStatusTextView(
            Context context,
            UserFriendshipStatus userFriendshipStatus,
            String text,
            String indicatorColorHex,
            String indicatorIconDrawable
    ) {
        TextView friendshipStatusTextView = new TextView(context);
        bindStatusTextView(friendshipStatusTextView, userFriendshipStatus, text,
                indicatorColorHex, indicatorIconDrawable);
        return friendshipStatusTextView;
    }

    private static void bindStatusTextView(
            TextView friendshipStatusTextView,
            UserFriendshipStatus userFriendshipStatus,
            String text,
            String indicatorColorHex,
            String indicatorIconDrawable
    ) {
        Context context = friendshipStatusTextView.getContext();
        friendshipStatusTextView.setText(text);

        float indicatorTextSizeSp = 12;
        int indicatorTextSizePx = Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                indicatorTextSizeSp,
                context.getResources().getDisplayMetrics()
        ));
        int primaryTextColor = UI.getThemedColour("igds_color_primary_text");
        friendshipStatusTextView.setTextColor(primaryTextColor);

        int indicatorColor = indicatorColorHex == null
                ? primaryTextColor
                : Color.parseColor(indicatorColorHex);
        Drawable statusIcon = ResourceUtils
                .getDrawable(indicatorIconDrawable)
                .mutate();
        statusIcon.setColorFilter(
                new PorterDuffColorFilter(indicatorColor, PorterDuff.Mode.SRC_ATOP)
        );
        statusIcon.setBounds(0, 0, indicatorTextSizePx, indicatorTextSizePx);

        friendshipStatusTextView.setCompoundDrawablePadding(Dim.dp4);
        friendshipStatusTextView.setCompoundDrawablesRelative(
                statusIcon,
                null,
                null,
                null
        );
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.TRANSPARENT);
        background.setStroke(
                Dim.dp2 / 2,
                Color.argb(
                        26,
                        Color.red(primaryTextColor),
                        Color.green(primaryTextColor),
                        Color.blue(primaryTextColor)
                )
        );
        background.setCornerRadius(Dim.dp20);
        friendshipStatusTextView.setBackground(background);
        friendshipStatusTextView.setGravity(Gravity.CENTER_VERTICAL);
        friendshipStatusTextView.setIncludeFontPadding(false);
        friendshipStatusTextView.setSingleLine(true);
        friendshipStatusTextView.setPadding(Dim.dp8, Dim.dp6, Dim.dp8, Dim.dp6);
        friendshipStatusTextView.setTextSize(
                TypedValue.COMPLEX_UNIT_SP,
                indicatorTextSizeSp
        );
        friendshipStatusTextView.setTypeface(Typeface.create(
                "sans-serif-medium",
                Typeface.NORMAL
        ));

        setStatusClickListener(friendshipStatusTextView, userFriendshipStatus);
        friendshipStatusTextView.setVisibility(View.VISIBLE);
    }

    // Split out so a recycled badge's listener can be refreshed for its new row without
    // rebuilding the whole view.
    public static void setStatusClickListener(View statusView, UserFriendshipStatus userFriendshipStatus) {
        statusView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                friendshipStatusDialogBox(v.getContext(), userFriendshipStatus);
            }
        });
    }

    private static void addFriendshipTextView(
            View internalBadgeTextView,
            UserFriendshipStatus userFriendshipStatus,
            String text,
            String indicatorColorHex,
            String indicatorIconDrawable
    ) throws Exception {
        if (internalBadgeTextView == null) return;

        ViewParent parent = internalBadgeTextView.getParent();
        if (parent instanceof ViewGroup) {
            ViewGroup viewGroup = (ViewGroup) parent;

            TextView existingStatus = viewGroup.findViewWithTag(STATUS_TAG);
            if (existingStatus != null) {
                bindStatusTextView(existingStatus, userFriendshipStatus, text,
                        indicatorColorHex, indicatorIconDrawable);
                return;
            }

            TextView friendshipStatusTextView = createStatusTextView(
                    internalBadgeTextView.getContext(), userFriendshipStatus, text,
                    indicatorColorHex, indicatorIconDrawable);
            friendshipStatusTextView.setTag(STATUS_TAG);

            int targetIndex = viewGroup.indexOfChild(internalBadgeTextView);
            ViewGroup.MarginLayoutParams layoutParams = new ViewGroup.MarginLayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            layoutParams.setMargins(0, Dim.dp4, 0, Dim.dp6);
            viewGroup.addView(friendshipStatusTextView, targetIndex + 1, layoutParams);
        }
    }

    public static void addFriendshipIndicator(Object profileInfoObject, Object badgeObject){
        try {
            Entity entity = new Entity(badgeObject);
            TextView badgeView = (TextView) entity.getMethod("getView");
            if (badgeView == null) return;

            ViewParent parent = badgeView.getParent();
            if (parent instanceof ViewGroup) {
                View existingStatus = ((ViewGroup) parent).findViewWithTag(STATUS_TAG);
                // A reused profile may now be unknown, self, or disabled.
                if (existingStatus != null) existingStatus.setVisibility(View.GONE);
            }

            if(Pref.followBackIndicator() && SettingsStatus.followBackIndicator) {
                ProfileInfo profileInfo = new ProfileInfo(profileInfoObject);
                Boolean isSelfProfile = profileInfo.isSelfProfile();

                // If the logged in profile, then no need to display the badge.
                if (isSelfProfile) return;

                UserData viewingUserData = profileInfo.getUserData();
                UserFriendshipStatus userFriendshipStatus = viewingUserData.getUserFriendshipStatus();
                Map<String, Boolean> friendshipMap = userFriendshipStatus.getMappings();
                Boolean followed_by = friendshipMap.get("followed_by");
                if (followed_by == null) return;
                boolean following = Boolean.TRUE.equals(friendshipMap.get("following"));

                String indicatorText;
                String indicatorIconDrawable;
                String indicatorColorHex;
                boolean useStatusColor = Pref.followBackColorIndicator();
                if (followed_by && following) {
                    indicatorText = str("piko_fbi_following_each_other");
                    indicatorIconDrawable = "instagram_user_following_outline_24";
                    indicatorColorHex = useStatusColor ? "#3389DF" : null;
                } else if (followed_by) {
                    indicatorText = str("piko_fbi_follows_you");
                    indicatorIconDrawable = "instagram_user_follow_outline_24";
                    indicatorColorHex = useStatusColor ? "#3CC176" : null;
                } else {
                    indicatorText = str("piko_fbi_doesnt_follows_you");
                    indicatorIconDrawable = UI.DRAWABLE_USER_UNFOLLOW_ICON;
                    indicatorColorHex = useStatusColor ? "#EB4941" : null;
                }

                addFriendshipTextView(
                        badgeView,
                        userFriendshipStatus,
                        indicatorText,
                        indicatorColorHex,
                        indicatorIconDrawable
                );

            }
        } catch (Exception ex) {
            Logger.printException(() -> "Failed follow back indicator", ex);
        }
    }
}

