/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.misc;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import androidx.annotation.RequiresApi;

import app.morphe.extension.crimera.settings.SettingsRegistry;
import app.morphe.extension.newx.settings.NewXLogger;

import java.util.Map;
import java.util.WeakHashMap;

import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

public final class FullscreenVideoStatusBar {
    private static final String SETTING_ID = "newx.post_actions_media.hide_fullscreen_video_status_bar";
    private static final Cleanup NO_OP = new Cleanup(() -> {});
    private static final Function1<Object, Object> NO_OP_EFFECT = scope -> NO_OP;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<Window, Session> SESSIONS = new WeakHashMap<>();

    private FullscreenVideoStatusBar() {}

    public static Function1<Object, Object> effect(Window window) {
        if (window == null || !SettingsRegistry.getBooleanOrDefault(SETTING_ID, false)) return NO_OP_EFFECT;
        Session prepared = prepareSession(window);
        return prepared == null ? NO_OP_EFFECT : prepared.effect;
    }

    private static Session prepareSession(Window window) {
        Session existing = SESSIONS.get(window);
        if (existing != null) return existing;
        Session session = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? StatusBarSession.create(window) : legacySession(window);
        if (session == null) return null;
        session.effect = scope -> acquireSession(window, session);
        SESSIONS.put(window, session);
        // A skipped or abandoned composition never acquires the prepared session.
        MAIN.post(() -> {
            if (session.owners == 0) SESSIONS.remove(window, session);
        });
        return session;
    }

    private static Cleanup acquireSession(Window window, Session prepared) {
        Session session = SESSIONS.computeIfAbsent(window, unused -> prepared);
        if (session.owners++ == 0) session.start();
        return new Cleanup(() -> {
            if (--session.owners != 0) return;
            if (SESSIONS.remove(window, session)) session.dispose();
        });
    }

    public static void controlsChanged(Window window, boolean hidden) {
        Session session = SESSIONS.get(window);
        if (session != null) session.setControlsHidden(hidden);
    }

    public static boolean dismissOnBack(Window window, Function0<?> controlsState, Object hiddenState) {
        return SESSIONS.containsKey(window) && controlsState.invoke() == hiddenState;
    }

    private abstract static class Session {
        Function1<Object, Object> effect;
        int owners;
        boolean controlsHidden;

        final void setControlsHidden(boolean hidden) {
            if (controlsHidden == hidden) return;
            controlsHidden = hidden;
            if (owners > 0) updateBars();
        }

        void start() {
            if (controlsHidden) updateBars();
        }

        abstract void updateBars();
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
        int sticky = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        int stableLayout = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
        int visibility = decor.getSystemUiVisibility();
        // The legacy fullscreen flag can resize a window unless it already uses a stable fullscreen layout.
        if ((window.getAttributes().flags & WindowManager.LayoutParams.FLAG_FULLSCREEN) != 0
                || (visibility & fullscreen) != 0 || (visibility & stableLayout) != stableLayout) return null;
        return new Session() {
            private boolean hiddenByPatch;
            private boolean addedStickyFlag;

            @Override
            public void updateBars() {
                if (controlsHidden != hiddenByPatch) setFullscreenFlag(controlsHidden);
            }

            private void setFullscreenFlag(boolean hidden) {
                int flags = decor.getSystemUiVisibility();
                if (hidden && (flags & stableLayout) != stableLayout) return;
                if (hidden) {
                    addedStickyFlag = (flags & sticky) == 0;
                    decor.setSystemUiVisibility(flags | fullscreen | sticky);
                } else {
                    int changedFlags = fullscreen | (addedStickyFlag ? sticky : 0);
                    decor.setSystemUiVisibility(flags & ~changedFlags);
                    addedStickyFlag = false;
                }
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
        private static final int TRANSIENT_BARS = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE;
        private static final long ROTATION_SETTLE_MS = 250;

        private final View content;
        private final WindowInsetsController controller;
        private final int managedBars;
        private final Runnable applyBars = this::applyBars;
        private final Runnable rotationFollowUp = this::applyBars;
        private final View.OnLayoutChangeListener rotationListener = (view, l, t, r, b, oldL, oldT, oldR, oldB) ->
                onLayoutChanged();
        private int orientation;
        private boolean hiddenByPatch;
        private Integer previousBarsBehavior;

        private StatusBarSession(View content, WindowInsetsController controller, int managedBars) {
            this.content = content;
            this.controller = controller;
            this.managedBars = managedBars;
            orientation = content.getResources().getConfiguration().orientation;
        }

        static Session create(Window window) {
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
            return new StatusBarSession(content, controller, managedBars);
        }

        @Override
        public void start() {
            content.addOnLayoutChangeListener(rotationListener);
            super.start();
        }

        @Override
        public void updateBars() {
            trace(controlsHidden ? "controls hidden" : "controls visible", content, content.getRootWindowInsets());
            content.removeCallbacks(applyBars);
            content.post(applyBars);
        }

        private void applyBars() {
            if (owners == 0) return;
            if (controlsHidden) {
                int behavior = controller.getSystemBarsBehavior();
                if (behavior != TRANSIENT_BARS) {
                    previousBarsBehavior = behavior;
                    controller.setSystemBarsBehavior(TRANSIENT_BARS);
                }
                controller.hide(managedBars);
                hiddenByPatch = true;
            } else {
                WindowInsets current = content.getRootWindowInsets();
                if (hiddenByPatch || (current != null && !current.isVisible(managedBars))) {
                    controller.show(managedBars);
                    hiddenByPatch = false;
                }
                restoreBarsBehavior();
            }
        }

        private void restoreBarsBehavior() {
            if (previousBarsBehavior == null) return;
            if (controller.getSystemBarsBehavior() == TRANSIENT_BARS) {
                controller.setSystemBarsBehavior(previousBarsBehavior);
            }
            previousBarsBehavior = null;
        }

        private void onLayoutChanged() {
            int current = content.getResources().getConfiguration().orientation;
            if (orientation == current) return;
            orientation = current;
            trace("rotation", content, content.getRootWindowInsets());
            content.removeCallbacks(rotationFollowUp);
            content.postOnAnimation(rotationFollowUp);
            // Check once more after the player's own rotation updates settle.
            content.postOnAnimationDelayed(rotationFollowUp, ROTATION_SETTLE_MS);
        }

        @Override
        public void dispose() {
            trace("exit", content, content.getRootWindowInsets());
            content.removeOnLayoutChangeListener(rotationListener);
            content.removeCallbacks(applyBars);
            content.removeCallbacks(rotationFollowUp);
            if (hiddenByPatch) controller.show(managedBars);
            restoreBarsBehavior();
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
