/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.followList;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.instagram.common.session.UserSession;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import app.morphe.extension.instagram.entity.Entity;
import app.morphe.extension.instagram.entity.UserData;
import app.morphe.extension.instagram.entity.UserFriendshipStatus;
import app.morphe.extension.instagram.patches.followList.FollowDiffEngine.ListType;
import app.morphe.extension.instagram.patches.followList.FollowDiffEngine.SnapshotDiff;
import app.morphe.extension.instagram.patches.followList.FollowDiffEngine.UserEntry;
import app.morphe.extension.instagram.patches.followList.FollowDiffStorage.HistoryEvent;
import app.morphe.extension.instagram.patches.followList.FollowDiffStorage.StoredSnapshot;
import app.morphe.extension.instagram.ui.InstagramUi;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceUtils;

import static app.morphe.extension.instagram.utils.IgStr.str;

/**
 * Passive row-capture hook, controlled native auto-scan, automatic snapshot + persistent history,
 * and native Instagram-styled action icon + bottom sheet UI for the logged-in user's own
 * Followers and Following tabs. Field names are resolved at patch time via changeString.
 */
public final class FollowDiffHook {

    private static final String LOG_TAG = "FollowDiff";
    private static final String TRIGGER_TAG = "piko_follow_diff_trigger";
    private static final int MAX_ANCESTOR_DEPTH = 6;

    // Balanced auto-scroll timings: tolerant of slow Instagram API pagination responses.
    private static final long AUTO_SCAN_STEP_MS = 750L;
    private static final int STAGNANT_TICKS_TO_FINISH = 10; // ~7.5s patience after reaching bottom
    private static final int MAX_LOADING_WAIT_TICKS = 28;   // ~21s hard cap if spinner never clears
    private static final long PASSIVE_AUTO_SAVE_DEBOUNCE_MS = 3500L;

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    /**
     * Per-list-container passive capture session. Using WeakHashMap ensures each newly created
     * tab list starts with a clean in-memory capture map and leaks no Views.
     */
    private static final Map<View, SessionState> ACTIVE_SESSIONS = new WeakHashMap<>();

    /** Latest active self-profile session shown on screen, used by the top-right action icon. */
    private static WeakReference<SessionState> currentVisibleSession = new WeakReference<>(null);

    private static final class SessionState {
        final String accountId;
        final ListType listType;
        final Map<String, UserEntry> captured = new LinkedHashMap<>();
        final WeakReference<View> listViewRef;
        WeakReference<ImageView> triggerRef = new WeakReference<>(null);

        boolean autoScanning = false;
        boolean scanCompleted = false;
        boolean detachListenerRegistered = false;
        int lastCapturedCount = 0;
        int stagnantTicks = 0;
        Runnable autoScanRunnable;
        Runnable passiveSaveRunnable;

        SessionState(String accountId, ListType listType, View listView) {
            this.accountId = accountId;
            this.listType = listType;
            this.listViewRef = new WeakReference<>(listView);
        }
    }

    private FollowDiffHook() { }

    // Parameter order matches FollowListBindViewFingerprint's bindView(int, View, Object, Object).
    public static void onRowBound(Object binderObj, int position, View row, Object userObj) {
        try {
            if (binderObj == null || row == null) return;
            if (!Pref.followListDiffTabs()) {
                detachTriggerIfPresent(row);
                return;
            }

            Entity binderEntity = new Entity(binderObj);
            Object listTypeObj = binderEntity.getField("fieldName");
            String rawListType = listTypeObj != null
                    ? (String) new Entity(listTypeObj).getField("fieldName2")
                    : null;
            ListType listType = FollowDiffEngine.classifyListType(rawListType);
            if (listType == ListType.UNKNOWN) {
                detachTriggerIfPresent(row);
                return;
            }

            Object listConfigObj = binderEntity.getField("fieldName3");
            Object followListDataObj = listConfigObj != null
                    ? new Entity(listConfigObj).getField("fieldName4")
                    : null;
            String targetUserId = followListDataObj != null
                    ? (String) new Entity(followListDataObj).getField("fieldName5")
                    : null;
            UserSession session = (UserSession) binderEntity.getField("fieldName6");
            String currentUserId = session != null ? session.getUserId() : null;

            // Strict fail-safe self-only gate: if either ID is missing or they do not match,
            // never read/write any data and ensure no UI trigger is shown.
            if (!FollowDiffEngine.isSelfProfile(currentUserId, targetUserId)) {
                detachTriggerIfPresent(row);
                return;
            }

            FollowDiffStorage.init(row.getContext());
            UserEntry entry = extractUserEntry(userObj);
            row.post(() -> {
                try {
                    attachAndRecord(row, currentUserId, listType, entry);
                } catch (Exception e) {
                    logError("Failed to update follow diff trigger", e);
                }
            });
        } catch (Exception e) {
            logError("onRowBound failed", e);
        }
    }

