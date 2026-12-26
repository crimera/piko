/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.followList;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.instagram.common.session.UserSession;

import java.text.DateFormat;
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
import app.morphe.extension.instagram.patches.followList.FollowDiffStorage.StoredSnapshot;
import app.morphe.extension.instagram.ui.InstagramUi;
import app.morphe.extension.instagram.utils.Pref;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.ResourceUtils;

import static app.morphe.extension.instagram.utils.IgStr.str;

/**
 * Passive row-capture hook and top filter bar injector for the logged-in user's own
 * Followers and Following tabs. Field names are resolved at patch time via changeString.
 */
public final class FollowDiffHook {

    private static final String LOG_TAG = "FollowDiff";
    private static final String BAR_TAG = "piko_follow_diff_bar";
    private static final String SNAPSHOT_BTN_TAG = "piko_follow_diff_snapshot_btn";
    private static final int MAX_ANCESTOR_DEPTH = 6;

    /**
     * Per-list-container passive capture session. Using WeakHashMap ensures each newly created
     * tab list starts with a clean in-memory capture map and leaks no Views.
     */
    private static final Map<View, SessionState> ACTIVE_SESSIONS = new WeakHashMap<>();

    private static final class SessionState {
        final String accountId;
        final ListType listType;
        final Map<String, UserEntry> captured = new LinkedHashMap<>();

        SessionState(String accountId, ListType listType) {
            this.accountId = accountId;
            this.listType = listType;
        }
    }

    private FollowDiffHook() { }

