/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.instagram.patches.actionbar;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.instagram.patches.dm.JumpToOldestMessage;
import app.morphe.extension.instagram.patches.navigation.NavigationBarPatch;
import app.morphe.extension.instagram.patches.navigation.SavedShortcut;
import app.morphe.extension.crimera.sheet.SheetUtils;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.settings.SettingsEntryPoints;
import app.morphe.extension.instagram.ui.InstagramUi;
import app.morphe.extension.instagram.patches.userprofile.ProfileMoreOption;
import app.morphe.extension.instagram.entity.UserData;
import app.morphe.extension.instagram.constants.Constants;

import app.morphe.extension.crimera.PikoUtils;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;

import com.instagram.common.session.UserSession;

public class ActionBarPatch {
    private enum HeaderButton { GHOST_MODE, SETTINGS, SAVED }

    private static final List<HeaderButton> HOME_ORDER =
            List.of(HeaderButton.GHOST_MODE, HeaderButton.SETTINGS, HeaderButton.SAVED);
    private static final List<HeaderButton> INBOX_ORDER =
            List.of(HeaderButton.SETTINGS, HeaderButton.GHOST_MODE, HeaderButton.SAVED);
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final Object FEED_SWITCHER_BUTTONS = new Object();
    private static final Set<ImageView> GHOST_MODE_ICONS =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static final View.AccessibilityDelegate GHOST_MODE_SWITCH = new View.AccessibilityDelegate() {
        @Override
        public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(host, info);
            info.setClassName(Switch.class.getName());
            info.setCheckable(true);
            info.setChecked(Pref.getTurnOnAllGhostModes());
        }