    private static UserEntry extractUserEntry(Object userObj) {
        if (userObj == null) return null;
        try {
            UserData userData = new UserData(userObj);
            String userId = "";
            String username = "";
            String fullName = "";
            Boolean followedBy = null;

            try {
                String id = userData.getUserId();
                if (id != null) userId = id.trim();
            } catch (Exception e) {
                logError("getUserId failed", e);
            }

            try {
                String u = userData.getUsername();
                if (u != null) username = u.trim();
            } catch (Exception ignored) { }

            try {
                String fn = userData.getFullName();
                if (fn != null) fullName = fn.trim();
            } catch (Exception ignored) { }

            // Fallback to normalized username if getUserId() is unavailable on this model.
            if (userId.isEmpty() && !username.isEmpty()) {
                userId = "u:" + username.toLowerCase(java.util.Locale.ROOT);
            }
            if (userId.isEmpty()) return null;

            try {
                UserFriendshipStatus status = userData.getUserFriendshipStatus();
                if (status != null && status.getMappings() != null) {
                    Object fb = status.getMappings().get("followed_by");
                    if (fb instanceof Boolean) {
                        followedBy = (Boolean) fb;
                    }
                }
            } catch (Exception ignored) { }

            return new UserEntry(userId, username, fullName, followedBy);
        } catch (Exception e) {
            logError("Failed to extract user entry", e);
            return null;
        }
    }

    private static void attachAndRecord(
            View row,
            String accountId,
            ListType listType,
            UserEntry entry
    ) {
        View listView = findListContainer(row);
        if (listView == null) return;

        SessionState state = ACTIVE_SESSIONS.get(listView);
        if (state == null || !accountId.equals(state.accountId) || state.listType != listType) {
            if (state != null) {
                stopAutoScan(state, false);
                cancelPassiveAutoSave(state);
            }
            state = new SessionState(accountId, listType, listView);
            ACTIVE_SESSIONS.put(listView, state);
            logDebug("Initialized passive session for listType=" + listType);
        }

        currentVisibleSession = new WeakReference<>(state);

        boolean addedNew = false;
        if (entry != null && !entry.userId.isEmpty()) {
            UserEntry prev = state.captured.put(entry.userId, entry);
            addedNew = (prev == null);
        }

        ImageView trigger = ensureNativeTriggerAttached(row, listView, state);
        if (trigger != null) {
            state.triggerRef = new WeakReference<>(trigger);
            updateTriggerTint(trigger, state);
        }

        registerDetachCleanup(listView, state);

        if (addedNew && !state.autoScanning) {
            schedulePassiveAutoSave(state);
        }
    }

    /**
     * Automatically removes the Action Bar icon and stops Auto-Scan as soon as the user leaves
     * the Followers/Following screen, preventing the icon from leaking onto Home or other tabs.
     */
    private static void registerDetachCleanup(View listView, SessionState state) {
        if (state.detachListenerRegistered) return;
        state.detachListenerRegistered = true;
        listView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) { }

