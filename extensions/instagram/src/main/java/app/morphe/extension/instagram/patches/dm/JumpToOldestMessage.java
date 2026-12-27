/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.dm;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.util.ArrayList;

import app.morphe.extension.instagram.ui.InstagramUi;
import app.morphe.extension.instagram.utils.IgStr;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceType;
import app.morphe.extension.shared.ResourceUtils;

/** Scrolls the open chat to its oldest message; Instagram loads older pages whenever the list reaches the top. */
public final class JumpToOldestMessage implements Choreographer.FrameCallback, View.OnAttachStateChangeListener {
    private static final long NANOS_PER_SCREEN = 100_000_000L;
    private static final long TOP_POLL_MS = 250;
    private static final long TOP_IDLE_LIMIT_MS = 30000;

    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static JumpToOldestMessage active;

    private final Choreographer choreographer = Choreographer.getInstance();
    private final View list;
    private final Object composeRows;
    private final Object thread;
    private final InputGuard inputGuard;
    private long lastFrameNanos;
    private long waitingSince;
    private boolean confirmingEnd;

    private JumpToOldestMessage(View list, Object composeRows, Object thread, InputGuard inputGuard) {
        this.list = list;
        this.composeRows = composeRows;
        this.thread = thread;
        this.inputGuard = inputGuard;
    }

    public static void addButton(ViewGroup header, View threadRoot, Object thread) {
        ImageView arrow = InstagramUi.addImageViewToViewGroup(header, "instagram_chevron_up_outline_24", null);
        if (arrow == null) return;
        arrow.setContentDescription(IgStr.str("piko_action_bar_button_jump_oldest_icon"));
        arrow.setOnClickListener(v -> {
            if (active != null) {
                active.stop();
                return;
            }
            View back = header.findViewById(ResourceUtils.getIdentifier(ResourceType.ID, "header_left_button"));
            start(threadRoot, thread, arrow, back);
        });
    }

    private static void start(View threadRoot, Object thread, View arrow, View back) {
        try {
            View list = threadRoot.findViewById(ResourceUtils.getIdentifier(ResourceType.ID, "message_list"));
            Object composeRows = null;
            // Compose chats keep the old RecyclerView in the hierarchy with visibility GONE.
            if (list == null || !list.isShown()) {
                list = threadRoot.findViewById(ResourceUtils.getIdentifier(ResourceType.ID, "direct_thread_lazy_column_host"));
                if (list == null || !list.isShown()) return;
                composeRows = list.getTag(ResourceUtils.getIdentifier(ResourceType.ID, "direct_thread_row_anchor_lookup"));
                if (composeRows == null) return;
            }
            View host = threadRoot.getRootView().findViewById(android.R.id.content);
            if (!list.isAttachedToWindow() || !(host instanceof FrameLayout)) return;

            InputGuard guard = new InputGuard(threadRoot, arrow, back);
            active = new JumpToOldestMessage(list, composeRows, thread, guard);
            list.addOnAttachStateChangeListener(active);
            guard.install((FrameLayout) host);
            if (active != null) active.choreographer.postFrameCallback(active);
        } catch (Throwable t) {
            if (active != null) active.stop();
            Logger.printException(() -> "JumpToOldestMessage.start failed", t);
        }
    }

    private void stop() {
        finishScroll();
        inputGuard.removeFromParent();
    }

    private void finishScroll() {
        active = null;
        list.removeOnAttachStateChangeListener(this);
        choreographer.removeFrameCallback(this);
        inputGuard.releaseControls();
    }

    @Override public void onViewAttachedToWindow(View view) { }

    @Override public void onViewDetachedFromWindow(View view) {
        if (active != this) return;
        finishScroll();
        inputGuard.setVisibility(View.GONE);
        // The window may still be iterating the host's children during this callback.
        HANDLER.post(inputGuard::removeFromParent);
    }

    private static final class InputGuard extends View {
        private final View chat, arrow, back;
        private final Rect bounds = new Rect();
        private final int[] position = new int[2];
        private final ArrayList<Runnable> restoreControls = new ArrayList<>();

        InputGuard(View chat, View arrow, View back) {
            super(chat.getContext());
            this.chat = chat;
            this.arrow = arrow;
            this.back = back;
        }