        @Override
        public void onInitializeAccessibilityEvent(View host, AccessibilityEvent event) {
            super.onInitializeAccessibilityEvent(host, event);
            event.setClassName(Switch.class.getName());
            event.setChecked(Pref.getTurnOnAllGhostModes());
        }
    };
    private static final SharedPreferences.OnSharedPreferenceChangeListener GHOST_MODE_LISTENER =
            (sharedPreferences, key) -> {
                if (!Settings.TURN_ON_ALL_GHOST_MODES.key.equals(key)) {
                    return;
                }
                try {
                    updateGhostModeIcons(Pref.getTurnOnAllGhostModes());
                } catch (RuntimeException exception) {
                    Logger.printException(
                            () -> "Failed reading ghost mode preference: ",
                            exception
                    );
                }
            };
    private static boolean ghostModeListenerRegistered;

    private static void runOnMainThread(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run();
        } else {
            MAIN_HANDLER.post(action);
        }
    }

    private static synchronized void registerGhostModeListener() {
        if (ghostModeListenerRegistered) {
            return;
        }
        try {
            ghostModeListenerRegistered =
                    SharedPref.registerOnSharedPreferenceChangeListener(GHOST_MODE_LISTENER);
        } catch (RuntimeException exception) {
            Logger.printException(
                    () -> "Failed registering ghost mode preference listener: ",
                    exception
            );
        }
    }

    private static void updateGhostModeIcons(boolean enabled) {
        runOnMainThread(() -> {
            List<ImageView> currentIcons;
            synchronized (GHOST_MODE_ICONS) {
                currentIcons = new ArrayList<>(GHOST_MODE_ICONS);
            }

            String icon = enabled ? InstagramUi.DRAWABLE_EYE_STROKE_ICON : InstagramUi.DRAWABLE_EYE_ICON;
            for (ImageView imageView : currentIcons) {
                try {
                    InstagramUi.setThemedIcon(imageView, icon);
                    imageView.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
                } catch (RuntimeException exception) {
                    Logger.printException(
                            () -> "Failed updating ghost mode icon: ",
                            exception
                    );
                }
            }
        });
    }

    private static ImageView ghostModeToggle(ViewGroup viewGroup) {
        if (SettingsStatus.hasGhostModeFeatures()) {
            boolean ghostModeToggle = Pref.getTurnOnAllGhostModes();

            String iconStr = ghostModeToggle ? InstagramUi.DRAWABLE_EYE_STROKE_ICON:InstagramUi.DRAWABLE_EYE_ICON;
            ImageView imageView = InstagramUi.addImageViewToViewGroup(viewGroup, iconStr, null);
            if (imageView == null) {
                return null;
            }
            imageView.setContentDescription(str("piko_turn_on_all_ghost_modes"));
            imageView.setAccessibilityDelegate(GHOST_MODE_SWITCH);
            synchronized (GHOST_MODE_ICONS) {
                GHOST_MODE_ICONS.add(imageView);
            }
            registerGhostModeListener();
            imageView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        boolean ghostModeToggle= !Pref.getTurnOnAllGhostModes();
                        if (!Pref.setTurnOnAllGhostModes(ghostModeToggle)) {
                            throw new IllegalStateException("Failed saving ghost mode preference");
                        }
                        if (!ghostModeListenerRegistered) {
                            updateGhostModeIcons(ghostModeToggle);
                        }

                        Utils.showToastShort(str(ghostModeToggle ? "piko_ghost_modes_on" : "piko_ghost_modes_default"));
                    } catch (Exception ex) {
                        Logger.printException(() -> "ghost icon click failed: ", ex);
                    }
                }
            });
            return imageView;
        }
        return null;
    }

    public static void mainFeedActionBarButton(ViewGroup viewGroup) {
        try {
            if (viewGroup == null) {
                return;
            }

            updateHomeButtons(viewGroup, Pref.mainFeedActionBarButtons());
            HomeActionBarLayout.observe(
                    viewGroup,
                    NavigationBarPatch::effectiveNotificationsVisibility
            );

        } catch (Exception e) {
            Logger.printException(() -> "mainFeedActionBarButton failure", e);
            PikoUtils.logger(e);
        }
    }

    private static void updateHomeButtons(ViewGroup host, Set<String> buttons) {
        Activity activity = buttons.contains(Constants.AB_SAVED_ICON)
                ? SheetUtils.findActivity(host.getContext()) : null;
        updateButtons(host, buttons, activity, HOME_ORDER);
    }

    public static void inboxActionBarButton(Activity activity, ViewGroup viewGroup) {
        try {
            if (viewGroup == null) return;
            updateButtons(viewGroup, Pref.inboxActionBarButtons(), activity, INBOX_ORDER);
        } catch (Exception e) {
            Logger.printException(() -> "inboxActionBarButton:", e);
        }
    }

    private static void updateButtons(ViewGroup host, Set<String> buttons, Activity activity,
                                      List<HeaderButton> order) {
        EnumSet<HeaderButton> selected = EnumSet.noneOf(HeaderButton.class);
        if (buttons.contains(Constants.AB_GHOST_MODE_ICON) && SettingsStatus.hasGhostModeFeatures()) {
            selected.add(HeaderButton.GHOST_MODE);
        }
        if (buttons.contains(Constants.AB_SETTINGS_ICON)) selected.add(HeaderButton.SETTINGS);
        if (buttons.contains(Constants.AB_SAVED_ICON) && SavedShortcut.canOpen(activity)) {
            selected.add(HeaderButton.SAVED);
        }

        EnumMap<HeaderButton, View> existing = new EnumMap<>(HeaderButton.class);
        for (int i = host.getChildCount() - 1; i >= 0; i--) {
            View child = host.getChildAt(i);
            if (!(child.getTag() instanceof HeaderButton button)) continue;
            if (selected.contains(button)) {
                existing.put(button, child);
            } else {
                host.removeViewAt(i);
            }
        }

        // Keep notifications or compose last. The feed switcher has no trailing action.
        int nativeCount = host.getChildCount() - existing.size();
        int index = Math.max(0, nativeCount - 1);
        for (HeaderButton button : order) {
            if (!selected.contains(button)) continue;
            View icon = existing.get(button);
            if (icon == null) {
                icon = switch (button) {
                    case GHOST_MODE -> ghostModeToggle(host);
                    case SETTINGS -> SettingsEntryPoints.addSettingsGear(host);
                    case SAVED -> addSavedButton(host);
                };
                if (icon == null) continue;
                icon.setTag(button);
            }
            if (button == HeaderButton.SAVED) {
                icon.setOnClickListener(v -> SavedShortcut.open(activity));
            }
            if (host.getChildAt(index) != icon) {
                host.removeView(icon);
                host.addView(icon, index);
            }
            index++;
        }
    }

    private static ImageView addSavedButton(ViewGroup host) {
        ImageView imageView = InstagramUi.addImageViewToViewGroup(
                host, InstagramUi.DRAWABLE_SAVED_ICON, null);
        if (imageView != null) imageView.setContentDescription(str("piko_navigation_saved_shortcut_label"));
        return imageView;
    }

    public static void feedSwitcherActionBarButtons(View tabs, int rightButtonsId) {
        if (!(tabs.getParent() instanceof ViewGroup)) return;
        ViewGroup title = (ViewGroup) tabs.getParent();
        if (!(title.getParent() instanceof ViewGroup)) return;
        ViewGroup bar = (ViewGroup) title.getParent();
        View previous = bar.findViewWithTag(FEED_SWITCHER_BUTTONS);
        if (previous != null) ((ViewGroup) previous.getParent()).removeView(previous);

        Set<String> buttons = Pref.mainFeedActionBarButtons();
        if (!Pref.hasCustomActionBarButtons(buttons)) return;

        LinearLayout actions = new LinearLayout(bar.getContext());
        updateHomeButtons(actions, buttons);
        if (actions.getChildCount() == 0) return;
        actions.setTag(FEED_SWITCHER_BUTTONS);

        View right = bar.findViewById(rightButtonsId);
        if (right instanceof ViewGroup && right.getVisibility() == View.VISIBLE
                && right.getParent() instanceof View && ((View) right.getParent()).getVisibility() == View.VISIBLE) {
            ((ViewGroup) right).addView(actions, 0);
        } else {
            // Instagram's inline header keeps one fixed child between the title and the right actions.
            int index = Math.min(bar.indexOfChild(title) + 2, bar.getChildCount());
            bar.addView(actions, index);
        }
    }

    public static String filterHomeAction(String action) {
        if ("share".equals(action) && Pref.getHideHomeCreateButton()) return null;
        if ("news".equals(action) && Pref.getHideHomeNotificationsButton()) return null;
        return action;
    }

    public static void hideProfileCreateButton(View view, int drawableId) {
        if (drawableId != 0 && !Pref.userProfileActionBarButtons().contains(Constants.AB_CREATE)
                && drawableId == ResourceUtils.getIdentifier(ResourceType.DRAWABLE, "instagram_add_outline_24")) {
            view.setVisibility(View.GONE);
        }
    }

    public static void userProfileActionBarButton(Activity activity, ViewGroup viewGroup, UserSession userSession, Object userObject){
        try {
            if (activity == null || viewGroup == null) {
                return;
            }

            Set<String> pref = Pref.userProfileActionBarButtons();

            UserData userData = new UserData(userObject);
            Boolean isSelfProfile = userData.getUserId().equals(userSession.getUserId());

            if(pref.contains(Constants.AB_SETTINGS_ICON) && isSelfProfile) {
                SettingsEntryPoints.addSettingsGear(viewGroup);
            }

            if(pref.contains(Constants.AB_GHOST_MODE_ICON) && isSelfProfile) {
                ghostModeToggle(viewGroup);
            }

            if(pref.contains(Constants.AB_PROFILE_INFO_ICON)) {
                InstagramUi.addImageViewToViewGroup(viewGroup, InstagramUi.DRAWABLE_INFO_ICON, () ->
                        ProfileMoreOption.moreOptionsDailogueBox(activity, userData, () -> userData.refreshProfilePictureUrl(userSession)));
            }


        } catch (Exception e) {
            Logger.printException(() -> "userProfileActionBarButton: ", e);
            PikoUtils.logger(e);
        }
    }

    public static void chatActionBarButton(ViewGroup viewGroup, View threadRoot, Object thread) {
        try {
            if (viewGroup == null) {
                return;
            }

            Set<String> pref = Pref.chatActionBarButtons();

            if(pref.contains(Constants.AB_SETTINGS_ICON)) {
                SettingsEntryPoints.addSettingsGear(viewGroup);
            }

            if(pref.contains(Constants.AB_GHOST_MODE_ICON)) {
                ghostModeToggle(viewGroup);
            }

            if(pref.contains(Constants.AB_JUMP_OLDEST_ICON)) {
                JumpToOldestMessage.addButton(viewGroup, threadRoot, thread);
            }

        } catch (Exception e) {
            Logger.printException(() -> "chatActionBarButton:", e);
        }
    }

}