            @Override
            public void onViewDetachedFromWindow(View v) {
                stopAutoScan(state, false);
                cancelPassiveAutoSave(state);
                // Defer check slightly so switching between Followers <-> Following tabs doesn't flicker.
                MAIN_HANDLER.post(() -> {
                    if (!hasAnyAttachedSelfSession()) {
                        ImageView trig = state.triggerRef.get();
                        removeViewFromParent(trig);
                        View root = v.getRootView();
                        if (root != null) {
                            removeViewFromParent(root.findViewWithTag(TRIGGER_TAG));
                        }
                        logDebug("Cleaned up filter icon after leaving follow list");
                    }
                });
            }
        });
    }

    private static boolean hasAnyAttachedSelfSession() {
        for (View lv : ACTIVE_SESSIONS.keySet()) {
            if (lv != null && lv.isAttachedToWindow() && lv.isShown()) {
                return true;
            }
        }
        return false;
    }

    private static void removeViewFromParent(View view) {
        if (view == null) return;
        view.setVisibility(View.GONE);
        if (view.getParent() instanceof ViewGroup) {
            ((ViewGroup) view.getParent()).removeView(view);
        }
    }

    /**
     * Attaches a single native Instagram filter icon into the screen's top-right Action Bar
     * (falling back to top-right of the list host) so the screen keeps 100% native Instagram layout.
     */
    private static ImageView ensureNativeTriggerAttached(View row, View listView, SessionState state) {
        View root = row.getRootView();
        if (root != null) {
            View existing = root.findViewWithTag(TRIGGER_TAG);
            if (existing instanceof ImageView) {
                existing.setVisibility(View.VISIBLE);
                existing.setOnClickListener(v -> {
                    SessionState active = resolveVisibleSession(state);
                    showMenuBottomSheet(v.getContext(), active);
                });
                return (ImageView) existing;
            }
        }

        Context context = row.getContext();
        ImageView icon = createNativeFilterIcon(context);
        icon.setOnClickListener(v -> {
            SessionState active = resolveVisibleSession(state);
            showMenuBottomSheet(v.getContext(), active);
        });

        // Prefer Instagram's native Action Bar container (FrameLayout) with explicit top-right
        // Gravity.END so the icon never lands on the top-left, and auto-cleans on detach.
        ViewGroup actionBar = findActionBarContainer(root, context);
        if (actionBar != null) {
            int size = dp(context, 44);
            if (actionBar instanceof FrameLayout) {
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        size, size, Gravity.END | Gravity.CENTER_VERTICAL);
                lp.setMarginEnd(dp(context, 8));
                actionBar.addView(icon, lp);
            } else {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
                lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
                lp.setMarginEnd(dp(context, 8));
                actionBar.addView(icon, lp);
            }
            logDebug("Attached native filter icon to Action Bar");
            return icon;
        }

        // Fallback: subtle top-right overlay icon on the list host (still zero extra bar).
        View targetChild = listView;
        ViewParent parent = targetChild.getParent();
        if (parent instanceof ViewGroup && parent.getClass().getName().contains("SwipeRefreshLayout")) {
            targetChild = (View) parent;
            parent = targetChild.getParent();
        }
        if (parent instanceof ViewGroup) {
            ViewGroup host = (ViewGroup) parent;
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    dp(context, 40), dp(context, 40), Gravity.TOP | Gravity.END);
            lp.topMargin = dp(context, 6);
            lp.setMarginEnd(dp(context, 12));
            host.addView(icon, lp);
            logDebug("Attached native filter icon to list host fallback");
            return icon;
        }
        return null;
    }

    private static ViewGroup findActionBarContainer(View root, Context context) {
        if (root == null) return null;
        String pkg = context.getPackageName();
        // Use horizontal LinearLayout action bar containers so the icon sits side-by-side
        // instead of overlapping existing buttons inside a FrameLayout wrapper.
        String[] candidates = {
                "action_bar_end_action_container",
                "action_bar"
        };
        for (String name : candidates) {
            int id = context.getResources().getIdentifier(name, "id", pkg);
            if (id != 0) {
                View found = root.findViewById(id);
                if (found instanceof ViewGroup) {
                    return (ViewGroup) found;
                }
            }
        }
        return null;
    }

    private static ImageView createNativeFilterIcon(Context context) {
        ImageView icon = new ImageView(context);
        icon.setTag(TRIGGER_TAG);
        Drawable drawable = ResourceUtils.getDrawable(InstagramUi.DRAWABLE_FILTER_ICON);
        if (drawable != null) {
            icon.setImageDrawable(drawable.mutate());
        }
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int pad = dp(context, 10);
        icon.setPadding(pad, pad, pad, pad);
        icon.setContentDescription(str("piko_follow_diff_tabs"));
        icon.setClickable(true);
        icon.setFocusable(true);

        TypedValue outValue = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true)) {
            icon.setBackgroundResource(outValue.resourceId);
        }
        return icon;
    }

    private static void updateTriggerTint(ImageView icon, SessionState state) {
        int color = state.autoScanning
                ? themedColor(icon.getContext(), "igds_color_primary_button")
                : themedColor(icon.getContext(), "igds_color_primary_text");
        icon.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
    }

    private static void detachTriggerIfPresent(View row) {
        try {
            View listView = findListContainer(row);
            if (listView != null) {
                SessionState state = ACTIVE_SESSIONS.remove(listView);
                if (state != null) {
                    stopAutoScan(state, false);
                    cancelPassiveAutoSave(state);
                }
            }
            View root = row.getRootView();
            if (root != null) {
                View existing = root.findViewWithTag(TRIGGER_TAG);
                if (existing != null) {
                    existing.setVisibility(View.GONE);
                    if (existing.getParent() instanceof ViewGroup) {
                        ((ViewGroup) existing.getParent()).removeView(existing);
                    }
                    logDebug("Removed filter icon on non-self or disabled list");
                }
            }
        } catch (Exception e) {
            logError("Failed to detach trigger", e);
        }
    }

    private static void schedulePassiveAutoSave(SessionState state) {
        cancelPassiveAutoSave(state);
        state.passiveSaveRunnable = () -> {
            try {
                if (state.autoScanning || state.captured.isEmpty()) return;
                StoredSnapshot existing = FollowDiffStorage.loadCurrent(state.accountId, state.listType);
                if (existing.isEmpty() || state.captured.size() >= existing.users.size()) {
                    if (!existing.users.keySet().equals(state.captured.keySet())) {
                        FollowDiffStorage.saveSnapshot(state.accountId, state.listType, state.captured);
                        logDebug("Auto-saved passive snapshot listType=" + state.listType
                                + " count=" + state.captured.size());
                    }
                }
            } catch (Exception e) {
                logError("Passive auto-save failed", e);
            }
        };
        MAIN_HANDLER.postDelayed(state.passiveSaveRunnable, PASSIVE_AUTO_SAVE_DEBOUNCE_MS);
    }

    private static void cancelPassiveAutoSave(SessionState state) {
        if (state.passiveSaveRunnable != null) {
            MAIN_HANDLER.removeCallbacks(state.passiveSaveRunnable);
            state.passiveSaveRunnable = null;
        }
    }

    private static void toggleAutoScan(Context context, SessionState state) {
        if (state.autoScanning) {
            stopAutoScan(state, true);
            Toast.makeText(
                    context,
                    str("piko_follow_diff_scan_stopped") + " (" + state.captured.size() + ")",
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }

        View listView = state.listViewRef.get();
        if (listView == null || !listView.isAttachedToWindow()) return;

        cancelPassiveAutoSave(state);
        state.autoScanning = true;
        state.scanCompleted = false;
        state.lastCapturedCount = state.captured.size();
        state.stagnantTicks = 0;

        ImageView trigger = state.triggerRef.get();
        if (trigger != null) updateTriggerTint(trigger, state);

        Toast.makeText(context, str("piko_follow_diff_scan_started"), Toast.LENGTH_SHORT).show();
        logDebug("Started auto-scan listType=" + state.listType);

        state.autoScanRunnable = new Runnable() {
            @Override
            public void run() {
                try {
                    if (!state.autoScanning) return;
                    View lv = state.listViewRef.get();
                    if (lv == null || !lv.isAttachedToWindow()) {
                        stopAutoScan(state, false);
                        return;
                    }

                    int currentSize = state.captured.size();
                    boolean canScrollDown = lv.canScrollVertically(1);
                    boolean isLoadingMore = hasVisibleProgressBar(lv);

                    if (currentSize > state.lastCapturedCount) {
                        state.lastCapturedCount = currentSize;
                        state.stagnantTicks = 0;
                    } else {
                        state.stagnantTicks++;
                    }

                    boolean reachedQuietEnd = !canScrollDown && !isLoadingMore
                            && state.stagnantTicks >= STAGNANT_TICKS_TO_FINISH;
                    boolean hitHardCap = state.stagnantTicks >= MAX_LOADING_WAIT_TICKS;

                    if (reachedQuietEnd || hitHardCap) {
                        onAutoScanFinished(lv.getContext(), state);
                        return;
                    }

                    int stepPx = Math.max(dp(lv.getContext(), 600), (int) (lv.getHeight() * 1.15f));
                    performGentleScroll(lv, stepPx);
                    MAIN_HANDLER.postDelayed(this, AUTO_SCAN_STEP_MS);
                } catch (Exception e) {
                    logError("Auto-scan tick failed", e);
                    stopAutoScan(state, false);
                }
            }
        };
        MAIN_HANDLER.postDelayed(state.autoScanRunnable, 300L);
    }

    private static boolean hasVisibleProgressBar(View root) {
        if (!(root instanceof ViewGroup)) return false;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            if (child instanceof ProgressBar) return true;
            if (child instanceof ViewGroup && hasVisibleProgressBar(child)) return true;
        }
        return false;
    }

    private static void performGentleScroll(View listView, int dy) {
        if (listView instanceof ListView) {
            ((ListView) listView).smoothScrollBy(dy, 300);
            return;
        }
        try {
            Method smooth = listView.getClass().getMethod("smoothScrollBy", int.class, int.class);
            smooth.invoke(listView, 0, dy);
        } catch (Exception ignored) {
            listView.scrollBy(0, dy);
        }
    }

    private static void scrollToTop(View listView) {
        if (listView == null) return;
        try {
            if (listView instanceof ListView) {
                ((ListView) listView).setSelection(0);
                return;
            }
            Method scrollToPos = listView.getClass().getMethod("scrollToPosition", int.class);
            scrollToPos.invoke(listView, 0);
        } catch (Exception ignored) { }
    }

    private static void stopAutoScan(SessionState state, boolean updateUi) {
        state.autoScanning = false;
        if (state.autoScanRunnable != null) {
            MAIN_HANDLER.removeCallbacks(state.autoScanRunnable);
            state.autoScanRunnable = null;
        }
        if (updateUi) {
            ImageView trigger = state.triggerRef.get();
            if (trigger != null) updateTriggerTint(trigger, state);
        }
    }

    private static void onAutoScanFinished(Context context, SessionState state) {
        stopAutoScan(state, true);
        state.scanCompleted = true;
        scrollToTop(state.listViewRef.get());

        if (state.captured.isEmpty()) {
            Toast.makeText(context, str("piko_follow_diff_no_users_captured"), Toast.LENGTH_SHORT).show();
            return;
        }

        StoredSnapshot previous = FollowDiffStorage.saveSnapshot(
                state.accountId, state.listType, state.captured);
        SnapshotDiff diff = FollowDiffEngine.computeDiff(previous.users, state.captured);
        logDebug("Auto-scan completed listType=" + state.listType
                + " prev=" + diff.previousCount + " curr=" + diff.currentCount
                + " left=" + diff.left.size() + " added=" + diff.added.size());

        Toast.makeText(
                context,
                str("piko_follow_diff_scan_complete") + " (" + diff.currentCount + ")",
                Toast.LENGTH_LONG
        ).show();
        showMenuBottomSheet(context, state);
    }

    private static View findListContainer(View row) {
        ViewParent parent = row.getParent();
        int depth = 0;
        while (parent instanceof View && depth < MAX_ANCESTOR_DEPTH) {
            View v = (View) parent;
            String name = v.getClass().getName();
            if (v instanceof ListView || name.contains("RecyclerView")) {
                return v;
            }
            parent = v.getParent();
            depth++;
        }
        return null;
    }

    private enum DiffCategory {
        LEFT_FOLLOWERS,
        NEW_FOLLOWERS,
        REMOVED_FOLLOWING
    }

    // -------------------------------------------------------------------------
    // Native Instagram-styled Bottom Sheet UI
    // -------------------------------------------------------------------------

    private static Dialog createBottomSheetDialog(Context context, LinearLayout sheet) {
        // Full-screen translucent wrapper so the sheet is truly edge-to-edge (no stock dialog insets),
        // slides up smoothly from the bottom, and supports swipe-down-to-dismiss.
        Dialog dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        FrameLayout scrim = new FrameLayout(context);
        scrim.setBackgroundColor(0x88000000);
        scrim.setAlpha(0f);

        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
        );
        sheet.setClickable(true);
        scrim.addView(sheet, slp);

        final boolean[] dismissing = {false};
        final Runnable dismissAnimated = () -> {
            if (dismissing[0] || !dialog.isShowing()) return;
            dismissing[0] = true;
            float targetY = sheet.getHeight() > 0 ? sheet.getHeight() : dp(context, 400);
            scrim.animate().alpha(0f).setDuration(180L).start();
            sheet.animate()
                    .translationY(targetY)
                    .setDuration(180L)
                    .withEndAction(() -> {
                        try {
                            dialog.dismiss();
                        } catch (Exception ignored) { }
                    })
                    .start();
        };

        scrim.setOnClickListener(v -> dismissAnimated.run());

        // Interactive swipe-down-to-dismiss gesture on the sheet.
        final float[] downY = {0f};
        sheet.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downY[0] = event.getRawY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dy = event.getRawY() - downY[0];
                    if (dy > 0f) {
                        sheet.setTranslationY(dy);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    float totalDy = event.getRawY() - downY[0];
                    float threshold = Math.max(dp(context, 80), sheet.getHeight() * 0.25f);
                    if (totalDy > threshold) {
                        dismissAnimated.run();
                    } else {
                        sheet.animate().translationY(0f).setDuration(160L).start();
                    }
                    return true;
                default:
                    return false;
            }
        });

        dialog.setContentView(scrim);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.getDecorView().setPadding(0, 0, 0, 0);
            window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);

            int navBg = sheetBackgroundColor(context);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(navBg);

            int sysUi = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
            if (!InstagramUi.isDarkMode()) {
                sysUi |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            window.getDecorView().setSystemUiVisibility(sysUi);
        }

        dialog.setOnShowListener(d -> {
            sheet.post(() -> {
                float startY = sheet.getHeight() > 0 ? sheet.getHeight() : dp(context, 400);
                sheet.setTranslationY(startY);
                scrim.animate().alpha(1f).setDuration(220L).start();
                sheet.animate()
                        .translationY(0f)
                        .setDuration(240L)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            });
        });

        return dialog;
    }

    private static int sheetBackgroundColor(Context context) {
        int bgColor = themedColor(context, "igds_color_elevated_background");
        if (bgColor == 0) bgColor = themedColor(context, "igds_color_primary_background");
        if (bgColor == 0) bgColor = InstagramUi.isDarkMode() ? 0xFF262626 : 0xFFFFFFFF;
        return bgColor;
    }

    private static LinearLayout createSheetContainer(Context context, String title, String subtitle) {
        LinearLayout sheet = new LinearLayout(context);
        sheet.setOrientation(LinearLayout.VERTICAL);

        int bgColor = sheetBackgroundColor(context);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        float r = dp(context, 20);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(bg);
        sheet.setPadding(0, dp(context, 10), 0, dp(context, 16));

        // Native Instagram drag handle pill.
        View handle = new View(context);
        GradientDrawable handleBg = new GradientDrawable();
        int secondary = themedColor(context, "igds_color_secondary_text");
        handleBg.setColor((secondary & 0x00FFFFFF) | 0x66000000);
        handleBg.setCornerRadius(dp(context, 2));
        handle.setBackground(handleBg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(context, 36), dp(context, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(context, 12);
        sheet.addView(handle, hlp);

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setTextColor(themedColor(context, "igds_color_primary_text"));
        titleView.setGravity(Gravity.CENTER_HORIZONTAL);
        titleView.setPadding(dp(context, 20), 0, dp(context, 20), subtitle == null ? dp(context, 12) : dp(context, 4));
        sheet.addView(titleView);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView subView = new TextView(context);
            subView.setText(subtitle);
            subView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            subView.setTextColor(secondary);
            subView.setGravity(Gravity.CENTER_HORIZONTAL);
            subView.setPadding(dp(context, 20), 0, dp(context, 20), dp(context, 12));
            sheet.addView(subView);
        }

        sheet.addView(createDivider(context));
        return sheet;
    }

    private static View createDivider(Context context) {
        View divider = new View(context);
        int sep = themedColor(context, "igds_color_separator");
        if (sep == 0) sep = InstagramUi.isDarkMode() ? 0x26FFFFFF : 0x1F000000;
        divider.setBackgroundColor(sep);
        divider.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(context, 1) / 2)));
        return divider;
    }

    private static View createSheetRow(
            Context context,
            String iconName,
            String label,
            String trailingText,
            boolean accent,
            Runnable onClick
    ) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(context, 20), dp(context, 14), dp(context, 20), dp(context, 14));
        row.setClickable(true);
        row.setFocusable(true);

        TypedValue out = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, out, true)) {
            row.setBackgroundResource(out.resourceId);
        }

        int primaryText = themedColor(context, "igds_color_primary_text");
        int secondaryText = themedColor(context, "igds_color_secondary_text");
        int iconTint = accent ? themedColor(context, "igds_color_primary_button") : primaryText;

        ImageView icon = new ImageView(context);
        Drawable d = ResourceUtils.getDrawable(iconName);
        if (d != null) {
            icon.setImageDrawable(d.mutate());
            icon.setColorFilter(new PorterDuffColorFilter(iconTint, PorterDuff.Mode.SRC_IN));
        }
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(context, 22), dp(context, 22));
        ilp.setMarginEnd(dp(context, 16));
        row.addView(icon, ilp);

        TextView labelView = new TextView(context);
        labelView.setText(label);
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        labelView.setTextColor(accent ? iconTint : primaryText);
        if (accent) labelView.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(labelView, llp);

        if (trailingText != null && !trailingText.isEmpty()) {
            TextView trailing = new TextView(context);
            trailing.setText(trailingText);
            trailing.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            trailing.setTextColor(secondaryText);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.setMarginEnd(dp(context, 6));
            row.addView(trailing, tlp);
        }

        ImageView chevron = new ImageView(context);
        Drawable cd = ResourceUtils.getDrawable(InstagramUi.DRAWABLE_CHEVRON_RIGHT);
        if (cd != null) {
            chevron.setImageDrawable(cd.mutate());
            chevron.setColorFilter(new PorterDuffColorFilter(secondaryText, PorterDuff.Mode.SRC_IN));
        }
        row.addView(chevron, new LinearLayout.LayoutParams(dp(context, 16), dp(context, 16)));

        row.setOnClickListener(v -> onClick.run());
        return row;
    }

    /**
     * Resolves the currently visible tab's SessionState (avoiding ViewPager offscreen-tab hijacking).
     */
    private static SessionState resolveVisibleSession(SessionState fallback) {
        SessionState best = null;
        int bestVisibleArea = 0;
        Rect rect = new Rect();
        for (Map.Entry<View, SessionState> entry : ACTIVE_SESSIONS.entrySet()) {
            View lv = entry.getKey();
            SessionState st = entry.getValue();
            if (lv == null || st == null || !lv.isAttachedToWindow() || !lv.isShown()) continue;
            if (lv.getGlobalVisibleRect(rect)) {
                int area = rect.width() * rect.height();
                if (area > bestVisibleArea) {
                    bestVisibleArea = area;
                    best = st;
                }
            }
        }
        if (best != null) return best;
        SessionState current = currentVisibleSession.get();
        return current != null ? current : fallback;
    }

    private static Map<String, UserEntry> mergedWithSaved(SessionState state, StoredSnapshot savedCurr) {
        Map<String, UserEntry> combined = new LinkedHashMap<>();
        if (savedCurr != null && !savedCurr.isEmpty()) {
            combined.putAll(savedCurr.users);
        }
        combined.putAll(state.captured);
        return combined;
    }

    private static void showMenuBottomSheet(Context context, SessionState state) {
        try {
            StoredSnapshot savedCurr = FollowDiffStorage.loadCurrent(state.accountId, state.listType);
            int displayCount = Math.max(state.captured.size(), savedCurr.users.size());
            String subtitle = formatCountsLine(state.captured.size(), savedCurr.users.size(), savedCurr.timestampMs);
            LinearLayout sheet = createSheetContainer(context, str("piko_follow_diff_dialog_snapshot_title"), subtitle);

            final Dialog dialog = createBottomSheetDialog(context, sheet);

            String scanLabel = state.autoScanning
                    ? str("piko_follow_diff_btn_stop_scan")
                    : str("piko_follow_diff_btn_auto_scan");
            sheet.addView(createSheetRow(
                    context,
                    InstagramUi.DRAWABLE_HISTORY_ICON,
                    scanLabel,
                    String.valueOf(displayCount),
                    true,
                    () -> {
                        dialog.dismiss();
                        toggleAutoScan(context, state);
                    }
            ));

            if (state.listType == ListType.FOLLOWERS) {
                int leftCount = FollowDiffStorage.loadHistory(
                        state.accountId, state.listType, FollowDiffStorage.EVENT_LEFT).size();
                int newCount = FollowDiffStorage.loadHistory(
                        state.accountId, state.listType, FollowDiffStorage.EVENT_ADDED).size();

                sheet.addView(createSheetRow(
                        context,
                        InstagramUi.DRAWABLE_USER_UNFOLLOW_ICON,
                        str("piko_follow_diff_btn_left"),
                        String.valueOf(leftCount),
                        false,
                        () -> {
                            dialog.dismiss();
                            onShowDiffCategory(context, state, DiffCategory.LEFT_FOLLOWERS);
                        }
                ));
                sheet.addView(createSheetRow(
                        context,
                        InstagramUi.DRAWABLE_PROFILE_ICON,
                        str("piko_follow_diff_btn_new"),
                        String.valueOf(newCount),
                        false,
                        () -> {
                            dialog.dismiss();
                            onShowDiffCategory(context, state, DiffCategory.NEW_FOLLOWERS);
                        }
                ));
            } else {
                StoredSnapshot followersSnapshot = FollowDiffStorage.loadCurrent(
                        state.accountId, ListType.FOLLOWERS);
                Map<String, UserEntry> effectiveFollowing = mergedWithSaved(state, savedCurr);
                int nonFollowerCount = FollowDiffEngine.filterNotFollowingBack(
                        effectiveFollowing, followersSnapshot.users).size();
                int removedCount = FollowDiffStorage.loadHistory(
                        state.accountId, state.listType, FollowDiffStorage.EVENT_LEFT).size();

                sheet.addView(createSheetRow(
                        context,
                        InstagramUi.DRAWABLE_USER_UNFOLLOW_ICON,
                        str("piko_follow_diff_btn_not_following_back"),
                        String.valueOf(nonFollowerCount),
                        false,
                        () -> {
                            dialog.dismiss();
                            onShowNotFollowingBack(context, state);
                        }
                ));
                sheet.addView(createSheetRow(
                        context,
                        InstagramUi.DRAWABLE_CLEAR,
                        str("piko_follow_diff_btn_removed"),
                        String.valueOf(removedCount),
                        false,
                        () -> {
                            dialog.dismiss();
                            onShowDiffCategory(context, state, DiffCategory.REMOVED_FOLLOWING);
                        }
                ));
            }

            dialog.show();
        } catch (Exception e) {
            logError("Failed to show menu bottom sheet", e);
        }
    }

    private static void onShowDiffCategory(Context context, SessionState state, DiffCategory category) {
        try {
            StoredSnapshot savedCurr = FollowDiffStorage.loadCurrent(state.accountId, state.listType);
            String eventKind = (category == DiffCategory.NEW_FOLLOWERS)
                    ? FollowDiffStorage.EVENT_ADDED
                    : FollowDiffStorage.EVENT_LEFT;

            List<HistoryEvent> history = FollowDiffStorage.loadHistory(
                    state.accountId, state.listType, eventKind);

            if (savedCurr.isEmpty() && history.isEmpty()) {
                Toast.makeText(context, str("piko_follow_diff_no_baseline_message"), Toast.LENGTH_LONG).show();
                return;
            }

            SnapshotDiff liveDiff = FollowDiffEngine.computeDiff(savedCurr.users, state.captured);
            Map<String, HistoryEvent> merged = new LinkedHashMap<>();
            List<UserEntry> liveEntries = (category == DiffCategory.NEW_FOLLOWERS)
                    ? liveDiff.added
                    : liveDiff.left;
            if (state.scanCompleted || category == DiffCategory.NEW_FOLLOWERS) {
                long now = System.currentTimeMillis();
                for (UserEntry u : liveEntries) {
                    merged.put(u.userId, new HistoryEvent(u, now));
                }
            }
            for (HistoryEvent ev : history) {
                if (!merged.containsKey(ev.user.userId)) {
                    merged.put(ev.user.userId, ev);
                }
            }

            List<HistoryEvent> combined = new ArrayList<>(merged.values());
            boolean showPartialWarning = !state.scanCompleted && liveDiff.likelyPartialScan;
            showHistoryBottomSheet(
                    context,
                    titleFor(category) + " (" + combined.size() + ")",
                    formatCountsLine(state.captured.size(), savedCurr.users.size(), savedCurr.timestampMs),
                    showPartialWarning,
                    combined,
                    () -> {
                        FollowDiffStorage.clearHistory(state.accountId, state.listType, eventKind);
                        Toast.makeText(context, str("piko_follow_diff_history_cleared"), Toast.LENGTH_SHORT).show();
                    }
            );
        } catch (Exception e) {
            logError("Failed to show diff category " + category, e);
        }
    }

    private static void onShowNotFollowingBack(Context context, SessionState state) {
        try {
            StoredSnapshot savedFollowing = FollowDiffStorage.loadCurrent(
                    state.accountId, ListType.FOLLOWING);
            StoredSnapshot followersSnapshot = FollowDiffStorage.loadCurrent(
                    state.accountId, ListType.FOLLOWERS);
            Map<String, UserEntry> effectiveFollowing = mergedWithSaved(state, savedFollowing);
            List<UserEntry> nonFollowers = FollowDiffEngine.filterNotFollowingBack(
                    effectiveFollowing, followersSnapshot.users);

            List<HistoryEvent> asEvents = new ArrayList<>(nonFollowers.size());
            for (UserEntry u : nonFollowers) {
                asEvents.add(new HistoryEvent(u, 0L));
            }
            String subtitle = formatCountsLine(
                    effectiveFollowing.size(), savedFollowing.users.size(), savedFollowing.timestampMs);
            boolean showPartialWarning = !state.scanCompleted && savedFollowing.isEmpty();
            showHistoryBottomSheet(
                    context,
                    str("piko_follow_diff_btn_not_following_back") + " (" + nonFollowers.size() + ")",
                    subtitle,
                    showPartialWarning,
                    asEvents,
                    null
            );
        } catch (Exception e) {
            logError("Failed to show not-following-back list", e);
        }
    }

    private static void showHistoryBottomSheet(
            Context context,
            String title,
            String countsLine,
            boolean showPartialWarning,
            List<HistoryEvent> events,
            Runnable onClearHistory
    ) {
        LinearLayout sheet = createSheetContainer(context, title, countsLine);
        final Dialog dialog = createBottomSheetDialog(context, sheet);

        if (showPartialWarning) {
            TextView warning = new TextView(context);
            warning.setText(str("piko_follow_diff_partial_scan_warning"));
            warning.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            warning.setTextColor(0xFFD97706);
            warning.setPadding(dp(context, 20), dp(context, 10), dp(context, 20), dp(context, 6));
            sheet.addView(warning);
        }

        if (events.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText(str("piko_follow_diff_empty_list"));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            empty.setTextColor(themedColor(context, "igds_color_secondary_text"));
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.setPadding(dp(context, 20), dp(context, 28), dp(context, 20), dp(context, 28));
            sheet.addView(empty);
        } else {
            ScrollView scroll = new ScrollView(context);
            LinearLayout listContainer = new LinearLayout(context);
            listContainer.setOrientation(LinearLayout.VERTICAL);
            DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
            int primary = themedColor(context, "igds_color_primary_text");
            int secondary = themedColor(context, "igds_color_secondary_text");

            for (HistoryEvent ev : events) {
                UserEntry u = ev.user;
                LinearLayout item = new LinearLayout(context);
                item.setOrientation(LinearLayout.VERTICAL);
                item.setPadding(dp(context, 20), dp(context, 11), dp(context, 20), dp(context, 11));
                item.setClickable(true);
                item.setFocusable(true);
                TypedValue out = new TypedValue();
                if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, out, true)) {
                    item.setBackgroundResource(out.resourceId);
                }

                TextView handle = new TextView(context);
                handle.setText(u.displayHandle());
                handle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                handle.setTypeface(Typeface.DEFAULT_BOLD);
                handle.setTextColor(primary);
                item.addView(handle);

                StringBuilder meta = new StringBuilder();
                if (!u.fullName.isEmpty() && !u.fullName.equals(u.username)) {
                    meta.append(u.fullName);
                }
                if (ev.detectedAtMs > 0L) {
                    if (meta.length() > 0) meta.append("  •  ");
                    meta.append(df.format(new Date(ev.detectedAtMs)));
                }
                if (meta.length() > 0) {
                    TextView sub = new TextView(context);
                    sub.setText(meta.toString());
                    sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                    sub.setTextColor(secondary);
                    item.addView(sub);
                }

                item.setOnClickListener(v -> copyToClipboard(context, u.displayHandle()));
                listContainer.addView(item);
            }
            scroll.addView(listContainer);

            int maxHeight = dp(context, 360);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    events.size() > 6 ? maxHeight : ViewGroup.LayoutParams.WRAP_CONTENT
            );
            sheet.addView(scroll, slp);

            sheet.addView(createDivider(context));
            LinearLayout actions = new LinearLayout(context);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.END);
            actions.setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 2));

            if (onClearHistory != null) {
                TextView clearBtn = createActionText(context, str("piko_follow_diff_clear_history"), 0xFFEF4444);
                clearBtn.setOnClickListener(v -> {
                    onClearHistory.run();
                    dialog.dismiss();
                });
                actions.addView(clearBtn);
            }

            TextView copyBtn = createActionText(
                    context,
                    str("piko_follow_diff_copy_all"),
                    themedColor(context, "igds_color_primary_button")
            );
            copyBtn.setOnClickListener(v -> {
                StringBuilder all = new StringBuilder();
                for (int i = 0; i < events.size(); i++) {
                    if (i > 0) all.append('\n');
                    all.append(events.get(i).user.displayHandle());
                }
                copyToClipboard(context, all.toString());
            });
            actions.addView(copyBtn);
            sheet.addView(actions);
        }

        dialog.show();
    }

    private static TextView createActionText(Context context, String label, int color) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(color);
        tv.setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 8));
        tv.setClickable(true);
        tv.setFocusable(true);
        TypedValue out = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, out, true)) {
            tv.setBackgroundResource(out.resourceId);
        }
        return tv;
    }

    private static String titleFor(DiffCategory category) {
        switch (category) {
            case LEFT_FOLLOWERS:
                return str("piko_follow_diff_btn_left");
            case NEW_FOLLOWERS:
                return str("piko_follow_diff_btn_new");
            case REMOVED_FOLLOWING:
                return str("piko_follow_diff_btn_removed");
            default:
                return str("piko_follow_diff_dialog_snapshot_title");
        }
    }

    private static String formatCountsLine(int currentCount, int previousCount, long previousTimestampMs) {
        StringBuilder sb = new StringBuilder();
        sb.append(str("piko_follow_diff_captured_count")).append(": ").append(currentCount)
                .append("  •  ")
                .append(str("piko_follow_diff_previous_count")).append(": ").append(previousCount);
        if (previousTimestampMs > 0L) {
            String formattedDate = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                    .format(new Date(previousTimestampMs));
            sb.append("\n").append(str("piko_follow_diff_last_snapshot")).append(": ").append(formattedDate);
        }
        return sb.toString();
    }

    private static void copyToClipboard(Context context, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(LOG_TAG, text));
                Toast.makeText(context, str("piko_follow_diff_copied"), Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            logError("Failed to copy to clipboard", e);
        }
    }

    private static int themedColor(Context context, String attrName) {
        TypedValue value = new TypedValue();
        int attrId = ResourceUtils.getAttrIdentifier(attrName);
        if (attrId != 0 && context.getTheme().resolveAttribute(attrId, value, true)) {
            if (value.resourceId != 0) return context.getColor(value.resourceId);
            if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT
                    && value.type <= TypedValue.TYPE_LAST_COLOR_INT) return value.data;
        }
        return InstagramUi.getThemedColor(attrName);
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static void logDebug(String message) {
        Logger.printDebug(() -> "[" + LOG_TAG + "] " + message);
        Log.d(LOG_TAG, message);
    }

    private static void logError(String message, Exception e) {
        Logger.printException(() -> "[" + LOG_TAG + "] " + message, e);
        Log.e(LOG_TAG, message, e);
    }
}
