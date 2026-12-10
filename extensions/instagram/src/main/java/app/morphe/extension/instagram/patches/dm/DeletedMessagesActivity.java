/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.dm;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.PointF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.SparseBooleanArray;
import android.util.StateSet;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.MediaController;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;
import android.window.OnBackInvokedDispatcher;

import androidx.annotation.RequiresApi;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.constants.UI;
import app.morphe.extension.instagram.db.PikoMessageDb;
import app.morphe.extension.instagram.db.PikoMessageDb.DeletedMessage;
import app.morphe.extension.instagram.patches.dm.DeletedMessageSupport.ChatThread;
import app.morphe.extension.instagram.patches.dm.DeletedMessageSupport.MediaKind;
import app.morphe.extension.instagram.patches.download.DownloadUtils;
import app.morphe.extension.instagram.settings.ActivityHook;
import app.morphe.extension.instagram.settings.preference.widgets.InstagramPreferenceStyle;
import app.morphe.extension.instagram.settings.preference.widgets.InstagramSearchStyle;
import app.morphe.extension.instagram.utils.MediaUrls;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.ui.Dim;
import app.morphe.extension.shared.ui.SelectionCheck;

public final class DeletedMessagesActivity {

    private static final Map<Activity, Controller> sControllers = new WeakHashMap<>();

    private DeletedMessagesActivity() {}

    static boolean areAllSelected(int checkedCount, int itemCount) {
        return itemCount > 0 && checkedCount == itemCount;
    }

    static boolean shouldSelectAll(int checkedCount, int itemCount) {
        return !areAllSelected(checkedCount, itemCount);
    }

    static void refreshVisibleSelectionRows(ListView list, boolean selectionMode) {
        int firstPosition = list.getFirstVisiblePosition();
        for (int childIndex = 0; childIndex < list.getChildCount(); childIndex++) {
            int position = firstPosition + childIndex;
            if (position >= list.getCount()) break;
            View row = list.getChildAt(childIndex);
            SelectionCheck selectionView = row.findViewWithTag("selection");
            if (selectionView == null) continue;
            boolean checked = list.isItemChecked(position);
            selectionView.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
            selectionView.setChecked(checked);
            row.setActivated(checked);
        }
    }

    public static void setupOnActivity(Activity activity) {
        setupOnActivity(activity, null);
    }

