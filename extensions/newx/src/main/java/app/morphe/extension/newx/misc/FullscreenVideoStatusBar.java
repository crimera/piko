/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import android.graphics.Insets;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimation;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import androidx.annotation.RequiresApi;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

public final class FullscreenVideoStatusBar {
    private static final String SETTING_ID = "newx.post_actions_media.hide_fullscreen_video_status_bar";
    private static final Cleanup NO_OP = new Cleanup(() -> {});
    private static final Map<Window, Session> SESSIONS = new WeakHashMap<>();

    private FullscreenVideoStatusBar() {}

    public static Function1<Object, Object> effect(Window window, boolean video) {
        return scope -> {
            if (!video || window == null || !SettingsRegistry.getBooleanOrDefault(SETTING_ID, false)) {
                return NO_OP;
            }
            Session session = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? StatusBarSession.start(window) : legacySession(window);
            if (session == null) return NO_OP;
            Session previous = SESSIONS.put(window, session);
            if (previous != null) previous.active = false;
            return new Cleanup(() -> {
                session.active = false;
                if (SESSIONS.remove(window, session)) session.dispose();
            });
        };
    }

    public static void controlsChanged(Window window, boolean hidden) {
        Session session = SESSIONS.get(window);
        if (session != null) session.setControlsHidden(hidden);
    }

    public static boolean dismissOnBack(Window window, Function0<?> controlsState, Object hiddenState) {
        return SESSIONS.containsKey(window) && controlsState.invoke() == hiddenState;
    }

    private abstract static class Session {
        boolean active = true;

        abstract void setControlsHidden(boolean hidden);
        abstract void dispose();
    }

    /** Implements the host Compose disposal interface after patching. */
    private static final class Cleanup {
        private final Runnable action;

        private Cleanup(Runnable action) {
            this.action = action;
        }

        public void dispose() {
            action.run();
        }
    }