    // Parameter order matches FollowListBindViewFingerprint's bindView(int, View, Object, Object).
    public static void onRowBound(Object binderObj, int position, View row, Object userObj) {
        try {
            if (binderObj == null || row == null) return;
            if (!Pref.followListDiffTabs()) {
                detachFilterBarIfPresent(row);
                return;
            }

            Entity binderEntity = new Entity(binderObj);
            Object listTypeObj = binderEntity.getField("fieldName");
            String rawListType = listTypeObj != null
                    ? (String) new Entity(listTypeObj).getField("fieldName2")
                    : null;
            ListType listType = FollowDiffEngine.classifyListType(rawListType);
            if (listType == ListType.UNKNOWN) {
                detachFilterBarIfPresent(row);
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
            // never read/write any data and ensure no filter bar is shown.
            if (!FollowDiffEngine.isSelfProfile(currentUserId, targetUserId)) {
                detachFilterBarIfPresent(row);
                return;
            }

            UserEntry entry = extractUserEntry(userObj);
            row.post(() -> {
                try {
                    attachAndRecord(row, currentUserId, listType, entry);
                } catch (Exception e) {
                    logError("Failed to update follow diff bar", e);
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
            String userId = userData.getUserId();
            if (userId == null || userId.trim().isEmpty()) return null;

            String username = "";
            String fullName = "";
            Boolean followedBy = null;

            try {
                String u = userData.getUsername();
                if (u != null) username = u;
            } catch (Exception ignored) { }

            try {
                String fn = userData.getFullName();
                if (fn != null) fullName = fn;
            } catch (Exception ignored) { }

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
            state = new SessionState(accountId, listType);
            ACTIVE_SESSIONS.put(listView, state);
            logDebug("Initialized passive session for listType=" + listType);
        }

        if (entry != null && !entry.userId.isEmpty()) {
            state.captured.put(entry.userId, entry);
        }

        View bar = ensureFilterBarAttached(listView, state);
        if (bar != null) {
            updateSnapshotButtonCount(bar, state);
        }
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

    private static void detachFilterBarIfPresent(View row) {
        try {
            ViewParent parent = row.getParent();
            int depth = 0;
            while (parent instanceof ViewGroup && depth < MAX_ANCESTOR_DEPTH) {
                ViewGroup group = (ViewGroup) parent;
                View existing = group.findViewWithTag(BAR_TAG);
                if (existing != null) {
                    existing.setVisibility(View.GONE);
                    if (existing.getParent() instanceof ViewGroup) {
                        ((ViewGroup) existing.getParent()).removeView(existing);
                    }
                    logDebug("Removed filter bar on non-self or disabled list");
                }
                parent = group.getParent();
                depth++;
            }
        } catch (Exception e) {
            logError("Failed to detach filter bar", e);
        }
    }

    private static View ensureFilterBarAttached(View listView, SessionState state) {
        View targetChild = listView;
        ViewParent parent = targetChild.getParent();

        // SwipeRefreshLayout only supports a single scrollable child, so step above it.
        if (parent instanceof ViewGroup && parent.getClass().getName().contains("SwipeRefreshLayout")) {
            targetChild = (View) parent;
            parent = targetChild.getParent();
        }
        if (!(parent instanceof ViewGroup)) return null;

        ViewGroup host = (ViewGroup) parent;
        View existing = host.findViewWithTag(BAR_TAG);
        if (existing != null) {
            existing.setVisibility(View.VISIBLE);
            return existing;
        }

        View bar = buildFilterBar(host.getContext(), state);
        if (host instanceof LinearLayout && ((LinearLayout) host).getOrientation() == LinearLayout.VERTICAL) {
            int index = host.indexOfChild(targetChild);
            host.addView(bar, Math.max(0, index));
        } else {
            // FrameLayout / RelativeLayout / CoordinatorLayout: pin at top and offset list padding.
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP
            );
            host.addView(bar, lp);
            final View offsetTarget = listView;
            bar.post(() -> {
                int barHeight = bar.getHeight();
                if (barHeight > 0 && offsetTarget.getPaddingTop() < barHeight) {
                    offsetTarget.setPadding(
                            offsetTarget.getPaddingLeft(),
                            offsetTarget.getPaddingTop() + barHeight,
                            offsetTarget.getPaddingRight(),
                            offsetTarget.getPaddingBottom()
                    );
                    if (offsetTarget instanceof ViewGroup) {
                        ((ViewGroup) offsetTarget).setClipToPadding(false);
                    }
                }
            });
        }
        logDebug("Attached filter bar for listType=" + state.listType);
        return bar;
    }

    private static View buildFilterBar(Context context, SessionState state) {
        HorizontalScrollView scrollView = new HorizontalScrollView(context);
        scrollView.setTag(BAR_TAG);
        scrollView.setHorizontalScrollBarEnabled(false);
        scrollView.setFillViewport(false);
        scrollView.setBackgroundColor(themedColor(context, "igds_color_primary_background"));
        scrollView.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int hPad = dp(context, 12);
        int vPad = dp(context, 8);
        row.setPadding(hPad, vPad, hPad, vPad);

        if (state.listType == ListType.FOLLOWERS) {
            TextView snapshotBtn = createChip(context, str("piko_follow_diff_btn_snapshot"), true);
            snapshotBtn.setTag(SNAPSHOT_BTN_TAG);
            snapshotBtn.setOnClickListener(v -> onTakeSnapshotAndCompare(v.getContext(), state));
            row.addView(snapshotBtn);

            TextView leftBtn = createChip(context, str("piko_follow_diff_btn_left"), false);
            leftBtn.setOnClickListener(v -> onShowDiffCategory(v.getContext(), state, DiffCategory.LEFT_FOLLOWERS));
            row.addView(leftBtn);

            TextView newBtn = createChip(context, str("piko_follow_diff_btn_new"), false);
            newBtn.setOnClickListener(v -> onShowDiffCategory(v.getContext(), state, DiffCategory.NEW_FOLLOWERS));
            row.addView(newBtn);
        } else {
            TextView notBackBtn = createChip(context, str("piko_follow_diff_btn_not_following_back"), false);
            notBackBtn.setOnClickListener(v -> onShowNotFollowingBack(v.getContext(), state));
            row.addView(notBackBtn);

            TextView removedBtn = createChip(context, str("piko_follow_diff_btn_removed"), false);
            removedBtn.setOnClickListener(v -> onShowDiffCategory(v.getContext(), state, DiffCategory.REMOVED_FOLLOWING));
            row.addView(removedBtn);

            TextView snapshotBtn = createChip(context, str("piko_follow_diff_btn_snapshot_short"), true);
            snapshotBtn.setTag(SNAPSHOT_BTN_TAG);
            snapshotBtn.setOnClickListener(v -> onTakeSnapshotAndCompare(v.getContext(), state));
            row.addView(snapshotBtn);
        }

        scrollView.addView(row);
        return scrollView;
    }

    private static TextView createChip(Context context, String label, boolean primary) {
        TextView chip = new TextView(context);
        chip.setText(label);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        chip.setTypeface(Typeface.DEFAULT_BOLD);
        chip.setSingleLine(true);

        int textColor = primary
                ? themedColor(context, "igds_color_primary_button")
                : themedColor(context, "igds_color_primary_text");
        int bgColor = themedColor(context, "igds_color_secondary_button_background");
        if (bgColor == 0) {
            bgColor = InstagramUi.isDarkMode() ? 0xFF262626 : 0xFFEFEFEF;
        }

        chip.setTextColor(textColor);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(context, 16));
        chip.setBackground(bg);

        int padH = dp(context, 12);
        int padV = dp(context, 6);
        chip.setPadding(padH, padV, padH, padV);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.setMarginEnd(dp(context, 8));
        chip.setLayoutParams(lp);
        chip.setClickable(true);
        chip.setFocusable(true);
        return chip;
    }

    private static void updateSnapshotButtonCount(View bar, SessionState state) {
        View v = bar.findViewWithTag(SNAPSHOT_BTN_TAG);
        if (!(v instanceof TextView)) return;
        String baseLabel = state.listType == ListType.FOLLOWERS
                ? str("piko_follow_diff_btn_snapshot")
                : str("piko_follow_diff_btn_snapshot_short");
        ((TextView) v).setText(baseLabel + " (" + state.captured.size() + ")");
    }

    private enum DiffCategory {
        LEFT_FOLLOWERS,
        NEW_FOLLOWERS,
        REMOVED_FOLLOWING
    }

    private static void onTakeSnapshotAndCompare(Context context, SessionState state) {
        try {
            if (state.captured.isEmpty()) {
                Toast.makeText(context, str("piko_follow_diff_no_users_captured"), Toast.LENGTH_SHORT).show();
                return;
            }
            StoredSnapshot previous = FollowDiffStorage.saveSnapshot(
                    state.accountId, state.listType, state.captured);
            SnapshotDiff diff = FollowDiffEngine.computeDiff(previous.users, state.captured);
            logDebug("Saved snapshot listType=" + state.listType
                    + " prev=" + diff.previousCount + " curr=" + diff.currentCount
                    + " left=" + diff.left.size() + " added=" + diff.added.size());

            StringBuilder summary = new StringBuilder();
            summary.append(str("piko_follow_diff_snapshot_saved"))
                    .append("\n\n")
                    .append(formatCountsLine(diff.currentCount, diff.previousCount, previous.timestampMs));

            if (!diff.hasPreviousSnapshot) {
                summary.append("\n\n").append(str("piko_follow_diff_first_snapshot_hint"));
            } else {
                summary.append("\n\n")
                        .append(str("piko_follow_diff_btn_left")).append(": ").append(diff.left.size())
                        .append("\n")
                        .append(str("piko_follow_diff_btn_new")).append(": ").append(diff.added.size());
                if (diff.likelyPartialScan) {
                    summary.append("\n\n").append(str("piko_follow_diff_partial_scan_warning"));
                }
            }

            new AlertDialog.Builder(context)
                    .setTitle(str("piko_follow_diff_dialog_snapshot_title"))
                    .setMessage(summary.toString())
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        } catch (Exception e) {
            logError("Failed to save/compare snapshot", e);
        }
    }

    private static void onShowDiffCategory(Context context, SessionState state, DiffCategory category) {
        try {
            StoredSnapshot savedCurr = FollowDiffStorage.loadCurrent(state.accountId, state.listType);
            StoredSnapshot savedPrev = FollowDiffStorage.loadPrevious(state.accountId, state.listType);

            // If the user already took a snapshot in this session (live set == savedCurr),
            // compare savedPrev vs savedCurr; otherwise compare savedCurr vs live captured set.
            StoredSnapshot baseline;
            Map<String, UserEntry> currentMap;
            if (!savedCurr.isEmpty()
                    && savedCurr.users.keySet().equals(state.captured.keySet())
                    && !savedPrev.isEmpty()) {
                baseline = savedPrev;
                currentMap = savedCurr.users;
            } else {
                baseline = savedCurr;
                currentMap = state.captured;
            }

            SnapshotDiff diff = FollowDiffEngine.computeDiff(baseline.users, currentMap);
            if (!diff.hasPreviousSnapshot) {
                new AlertDialog.Builder(context)
                        .setTitle(titleFor(category))
                        .setMessage(str("piko_follow_diff_no_baseline_message"))
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
                return;
            }

            List<UserEntry> entries = (category == DiffCategory.NEW_FOLLOWERS) ? diff.added : diff.left;
            showUserListDialog(
                    context,
                    titleFor(category) + " (" + entries.size() + ")",
                    formatCountsLine(diff.currentCount, diff.previousCount, baseline.timestampMs),
                    diff.likelyPartialScan,
                    entries
            );
        } catch (Exception e) {
            logError("Failed to show diff category " + category, e);
        }
    }

    private static void onShowNotFollowingBack(Context context, SessionState state) {
        try {
            StoredSnapshot followersSnapshot = FollowDiffStorage.loadCurrent(
                    state.accountId, ListType.FOLLOWERS);
            List<UserEntry> nonFollowers = FollowDiffEngine.filterNotFollowingBack(
                    state.captured, followersSnapshot.users);

            String subtitle = str("piko_follow_diff_captured_count") + ": " + state.captured.size();
            showUserListDialog(
                    context,
                    str("piko_follow_diff_btn_not_following_back") + " (" + nonFollowers.size() + ")",
                    subtitle,
                    true,
                    nonFollowers
            );
        } catch (Exception e) {
            logError("Failed to show not-following-back list", e);
        }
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
                .append("  |  ")
                .append(str("piko_follow_diff_previous_count")).append(": ").append(previousCount);
        if (previousTimestampMs > 0L) {
            String formattedDate = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                    .format(new Date(previousTimestampMs));
            sb.append("\n").append(str("piko_follow_diff_last_snapshot")).append(": ").append(formattedDate);
        }
        return sb.toString();
    }

    private static void showUserListDialog(
            Context context,
            String title,
            String countsLine,
            boolean showPartialWarning,
            List<UserEntry> entries
    ) {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(context, 16);
        container.setPadding(pad, dp(context, 8), pad, dp(context, 8));

        TextView header = new TextView(context);
        header.setText(countsLine);
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        header.setTextColor(themedColor(context, "igds_color_secondary_text"));
        container.addView(header);

        if (showPartialWarning) {
            TextView warning = new TextView(context);
            warning.setText(str("piko_follow_diff_partial_scan_warning"));
            warning.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            warning.setTextColor(0xFFD97706);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            wlp.topMargin = dp(context, 6);
            warning.setLayoutParams(wlp);
            container.addView(warning);
        }

        if (entries.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText(str("piko_follow_diff_empty_list"));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            empty.setTextColor(themedColor(context, "igds_color_primary_text"));
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            elp.topMargin = dp(context, 12);
            empty.setLayoutParams(elp);
            container.addView(empty);
        } else {
            String[] labels = new String[entries.size()];
            for (int i = 0; i < entries.size(); i++) {
                UserEntry u = entries.get(i);
                labels[i] = (!u.fullName.isEmpty() && !u.fullName.equals(u.username))
                        ? u.displayHandle() + " (" + u.fullName + ")"
                        : u.displayHandle();
            }

            ListView listView = new ListView(context);
            listView.setAdapter(new android.widget.ArrayAdapter<>(
                    context, android.R.layout.simple_list_item_1, labels));
            listView.setOnItemClickListener((parent, view, position, id) -> {
                if (position >= 0 && position < entries.size()) {
                    copyToClipboard(context, entries.get(position).displayHandle());
                }
            });
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(context, 320)
            );
            llp.topMargin = dp(context, 10);
            listView.setLayoutParams(llp);
            container.addView(listView);
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(context)
                .setTitle(title)
                .setView(container)
                .setPositiveButton(android.R.string.ok, null);

        if (!entries.isEmpty()) {
            builder.setNeutralButton(str("piko_follow_diff_copy_all"), (dialog, which) -> {
                StringBuilder all = new StringBuilder();
                for (int i = 0; i < entries.size(); i++) {
                    if (i > 0) all.append('\n');
                    all.append(entries.get(i).displayHandle());
                }
                copyToClipboard(context, all.toString());
            });
        }

        builder.show();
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
        if (Pref.pikoDebug()) {
            Log.d(LOG_TAG, message);
        }
    }

    private static void logError(String message, Exception e) {
        Logger.printException(() -> "[" + LOG_TAG + "] " + message, e);
    }
}