    public static void setupOnActivity(Activity activity, String initialThreadId) {
        Controller existing;
        synchronized (sControllers) {
            existing = sControllers.get(activity);
        }
        if (existing != null) {
            existing.openInitialThreadIfPresent(initialThreadId);
            return;
        }
        Controller controller = new Controller(activity, initialThreadId);
        synchronized (sControllers) {
            sControllers.put(activity, controller);
        }
        if (activity.getApplication() != null) {
            activity.getApplication().registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityCreated(Activity a, Bundle b) {}
                @Override public void onActivityStarted(Activity a) {}
                @Override public void onActivityResumed(Activity a) {
                    if (a == activity) controller.resume();
                }
                @Override public void onActivityPaused(Activity a) {
                    if (a == activity && !a.isFinishing()) controller.hide();
                }
                @Override public void onActivityStopped(Activity a) {}
                @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
                @Override
                public void onActivityDestroyed(Activity a) {
                    if (a == activity) {
                        a.getApplication().unregisterActivityLifecycleCallbacks(this);
                        controller.destroy();
                        synchronized (sControllers) {
                            sControllers.remove(activity);
                        }
                    }
                }
            });
        }
    }

    static boolean isShowingOn(Activity activity) {
        synchronized (sControllers) {
            return sControllers.containsKey(activity);
        }
    }

    public static boolean handleBackPressed(Activity activity) {
        Controller controller;
        synchronized (sControllers) {
            controller = sControllers.get(activity);
        }
        if (controller != null && controller.canHandleInternalBack()) {
            controller.handleBack();
            return true;
        }
        return false;
    }

    private static final class Controller {
        private static final int[] AVATAR_COLORS = {
            0xFF5B5FC7, 0xFF0084FF, 0xFFD93069, 0xFF009688,
            0xFFE67E22, 0xFF7B1FA2, 0xFF2E7D32, 0xFF1976D2
        };

        private final Activity activity;
        private String pendingInitialThreadId;
        private boolean resumed;
        private boolean confirming;
        private final Handler mainHandler = new Handler(Looper.getMainLooper());

        private List<DeletedMessage> allMessages = new ArrayList<>();
        private List<ChatThread> threads = new ArrayList<>();
        private ChatThread activeThread;
        private List<DeletedMessage> chatMessages = new ArrayList<>();
        private DeletedMessage viewerMessage;

        private String searchQuery = "";
        private final Set<String> attemptedBackfillIds = new HashSet<>();
        private final Set<String> retriedAvatarSenders = new HashSet<>();
        private final WeakHashMap<ImageView, String> imageRequestKeys = new WeakHashMap<>();

        // Root & shared chrome
        private FrameLayout rootHost;
        private LinearLayout mainScreen;
        private View backAction;
        private FrameLayout toolbarAvatarSlot;
        private ImageView toolbarAvatarImage;
        private TextView toolbarAvatarMonogram;
        private LinearLayout toolbarTitleColumn;
        private TextView toolbarTitle;
        private TextView toolbarSubtitle;
        private View selectAllAction;
        private SelectionCheck selectAllCheck;
        private TextView cancelSelectionAction;
        private Button deleteAction;
        private boolean selectionMode;
        private boolean selectionToolbarVisible;

        // Inbox screen views
        private LinearLayout inboxControls;
        private EditText searchField;
        private ImageView clearSearchButton;
        private FrameLayout inboxContent;
        private ListView inboxList;
        private View emptyInboxView;
        private View noResultsView;
        private ThreadAdapter threadAdapter;

        // Chat thread screen views
        private FrameLayout chatContent;
        private ListView chatList;
        private ChatMessageAdapter chatAdapter;

        // Fullscreen media viewer views
        private FrameLayout viewerOverlay;
        private ImageView viewerImage;
        private VideoView viewerVideo;
        private ProgressBar viewerProgress;
        private LinearLayout viewerFallbackPanel;
        private TextView viewerFallbackMessage;
        private TextView viewerHeaderTitle;
        private TextView viewerHeaderSubtitle;

        // Inline voice playback state
        private MediaPlayer voicePlayer;
        private String playingVoiceMessageId;
        private boolean voicePrepared;
        private final Runnable voiceTicker = this::tickVoiceProgress;

        Controller(Activity activity, String initialThreadId) {
            this.activity = activity;
            this.pendingInitialThreadId = initialThreadId;
        }

        void openInitialThreadIfPresent(String threadId) {
            if (DeletedMessageSupport.isBlank(threadId)) return;
            this.pendingInitialThreadId = threadId;
            if (mainScreen != null) {
                reloadFromDb();
                tryOpenPendingThread();
            }
        }

        void hide() {
            resumed = false;
            stopVoicePlayback();
            if (viewerVideo != null && viewerVideo.isPlaying()) {
                try { viewerVideo.pause(); } catch (Exception ignored) {}
            }
            View content = activity.findViewById(android.R.id.content);
            if (content != null) content.setVisibility(View.INVISIBLE);
        }

        void destroy() {
            mainHandler.removeCallbacksAndMessages(null);
            stopVoicePlayback();
            stopVideoPlayback();
        }

        void close() {
            hide();
            activity.finish();
        }

        private boolean canAct() {
            return resumed && !InboxLock.mustConfirmToDisable();
        }

        void resume() {
            resumed = true;
            if (activity.isFinishing() || activity.isDestroyed() || confirming) return;
            confirming = true;
            InboxLock.confirmIfLocked(activity, () -> {
                confirming = false;
                if (!resumed || activity.isFinishing() || activity.isDestroyed()) return;
                if (mainScreen == null) {
                    setup();
                } else {
                    reloadFromDb();
                }
                View content = activity.findViewById(android.R.id.content);
                if (content != null) content.setVisibility(View.VISIBLE);
            }, this::close);
        }

        void setup() {
            activity.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER);
            InstagramPreferenceStyle.applySystemBarStyle(activity);

            rootHost = new FrameLayout(activity);
            rootHost.setBackgroundColor(InstagramPreferenceStyle.backgroundColor());

            mainScreen = new LinearLayout(activity);
            mainScreen.setOrientation(LinearLayout.VERTICAL);
            mainScreen.setBackgroundColor(InstagramPreferenceStyle.backgroundColor());

            mainScreen.addView(buildToolbar());
            inboxControls = buildInboxControls();
            mainScreen.addView(inboxControls);

            FrameLayout bodyStack = new FrameLayout(activity);
            inboxContent = buildInboxContent();
            chatContent = buildChatContent();
            chatContent.setVisibility(View.GONE);
            FrameLayout.LayoutParams match = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
            bodyStack.addView(inboxContent, match);
            bodyStack.addView(chatContent, match);
            mainScreen.addView(bodyStack, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

            deleteAction = buildDeleteButton();
            mainScreen.addView(deleteAction);

            viewerOverlay = buildViewerOverlay();
            viewerOverlay.setVisibility(View.GONE);

            rootHost.setOnApplyWindowInsetsListener((v, insets) -> {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
                return insets.consumeSystemWindowInsets();
            });

            rootHost.addView(mainScreen, match);
            rootHost.addView(viewerOverlay, match);

            registerBackHandlers();
            activity.setContentView(rootHost);

            reloadFromDb();
            tryOpenPendingThread();
        }

        private void tryOpenPendingThread() {
            if (DeletedMessageSupport.isBlank(pendingInitialThreadId)) return;
            String target = pendingInitialThreadId.trim();
            pendingInitialThreadId = null;
            for (ChatThread thread : threads) {
                if (target.equals(thread.threadId) || ("thread:" + target).equals(thread.threadKey)) {
                    openThread(thread);
                    return;
                }
            }
        }

        private void registerBackHandlers() {
            rootHost.setFocusableInTouchMode(true);
            rootHost.requestFocus();
            rootHost.setOnKeyListener((v, keyCode, event) -> {
                if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP
                        && canHandleInternalBack()) {
                    handleBack();
                    return true;
                }
                return false;
            });

            boolean backRegistered = false;
            if (activity instanceof androidx.activity.ComponentActivity) {
                try {
                    ((androidx.activity.ComponentActivity) activity).getOnBackPressedDispatcher().addCallback(
                            (androidx.lifecycle.LifecycleOwner) activity,
                            new androidx.activity.OnBackPressedCallback(true) {
                                @Override
                                public void handleOnBackPressed() {
                                    handleBack();
                                }
                            }
                    );
                    backRegistered = true;
                } catch (Throwable ignored) {
                }
            }

            if (!backRegistered && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Api33BackHelper.register(activity, this::handleBack);
            }
        }

        boolean canHandleInternalBack() {
            return viewerMessage != null || selectionMode || activeThread != null;
        }

        void handleBack() {
            if (viewerMessage != null) {
                closeMediaViewer();
            } else if (selectionMode) {
                cancelSelection();
            } else if (activeThread != null) {
                closeThread();
            } else {
                activity.finish();
            }
        }

        private int dp(int value) {
            return InstagramPreferenceStyle.dp(activity, value);
        }

        private LinearLayout buildToolbar() {
            LinearLayout toolbar = new LinearLayout(activity);
            toolbar.setOrientation(LinearLayout.HORIZONTAL);
            toolbar.setGravity(Gravity.CENTER_VERTICAL);
            toolbar.setBaselineAligned(false);
            toolbar.setBackgroundColor(InstagramPreferenceStyle.backgroundColor());
            toolbar.setPadding(dp(10), dp(6), dp(12), dp(6));
            toolbar.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            toolbar.setMinimumHeight(dp(52));

            ImageView back = new ImageView(activity);
            UI.setThemedIcon(back, UI.DRAWABLE_ARROW_BACK);
            back.setScaleType(ImageView.ScaleType.CENTER);
            LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(dp(40), dp(40));
            backParams.gravity = Gravity.CENTER_VERTICAL;
            backParams.rightMargin = dp(6);
            back.setLayoutParams(backParams);
            back.setOnClickListener(v -> handleBack());
            backAction = back;

            LinearLayout selectAll = new LinearLayout(activity);
            selectAll.setOrientation(LinearLayout.VERTICAL);
            selectAll.setGravity(Gravity.CENTER);
            selectAll.setMinimumWidth(Dim.dp48);
            selectAll.setMinimumHeight(Dim.dp48);
            selectAll.setVisibility(View.GONE);
            selectAll.setContentDescription(str("piko_all"));

            selectAllCheck = new SelectionCheck(
                    InstagramPreferenceStyle.dialogContext(activity), selectionControlDrawable());
            selectAll.addView(selectAllCheck, new LinearLayout.LayoutParams(Dim.dp48, Dim.dp48));

            TextView selectAllLabel = new TextView(activity);
            selectAllLabel.setText(str("piko_all"));
            selectAllLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            selectAllLabel.setTextColor(InstagramPreferenceStyle.primaryTextColor());
            selectAllLabel.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            labelParams.topMargin = -dp(10);
            selectAll.addView(selectAllLabel, labelParams);
            selectAll.setOnClickListener(v -> toggleAll());
            bindSelectionAccessibility(selectAll, selectAllCheck);
            selectAllAction = selectAll;

            // Avatar shown in chat-thread toolbar mode
            toolbarAvatarSlot = new FrameLayout(activity);
            toolbarAvatarSlot.setVisibility(View.GONE);
            toolbarAvatarImage = new ImageView(activity);
            toolbarAvatarImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
            toolbarAvatarMonogram = new TextView(activity);
            toolbarAvatarMonogram.setTextColor(Color.WHITE);
            toolbarAvatarMonogram.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            toolbarAvatarMonogram.setTypeface(null, Typeface.BOLD);
            toolbarAvatarMonogram.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams avMatch = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
            toolbarAvatarSlot.addView(toolbarAvatarMonogram, avMatch);
            toolbarAvatarSlot.addView(toolbarAvatarImage, avMatch);
            applyCircleClip(toolbarAvatarSlot);

            toolbarTitleColumn = new LinearLayout(activity);
            toolbarTitleColumn.setOrientation(LinearLayout.VERTICAL);
            toolbarTitleColumn.setGravity(Gravity.CENTER_VERTICAL);

            toolbarTitle = new TextView(activity);
            toolbarTitle.setText(str("piko_all_deleted_messages"));
            toolbarTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
            toolbarTitle.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            toolbarTitle.setIncludeFontPadding(false);
            toolbarTitle.setTextColor(InstagramPreferenceStyle.primaryTextColor());
            toolbarTitle.setMaxLines(1);
            toolbarTitle.setEllipsize(TextUtils.TruncateAt.END);

            toolbarSubtitle = new TextView(activity);
            toolbarSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            toolbarSubtitle.setIncludeFontPadding(false);
            toolbarSubtitle.setTextColor(InstagramPreferenceStyle.secondaryTextColor());
            toolbarSubtitle.setMaxLines(1);
            toolbarSubtitle.setEllipsize(TextUtils.TruncateAt.END);
            toolbarSubtitle.setVisibility(View.GONE);

            toolbarTitleColumn.addView(toolbarTitle, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            toolbarTitleColumn.addView(toolbarSubtitle, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            TextView cancelSelection = new TextView(activity);
            cancelSelection.setText(str("piko_cancel"));
            cancelSelection.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            cancelSelection.setTextColor(InstagramPreferenceStyle.primaryTextColor());
            cancelSelection.setGravity(Gravity.CENTER);
            cancelSelection.setMinWidth(Dim.dp48);
            cancelSelection.setPadding(Dim.dp8, 0, Dim.dp8, 0);
            cancelSelection.setVisibility(View.GONE);
            cancelSelection.setOnClickListener(v -> cancelSelection());
            cancelSelectionAction = cancelSelection;

            LinearLayout.LayoutParams titleColParams = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            titleColParams.gravity = Gravity.CENTER_VERTICAL;
            titleColParams.leftMargin = dp(4);
            toolbarTitleColumn.setLayoutParams(titleColParams);

            LinearLayout.LayoutParams avatarParams = new LinearLayout.LayoutParams(dp(34), dp(34));
            avatarParams.gravity = Gravity.CENTER_VERTICAL;
            avatarParams.rightMargin = dp(8);

            toolbar.addView(back);
            toolbar.addView(selectAll, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            toolbar.addView(toolbarAvatarSlot, avatarParams);
            toolbar.addView(toolbarTitleColumn);
            toolbar.addView(cancelSelection, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, Dim.dp48));
            return toolbar;
        }

        private LinearLayout buildInboxControls() {
            LinearLayout container = new LinearLayout(activity);
            container.setOrientation(LinearLayout.VERTICAL);

            // Search bar (matches InstantsVaultActivity / InstagramSearchStyle)
            LinearLayout bar = new LinearLayout(activity);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(InstagramPreferenceStyle.searchBackgroundColor());
            bg.setCornerRadius(dp(12));
            bar.setBackground(bg);

            ImageView icon = new ImageView(activity);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setPadding(dp(11), dp(14), dp(11), dp(14));
            UI.setThemedIcon(icon, UI.DRAWABLE_SEARCH, "igds_color_secondary_text");
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            bar.addView(icon, new LinearLayout.LayoutParams(dp(42), dp(44)));

            searchField = new EditText(activity);
            searchField.setSingleLine(true);
            searchField.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            searchField.setHint(str("piko_deleted_search_hint"));
            searchField.setHintTextColor(InstagramPreferenceStyle.secondaryTextColor());
            searchField.setTextColor(InstagramPreferenceStyle.primaryTextColor());
            searchField.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            searchField.setBackgroundColor(Color.TRANSPARENT);
            searchField.setPaddingRelative(0, dp(8), dp(8), dp(8));
            searchField.setTextDirection(View.TEXT_DIRECTION_LOCALE);
            searchField.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            InstagramSearchStyle.applyInputStyle(searchField);
            bar.addView(searchField, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            clearSearchButton = new ImageView(activity);
            clearSearchButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            clearSearchButton.setPadding(dp(10), dp(10), dp(10), dp(10));
            UI.setThemedIcon(clearSearchButton, UI.DRAWABLE_CLEAR, "igds_color_secondary_text");
            clearSearchButton.setVisibility(View.GONE);
            clearSearchButton.setOnClickListener(v -> {
                searchField.setText("");
                hideKeyboard();
            });
            bar.addView(clearSearchButton, new LinearLayout.LayoutParams(dp(40), dp(40)));

            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            barLp.setMargins(dp(12), 0, dp(12), dp(6));
            container.addView(bar, barLp);

            searchField.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void afterTextChanged(Editable s) {
                    InstagramSearchStyle.removeBackgroundSpans(s);
                    searchQuery = s.toString();
                    clearSearchButton.setVisibility(searchQuery.isEmpty() ? View.GONE : View.VISIBLE);
                    if (selectionMode && activeThread == null) cancelSelection();
                    refreshInbox();
                }
            });

            return container;
        }

        private FrameLayout buildInboxContent() {
            FrameLayout frame = new FrameLayout(activity);
            TextView empty = new TextView(activity);
            empty.setText(str("piko_no_deleted_messages"));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(24), dp(32), dp(24), dp(32));
            empty.setTextColor(InstagramPreferenceStyle.secondaryTextColor());
            emptyInboxView = empty;

            noResultsView = InstagramSearchStyle.createNoResultsView(activity);
            noResultsView.setVisibility(View.GONE);

            inboxList = new ListView(activity);
            threadAdapter = new ThreadAdapter();
            inboxList.setAdapter(threadAdapter);
            inboxList.setBackgroundColor(InstagramPreferenceStyle.backgroundColor());
            inboxList.setDivider(new ColorDrawable(UI.getThemedColour("igds_color_separator")));
            inboxList.setDividerHeight(1);
            inboxList.setChoiceMode(ListView.CHOICE_MODE_NONE);
            inboxList.setOnItemClickListener((parent, view, position, id) -> {
                if (!canAct()) return;
                if (selectionMode) {
                    updateSelectionUi();
                    return;
                }
                hideKeyboard();
                openThread(threads.get(position));
            });
            inboxList.setOnItemLongClickListener((parent, view, position, id) -> {
                if (!canAct()) return true;
                hideKeyboard();
                if (!selectionMode) {
                    selectionMode = true;
                    inboxList.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
                }
                inboxList.setItemChecked(position, true);
                updateSelectionUi();
                return true;
            });

            FrameLayout.LayoutParams match = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
            frame.addView(emptyInboxView, match);
            frame.addView(noResultsView, match);
            frame.addView(inboxList, match);
            return frame;
        }

        private FrameLayout buildChatContent() {
            FrameLayout frame = new FrameLayout(activity);
            chatList = new ListView(activity);
            chatAdapter = new ChatMessageAdapter();
            chatList.setAdapter(chatAdapter);
            chatList.setBackgroundColor(InstagramPreferenceStyle.backgroundColor());
            chatList.setDivider(null);
            chatList.setDividerHeight(0);
            chatList.setTranscriptMode(ListView.TRANSCRIPT_MODE_NORMAL);
            chatList.setChoiceMode(ListView.CHOICE_MODE_NONE);
            chatList.setPadding(0, dp(2), 0, dp(8));
            chatList.setClipToPadding(false);
            chatList.setOnItemClickListener((parent, view, position, id) -> {
                if (!canAct()) return;
                if (selectionMode) {
                    updateSelectionUi();
                    return;
                }
                onChatMessageTapped(chatMessages.get(position));
            });
            chatList.setOnItemLongClickListener((parent, view, position, id) -> {
                if (!canAct()) return true;
                if (!selectionMode) {
                    selectionMode = true;
                    chatList.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
                }
                chatList.setItemChecked(position, true);
                updateSelectionUi();
                return true;
            });
            frame.addView(chatList, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            return frame;
        }

        private Button buildDeleteButton() {
            Button btn = new Button(activity);
            btn.setText(str("piko_delete"));
            btn.setAllCaps(false);
            btn.setTextColor(UI.getThemedColour("igds_color_error_or_destructive"));
            btn.setBackgroundTintList(null);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(InstagramPreferenceStyle.pressedBackgroundColor());
            bg.setCornerRadius(Dim.dp24);
            btn.setBackground(new RippleDrawable(ColorStateList.valueOf(
                    InstagramPreferenceStyle.secondaryTextColor() & 0x00ffffff | 0x24000000),
                    bg, null));
            btn.setStateListAnimator(null);
            btn.setElevation(0);
            btn.setMinimumHeight(Dim.dp48);
            btn.setMinHeight(Dim.dp48);
            btn.setVisibility(View.GONE);
            btn.setOnClickListener(v -> confirmDeleteSelected());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(Dim.dp16, Dim.dp8, Dim.dp16, Dim.dp12);
            btn.setLayoutParams(lp);
            return btn;
        }

        private FrameLayout buildViewerOverlay() {
            FrameLayout overlay = new FrameLayout(activity);
            overlay.setBackgroundColor(Color.BLACK);
            overlay.setClickable(true);

            FrameLayout.LayoutParams mediaParams = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
            mediaParams.gravity = Gravity.CENTER;

            viewerImage = new ZoomableImageView(activity);
            viewerImage.setVisibility(View.GONE);
            overlay.addView(viewerImage, mediaParams);

            viewerVideo = new VideoView(activity);
            viewerVideo.setVisibility(View.GONE);
            FrameLayout.LayoutParams videoParams = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
            videoParams.gravity = Gravity.CENTER;
            overlay.addView(viewerVideo, videoParams);

            viewerProgress = new ProgressBar(activity);
            viewerProgress.setVisibility(View.GONE);
            FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
            progressParams.gravity = Gravity.CENTER;
            overlay.addView(viewerProgress, progressParams);

            // Fallback panel when media is an Instagram permalink or expired stream
            viewerFallbackPanel = new LinearLayout(activity);
            viewerFallbackPanel.setOrientation(LinearLayout.VERTICAL);
            viewerFallbackPanel.setGravity(Gravity.CENTER);
            viewerFallbackPanel.setPadding(dp(24), dp(24), dp(24), dp(24));
            viewerFallbackPanel.setVisibility(View.GONE);

            viewerFallbackMessage = new TextView(activity);
            viewerFallbackMessage.setTextColor(Color.WHITE);
            viewerFallbackMessage.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            viewerFallbackMessage.setGravity(Gravity.CENTER);
            viewerFallbackMessage.setPadding(dp(16), dp(10), dp(16), dp(10));
            GradientDrawable fallbackBg = new GradientDrawable();
            fallbackBg.setColor(0xAA000000);
            fallbackBg.setCornerRadius(dp(14));
            viewerFallbackMessage.setBackground(fallbackBg);
            viewerFallbackPanel.addView(viewerFallbackMessage);

            FrameLayout.LayoutParams fallbackParams = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
            fallbackParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            fallbackParams.bottomMargin = dp(40);
            overlay.addView(viewerFallbackPanel, fallbackParams);

            // Top overlay bar
            LinearLayout topBar = new LinearLayout(activity);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);
            topBar.setBackgroundColor(0x88000000);
            topBar.setPadding(dp(8), dp(10), dp(8), dp(10));

            ImageView closeViewer = new ImageView(activity);
            closeViewer.setImageDrawable(tintedDrawable(UI.DRAWABLE_ARROW_BACK, Color.WHITE));
            closeViewer.setPadding(dp(10), dp(10), dp(10), dp(10));
            closeViewer.setOnClickListener(v -> closeMediaViewer());
            topBar.addView(closeViewer, new LinearLayout.LayoutParams(dp(44), dp(44)));

            LinearLayout headerCol = new LinearLayout(activity);
            headerCol.setOrientation(LinearLayout.VERTICAL);
            headerCol.setPadding(dp(6), 0, dp(12), 0);
            viewerHeaderTitle = new TextView(activity);
            viewerHeaderTitle.setTextColor(Color.WHITE);
            viewerHeaderTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            viewerHeaderTitle.setTypeface(null, Typeface.BOLD);
            viewerHeaderTitle.setMaxLines(1);
            viewerHeaderTitle.setEllipsize(TextUtils.TruncateAt.END);
            viewerHeaderSubtitle = new TextView(activity);
            viewerHeaderSubtitle.setTextColor(0xFFCCCCCC);
            viewerHeaderSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            viewerHeaderSubtitle.setMaxLines(1);
            headerCol.addView(viewerHeaderTitle);
            headerCol.addView(viewerHeaderSubtitle);
            topBar.addView(headerCol, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
            barParams.gravity = Gravity.TOP;
            overlay.addView(topBar, barParams);

            return overlay;
        }

        private Drawable tintedDrawable(String name, int color) {
            try {
                Drawable d = app.morphe.extension.shared.ResourceUtils.getDrawable(name);
                if (d != null) {
                    d = d.mutate();
                    d.setTint(color);
                }
                return d;
            } catch (Throwable t) {
                return null;
            }
        }

        private void reloadFromDb() {
            allMessages = PikoMessageDb.getInstance(activity).getDeletedMessages();
            triggerAvatarBackfillIfNeeded();
            refreshInbox();
            if (activeThread != null) {
                ChatThread updated = null;
                for (ChatThread t : DeletedMessageSupport.buildThreads(allMessages, "", DeletedMessageSupport.FILTER_ALL)) {
                    if (t.threadKey.equals(activeThread.threadKey)) {
                        updated = t;
                        break;
                    }
                }
                if (updated == null) {
                    closeThread();
                } else {
                    activeThread = updated;
                    markThreadSeen(updated);
                    chatMessages = new ArrayList<>(updated.messages);
                    chatAdapter.notifyDataSetChanged();
                    updateToolbarHeader();
                }
            }
        }

        private void triggerAvatarBackfillIfNeeded() {
            List<String> missingSenderIds = new ArrayList<>();
            for (DeletedMessage m : allMessages) {
                if (DeletedMessageSupport.isBlank(m.senderId)) continue;
                boolean missingOrExpired = DeletedMessageSupport.isBlank(m.senderAvatarUrl)
                        || DeletedMessageSupport.isExpiredMediaUrl(m.senderAvatarUrl);
                if (missingOrExpired && attemptedBackfillIds.add(m.senderId)) {
                    missingSenderIds.add(m.senderId);
                }
            }
            if (!missingSenderIds.isEmpty()) {
                SavedMessagesHook.refreshUsersAsync(activity, missingSenderIds, true, this::reloadFromDb);
            }
        }

        private String primaryAvatarSenderId(ChatThread thread) {
            if (thread == null || thread.messages == null || thread.messages.isEmpty()) return null;
            for (int i = thread.messages.size() - 1; i >= 0; i--) {
                DeletedMessage m = thread.messages.get(i);
                if (!DeletedMessageSupport.isBlank(m.senderId)
                        && (DeletedMessageSupport.isBlank(m.viewerId) || !m.senderId.equals(m.viewerId))) {
                    return m.senderId;
                }
            }
            return thread.latestMessage != null ? thread.latestMessage.senderId : null;
        }

        private void refreshInbox() {
            threads = DeletedMessageSupport.buildThreads(
                    allMessages, searchQuery, DeletedMessageSupport.FILTER_ALL);
            threadAdapter.notifyDataSetChanged();
            boolean hasAny = !allMessages.isEmpty();
            inboxControls.setVisibility(activeThread == null && hasAny ? View.VISIBLE : View.GONE);
            emptyInboxView.setVisibility(!hasAny ? View.VISIBLE : View.GONE);
            noResultsView.setVisibility(hasAny && threads.isEmpty() ? View.VISIBLE : View.GONE);
            inboxList.setVisibility(threads.isEmpty() ? View.GONE : View.VISIBLE);
            updateSelectionUi();
        }

        private void openThread(ChatThread thread) {
            if (thread == null) return;
            cancelSelection();
            activeThread = thread;
            markThreadSeen(thread);
            threadAdapter.notifyDataSetChanged();
            chatMessages = new ArrayList<>(thread.messages);
            inboxControls.setVisibility(View.GONE);
            inboxContent.setVisibility(View.GONE);
            chatContent.setVisibility(View.VISIBLE);
            chatAdapter.notifyDataSetChanged();
            if (!chatMessages.isEmpty()) {
                chatList.post(() -> chatList.setSelection(chatMessages.size() - 1));
            }
            updateToolbarHeader();
            updateSelectionUi();
        }

        private void markThreadSeen(ChatThread thread) {
            if (thread == null || DeletedMessageSupport.isBlank(thread.threadKey)) return;
            try {
                long latestTs = thread.latestTimestampMs;
                if (thread.messages != null) {
                    for (DeletedMessage m : thread.messages) {
                        if (m.timestampMs > latestTs) latestTs = m.timestampMs;
                    }
                }
                int count = thread.messages != null ? thread.messages.size() : 0;
                activity.getSharedPreferences("piko_dm", Context.MODE_PRIVATE)
                        .edit()
                        .putInt("seen_count_" + thread.threadKey, count)
                        .putLong("seen_ts_" + thread.threadKey, latestTs)
                        .apply();
            } catch (Throwable ignored) {
            }
        }

        private int unseenCount(ChatThread thread) {
            if (thread == null || DeletedMessageSupport.isBlank(thread.threadKey)) return 0;
            try {
                android.content.SharedPreferences prefs =
                        activity.getSharedPreferences("piko_dm", Context.MODE_PRIVATE);
                int seenCount = prefs.getInt("seen_count_" + thread.threadKey, 0);
                long seenTs = prefs.getLong("seen_ts_" + thread.threadKey, 0L);
                return DeletedMessageSupport.unseenCountForThread(thread, seenCount, seenTs);
            } catch (Throwable ignored) {
                return 0;
            }
        }

        private void closeThread() {
            stopVoicePlayback();
            if (selectionMode) cancelSelection();
            activeThread = null;
            chatMessages = new ArrayList<>();
            if (chatAdapter != null) chatAdapter.notifyDataSetChanged();
            chatContent.setVisibility(View.GONE);
            inboxContent.setVisibility(View.VISIBLE);
            refreshInbox();
            updateToolbarHeader();
            updateSelectionUi();
        }

        private void updateToolbarHeader() {
            if (selectionMode) return;
            if (activeThread == null) {
                toolbarAvatarSlot.setVisibility(View.GONE);
                toolbarSubtitle.setVisibility(View.GONE);
                toolbarTitle.setText(str("piko_all_deleted_messages"));
                toolbarTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
            } else {
                toolbarAvatarSlot.setVisibility(View.VISIBLE);
                bindAvatar(toolbarAvatarImage, toolbarAvatarMonogram,
                        activeThread.avatarUrl, activeThread.title,
                        primaryAvatarSenderId(activeThread), dp(34));
                toolbarTitle.setText(activeThread.title);
                toolbarTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
                String sub = !activeThread.subtitle.isEmpty()
                        ? activeThread.subtitle + "  ·  " + String.format(Locale.getDefault(),
                                str("piko_deleted_count_badge"), chatMessages.size())
                        : String.format(Locale.getDefault(),
                                str("piko_deleted_count_badge"), chatMessages.size());
                toolbarSubtitle.setText(sub);
                toolbarSubtitle.setVisibility(View.VISIBLE);
            }
        }

        private ListView currentListView() {
            return activeThread != null ? chatList : inboxList;
        }

        private int currentListCount() {
            return activeThread != null ? chatMessages.size() : threads.size();
        }

        void cancelSelection() {
            selectionMode = false;
            if (inboxList != null) {
                inboxList.clearChoices();
                inboxList.setChoiceMode(ListView.CHOICE_MODE_NONE);
            }
            if (chatList != null) {
                chatList.clearChoices();
                chatList.setChoiceMode(ListView.CHOICE_MODE_NONE);
            }
            updateSelectionUi();
        }

        private void toggleAll() {
            ListView list = currentListView();
            int count = currentListCount();
            boolean checked = shouldSelectAll(list.getCheckedItemCount(), count);
            for (int i = 0; i < count; i++) {
                list.setItemChecked(i, checked);
            }
            updateSelectionUi();
        }

        private void updateSelectionUi() {
            ListView list = currentListView();
            int count = currentListCount();
            int checkedCount = list != null ? list.getCheckedItemCount() : 0;
            boolean selecting = selectionMode;
            boolean hasSelection = checkedCount > 0;
            if (selectionToolbarVisible != selecting) {
                applySelectionToolbarLayout(selecting);
                selectionToolbarVisible = selecting;
            }
            if (selecting) {
                toolbarAvatarSlot.setVisibility(View.GONE);
                toolbarSubtitle.setVisibility(View.GONE);
                toolbarTitle.setText(String.format(Locale.getDefault(), str("piko_selected_count"), checkedCount));
            } else {
                updateToolbarHeader();
            }
            backAction.setVisibility(selecting ? View.GONE : View.VISIBLE);
            selectAllAction.setVisibility(selecting ? View.VISIBLE : View.GONE);
            selectAllCheck.setChecked(areAllSelected(checkedCount, count));
            cancelSelectionAction.setVisibility(selecting ? View.VISIBLE : View.GONE);
            deleteAction.setVisibility(selecting ? View.VISIBLE : View.GONE);
            deleteAction.setEnabled(hasSelection);
            deleteAction.setAlpha(hasSelection ? 1f : 0.5f);
            if (list != null) refreshVisibleSelectionRows(list, selecting);
        }

        private void applySelectionToolbarLayout(boolean selecting) {
            LinearLayout toolbar = (LinearLayout) toolbarTitleColumn.getParent();
            if (!selecting) {
                toolbar.setGravity(Gravity.CENTER_VERTICAL);
                toolbar.setPadding(dp(10), dp(6), dp(12), dp(6));
                toolbar.setMinimumHeight(dp(52));
                toolbar.getLayoutParams().height = LinearLayout.LayoutParams.WRAP_CONTENT;
                toolbar.requestLayout();
                LinearLayout.LayoutParams colParams = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                colParams.gravity = Gravity.CENTER_VERTICAL;
                colParams.leftMargin = dp(4);
                toolbarTitleColumn.setLayoutParams(colParams);
                toolbarTitle.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                return;
            }

            toolbar.setGravity(Gravity.TOP);
            toolbar.setPadding(Dim.dp8, dp(6), Dim.dp16, dp(6));
            toolbar.setMinimumHeight(dp(64));
            toolbar.getLayoutParams().height = LinearLayout.LayoutParams.WRAP_CONTENT;
            toolbar.requestLayout();
            LinearLayout.LayoutParams colParams = (LinearLayout.LayoutParams) toolbarTitleColumn.getLayoutParams();
            colParams.height = Dim.dp48;
            colParams.gravity = Gravity.TOP;
            colParams.leftMargin = dp(10);
            toolbarTitleColumn.setLayoutParams(colParams);
            toolbarTitle.setGravity(Gravity.CENTER_VERTICAL);
        }

        private void confirmDeleteSelected() {
            ListView list = currentListView();
            SparseBooleanArray checked = list.getCheckedItemPositions();
            ArrayList<String> selectedIds = new ArrayList<>();
            if (activeThread != null) {
                for (int i = 0; i < chatMessages.size(); i++) {
                    if (checked.get(i)) selectedIds.add(chatMessages.get(i).messageId);
                }
            } else {
                for (int i = 0; i < threads.size(); i++) {
                    if (checked.get(i)) {
                        for (DeletedMessage m : threads.get(i).messages) {
                            selectedIds.add(m.messageId);
                        }
                    }
                }
            }
            if (selectedIds.isEmpty()) return;

            String prompt = String.format(Locale.getDefault(),
                    str("piko_delete_selected_confirm"), selectedIds.size());
            new AlertDialog.Builder(InstagramPreferenceStyle.dialogContext(activity))
                    .setMessage(prompt)
                    .setPositiveButton(str("piko_delete"), (dialog, which) -> {
                        if (!canAct()) return;
                        PikoMessageDb.getInstance(activity).deleteSaved(selectedIds);
                        cancelSelection();
                        reloadFromDb();
                    })
                    .setNegativeButton(str("piko_cancel"), null)
                    .show();
        }

        private void onChatMessageTapped(DeletedMessage msg) {
            if (msg == null) return;
            MediaKind kind = DeletedMessageSupport.classify(msg);
            String url = msg.effectiveMediaUrl();
            if (kind == MediaKind.VOICE) {
                if (url != null) {
                    toggleVoicePlayback(msg);
                } else {
                    Toast.makeText(activity, str("piko_media_not_available"), Toast.LENGTH_SHORT).show();
                }
                return;
            }
            if (url != null) {
                if (kind == MediaKind.IMAGE || kind == MediaKind.GIF
                        || kind == MediaKind.VIDEO || kind == MediaKind.REEL
                        || kind == MediaKind.POST || kind == MediaKind.STORY) {
                    openMediaViewer(msg);
                } else if (!DeletedMessageSupport.isBlank(msg.effectiveText())) {
                    showFullTextDialog(msg);
                } else if (DeletedMessageSupport.isInstagramPermalink(url)) {
                    openMediaViewer(msg);
                } else {
                    Utils.setClipboard(url);
                    Utils.showToastShort(str("piko_copied_text"));
                }
                return;
            }
            if (kind != MediaKind.TEXT) {
                Toast.makeText(activity, str("piko_media_not_available"), Toast.LENGTH_SHORT).show();
                return;
            }
            showFullTextDialog(msg);
        }

        private void showFullTextDialog(DeletedMessage msg) {
            String fullText = msg.effectiveText();
            if (DeletedMessageSupport.isBlank(fullText)) return;

            Context ctx = InstagramPreferenceStyle.dialogContext(activity);
            ScrollView scroll = new ScrollView(ctx);
            scroll.setPadding(dp(20), dp(14), dp(20), dp(8));

            TextView tv = new TextView(ctx);
            tv.setText(fullText);
            tv.setTextIsSelectable(true);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tv.setTextColor(InstagramPreferenceStyle.primaryTextColor());
            tv.setLineSpacing(0f, 1.2f);
            scroll.addView(tv);

            new AlertDialog.Builder(ctx)
                    .setTitle(DeletedMessageSupport.senderHandle(msg)
                            + "  ·  " + DeletedMessageSupport.formatMessageTime(activity, msg.timestampMs))
                    .setView(scroll)
                    .setPositiveButton(str("piko_copy_text"), (d, w) -> {
                        Utils.setClipboard(fullText);
                        Utils.showToastShort(str("piko_copied_text"));
                    })
                    .setNeutralButton(str("piko_delete"), (d, w) -> {
                        List<String> ids = new ArrayList<>();
                        ids.add(msg.messageId);
                        PikoMessageDb.getInstance(activity).deleteSaved(ids);
                        reloadFromDb();
                    })
                    .setNegativeButton(str("piko_close"), null)
                    .show();
        }

        private void openMediaViewer(DeletedMessage msg) {
            if (msg == null) return;
            String url = msg.effectiveMediaUrl();
            if (url == null) {
                Toast.makeText(activity, str("piko_media_not_available"), Toast.LENGTH_SHORT).show();
                return;
            }
            stopVoicePlayback();
            stopVideoPlayback();
            viewerMessage = msg;
            viewerOverlay.setVisibility(View.VISIBLE);

            viewerHeaderTitle.setText(DeletedMessageSupport.senderHandle(msg));
            viewerHeaderSubtitle.setText(DeletedMessageSupport.mediaKindName(msg)
                    + "  ·  " + DeletedMessageSupport.formatMessageTime(activity, msg.timestampMs));

            boolean isPermalink = DeletedMessageSupport.isInstagramPermalink(url);
            MediaKind kind = DeletedMessageSupport.classify(msg);
            boolean isVideoStream = !isPermalink && (kind == MediaKind.VIDEO || kind == MediaKind.REEL
                    || MediaUrls.isVideo(url));

            viewerImage.setVisibility(View.GONE);
            viewerVideo.setVisibility(View.GONE);
            viewerFallbackPanel.setVisibility(View.GONE);
            viewerProgress.setVisibility(View.VISIBLE);

            if (isVideoStream) {
                playVideoInViewer(msg, url, msg.effectiveThumbUrl());
            } else if (isPermalink) {
                if (kind == MediaKind.REEL && openInstagramPermalinkInApp(url)) {
                    viewerOverlay.setVisibility(View.GONE);
                    viewerMessage = null;
                    viewerProgress.setVisibility(View.GONE);
                    return;
                }
                showPermalinkMediaInViewer(msg, url, kind == MediaKind.REEL || kind == MediaKind.VIDEO);
            } else {
                showImageInViewer(msg, url, false);
            }
        }

        private boolean openInstagramPermalinkInApp(String url) {
            if (url == null) return false;
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                intent.setPackage(activity.getPackageName());
                activity.startActivity(intent);
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }

        private void showPermalinkMediaInViewer(DeletedMessage msg, String permalink, boolean preferVideo) {
            viewerImage.setVisibility(View.VISIBLE);
            if (viewerImage instanceof ZoomableImageView) {
                ((ZoomableImageView) viewerImage).resetZoom();
            }
            viewerImage.setImageBitmap(null);
            imageRequestKeys.put(viewerImage, permalink);

            String existingThumb = msg.effectiveThumbUrl();
            if (existingThumb != null) {
                DeletedMediaLoader.loadImage(activity, existingThumb, 1080, new DeletedMediaLoader.Callback() {
                    @Override
                    public void onLoaded(Bitmap bitmap) {
                        if (viewerMessage == msg && permalink.equals(imageRequestKeys.get(viewerImage))) {
                            viewerImage.setImageBitmap(bitmap);
                            if (!preferVideo) viewerProgress.setVisibility(View.GONE);
                        }
                    }
                });
            }

            DeletedMediaLoader.loadInstagramPermalinkMedia(activity, msg.messageId, permalink, 1080,
                    new DeletedMediaLoader.PermalinkCallback() {
                        @Override
                        public void onResolved(Bitmap coverBitmap, String videoUrl) {
                            if (viewerMessage != msg || !permalink.equals(imageRequestKeys.get(viewerImage))) return;
                            if (preferVideo && videoUrl != null) {
                                viewerImage.setVisibility(View.GONE);
                                playVideoInViewer(msg, videoUrl, coverBitmap);
                                return;
                            }
                            viewerProgress.setVisibility(View.GONE);
                            if (coverBitmap != null) {
                                viewerImage.setImageBitmap(coverBitmap);
                                String caption = msg.effectiveText();
                                if (!DeletedMessageSupport.isBlank(caption)) {
                                    showViewerFallback(msg, caption);
                                }
                            } else if (videoUrl != null) {
                                viewerImage.setVisibility(View.GONE);
                                playVideoInViewer(msg, videoUrl, (Bitmap) null);
                            } else {
                                showViewerFallback(msg, str("piko_media_not_available"));
                            }
                        }

                        @Override
                        public void onFailed() {
                            if (viewerMessage != msg || !permalink.equals(imageRequestKeys.get(viewerImage))) return;
                            viewerProgress.setVisibility(View.GONE);
                            if (viewerImage.getDrawable() == null) {
                                showViewerFallback(msg, str("piko_media_not_available"));
                            }
                        }
                    });
        }

        private void showImageInViewer(DeletedMessage msg, String imageUrl, boolean isPermalink) {
            viewerImage.setVisibility(View.VISIBLE);
            if (viewerImage instanceof ZoomableImageView) {
                ((ZoomableImageView) viewerImage).resetZoom();
            }
            viewerImage.setImageBitmap(null);
            imageRequestKeys.put(viewerImage, imageUrl);
            DeletedMediaLoader.loadImage(activity, imageUrl, 1080, new DeletedMediaLoader.Callback() {
                @Override
                public void onLoaded(Bitmap bitmap) {
                    if (viewerMessage != msg || !imageUrl.equals(imageRequestKeys.get(viewerImage))) return;
                    viewerProgress.setVisibility(View.GONE);
                    viewerImage.setImageBitmap(bitmap);
                    String caption = msg.effectiveText();
                    if (!DeletedMessageSupport.isBlank(caption)) {
                        showViewerFallback(msg, caption);
                    }
                }

                @Override
                public void onFailed() {
                    if (viewerMessage != msg || !imageUrl.equals(imageRequestKeys.get(viewerImage))) return;
                    viewerProgress.setVisibility(View.GONE);
                    String reason = DeletedMessageSupport.isExpiredMediaUrl(imageUrl)
                            ? str("piko_media_expired")
                            : str("piko_media_not_available");
                    showViewerFallback(msg, reason);
                }
            });
        }

        private void playVideoInViewer(DeletedMessage msg, String videoUrl, String fallbackThumbUrl) {
            playVideoInViewerInternal(msg, videoUrl, fallbackThumbUrl, null);
        }

        private void playVideoInViewer(DeletedMessage msg, String videoUrl, Bitmap fallbackBitmap) {
            playVideoInViewerInternal(msg, videoUrl, null, fallbackBitmap);
        }

        private void playVideoInViewerInternal(DeletedMessage msg, String videoUrl,
                                               String fallbackThumbUrl, Bitmap fallbackBitmap) {
            viewerVideo.setVisibility(View.VISIBLE);
            MediaController controller = new MediaController(activity);
            controller.setAnchorView(viewerVideo);
            viewerVideo.setMediaController(controller);
            viewerVideo.setOnPreparedListener(mp -> {
                if (viewerMessage != msg) return;
                viewerProgress.setVisibility(View.GONE);
                mp.setLooping(true);
                viewerVideo.start();
            });
            viewerVideo.setOnErrorListener((mp, what, extra) -> {
                if (viewerMessage != msg) return true;
                viewerProgress.setVisibility(View.GONE);
                viewerVideo.setVisibility(View.GONE);
                if (fallbackBitmap != null && !fallbackBitmap.isRecycled()) {
                    viewerImage.setVisibility(View.VISIBLE);
                    viewerImage.setImageBitmap(fallbackBitmap);
                } else if (fallbackThumbUrl != null) {
                    showImageInViewer(msg, fallbackThumbUrl, false);
                } else {
                    showViewerFallback(msg, DeletedMessageSupport.isExpiredMediaUrl(videoUrl)
                            ? str("piko_media_expired")
                            : str("piko_media_not_available"));
                }
                return true;
            });
            try {
                viewerVideo.setVideoURI(Uri.parse(MediaUrls.forViewing(videoUrl)));
            } catch (Exception e) {
                viewerProgress.setVisibility(View.GONE);
                if (fallbackBitmap != null && !fallbackBitmap.isRecycled()) {
                    viewerImage.setVisibility(View.VISIBLE);
                    viewerImage.setImageBitmap(fallbackBitmap);
                } else {
                    showViewerFallback(msg, str("piko_media_not_available"));
                }
            }
        }

        private void showViewerFallback(DeletedMessage msg, String text) {
            viewerFallbackMessage.setText(text);
            viewerFallbackPanel.setVisibility(View.VISIBLE);
        }

        private void closeMediaViewer() {
            stopVideoPlayback();
            viewerMessage = null;
            if (viewerImage != null) {
                viewerImage.setImageBitmap(null);
                imageRequestKeys.remove(viewerImage);
            }
            viewerOverlay.setVisibility(View.GONE);
        }

        private void stopVideoPlayback() {
            if (viewerVideo != null) {
                try {
                    viewerVideo.stopPlayback();
                } catch (Exception ignored) {
                }
                viewerVideo.setVisibility(View.GONE);
            }
        }

        private void toggleVoicePlayback(DeletedMessage msg) {
            String url = msg.effectiveMediaUrl();
            if (url == null) return;
            if (msg.messageId.equals(playingVoiceMessageId) && voicePlayer != null) {
                try {
                    if (voicePlayer.isPlaying()) {
                        voicePlayer.pause();
                        mainHandler.removeCallbacks(voiceTicker);
                    } else if (voicePrepared) {
                        voicePlayer.start();
                        mainHandler.post(voiceTicker);
                    }
                    refreshVisibleVoiceRows();
                    return;
                } catch (Exception ignored) {
                }
            }

            stopVoicePlayback();
            playingVoiceMessageId = msg.messageId;
            voicePrepared = false;
            MediaPlayer mp = new MediaPlayer();
            voicePlayer = mp;
            try {
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build());
                mp.setDataSource(MediaUrls.forViewing(url));
                mp.setOnPreparedListener(player -> {
                    if (voicePlayer != player) return;
                    voicePrepared = true;
                    player.start();
                    mainHandler.post(voiceTicker);
                    refreshVisibleVoiceRows();
                });
                mp.setOnCompletionListener(player -> {
                    if (voicePlayer != player) return;
                    stopVoicePlayback();
                    refreshVisibleVoiceRows();
                });
                mp.setOnErrorListener((player, what, extra) -> {
                    if (voicePlayer != player) return true;
                    stopVoicePlayback();
                    refreshVisibleVoiceRows();
                    Toast.makeText(activity,
                            DeletedMessageSupport.isExpiredMediaUrl(url)
                                    ? str("piko_media_expired")
                                    : str("piko_media_not_available"),
                            Toast.LENGTH_SHORT).show();
                    return true;
                });
                mp.prepareAsync();
                refreshVisibleVoiceRows();
            } catch (Exception e) {
                stopVoicePlayback();
                Toast.makeText(activity, str("piko_media_not_available"), Toast.LENGTH_SHORT).show();
            }
        }

        private void stopVoicePlayback() {
            mainHandler.removeCallbacks(voiceTicker);
            playingVoiceMessageId = null;
            voicePrepared = false;
            if (voicePlayer != null) {
                try {
                    voicePlayer.stop();
                } catch (Exception ignored) {
                }
                try {
                    voicePlayer.release();
                } catch (Exception ignored) {
                }
                voicePlayer = null;
            }
        }

        private void tickVoiceProgress() {
            if (voicePlayer == null || !voicePrepared) return;
            refreshVisibleVoiceRows();
            try {
                if (voicePlayer.isPlaying()) {
                    mainHandler.postDelayed(voiceTicker, 250);
                }
            } catch (Exception ignored) {
            }
        }

        private void refreshVisibleVoiceRows() {
            if (chatList == null) return;
            for (int i = 0; i < chatList.getChildCount(); i++) {
                View row = chatList.getChildAt(i);
                Object tag = row.getTag();
                if (!(tag instanceof ChatViewHolder)) continue;
                ChatViewHolder holder = (ChatViewHolder) tag;
                if (holder.boundMessage != null
                        && DeletedMessageSupport.classify(holder.boundMessage) == MediaKind.VOICE) {
                    bindVoiceControls(holder, holder.boundMessage);
                }
            }
        }

        private void bindVoiceControls(ChatViewHolder holder, DeletedMessage msg) {
            boolean active = msg.messageId.equals(playingVoiceMessageId) && voicePlayer != null;
            boolean playing = false;
            int pos = 0;
            int dur = 0;
            if (active && voicePrepared) {
                try {
                    playing = voicePlayer.isPlaying();
                    pos = voicePlayer.getCurrentPosition();
                    dur = Math.max(voicePlayer.getDuration(), 0);
                } catch (Exception ignored) {
                }
            }
            holder.voicePlayButton.setText(playing ? "⏸" : "▶");
            if (dur > 0) {
                holder.voiceSeekBar.setMax(dur);
                holder.voiceSeekBar.setProgress(Math.min(pos, dur));
                holder.voiceDuration.setText(DeletedMessageSupport.formatDurationMs(pos)
                        + " / " + DeletedMessageSupport.formatDurationMs(dur));
            } else {
                holder.voiceSeekBar.setMax(100);
                holder.voiceSeekBar.setProgress(0);
                holder.voiceDuration.setText(active ? "..." : str("piko_media_voice"));
            }
        }

        private void downloadMessageMedia(DeletedMessage msg) {
            String url = msg.effectiveMediaUrl();
            if (url == null) return;
            try {
                String fileName = "piko_" + msg.messageId
                        + DeletedMessageSupport.guessExtension(url, msg.messageType);
                DownloadUtils.downloadMediaUrl(activity, url, Constants.DEFAULT_DM_FOLDER, fileName);
            } catch (Exception e) {
                Logger.printException(() -> "downloadMessageMedia: ", e);
            }
        }

        private void openMediaTarget(DeletedMessage msg) {
            String url = msg.effectiveMediaUrl();
            if (url == null) return;
            Uri uri = Uri.parse(url);
            String scheme = uri.getScheme();
            if (scheme == null || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
                return;
            }
            boolean igLink = DeletedMessageSupport.isInstagramPermalink(url);
            boolean opened = false;
            if (igLink) {
                try {
                    activity.startActivity(new Intent(Intent.ACTION_VIEW, uri)
                            .setPackage("com.instagram.android"));
                    opened = true;
                } catch (Exception ignored) {
                }
            }
            if (!opened) {
                MediaKind kind = DeletedMessageSupport.classify(msg);
                boolean isAudio = kind == MediaKind.VOICE;
                boolean isVideo = kind == MediaKind.VIDEO || kind == MediaKind.REEL || MediaUrls.isVideo(url);
                boolean isImage = !igLink && !isAudio && !isVideo
                        && (kind == MediaKind.IMAGE || kind == MediaKind.GIF);
                if (isImage) {
                    ActivityHook.handleUrlIntent(false, url);
                } else {
                    Intent i = new Intent(Intent.ACTION_VIEW, uri);
                    if (isAudio) i.setDataAndType(uri, "audio/*");
                    else if (isVideo && !igLink) i.setDataAndType(uri, "video/*");
                    activity.startActivity(Intent.createChooser(i, null));
                }
            }
        }

        private void showMediaOptions(DeletedMessage msg) {
            String url = msg.effectiveMediaUrl();
            if (url == null) return;
            try {
                MediaKind kind = DeletedMessageSupport.classify(msg);
                boolean isAudio = kind == MediaKind.VOICE;
                boolean isVideo = kind == MediaKind.VIDEO || kind == MediaKind.REEL || MediaUrls.isVideo(url);
                boolean isShare = DeletedMessageSupport.isInstagramPermalink(url);
                String text = msg.effectiveText();
                boolean hasText = !DeletedMessageSupport.isBlank(text);

                List<String> labels = new ArrayList<>();
                List<Runnable> actions = new ArrayList<>();

                if (!isShare) {
                    labels.add(str("piko_download_current_media"));
                    actions.add(() -> downloadMessageMedia(msg));
                }
                labels.add(isShare ? str("piko_open_share_in_instagram")
                        : isAudio ? str("piko_open_voice_with_player")
                        : isVideo ? str("piko_open_video_externally")
                        : str("piko_open_image_externally"));
                actions.add(() -> openMediaTarget(msg));

                labels.add(str("piko_copy_media_link"));
                actions.add(() -> {
                    Utils.setClipboard(MediaUrls.forViewing(url));
                    Utils.showToastShort(str("piko_copied_media_link"));
                });

                if (hasText) {
                    labels.add(str("piko_copy_text"));
                    actions.add(() -> {
                        Utils.setClipboard(text);
                        Utils.showToastShort(str("piko_copied_text"));
                    });
                }

                new AlertDialog.Builder(InstagramPreferenceStyle.dialogContext(activity))
                        .setTitle(str("piko_download_options"))
                        .setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
                            if (!canAct()) return;
                            try {
                                actions.get(which).run();
                            } catch (Exception e) {
                                Logger.printException(() -> "showMediaOptions action: ", e);
                            }
                        })
                        .show();
            } catch (Exception e) {
                Logger.printException(() -> "showMediaOptions: ", e);
            }
        }

        private void hideKeyboard() {
            if (searchField == null) return;
            searchField.clearFocus();
            InputMethodManager imm = (InputMethodManager)
                    activity.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(searchField.getWindowToken(), 0);
        }

        private void bindAvatar(ImageView image, TextView monogram, String avatarUrl,
                                String label, String senderId, int sizePx) {
            if (image == null || monogram == null) return;
            String cleanLabel = label != null ? label.replaceFirst("^@", "").trim() : "";
            String letter = cleanLabel.isEmpty() ? "?" : cleanLabel.substring(0, 1).toUpperCase(Locale.ROOT);
            int color = AVATAR_COLORS[Math.abs((label != null ? label : "?").hashCode()) % AVATAR_COLORS.length];
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(color);
            monogram.setBackground(circle);
            monogram.setText(letter);
            monogram.setVisibility(View.VISIBLE);

            image.setImageBitmap(null);
            image.setVisibility(View.GONE);
            if (avatarUrl == null || !avatarUrl.startsWith("http")) {
                imageRequestKeys.remove(image);
                return;
            }
            imageRequestKeys.put(image, avatarUrl);

            DeletedMediaLoader.loadImage(activity, avatarUrl, Math.max(96, sizePx * 2),
                    new DeletedMediaLoader.Callback() {
                        @Override
                        public void onLoaded(Bitmap bitmap) {
                            if (avatarUrl.equals(imageRequestKeys.get(image))) {
                                image.setImageBitmap(bitmap);
                                image.setVisibility(View.VISIBLE);
                                monogram.setVisibility(View.INVISIBLE);
                            }
                        }

                        @Override
                        public void onFailed() {
                            if (!DeletedMessageSupport.isBlank(senderId) && retriedAvatarSenders.add(senderId)) {
                                SavedMessagesHook.refreshUsersAsync(
                                        activity, java.util.Collections.singletonList(senderId), true,
                                        () -> {
                                            if (!activity.isFinishing()) reloadFromDb();
                                        });
                            }
                        }
                    });
        }

        private static void applyCircleClip(View view) {
            view.setClipToOutline(true);
            view.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline outline) {
                    outline.setOval(0, 0, v.getWidth(), v.getHeight());
                }
            });
        }

        private static void applyRoundedClip(View view, int radiusPx) {
            view.setClipToOutline(true);
            view.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline outline) {
                    outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radiusPx);
                }
            });
        }

        private Drawable rowBackground() {
            int background = chatList != null && chatContent != null && chatContent.getVisibility() == View.VISIBLE
                    ? (UI.isDarkMode() ? 0xFF000000 : 0xFFFFFFFF)
                    : InstagramPreferenceStyle.backgroundColor();
            int highlight = InstagramPreferenceStyle.pressedBackgroundColor();
            StateListDrawable content = new StateListDrawable();
            content.addState(new int[]{android.R.attr.state_activated}, new ColorDrawable(highlight));
            content.addState(StateSet.WILD_CARD, new ColorDrawable(background));
            return new RippleDrawable(ColorStateList.valueOf(highlight), content, null);
        }

        private Drawable bubbleBackground() {
            boolean dark = UI.isDarkMode();
            int fill = dark ? 0xFF262626 : 0xFFEFEFEF;
            int selectedFill = InstagramPreferenceStyle.pressedBackgroundColor();
            GradientDrawable normal = new GradientDrawable();
            normal.setColor(fill);
            normal.setCornerRadius(dp(20));
            GradientDrawable activated = new GradientDrawable();
            activated.setColor(selectedFill);
            activated.setCornerRadius(dp(20));
            StateListDrawable states = new StateListDrawable();
            states.addState(new int[]{android.R.attr.state_activated}, activated);
            states.addState(StateSet.WILD_CARD, normal);
            return states;
        }

        private Drawable selectionControlDrawable() {
            TypedArray attributes = InstagramPreferenceStyle.dialogContext(activity)
                    .obtainStyledAttributes(new int[]{android.R.attr.listChoiceIndicatorMultiple});
            try {
                return attributes.getDrawable(0);
            } finally {
                attributes.recycle();
            }
        }

        private void bindSelectionAccessibility(View view, SelectionCheck check) {
            view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    if (selectionMode) info.setClassName("android.widget.CheckBox");
                    info.setCheckable(selectionMode);
                    info.setChecked(selectionMode && check.isChecked());
                }
            });
        }

        private static final class ThreadViewHolder {
            final LinearLayout row;
            final SelectionCheck selectionView;
            final ImageView avatarImage;
            final TextView avatarMonogram;
            final TextView titleView;
            final TextView timeView;
            final TextView snippetView;
            final TextView countBadge;

            ThreadViewHolder(LinearLayout row, SelectionCheck selectionView, ImageView avatarImage,
                             TextView avatarMonogram, TextView titleView, TextView timeView,
                             TextView snippetView, TextView countBadge) {
                this.row = row;
                this.selectionView = selectionView;
                this.avatarImage = avatarImage;
                this.avatarMonogram = avatarMonogram;
                this.titleView = titleView;
                this.timeView = timeView;
                this.snippetView = snippetView;
                this.countBadge = countBadge;
            }
        }

        // --- Screen 1: Deleted Chats Inbox Adapter ---
        private class ThreadAdapter extends BaseAdapter {
            @Override public int getCount() { return threads.size(); }
            @Override public Object getItem(int pos) { return threads.get(pos); }
            @Override public long getItemId(int pos) { return pos; }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                ThreadViewHolder h;
                if (convertView == null) {
                    LinearLayout row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setBackground(rowBackground());

                    SelectionCheck selectionView = new SelectionCheck(
                            InstagramPreferenceStyle.dialogContext(activity), selectionControlDrawable());
                    selectionView.setTag("selection");
                LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(
                        dp(24), dp(24));
                checkParams.setMarginEnd(dp(12));
                row.addView(selectionView, checkParams);

                    FrameLayout avatarSlot = new FrameLayout(activity);
                    TextView avatarMonogram = new TextView(activity);
                    avatarMonogram.setTextColor(Color.WHITE);
                    avatarMonogram.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                    avatarMonogram.setTypeface(null, Typeface.BOLD);
                    avatarMonogram.setGravity(Gravity.CENTER);
                    ImageView avatarImage = new ImageView(activity);
                    avatarImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    FrameLayout.LayoutParams avMatch = new FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
                    avatarSlot.addView(avatarMonogram, avMatch);
                    avatarSlot.addView(avatarImage, avMatch);
                    applyCircleClip(avatarSlot);
                    LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(48), dp(48));
                    avLp.setMarginEnd(dp(12));
                    row.addView(avatarSlot, avLp);

                    LinearLayout col = new LinearLayout(activity);
                    col.setOrientation(LinearLayout.VERTICAL);

                    LinearLayout topLine = new LinearLayout(activity);
                    topLine.setOrientation(LinearLayout.HORIZONTAL);
                    topLine.setGravity(Gravity.CENTER_VERTICAL);

                    TextView titleView = new TextView(activity);
                    titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                    titleView.setTypeface(null, Typeface.BOLD);
                    titleView.setTextColor(InstagramPreferenceStyle.primaryTextColor());
                    titleView.setMaxLines(1);
                    titleView.setEllipsize(TextUtils.TruncateAt.END);
                    topLine.addView(titleView, new LinearLayout.LayoutParams(
                            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                    TextView timeView = new TextView(activity);
                    timeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                    timeView.setTextColor(InstagramPreferenceStyle.secondaryTextColor());
                    timeView.setPadding(dp(8), 0, 0, 0);
                    topLine.addView(timeView);

                    LinearLayout bottomLine = new LinearLayout(activity);
                    bottomLine.setOrientation(LinearLayout.HORIZONTAL);
                    bottomLine.setGravity(Gravity.CENTER_VERTICAL);
                    bottomLine.setPadding(0, dp(3), 0, 0);

                    TextView snippetView = new TextView(activity);
                    snippetView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                    snippetView.setTextColor(InstagramPreferenceStyle.secondaryTextColor());
                    snippetView.setMaxLines(2);
                    snippetView.setEllipsize(TextUtils.TruncateAt.END);
                    bottomLine.addView(snippetView, new LinearLayout.LayoutParams(
                            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                    TextView countBadge = new TextView(activity);
                    countBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                    countBadge.setTypeface(null, Typeface.BOLD);
                    countBadge.setTextColor(Color.WHITE);
                    countBadge.setGravity(Gravity.CENTER);
                    countBadge.setMinWidth(dp(22));
                    countBadge.setPadding(dp(7), dp(2), dp(7), dp(2));
                    GradientDrawable badgeBg = new GradientDrawable();
                    badgeBg.setColor(InstagramPreferenceStyle.selectionColor());
                    badgeBg.setCornerRadius(dp(11));
                    countBadge.setBackground(badgeBg);
                    LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    badgeLp.setMarginStart(dp(8));
                    bottomLine.addView(countBadge, badgeLp);

                    col.addView(topLine);
                    col.addView(bottomLine);
                    row.addView(col, new LinearLayout.LayoutParams(
                            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                    h = new ThreadViewHolder(row, selectionView, avatarImage, avatarMonogram,
                            titleView, timeView, snippetView, countBadge);
                    row.setTag(h);
                } else {
                    h = (ThreadViewHolder) convertView.getTag();
                }

                ChatThread thread = threads.get(position);
                bindAvatar(h.avatarImage, h.avatarMonogram, thread.avatarUrl, thread.title,
                        primaryAvatarSenderId(thread), dp(48));
                h.titleView.setText(thread.title);
                h.timeView.setText(DeletedMessageSupport.formatInboxTime(
                        activity, thread.latestTimestampMs, System.currentTimeMillis()));
                h.snippetView.setText(DeletedMessageSupport.snippetForInbox(thread.latestMessage));
                int unseen = unseenCount(thread);
                if (unseen > 0) {
                    h.countBadge.setVisibility(View.VISIBLE);
                    h.countBadge.setText(String.valueOf(unseen));
                } else {
                    h.countBadge.setVisibility(View.GONE);
                }

                boolean checked = inboxList.isItemChecked(position);
                h.selectionView.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
                h.selectionView.setChecked(checked);
                h.row.setPadding(selectionMode ? Dim.dp8 : Dim.dp16, Dim.dp12, Dim.dp16, Dim.dp12);
                h.row.setActivated(checked);
                return h.row;
            }
        }

        // --- Screen 2: Chat Thread Adapter ---
        private final class ChatViewHolder {
            final LinearLayout root;
            final TextView dayHeader;
            final SelectionCheck selectionView;
            final FrameLayout avatarSlot;
            final ImageView avatarImage;
            final TextView avatarMonogram;
            final LinearLayout bubble;
            final TextView senderLabel;
            final FrameLayout mediaCard;
            final ImageView mediaImage;
            final TextView mediaPlaceholder;
            final TextView mediaPlayOverlay;
            final TextView mediaBadge;
            final TextView mediaFooterHint;
            final LinearLayout voiceContainer;
            final TextView voicePlayButton;
            final SeekBar voiceSeekBar;
            final TextView voiceDuration;
            final LinearLayout attachmentRow;
            final TextView attachmentTitle;
            final TextView attachmentUrl;
            final TextView bodyText;
            final TextView metaTime;
            DeletedMessage boundMessage;

            ChatViewHolder(LinearLayout root, TextView dayHeader, SelectionCheck selectionView,
                           FrameLayout avatarSlot, ImageView avatarImage, TextView avatarMonogram,
                           LinearLayout bubble, TextView senderLabel, FrameLayout mediaCard,
                           ImageView mediaImage, TextView mediaPlaceholder, TextView mediaPlayOverlay,
                           TextView mediaBadge, TextView mediaFooterHint, LinearLayout voiceContainer,
                           TextView voicePlayButton, SeekBar voiceSeekBar, TextView voiceDuration,
                           LinearLayout attachmentRow, TextView attachmentTitle,
                           TextView attachmentUrl, TextView bodyText, TextView metaTime) {
                this.root = root;
                this.dayHeader = dayHeader;
                this.selectionView = selectionView;
                this.avatarSlot = avatarSlot;
                this.avatarImage = avatarImage;
                this.avatarMonogram = avatarMonogram;
                this.bubble = bubble;
                this.senderLabel = senderLabel;
                this.mediaCard = mediaCard;
                this.mediaImage = mediaImage;
                this.mediaPlaceholder = mediaPlaceholder;
                this.mediaPlayOverlay = mediaPlayOverlay;
                this.mediaBadge = mediaBadge;
                this.mediaFooterHint = mediaFooterHint;
                this.voiceContainer = voiceContainer;
                this.voicePlayButton = voicePlayButton;
                this.voiceSeekBar = voiceSeekBar;
                this.voiceDuration = voiceDuration;
                this.attachmentRow = attachmentRow;
                this.attachmentTitle = attachmentTitle;
                this.attachmentUrl = attachmentUrl;
                this.bodyText = bodyText;
                this.metaTime = metaTime;
            }
        }

        private class ChatMessageAdapter extends BaseAdapter {
            @Override public int getCount() { return chatMessages.size(); }
            @Override public Object getItem(int pos) { return chatMessages.get(pos); }
            @Override public long getItemId(int pos) { return pos; }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                ChatViewHolder h;
                if (convertView == null) {
                    h = createChatRowView();
                } else {
                    h = (ChatViewHolder) convertView.getTag();
                }

                DeletedMessage msg = chatMessages.get(position);
                h.boundMessage = msg;

                boolean showDay = position == 0 || !DeletedMessageSupport.isSameDay(
                        chatMessages.get(position - 1).timestampMs, msg.timestampMs);
                boolean isFirstInRun = position == 0
                        || !DeletedMessageSupport.isSameSenderCluster(chatMessages.get(position - 1), msg);
                boolean isLastInRun = position == chatMessages.size() - 1
                        || !DeletedMessageSupport.isSameSenderCluster(msg, chatMessages.get(position + 1));

                h.root.setPadding(dp(10), isFirstInRun ? dp(6) : dp(1), dp(12), isLastInRun ? dp(6) : dp(1));

                if (showDay) {
                    h.dayHeader.setVisibility(View.VISIBLE);
                    h.dayHeader.setText(DeletedMessageSupport.formatDayHeader(
                            activity, msg.timestampMs, System.currentTimeMillis()));
                } else {
                    h.dayHeader.setVisibility(View.GONE);
                }

                boolean checked = chatList.isItemChecked(position);
                h.selectionView.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
                h.selectionView.setChecked(checked);
                h.root.setActivated(checked);

                if (isLastInRun) {
                    h.avatarSlot.setVisibility(View.VISIBLE);
                    String avatarUrl = msg.senderAvatarUrl;
                    if (DeletedMessageSupport.isBlank(avatarUrl) && activeThread != null) {
                        avatarUrl = activeThread.avatarUrl;
                    }
                    String avatarLabel = DeletedMessageSupport.senderDisplayTitle(msg);
                    bindAvatar(h.avatarImage, h.avatarMonogram, avatarUrl, avatarLabel, msg.senderId, dp(28));
                } else {
                    h.avatarSlot.setVisibility(View.INVISIBLE);
                    h.avatarImage.setImageBitmap(null);
                    imageRequestKeys.remove(h.avatarImage);
                }

                boolean isGroupThread = activeThread != null && activeThread.isGroup;
                if (isGroupThread && isFirstInRun) {
                    String senderLine = !DeletedMessageSupport.isBlank(msg.senderFullName)
                            ? msg.senderFullName : DeletedMessageSupport.senderHandle(msg);
                    h.senderLabel.setVisibility(View.VISIBLE);
                    h.senderLabel.setText(senderLine);
                } else {
                    h.senderLabel.setVisibility(View.GONE);
                }

                MediaKind kind = DeletedMessageSupport.classify(msg);
                h.root.setDescendantFocusability(kind == MediaKind.VOICE
                        ? ViewGroup.FOCUS_AFTER_DESCENDANTS : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                String mediaUrl = msg.effectiveMediaUrl();
                String thumbUrl = msg.effectiveThumbUrl();
                String text = msg.effectiveText();
                boolean hasText = !DeletedMessageSupport.isBlank(text);

                h.mediaCard.setVisibility(View.GONE);
                h.voiceContainer.setVisibility(View.GONE);
                h.attachmentRow.setVisibility(View.GONE);
                h.mediaImage.setImageBitmap(null);
                imageRequestKeys.remove(h.mediaImage);
                h.mediaPlaceholder.setVisibility(View.GONE);
                h.mediaPlayOverlay.setVisibility(View.GONE);
                h.mediaBadge.setVisibility(View.GONE);
                h.mediaFooterHint.setVisibility(View.GONE);

                boolean mediaOnlyVisual = false;
                if (kind == MediaKind.VOICE && mediaUrl != null) {
                    h.voiceContainer.setVisibility(View.VISIBLE);
                    bindVoiceControls(h, msg);
                } else if (kind == MediaKind.IMAGE || kind == MediaKind.GIF
                        || kind == MediaKind.VIDEO || kind == MediaKind.REEL
                        || kind == MediaKind.POST || kind == MediaKind.STORY) {
                    bindVisualMediaCard(h, msg, kind, mediaUrl, thumbUrl, hasText);
                    mediaOnlyVisual = !hasText && h.mediaCard.getVisibility() == View.VISIBLE;
                } else if (kind != MediaKind.TEXT) {
                    h.attachmentRow.setVisibility(View.VISIBLE);
                    h.attachmentTitle.setText(DeletedMessageSupport.mediaKindName(msg));
                    h.attachmentUrl.setVisibility(View.VISIBLE);
                    h.attachmentUrl.setText(mediaUrl != null ? mediaUrl : str("piko_media_not_available"));
                }

                if (mediaOnlyVisual) {
                    h.bubble.setBackground(null);
                    h.bubble.setPadding(0, 0, 0, 0);
                } else {
                    h.bubble.setBackground(bubbleBackground());
                    h.bubble.setPadding(dp(14), dp(9), dp(14), dp(9));
                }
                if (h.mediaCard.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                    ((LinearLayout.LayoutParams) h.mediaCard.getLayoutParams()).bottomMargin =
                            (mediaOnlyVisual || !hasText) ? 0 : dp(6);
                }
                h.bubble.setActivated(checked);

                if (hasText) {
                    h.bodyText.setVisibility(View.VISIBLE);
                    h.bodyText.setText(text);
                } else {
                    h.bodyText.setVisibility(View.GONE);
                }

                StringBuilder meta = new StringBuilder(
                        DeletedMessageSupport.formatMessageTime(activity, msg.timestampMs));
                if (mediaUrl != null && DeletedMessageSupport.isExpiredMediaUrl(mediaUrl)) {
                    meta.append("  ·  ").append(str("piko_media_expired"));
                }
                h.metaTime.setText(meta.toString());

                return h.root;
            }

            private void bindVisualMediaCard(ChatViewHolder h, DeletedMessage msg, MediaKind kind,
                                             String mediaUrl, String thumbUrl, boolean hasText) {
                if (mediaUrl == null && thumbUrl == null) {
                    h.attachmentRow.setVisibility(View.VISIBLE);
                    h.attachmentTitle.setText(DeletedMessageSupport.mediaKindName(msg));
                    h.attachmentUrl.setVisibility(View.VISIBLE);
                    h.attachmentUrl.setText(str("piko_media_not_available"));
                    return;
                }
                h.mediaCard.setVisibility(View.VISIBLE);
                int cardW = (kind == MediaKind.REEL) ? dp(212) : dp(236);
                int cardH = (kind == MediaKind.REEL) ? dp(320)
                        : (kind == MediaKind.POST || kind == MediaKind.STORY) ? dp(256) : dp(236);
                LinearLayout.LayoutParams cardLp = (LinearLayout.LayoutParams) h.mediaCard.getLayoutParams();
                cardLp.width = cardW;
                cardLp.height = cardH;
                cardLp.bottomMargin = hasText ? dp(6) : 0;
                h.mediaCard.setLayoutParams(cardLp);

                boolean isVideoOrReel = (kind == MediaKind.VIDEO || kind == MediaKind.REEL);
                if (isVideoOrReel) {
                    h.mediaPlayOverlay.setVisibility(View.VISIBLE);
                }
                if (kind == MediaKind.REEL || kind == MediaKind.VIDEO || kind == MediaKind.GIF
                        || kind == MediaKind.POST || kind == MediaKind.STORY
                        || "raven_media".equalsIgnoreCase(msg.messageType)) {
                    h.mediaBadge.setVisibility(View.VISIBLE);
                    h.mediaBadge.setText(DeletedMessageSupport.mediaKindName(msg));
                }
                boolean isPermalink = DeletedMessageSupport.isInstagramPermalink(mediaUrl);

                String requestKey = msg.messageId + "|" + (thumbUrl != null ? thumbUrl : mediaUrl);
                imageRequestKeys.put(h.mediaImage, requestKey);

                DeletedMediaLoader.Callback loadCallback = new DeletedMediaLoader.Callback() {
                    @Override
                    public void onLoaded(Bitmap bitmap) {
                        if (requestKey.equals(imageRequestKeys.get(h.mediaImage))) {
                            h.mediaPlaceholder.setVisibility(View.GONE);
                            h.mediaImage.setImageBitmap(bitmap);
                        }
                    }

                    @Override
                    public void onFailed() {
                        if (!requestKey.equals(imageRequestKeys.get(h.mediaImage))) return;
                        if (thumbUrl != null && isPermalink && mediaUrl != null) {
                            DeletedMediaLoader.loadInstagramPermalinkPreview(
                                    activity, msg.messageId, mediaUrl, 512,
                                    new DeletedMediaLoader.Callback() {
                                        @Override
                                        public void onLoaded(Bitmap bitmap) {
                                            if (requestKey.equals(imageRequestKeys.get(h.mediaImage))) {
                                                h.mediaPlaceholder.setVisibility(View.GONE);
                                                h.mediaImage.setImageBitmap(bitmap);
                                            }
                                        }

                                        @Override
                                        public void onFailed() {
                                            showMediaFailurePlaceholder(h, msg, mediaUrl);
                                        }
                                    });
                        } else if (thumbUrl != null && isVideoOrReel && mediaUrl != null) {
                            DeletedMediaLoader.loadVideoThumbnail(activity, mediaUrl, 512,
                                    new DeletedMediaLoader.Callback() {
                                        @Override
                                        public void onLoaded(Bitmap bitmap) {
                                            if (requestKey.equals(imageRequestKeys.get(h.mediaImage))) {
                                                h.mediaPlaceholder.setVisibility(View.GONE);
                                                h.mediaImage.setImageBitmap(bitmap);
                                            }
                                        }

                                        @Override
                                        public void onFailed() {
                                            showMediaFailurePlaceholder(h, msg, mediaUrl);
                                        }
                                    });
                        } else if (thumbUrl != null && mediaUrl != null && !thumbUrl.equals(mediaUrl)) {
                            DeletedMediaLoader.loadImage(activity, mediaUrl, 512,
                                    new DeletedMediaLoader.Callback() {
                                        @Override
                                        public void onLoaded(Bitmap bitmap) {
                                            if (requestKey.equals(imageRequestKeys.get(h.mediaImage))) {
                                                h.mediaPlaceholder.setVisibility(View.GONE);
                                                h.mediaImage.setImageBitmap(bitmap);
                                            }
                                        }

                                        @Override
                                        public void onFailed() {
                                            showMediaFailurePlaceholder(h, msg, thumbUrl);
                                        }
                                    });
                        } else {
                            showMediaFailurePlaceholder(h, msg, thumbUrl != null ? thumbUrl : mediaUrl);
                        }
                    }
                };

                if (thumbUrl != null) {
                    DeletedMediaLoader.loadImage(activity, thumbUrl, 512, loadCallback);
                } else if (isPermalink && mediaUrl != null) {
                    DeletedMediaLoader.loadInstagramPermalinkPreview(
                            activity, msg.messageId, mediaUrl, 512, loadCallback);
                } else if (isVideoOrReel && mediaUrl != null) {
                    DeletedMediaLoader.loadVideoThumbnail(activity, mediaUrl, 512, loadCallback);
                } else if (mediaUrl != null) {
                    DeletedMediaLoader.loadImage(activity, mediaUrl, 512, loadCallback);
                } else {
                    showMediaFailurePlaceholder(h, msg, null);
                }
            }

            private void showMediaFailurePlaceholder(ChatViewHolder h, DeletedMessage msg, String url) {
                MediaKind kind = DeletedMessageSupport.classify(msg);
                String mediaUrl = msg != null ? msg.effectiveMediaUrl() : null;
                boolean isPermalink = DeletedMessageSupport.isInstagramPermalink(mediaUrl);
                if (isPermalink && (kind == MediaKind.REEL || kind == MediaKind.POST || kind == MediaKind.VIDEO)) {
                    boolean showPlay = (kind == MediaKind.REEL || kind == MediaKind.VIDEO);
                    h.mediaPlayOverlay.setVisibility(showPlay ? View.VISIBLE : View.GONE);
                    h.mediaBadge.setVisibility(View.VISIBLE);
                    h.mediaBadge.setText(DeletedMessageSupport.mediaKindName(msg));
                    if (showPlay) {
                        h.mediaPlaceholder.setVisibility(View.GONE);
                    } else {
                        h.mediaPlaceholder.setVisibility(View.VISIBLE);
                        h.mediaPlaceholder.setText(DeletedMessageSupport.mediaKindName(msg));
                    }
                    return;
                }
                h.mediaPlayOverlay.setVisibility(View.GONE);
                h.mediaBadge.setVisibility(View.GONE);
                h.mediaPlaceholder.setVisibility(View.VISIBLE);
                h.mediaPlaceholder.setText(
                        url != null && DeletedMessageSupport.isExpiredMediaUrl(url)
                                ? str("piko_media_expired")
                                : str("piko_media_not_available"));
            }

            private ChatViewHolder createChatRowView() {
                LinearLayout root = new LinearLayout(activity);
                root.setOrientation(LinearLayout.VERTICAL);
                root.setPadding(dp(10), dp(3), dp(12), dp(3));

                TextView dayHeader = new TextView(activity);
                dayHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                dayHeader.setTypeface(null, Typeface.BOLD);
                dayHeader.setTextColor(InstagramPreferenceStyle.secondaryTextColor());
                dayHeader.setPadding(dp(10), dp(3), dp(10), dp(3));
                LinearLayout.LayoutParams dayLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                dayLp.gravity = Gravity.CENTER_HORIZONTAL;
                dayLp.topMargin = dp(4);
                dayLp.bottomMargin = dp(6);
                root.addView(dayHeader, dayLp);

                LinearLayout rowLine = new LinearLayout(activity);
                rowLine.setOrientation(LinearLayout.HORIZONTAL);
                rowLine.setGravity(Gravity.BOTTOM);

                SelectionCheck selectionView = new SelectionCheck(
                        InstagramPreferenceStyle.dialogContext(activity), selectionControlDrawable());
                selectionView.setTag("selection");
                LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(dp(24), dp(24));
                checkLp.gravity = Gravity.CENTER_VERTICAL;
                checkLp.setMarginEnd(dp(10));
                rowLine.addView(selectionView, checkLp);

                FrameLayout avatarSlot = new FrameLayout(activity);
                TextView avatarMonogram = new TextView(activity);
                avatarMonogram.setTextColor(Color.WHITE);
                avatarMonogram.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                avatarMonogram.setTypeface(null, Typeface.BOLD);
                avatarMonogram.setGravity(Gravity.CENTER);
                ImageView avatarImage = new ImageView(activity);
                avatarImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
                FrameLayout.LayoutParams avMatch = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
                avatarSlot.addView(avatarMonogram, avMatch);
                avatarSlot.addView(avatarImage, avMatch);
                applyCircleClip(avatarSlot);
                LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(28), dp(28));
                avLp.gravity = Gravity.BOTTOM;
                avLp.bottomMargin = dp(18);
                avLp.setMarginEnd(dp(8));
                rowLine.addView(avatarSlot, avLp);

                LinearLayout messageCol = new LinearLayout(activity);
                messageCol.setOrientation(LinearLayout.VERTICAL);

                TextView senderLabel = new TextView(activity);
                senderLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                senderLabel.setTextColor(UI.isDarkMode() ? 0x99FFFFFF : 0x88000000);
                senderLabel.setPadding(dp(8), 0, 0, dp(3));
                messageCol.addView(senderLabel);

                LinearLayout bubble = new LinearLayout(activity);
                bubble.setOrientation(LinearLayout.VERTICAL);
                bubble.setBackground(bubbleBackground());
                bubble.setPadding(dp(14), dp(9), dp(14), dp(9));

                // Visual media card (Instagram DM style: rounded 18dp edge-to-edge card)
                FrameLayout mediaCard = new FrameLayout(activity);
                mediaCard.setBackgroundColor(UI.isDarkMode() ? 0xFF1A1A1A : 0xFFE8E8E8);
                applyRoundedClip(mediaCard, dp(18));
                LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(dp(236), dp(236));
                cardLp.bottomMargin = dp(6);

                ImageView mediaImage = new ImageView(activity);
                mediaImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
                FrameLayout.LayoutParams match = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
                mediaCard.addView(mediaImage, match);

                // Subtle top scrim for Reel/Post/Video badge readability
                View topScrim = new View(activity);
                topScrim.setBackground(new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{0x77000000, 0x00000000}));
                mediaCard.addView(topScrim, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, dp(52), Gravity.TOP));

                TextView mediaPlaceholder = new TextView(activity);
                mediaPlaceholder.setGravity(Gravity.CENTER);
                mediaPlaceholder.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                mediaPlaceholder.setTextColor(InstagramPreferenceStyle.secondaryTextColor());
                mediaPlaceholder.setPadding(dp(12), dp(12), dp(12), dp(12));
                mediaCard.addView(mediaPlaceholder, match);

                TextView mediaPlayOverlay = new TextView(activity);
                mediaPlayOverlay.setText("▶");
                mediaPlayOverlay.setTextColor(Color.WHITE);
                mediaPlayOverlay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
                mediaPlayOverlay.setGravity(Gravity.CENTER);
                mediaPlayOverlay.setPadding(dp(3), 0, 0, 0);
                GradientDrawable playBg = new GradientDrawable();
                playBg.setShape(GradientDrawable.OVAL);
                playBg.setColor(0x99000000);
                mediaPlayOverlay.setBackground(playBg);
                FrameLayout.LayoutParams playLp = new FrameLayout.LayoutParams(dp(50), dp(50));
                playLp.gravity = Gravity.CENTER;
                mediaCard.addView(mediaPlayOverlay, playLp);

                TextView mediaBadge = new TextView(activity);
                mediaBadge.setTextColor(Color.WHITE);
                mediaBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                mediaBadge.setTypeface(null, Typeface.BOLD);
                mediaBadge.setPadding(dp(9), dp(4), dp(9), dp(4));
                GradientDrawable badgeBg = new GradientDrawable();
                badgeBg.setColor(0x88000000);
                badgeBg.setCornerRadius(dp(12));
                mediaBadge.setBackground(badgeBg);
                FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
                badgeLp.gravity = Gravity.TOP | Gravity.START;
                badgeLp.setMargins(dp(10), dp(10), dp(10), dp(10));
                mediaCard.addView(mediaBadge, badgeLp);

                TextView mediaFooterHint = new TextView(activity);
                mediaFooterHint.setTextColor(Color.WHITE);
                mediaFooterHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                mediaFooterHint.setTypeface(null, Typeface.BOLD);
                mediaFooterHint.setBackground(new GradientDrawable(
                        GradientDrawable.Orientation.BOTTOM_TOP,
                        new int[]{0xBB000000, 0x00000000}));
                mediaFooterHint.setPadding(dp(12), dp(16), dp(12), dp(10));
                FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
                hintLp.gravity = Gravity.BOTTOM;
                mediaCard.addView(mediaFooterHint, hintLp);

                bubble.addView(mediaCard, cardLp);

                // Inline voice message player
                LinearLayout voiceContainer = new LinearLayout(activity);
                voiceContainer.setOrientation(LinearLayout.HORIZONTAL);
                voiceContainer.setGravity(Gravity.CENTER_VERTICAL);
                voiceContainer.setPadding(dp(2), dp(2), dp(2), dp(2));

                TextView voicePlayButton = new TextView(activity);
                voicePlayButton.setText("▶");
                voicePlayButton.setTextColor(Color.WHITE);
                voicePlayButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                voicePlayButton.setGravity(Gravity.CENTER);
                GradientDrawable vpBg = new GradientDrawable();
                vpBg.setShape(GradientDrawable.OVAL);
                vpBg.setColor(InstagramPreferenceStyle.selectionColor());
                voicePlayButton.setBackground(vpBg);
                LinearLayout.LayoutParams vpLp = new LinearLayout.LayoutParams(dp(36), dp(36));
                vpLp.setMarginEnd(dp(10));
                voiceContainer.addView(voicePlayButton, vpLp);

                LinearLayout voiceRight = new LinearLayout(activity);
                voiceRight.setOrientation(LinearLayout.VERTICAL);
                SeekBar voiceSeekBar = new SeekBar(activity);
                voiceSeekBar.setPadding(0, 0, 0, 0);
                voiceSeekBar.setProgressTintList(ColorStateList.valueOf(InstagramPreferenceStyle.selectionColor()));
                voiceSeekBar.setThumbTintList(ColorStateList.valueOf(InstagramPreferenceStyle.selectionColor()));
                TextView voiceDuration = new TextView(activity);
                voiceDuration.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                voiceDuration.setTextColor(InstagramPreferenceStyle.secondaryTextColor());
                voiceRight.addView(voiceSeekBar, new LinearLayout.LayoutParams(
                        dp(135), LinearLayout.LayoutParams.WRAP_CONTENT));
                voiceRight.addView(voiceDuration);
                voiceContainer.addView(voiceRight);

                ImageView voiceOptionsButton = new ImageView(activity);
                UI.setThemedIcon(voiceOptionsButton, UI.DRAWABLE_DOWNLOAD_ICON, "igds_color_secondary_text");
                voiceOptionsButton.setPadding(dp(6), dp(6), dp(6), dp(6));
                LinearLayout.LayoutParams voLp = new LinearLayout.LayoutParams(dp(32), dp(32));
                voLp.setMarginStart(dp(6));
                voiceContainer.addView(voiceOptionsButton, voLp);
                bubble.addView(voiceContainer);

                // Attachment card for posts/stories/links/unplayable media
                LinearLayout attachmentRow = new LinearLayout(activity);
                attachmentRow.setOrientation(LinearLayout.VERTICAL);
                attachmentRow.setPadding(dp(10), dp(8), dp(10), dp(8));
                GradientDrawable attBg = new GradientDrawable();
                attBg.setColor(UI.isDarkMode() ? 0xFF181A1E : 0xFFE4E6EB);
                attBg.setCornerRadius(dp(12));
                attachmentRow.setBackground(attBg);
                LinearLayout.LayoutParams attLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                attLp.bottomMargin = dp(4);

                TextView attachmentTitle = new TextView(activity);
                attachmentTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                attachmentTitle.setTypeface(null, Typeface.BOLD);
                attachmentTitle.setTextColor(InstagramPreferenceStyle.primaryTextColor());
                TextView attachmentUrl = new TextView(activity);
                attachmentUrl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                attachmentUrl.setTextColor(InstagramPreferenceStyle.secondaryTextColor());
                attachmentUrl.setMaxLines(2);
                attachmentUrl.setEllipsize(TextUtils.TruncateAt.END);
                attachmentUrl.setPadding(0, dp(2), 0, 0);
                attachmentRow.addView(attachmentTitle);
                attachmentRow.addView(attachmentUrl);
                bubble.addView(attachmentRow, attLp);

                // Full untruncated message text
                TextView bodyText = new TextView(activity);
                bodyText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                bodyText.setTextColor(InstagramPreferenceStyle.primaryTextColor());
                bodyText.setSingleLine(false);
                bodyText.setMaxLines(Integer.MAX_VALUE);
                bodyText.setLineSpacing(0f, 1.15f);
                bubble.addView(bodyText);

                int maxBubbleWidth = Math.max(dp(220),
                        (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.78f));
                bodyText.setMaxWidth(maxBubbleWidth - dp(28));

                TextView metaTime = new TextView(activity);
                metaTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
                metaTime.setTextColor(UI.isDarkMode() ? 0x66FFFFFF : 0x55000000);
                metaTime.setPadding(dp(8), dp(3), dp(4), dp(1));

                messageCol.addView(bubble, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                messageCol.addView(metaTime, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

                rowLine.addView(messageCol);
                root.addView(rowLine);

                ChatViewHolder holder = new ChatViewHolder(
                        root, dayHeader, selectionView, avatarSlot, avatarImage, avatarMonogram,
                        bubble, senderLabel, mediaCard, mediaImage, mediaPlaceholder, mediaPlayOverlay,
                        mediaBadge, mediaFooterHint, voiceContainer, voicePlayButton,
                        voiceSeekBar, voiceDuration, attachmentRow, attachmentTitle,
                        attachmentUrl, bodyText, metaTime
                );

                View.OnClickListener directMessageClick = v -> {
                    if (!canAct() || holder.boundMessage == null) return;
                    if (selectionMode) {
                        int pos = chatList.getPositionForView(root);
                        if (pos >= 0) {
                            chatList.setItemChecked(pos, !chatList.isItemChecked(pos));
                            updateSelectionUi();
                        }
                        return;
                    }
                    onChatMessageTapped(holder.boundMessage);
                };
                View.OnLongClickListener messageLongClick = v -> {
                    if (!canAct() || holder.boundMessage == null) return true;
                    int pos = chatList.getPositionForView(root);
                    if (pos >= 0) {
                        if (!selectionMode) {
                            selectionMode = true;
                            chatList.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
                        }
                        chatList.setItemChecked(pos, true);
                        updateSelectionUi();
                    }
                    return true;
                };
                mediaCard.setOnClickListener(directMessageClick);
                mediaCard.setOnLongClickListener(messageLongClick);
                bubble.setOnClickListener(directMessageClick);
                bubble.setOnLongClickListener(messageLongClick);
                attachmentRow.setOnClickListener(directMessageClick);
                attachmentRow.setOnLongClickListener(messageLongClick);

                voicePlayButton.setOnClickListener(v -> {
                    if (!canAct() || holder.boundMessage == null) return;
                    if (selectionMode) {
                        int pos = chatList.getPositionForView(root);
                        if (pos >= 0) {
                            chatList.setItemChecked(pos, !chatList.isItemChecked(pos));
                            updateSelectionUi();
                        }
                        return;
                    }
                    toggleVoicePlayback(holder.boundMessage);
                });
                voiceOptionsButton.setOnClickListener(v -> {
                    if (!canAct() || holder.boundMessage == null || selectionMode) return;
                    showMediaOptions(holder.boundMessage);
                });
                voiceSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override
                    public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                        if (fromUser && holder.boundMessage != null
                                && holder.boundMessage.messageId.equals(playingVoiceMessageId)
                                && voicePlayer != null && voicePrepared) {
                            try { voicePlayer.seekTo(progress); } catch (Exception ignored) {}
                        }
                    }
                    @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                    @Override public void onStopTrackingTouch(SeekBar seekBar) {}
                });

                root.setTag(holder);
                return holder;
            }
        }
    }

    /** Pinch-and-double-tap zoomable ImageView for fullscreen deleted photo viewing. */
    private static final class ZoomableImageView extends ImageView {
        private final Matrix matrix = new Matrix();
        private final float[] matrixValues = new float[9];
        private final PointF lastTouch = new PointF();
        private float currentScale = 1f;
        private boolean dragging;
        private final ScaleGestureDetector scaleDetector;
        private final GestureDetector gestureDetector;

        ZoomableImageView(Context context) {
            super(context);
            setScaleType(ScaleType.MATRIX);
            scaleDetector = new ScaleGestureDetector(context,
                    new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        @Override
                        public boolean onScale(ScaleGestureDetector detector) {
                            float factor = detector.getScaleFactor();
                            float target = Math.max(1f, Math.min(4f, currentScale * factor));
                            float applied = target / currentScale;
                            currentScale = target;
                            matrix.postScale(applied, applied, detector.getFocusX(), detector.getFocusY());
                            clampTranslation();
                            setImageMatrix(matrix);
                            return true;
                        }
                    });
            gestureDetector = new GestureDetector(context,
                    new GestureDetector.SimpleOnGestureListener() {
                        @Override
                        public boolean onDoubleTap(MotionEvent e) {
                            if (currentScale > 1.2f) {
                                resetZoom();
                            } else {
                                float target = 2.5f;
                                float factor = target / currentScale;
                                currentScale = target;
                                matrix.postScale(factor, factor, e.getX(), e.getY());
                                clampTranslation();
                                setImageMatrix(matrix);
                            }
                            return true;
                        }
                    });
        }

        void resetZoom() {
            currentScale = 1f;
            fitImageToView();
        }

        @Override
        public void setImageBitmap(Bitmap bm) {
            super.setImageBitmap(bm);
            currentScale = 1f;
            post(this::fitImageToView);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (currentScale <= 1.01f) fitImageToView();
        }

        private void fitImageToView() {
            Drawable d = getDrawable();
            int vw = getWidth();
            int vh = getHeight();
            if (d == null || vw <= 0 || vh <= 0) return;
            int dw = d.getIntrinsicWidth();
            int dh = d.getIntrinsicHeight();
            if (dw <= 0 || dh <= 0) return;

            float scale = Math.min((float) vw / dw, (float) vh / dh);
            float dx = (vw - dw * scale) * 0.5f;
            float dy = (vh - dh * scale) * 0.5f;
            matrix.reset();
            matrix.postScale(scale, scale);
            matrix.postTranslate(dx, dy);
            currentScale = 1f;
            setImageMatrix(matrix);
        }

        private void clampTranslation() {
            Drawable d = getDrawable();
            if (d == null) return;
            matrix.getValues(matrixValues);
            float scaleX = matrixValues[Matrix.MSCALE_X];
            float transX = matrixValues[Matrix.MTRANS_X];
            float transY = matrixValues[Matrix.MTRANS_Y];
            float contentW = d.getIntrinsicWidth() * scaleX;
            float contentH = d.getIntrinsicHeight() * scaleX;
            int vw = getWidth();
            int vh = getHeight();
            float fixX = 0f;
            float fixY = 0f;
            if (contentW <= vw) {
                fixX = (vw - contentW) * 0.5f - transX;
            } else if (transX > 0) {
                fixX = -transX;
            } else if (transX + contentW < vw) {
                fixX = vw - (transX + contentW);
            }
            if (contentH <= vh) {
                fixY = (vh - contentH) * 0.5f - transY;
            } else if (transY > 0) {
                fixY = -transY;
            } else if (transY + contentH < vh) {
                fixY = vh - (transY + contentH);
            }
            matrix.postTranslate(fixX, fixY);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            scaleDetector.onTouchEvent(event);
            gestureDetector.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastTouch.set(event.getX(), event.getY());
                    dragging = true;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (dragging && currentScale > 1.01f && !scaleDetector.isInProgress()) {
                        float dx = event.getX() - lastTouch.x;
                        float dy = event.getY() - lastTouch.y;
                        matrix.postTranslate(dx, dy);
                        clampTranslation();
                        setImageMatrix(matrix);
                        lastTouch.set(event.getX(), event.getY());
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    break;
            }
            return true;
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static class Api33BackHelper {
        static void register(Activity activity, Runnable onBack) {
            try {
                activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                        OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                        onBack::run
                );
            } catch (Throwable ignored) {
            }
        }
    }
}