        void install(FrameLayout host) {
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            float top = 0;
            for (int i = 0; i < host.getChildCount(); i++) top = Math.max(top, host.getChildAt(i).getZ());
            setZ(top + 1);
            host.addView(this, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            layout(0, 0, host.getWidth(), host.getHeight());
            restrictControls(chat);
            CharSequence label = arrow.getContentDescription();
            restoreControls.add(() -> arrow.setContentDescription(label));
            arrow.setContentDescription(IgStr.str("piko_cancel"));
            setFocusableInTouchMode(true);
            requestFocus();
            InputMethodManager ime = getContext().getSystemService(InputMethodManager.class);
            if (ime != null) ime.hideSoftInputFromWindow(chat.getWindowToken(), 0);
        }

        // Keep the two native buttons reachable by keyboard and accessibility. Disable each
        // other branch as a group so newly loaded message rows inherit the same restriction.
        private void restrictControls(View view) {
            if (view == back || view == arrow || view == this) return;
            boolean hasControl = containsControl(view, arrow) || containsControl(view, back);
            int importance = view.getImportantForAccessibility();
            int focusable = view.getFocusable();
            boolean touchFocusable = view.isFocusableInTouchMode();
            restoreControls.add(() -> {
                view.setImportantForAccessibility(importance);
                view.setFocusableInTouchMode(touchFocusable);
                view.setFocusable(focusable);
            });
            view.setImportantForAccessibility(hasControl ? IMPORTANT_FOR_ACCESSIBILITY_NO : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            view.setFocusable(NOT_FOCUSABLE);
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                if (hasControl) {
                    for (int i = 0; i < group.getChildCount(); i++) restrictControls(group.getChildAt(i));
                } else {
                    int descendants = group.getDescendantFocusability();
                    restoreControls.add(() -> group.setDescendantFocusability(descendants));
                    group.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                }
            }
        }

        private static boolean containsControl(View ancestor, View control) {
            for (ViewParent p = control == null ? null : control.getParent(); p != null; p = p.getParent()) {
                if (p == ancestor) return true;
            }
            return false;
        }

        private boolean hit(View view, MotionEvent event) {
            if (view == null || !view.isShown() || !view.getLocalVisibleRect(bounds)) return false;
            view.getLocationOnScreen(position);
            float x = event.getRawX() - position[0];
            float y = event.getRawY() - position[1];
            return x >= bounds.left && x < bounds.right && y >= bounds.top && y < bounds.bottom;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                if (!hit(chat, event) || hit(arrow, event) || hit(back, event)) return false;
                getParent().requestDisallowInterceptTouchEvent(true);
            }
            return true;
        }

        @Override
        public boolean onGenericMotionEvent(MotionEvent event) {
            return event.getActionMasked() == MotionEvent.ACTION_SCROLL && hit(chat, event);
        }

        void removeFromParent() {
            if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
        }

        void releaseControls() {
            for (Runnable restore : restoreControls) restore.run();
            restoreControls.clear();
        }
    }

    // The patch supplies Instagram's history checks and the current LazyListState from the row lookup.
    private static boolean historyComplete(Object thread) {
        return false;
    }

    private static float scrollCompose(Object rowLookup, float distance) {
        return Float.NaN;
    }

    // Zero means the current top. A missing layout or Compose state cannot establish that yet.
    private float scrollUp(long elapsedNanos) {
        int height = list.getHeight();
        if (height == 0 || list.isLayoutRequested()) return Float.NaN;

        // A slow frame must not turn into a full-screen jump to catch up.
        float fraction = Math.min(0.25f, (float) elapsedNanos / NANOS_PER_SCREEN);
        int step = Math.max(1, Math.round(height * fraction));
        if (composeRows != null) {
            // The Compose list is reversed: positive deltas move toward older messages.
            return scrollCompose(composeRows, step);
        }
        if (!list.canScrollVertically(-1)) return 0;
        list.scrollBy(0, -step);
        return step;
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        if (active != this) return;
        try {
            if (!list.isAttachedToWindow() || !list.isShown()) {
                stop();
                return;
            }
            long previousFrame = lastFrameNanos;
            lastFrameNanos = frameTimeNanos;
            if (previousFrame == 0) {
                choreographer.postFrameCallback(this);
                return;
            }

            float distance = scrollUp(frameTimeNanos - previousFrame);
            if (distance > 0) {
                waitingSince = 0;
                confirmingEnd = false;
                choreographer.postFrameCallback(this);
                return;
            }

            // A load can finish before the new rows reach the screen. Check the top again on the next poll.
            boolean atEnd = distance == 0 && historyComplete(thread);
            long now = SystemClock.uptimeMillis();
            if (waitingSince == 0) waitingSince = now;
            if ((atEnd && confirmingEnd) || now - waitingSince >= TOP_IDLE_LIMIT_MS) {
                stop();
                return;
            }
            confirmingEnd = atEnd;
            if (Float.isNaN(distance)) {
                choreographer.postFrameCallback(this);
            } else {
                // Exclude the time spent waiting for another page from the next scroll step.
                lastFrameNanos = 0;
                choreographer.postFrameCallbackDelayed(this, TOP_POLL_MS);
            }
        } catch (Throwable t) {
            stop();
            Logger.printException(() -> "JumpToOldestMessage.doFrame failed", t);
        }
    }
}