    @SuppressWarnings("deprecation")
    private static Session legacySession(Window window) {
        View decor = window.getDecorView();
        int fullscreen = View.SYSTEM_UI_FLAG_FULLSCREEN;
        int stableLayout = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
        int visibility = decor.getSystemUiVisibility();
        // The legacy fullscreen flag can resize a window unless it already uses a stable fullscreen layout.
        if ((window.getAttributes().flags & WindowManager.LayoutParams.FLAG_FULLSCREEN) != 0
                || (visibility & fullscreen) != 0 || (visibility & stableLayout) != stableLayout) return null;
        return new Session() {
            private boolean hiddenByPatch;

            @Override
            public void setControlsHidden(boolean hidden) {
                if (hidden != hiddenByPatch) setFullscreenFlag(hidden);
            }

            private void setFullscreenFlag(boolean hidden) {
                int flags = decor.getSystemUiVisibility();
                if (hidden && (flags & stableLayout) != stableLayout) return;
                decor.setSystemUiVisibility(hidden ? flags | fullscreen : flags & ~fullscreen);
                hiddenByPatch = hidden;
            }

            @Override
            public void dispose() {
                if (hiddenByPatch) setFullscreenFlag(false);
            }
        };
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private static final class StatusBarSession extends Session {
        private static final int STATUS_BARS = WindowInsets.Type.statusBars();
        private static final int NAVIGATION_BARS = WindowInsets.Type.navigationBars();

        private final View content;
        private final WindowInsetsController controller;
        private final int managedBars;
        private int orientation;
        private boolean reconcilingRotation;
        private int visibleBars;
        private boolean controlsHidden;
        private boolean hiddenByPatch;

        private StatusBarSession(View content, WindowInsetsController controller, int managedBars) {
            this.content = content;
            this.controller = controller;
            this.managedBars = managedBars;
            visibleBars = managedBars;
            orientation = content.getResources().getConfiguration().orientation;
        }

        static Session start(Window window) {
            View content = window.findViewById(android.R.id.content);
            WindowInsetsController controller = window.getInsetsController();
            if (content == null || controller == null) return null;

            WindowInsets before = content.getRootWindowInsets();
            trace("enter", content, before);
            // A window that already hides its status bar keeps ownership of it.
            if (before == null || !before.isVisible(STATUS_BARS)) return null;

            // The gesture handle has a bottom navigation inset but no tappable bottom inset.
            // HyperOS can report navigation as visible even when the handle has no inset.
            boolean gestureIndicatorVisible = before.isVisible(NAVIGATION_BARS)
                    && before.getInsetsIgnoringVisibility(NAVIGATION_BARS).bottom > 0
                    && before.getInsetsIgnoringVisibility(WindowInsets.Type.tappableElement()).bottom == 0;
            int managedBars = gestureIndicatorVisible ? STATUS_BARS | NAVIGATION_BARS : STATUS_BARS;
            StatusBarSession session = new StatusBarSession(content, controller, managedBars);
            content.setOnApplyWindowInsetsListener(session::onApplyInsets);
            content.setWindowInsetsAnimationCallback(new WindowInsetsAnimation.Callback(
                    WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                @Override
                public WindowInsets onProgress(WindowInsets insets, List<WindowInsetsAnimation> running) {
                    return session.stableInsets(insets);
                }
            });
            content.requestApplyInsets();
            return session;
        }

        @Override
        public void setControlsHidden(boolean hidden) {
            if (controlsHidden == hidden) return;
            controlsHidden = hidden;
            trace(hidden ? "controls hidden" : "controls visible", content, content.getRootWindowInsets());
            content.post(this::applyBars);
        }

        private void applyBars() {
            if (!active) return;
            if (controlsHidden) {
                controller.hide(managedBars);
                hiddenByPatch = true;
            } else if (hiddenByPatch || visibleBars != managedBars) {
                controller.show(managedBars);
                hiddenByPatch = false;
            }
        }

        private WindowInsets onApplyInsets(View view, WindowInsets insets) {
            int currentOrientation = view.getResources().getConfiguration().orientation;
            int currentVisibleBars = insets.isVisible(STATUS_BARS) ? STATUS_BARS : 0;
            if ((managedBars & NAVIGATION_BARS) != 0 && insets.isVisible(NAVIGATION_BARS)) {
                currentVisibleBars |= NAVIGATION_BARS;
            }
            if (orientation != currentOrientation || visibleBars != currentVisibleBars) {
                trace("insets", view, insets);
                visibleBars = currentVisibleBars;
            }
            if (orientation != currentOrientation) {
                orientation = currentOrientation;
                reconcilingRotation = true;
            }
            if (reconcilingRotation && currentVisibleBars != (controlsHidden ? 0 : managedBars)) {
                reconcilingRotation = false;
                // The native player can change the bar visibility during rotation.
                view.post(this::applyBars);
            }
            return view.onApplyWindowInsets(stableInsets(insets));
        }

        private WindowInsets stableInsets(WindowInsets insets) {
            if (!active) return insets;
            Insets status = insets.getInsets(STATUS_BARS);
            Insets navigation = insets.getInsets(NAVIGATION_BARS);
            Insets stableStatus = insets.getInsetsIgnoringVisibility(STATUS_BARS);
            Insets stableNavigation = (managedBars & NAVIGATION_BARS) != 0
                    ? insets.getInsetsIgnoringVisibility(NAVIGATION_BARS) : navigation;
            if (status.equals(stableStatus) && navigation.equals(stableNavigation)) return insets;
            WindowInsets.Builder builder = new WindowInsets.Builder(insets).setInsets(STATUS_BARS, stableStatus);
            if (!navigation.equals(stableNavigation)) builder.setInsets(NAVIGATION_BARS, stableNavigation);
            return builder.build();
        }

        @Override
        public void dispose() {
            trace("exit", content, content.getRootWindowInsets());
            if (hiddenByPatch) controller.show(managedBars);
            content.setOnApplyWindowInsetsListener(null);
            content.setWindowInsetsAnimationCallback(null);
            content.requestApplyInsets();
        }

        private static void trace(String event, View view, WindowInsets insets) {
            if (insets == null) return;
            NewXLogger.printInfo(() -> "Fullscreen video bars " + event
                    + " orientation=" + view.getResources().getConfiguration().orientation
                    + " statusVisible=" + insets.isVisible(STATUS_BARS)
                    + " statusInsets=" + insets.getInsets(STATUS_BARS)
                    + " statusStableInsets=" + insets.getInsetsIgnoringVisibility(STATUS_BARS)
                    + " navigationVisible=" + insets.isVisible(NAVIGATION_BARS)
                    + " navigationStableInsets=" + insets.getInsetsIgnoringVisibility(NAVIGATION_BARS));
        }
    }
}
