package app.morphe.extension.newx.bookmarks;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.DoNotInline;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import app.morphe.extension.crimera.settings.SettingsUi;
import app.morphe.extension.crimera.ui.ButtonView;
import app.morphe.extension.crimera.ui.DialogView;
import app.morphe.extension.newx.misc.UpdateFont;
import app.morphe.extension.newx.ui.IconView;
import app.morphe.extension.newx.ui.ListItem;
import app.morphe.extension.newx.ui.PopupMenuView;
import app.morphe.extension.newx.ui.Theme;
import app.morphe.extension.shared.Utils;

/**
 * Full-screen manager for browsing, searching, organizing, and backing up client-side bookmark
 * folders. Styled with NewX's UI primitives ({@link Theme}, {@link ListItem}, {@link IconView},
 * {@link ButtonView}, {@link DialogView}, {@link SettingsUi}) to match Piko Settings.
 */
final class BookmarkFoldersScreen {
    private static final Pattern CARD_WHITESPACE = Pattern.compile("\\s+");
    private static final int ROUTE_FOLDERS = 0;
    private static final int ROUTE_ALL_SAVED = 1;
    private static final int ROUTE_FOLDER = 2;

    private final Activity activity;
    private final Theme.SettingsSnapshot themeSettings;
    private final Dialog dialog;
    private final LinearLayout toolbarSlot;
    private final LinearLayout searchSlot;
    private final ScrollView scrollView;
    private final LinearLayout bodyContainer;

    private int routeKind = ROUTE_FOLDERS;
    @Nullable private String activeFolderId;
    private String query = "";
    private boolean reorderMode = false;
    @Nullable private ReorderListContainer activeReorderContainer;
    @Nullable private PopupMenuView activePopupMenu;
    @Nullable private Object api33BackCallback;

    private BookmarkFoldersScreen(Activity activity) {
        this.activity = activity;
        this.themeSettings = Theme.snapshot();
        this.dialog = new Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar) {
            @Override
            public void onBackPressed() {
                handleBack();
            }

            @Override
            public void dismiss() {
                dismissActivePopup();
                stopActiveDrag();
                unregisterApi33BackCallback();
                super.dismiss();
            }
        };

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(themeSettings.surface(activity));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Api30EdgeHelper.applySystemBarInsets(root);
        }

        toolbarSlot = new LinearLayout(activity);
        toolbarSlot.setOrientation(LinearLayout.VERTICAL);
        root.addView(toolbarSlot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        searchSlot = new LinearLayout(activity);
        searchSlot.setOrientation(LinearLayout.VERTICAL);
        int searchPadH = dp(16f);
        int searchPadV = dp(8f);
        searchSlot.setPadding(searchPadH, searchPadV, searchPadH, searchPadV);
        root.addView(searchSlot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        bodyContainer = new LinearLayout(activity);
        bodyContainer.setOrientation(LinearLayout.VERTICAL);
        bodyContainer.setPadding(0, dp(4f), 0, dp(32f));

        scrollView = new ScrollView(activity);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.addView(bodyContainer, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        root.addView(scrollView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
        ));

        render();

        Window window = dialog.getWindow();
        if (window != null) {
            configureSystemBars(window);
        }
        dialog.setContentView(root);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            api33BackCallback = Api33BackHelper.register(dialog, this::handleBack);
        }
        dialog.show();
        if (window != null) {
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            window.getDecorView().setPadding(0, 0, 0, 0);
            configureSystemBars(window);
        }
    }

    static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        new BookmarkFoldersScreen(activity);
    }

    private void handleBack() {
        if (reorderMode) {
            reorderMode = false;
            render();
            return;
        }
        if (routeKind == ROUTE_FOLDERS) {
            dialog.dismiss();
        } else {
            routeKind = ROUTE_FOLDERS;
            activeFolderId = null;
            query = "";
            render();
        }
    }

    private void stopActiveDrag() {
        if (activeReorderContainer != null) {
            activeReorderContainer.cancelDrag();
            activeReorderContainer = null;
        }
    }

    private void dismissActivePopup() {
        if (activePopupMenu != null) {
            activePopupMenu.dismiss();
            activePopupMenu = null;
        }
    }

    private void showPopup(PopupMenuView popup, View anchor) {
        dismissActivePopup();
        activePopupMenu = popup;
        popup.show(anchor);
    }

    private void unregisterApi33BackCallback() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && api33BackCallback != null) {
            Api33BackHelper.unregister(dialog, api33BackCallback);
            api33BackCallback = null;
        }
    }

    private void render() {
        dismissActivePopup();
        stopActiveDrag();
        toolbarSlot.removeAllViews();
        searchSlot.removeAllViews();

        if (routeKind == ROUTE_FOLDERS) {
            List<BookmarkFolderStore.BookmarkFolder> allFolders = BookmarkFolderStore.shared().folders(activity);
            if (reorderMode && allFolders.size() < 2) {
                reorderMode = false;
            }
            if (reorderMode) {
                LinearLayout bar = buildToolbar(BookmarkFolderSheet.str("piko_newx_bookmark_folders_reorder"));
                bar.addView(buildToolbarIconButton(
                        IconView.IconType.CHECK,
                        BookmarkFolderSheet.str("piko_newx_bookmark_folders_done"),
                        ignored -> {
                            reorderMode = false;
                            render();
                        }
                ));
                toolbarSlot.addView(bar);
                toolbarSlot.addView(SettingsUi.divider(activity));
                searchSlot.setVisibility(View.GONE);
            } else {
                LinearLayout bar = buildToolbar(BookmarkFolderSheet.str("piko_newx_bookmark_folders_title"));
                if (allFolders.size() >= 2) {
                    bar.addView(buildToolbarIconButton(
                            IconView.IconType.SORT,
                            BookmarkFolderSheet.str("piko_newx_bookmark_folders_sort_reorder"),
                            this::showSortAndReorderPopup
                    ));
                }
                bar.addView(buildToolbarIconButton(
                        IconView.IconType.FOLDER_PLUS,
                        BookmarkFolderSheet.str("piko_newx_bookmark_folders_new_folder"),
                        ignored -> BookmarkFolderSheet.showCreateFolderDialog(activity, folder -> render())
                ));
                bar.addView(buildToolbarIconButton(
                        IconView.IconType.UPLOAD,
                        BookmarkFolderSheet.str("piko_newx_bookmark_folders_backup"),
                        this::showBackupPopup
                ));
                toolbarSlot.addView(bar);
                toolbarSlot.addView(SettingsUi.divider(activity));
                searchSlot.setVisibility(View.VISIBLE);
                searchSlot.addView(buildSearchField(BookmarkFolderSheet.str("piko_newx_bookmark_folders_search_hint")));
            }
        } else if (routeKind == ROUTE_ALL_SAVED) {
            reorderMode = false;
            LinearLayout bar = buildToolbar(BookmarkFolderSheet.str("piko_newx_bookmark_folders_all_saved"));
            toolbarSlot.addView(bar);
            toolbarSlot.addView(SettingsUi.divider(activity));
            searchSlot.setVisibility(View.VISIBLE);
            searchSlot.addView(buildSearchField(BookmarkFolderSheet.str("piko_newx_bookmark_folders_search_posts_hint")));
        } else {
            reorderMode = false;
            BookmarkFolderStore.BookmarkFolder folder = activeFolderId == null
                    ? null
                    : BookmarkFolderStore.shared().folder(activity, activeFolderId);
            if (folder == null) {
                routeKind = ROUTE_FOLDERS;
                activeFolderId = null;
                render();
                return;
            }
            LinearLayout bar = buildToolbar(folder.getName());
            bar.addView(buildToolbarIconButton(
                    IconView.IconType.PENCIL,
                    BookmarkFolderSheet.str("piko_newx_bookmark_folders_rename_folder"),
                    ignored -> showRenameFolderDialog(folder)
            ));
            bar.addView(buildToolbarIconButton(
                    IconView.IconType.TRASH,
                    BookmarkFolderSheet.str("piko_newx_bookmark_folders_delete"),
                    ignored -> showDeleteFolderDialog(folder)
            ));
            toolbarSlot.addView(bar);
            toolbarSlot.addView(SettingsUi.divider(activity));
            searchSlot.setVisibility(View.VISIBLE);
            searchSlot.addView(buildSearchField(BookmarkFolderSheet.str("piko_newx_bookmark_folders_search_posts_hint")));
        }

        renderBody();
    }

    private void renderBody() {
        stopActiveDrag();
        bodyContainer.removeAllViews();
        String filter = query.trim().toLowerCase(Locale.ROOT);

        if (routeKind == ROUTE_FOLDERS) {
            if (reorderMode) {
                renderReorderFolders();
            } else {
                renderFoldersHome(filter);
            }
        } else if (routeKind == ROUTE_ALL_SAVED) {
            renderAllSaved(filter);
        } else {
            renderSingleFolder(filter);
        }
    }

    private void renderFoldersHome(String filter) {
        List<BookmarkFolderStore.BookmarkFolder> folders = BookmarkFolderStore.shared().folders(activity);
        int totalSaved = BookmarkFolderStore.shared().totalUniquePosts(activity);

        if (folders.isEmpty()) {
            addEmptyState(
                    BookmarkFolderSheet.str("piko_newx_bookmark_folders_empty_title"),
                    BookmarkFolderSheet.str("piko_newx_bookmark_folders_empty_hint"),
                    BookmarkFolderSheet.str("piko_newx_bookmark_folders_new_folder"),
                    () -> BookmarkFolderSheet.showCreateFolderDialog(activity, folder -> render())
            );
            return;
        }

        List<BookmarkFolderStore.BookmarkFolder> matchingFolders = new ArrayList<>();
        for (BookmarkFolderStore.BookmarkFolder folder : folders) {
            if (filter.isEmpty() || folder.getName().toLowerCase(Locale.ROOT).contains(filter)) {
                matchingFolders.add(folder);
            }
        }

        if (filter.isEmpty() && totalSaved > 0) {
            ListItem allRow = new ListItem(activity, themeSettings);
            allRow.setTitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_all_saved"));
            allRow.setSubtitle(BookmarkFolderSheet.postCountLabel(totalSaved));
            allRow.setLeadingIcon(
                    IconView.IconType.BOOKMARK,
                    themeSettings.onPrimaryContainer(activity),
                    themeSettings.primaryContainer(activity)
            );
            IconView chevron = new IconView(activity, IconView.IconType.CHEVRON_RIGHT, themeSettings.secondaryText(activity));
            int chevronSize = dp(20f);
            chevron.setLayoutParams(new ViewGroup.LayoutParams(chevronSize, chevronSize));
            allRow.setTrailingView(chevron);
            allRow.setOnClickListener(ignored -> {
                routeKind = ROUTE_ALL_SAVED;
                activeFolderId = null;
                query = "";
                render();
            });
            bodyContainer.addView(allRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            ));
            bodyContainer.addView(SettingsUi.divider(activity));
        }

        if (!matchingFolders.isEmpty()) {
            bodyContainer.addView(buildSectionHeader(BookmarkFolderSheet.str("piko_newx_bookmark_folders_section_folders")));
            for (int i = 0; i < matchingFolders.size(); i++) {
                BookmarkFolderStore.BookmarkFolder folder = matchingFolders.get(i);
                ListItem row = new ListItem(activity, themeSettings);
                row.setTitle(folder.getName());
                row.setSubtitle(BookmarkFolderSheet.postCountLabel(folder.getPostIds().size()));
                row.setLeadingIcon(
                        IconView.IconType.FOLDER,
                        themeSettings.primaryAccent(activity),
                        themeSettings.surfaceVariant(activity)
                );
                View moreButton = row.createTrailingIconButton(
                        IconView.IconType.MORE,
                        themeSettings.secondaryText(activity),
                        anchor -> showFolderMenuPopup(anchor, folder)
                );
                row.setOnClickListener(ignored -> {
                    routeKind = ROUTE_FOLDER;
                    activeFolderId = folder.getId();
                    query = "";
                    render();
                });
                row.setOnLongClickListener(ignored -> {
                    showFolderMenuPopup(moreButton, folder);
                    return true;
                });
                bodyContainer.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                ));
                if (i < matchingFolders.size() - 1) {
                    bodyContainer.addView(SettingsUi.divider(activity));
                }
            }
        }

        if (!filter.isEmpty()) {
            List<BookmarkFolderStore.SavedPost> matchingPosts = new ArrayList<>();
            for (BookmarkFolderStore.SavedPost post : BookmarkFolderStore.shared().allSavedPosts(activity)) {
                if (post.matches(filter)) matchingPosts.add(post);
            }
            if (!matchingPosts.isEmpty()) {
                bodyContainer.addView(buildSectionHeader(BookmarkFolderSheet.str("piko_newx_bookmark_folders_section_posts")));
                addPostCards(matchingPosts, null, true);
            }
            if (matchingFolders.isEmpty() && matchingPosts.isEmpty()) {
                addEmptyState(
                        BookmarkFolderSheet.str("piko_newx_bookmark_folders_no_matches_title"),
                        BookmarkFolderSheet.str("piko_newx_bookmark_folders_no_matches_hint"),
                        null,
                        null
                );
            }
        }
    }

    private void renderReorderFolders() {
        List<BookmarkFolderStore.BookmarkFolder> folders = BookmarkFolderStore.shared().folders(activity);
        if (folders.size() < 2) {
            reorderMode = false;
            render();
            return;
        }

        bodyContainer.addView(buildSectionHeader(BookmarkFolderSheet.str("piko_newx_bookmark_folders_reorder_hint")));

        List<String> orderedIds = new ArrayList<>(folders.size());
        for (BookmarkFolderStore.BookmarkFolder folder : folders) {
            orderedIds.add(folder.getId());
        }

        ReorderListContainer listContainer = new ReorderListContainer(
                activity,
                orderedIds,
                () -> BookmarkFolderStore.shared().reorderFolders(activity, orderedIds)
        );
        activeReorderContainer = listContainer;
        bodyContainer.addView(listContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        for (int i = 0; i < folders.size(); i++) {
            BookmarkFolderStore.BookmarkFolder folder = folders.get(i);
            LinearLayout itemWrapper = new LinearLayout(activity);
            itemWrapper.setOrientation(LinearLayout.VERTICAL);

            ListItem row = new ListItem(activity, themeSettings);
            row.setTitle(folder.getName());
            row.setSubtitle(BookmarkFolderSheet.postCountLabel(folder.getPostIds().size()));
            row.setBareLeadingIcon(IconView.IconType.DRAG_HANDLE, themeSettings.secondaryText(activity));
            row.setClickable(false);
            row.setFocusable(false);

            LinearLayout controls = new LinearLayout(activity);
            controls.setOrientation(LinearLayout.HORIZONTAL);
            controls.setGravity(Gravity.CENTER_VERTICAL);

            View upButton = buildSmallIconButton(
                    IconView.IconType.CHEVRON_UP,
                    BookmarkFolderSheet.str("piko_newx_bookmark_folders_move_up"),
                    ignored -> listContainer.moveItemBy(itemWrapper, -1)
            );
            View downButton = buildSmallIconButton(
                    IconView.IconType.CHEVRON_DOWN,
                    BookmarkFolderSheet.str("piko_newx_bookmark_folders_move_down"),
                    ignored -> listContainer.moveItemBy(itemWrapper, 1)
            );
            controls.addView(upButton);
            controls.addView(downButton);
            row.setTrailingView(controls);

            View divider = SettingsUi.divider(activity);
            itemWrapper.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            ));
            itemWrapper.addView(divider);
            itemWrapper.setTag(new ReorderRowViews(row.getLeadingView(), upButton, downButton, divider));

            listContainer.addView(itemWrapper, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            ));
        }

        listContainer.refreshRowControls();
    }

    private void renderAllSaved(String filter) {
        List<BookmarkFolderStore.SavedPost> allPosts = BookmarkFolderStore.shared().allSavedPosts(activity);
        List<BookmarkFolderStore.SavedPost> shown = filterPosts(allPosts, filter);
        if (shown.isEmpty()) {
            addEmptyState(
                    BookmarkFolderSheet.str(filter.isEmpty()
                            ? "piko_newx_bookmark_folders_empty_folder_title"
                            : "piko_newx_bookmark_folders_no_matches_title"),
                    BookmarkFolderSheet.str(filter.isEmpty()
                            ? "piko_newx_bookmark_folders_empty_hint"
                            : "piko_newx_bookmark_folders_no_matches_hint"),
                    null,
                    null
            );
            return;
        }
        addPostCards(shown, null, true);
    }

    private void renderSingleFolder(String filter) {
        BookmarkFolderStore.BookmarkFolder folder = activeFolderId == null
                ? null
                : BookmarkFolderStore.shared().folder(activity, activeFolderId);
        if (folder == null) {
            routeKind = ROUTE_FOLDERS;
            activeFolderId = null;
            render();
            return;
        }
        List<BookmarkFolderStore.SavedPost> folderPosts =
                BookmarkFolderStore.shared().postsInFolder(activity, folder.getId());
        List<BookmarkFolderStore.SavedPost> shown = filterPosts(folderPosts, filter);
        if (shown.isEmpty()) {
            addEmptyState(
                    BookmarkFolderSheet.str(filter.isEmpty()
                            ? "piko_newx_bookmark_folders_empty_folder_title"
                            : "piko_newx_bookmark_folders_no_matches_title"),
                    BookmarkFolderSheet.str(filter.isEmpty()
                            ? "piko_newx_bookmark_folders_empty_folder_hint"
                            : "piko_newx_bookmark_folders_no_matches_hint"),
                    null,
                    null
            );
            return;
        }
        addPostCards(shown, folder.getId(), false);
    }

    private void addPostCards(
            List<BookmarkFolderStore.SavedPost> posts,
            @Nullable String folderId,
            boolean showFolderTags
    ) {
        int marginH = dp(16f);
        int marginBottom = dp(10f);
        for (BookmarkFolderStore.SavedPost post : posts) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            params.setMargins(marginH, 0, marginH, marginBottom);
            bodyContainer.addView(buildPostCard(post, folderId, showFolderTags), params);
        }
    }

    private View buildPostCard(
            BookmarkFolderStore.SavedPost post,
            @Nullable String folderId,
            boolean showFolderTags
    ) {
        float radius = dp(16f);
        GradientDrawable fill = new GradientDrawable();
        fill.setCornerRadius(radius);
        fill.setColor(themeSettings.surfaceContainerHigh(activity));
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(radius);
        mask.setColor(Color.BLACK);

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(new RippleDrawable(
                ColorStateList.valueOf(themeSettings.rippleColor(activity)),
                fill,
                mask
        ));
        int pad = dp(14f);
        card.setPadding(pad, pad, pad, pad);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(ignored -> openPostInX(post));

        // Header row: author + more button
        LinearLayout topRow = new LinearLayout(activity);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView authorView = new TextView(activity);
        authorView.setText(buildAuthorLine(post));
        authorView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        authorView.setTypeface(UpdateFont.customTypefaceOr(Typeface.DEFAULT_BOLD));
        authorView.setTextColor(themeSettings.primaryText(activity));
        authorView.setSingleLine(true);
        authorView.setEllipsize(TextUtils.TruncateAt.END);
        topRow.addView(authorView, new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        ));

        View moreButton = buildSmallIconButton(
                IconView.IconType.MORE,
                BookmarkFolderSheet.str("piko_newx_bookmark_folders_post_actions"),
                anchor -> showPostActionsPopup(anchor, post, folderId)
        );
        topRow.addView(moreButton);
        card.setOnLongClickListener(ignored -> {
            showPostActionsPopup(moreButton, post, folderId);
            return true;
        });
        card.addView(topRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        // Body snippet or fallback URL
        String bodyText = CARD_WHITESPACE.matcher(post.getText()).replaceAll(" ").trim();
        TextView bodyView = new TextView(activity);
        if (!bodyText.isEmpty()) {
            bodyView.setText(bodyText);
            bodyView.setTextColor(themeSettings.primaryText(activity));
            bodyView.setMaxLines(4);
        } else {
            bodyView.setText("https://x.com/i/status/" + post.getId());
            bodyView.setTextColor(themeSettings.secondaryText(activity));
            bodyView.setMaxLines(1);
        }
        bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        bodyView.setTypeface(UpdateFont.customTypefaceOr(bodyView.getTypeface()));
        bodyView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        bodyParams.topMargin = dp(4f);
        card.addView(bodyView, bodyParams);

        // Metadata line: timestamp · Media · folder names
        List<String> metaParts = new ArrayList<>();
        Long timestamp = post.getPostedAtMillis();
        if (timestamp == null && post.getSavedAtMillis() > 0L) {
            timestamp = post.getSavedAtMillis();
        }
        if (timestamp != null) {
            metaParts.add(DateUtils.getRelativeTimeSpanString(
                    timestamp,
                    System.currentTimeMillis(),
                    DateUtils.MINUTE_IN_MILLIS
            ).toString());
        }
        if (post.getPhotoUrl() != null) {
            metaParts.add(BookmarkFolderSheet.str("piko_newx_bookmark_folders_has_media"));
        }
        if (showFolderTags) {
            List<BookmarkFolderStore.BookmarkFolder> postFolders =
                    BookmarkFolderStore.shared().foldersForPost(activity, post.getId());
            if (!postFolders.isEmpty()) {
                StringBuilder names = new StringBuilder();
                for (int i = 0; i < postFolders.size(); i++) {
                    if (i > 0) names.append(", ");
                    names.append(postFolders.get(i).getName());
                }
                metaParts.add(names.toString());
            }
        }

        if (!metaParts.isEmpty()) {
            StringBuilder metaBuilder = new StringBuilder();
            for (int i = 0; i < metaParts.size(); i++) {
                if (i > 0) metaBuilder.append(" · ");
                metaBuilder.append(metaParts.get(i));
            }
            TextView metaView = new TextView(activity);
            metaView.setText(metaBuilder.toString());
            metaView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            metaView.setTypeface(UpdateFont.customTypefaceOr(metaView.getTypeface()));
            metaView.setTextColor(themeSettings.secondaryText(activity));
            metaView.setSingleLine(true);
            metaView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            metaParams.topMargin = dp(8f);
            card.addView(metaView, metaParams);
        }

        return card;
    }

    private void addEmptyState(
            String title,
            String subtitle,
            @Nullable String actionLabel,
            @Nullable Runnable onAction
    ) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16f));
        bg.setColor(themeSettings.surfaceContainerHigh(activity));
        card.setBackground(bg);
        int padH = dp(24f);
        int padV = dp(32f);
        card.setPadding(padH, padV, padH, padV);

        IconView icon = new IconView(activity, IconView.IconType.FOLDER, themeSettings.secondaryText(activity));
        card.addView(icon, new LinearLayout.LayoutParams(dp(32f), dp(32f)));

        TextView titleView = new TextView(activity);
        titleView.setText(title);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        titleView.setTypeface(UpdateFont.customTypefaceOr(Typeface.DEFAULT_BOLD));
        titleView.setTextColor(themeSettings.primaryText(activity));
        titleView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        titleParams.topMargin = dp(12f);
        card.addView(titleView, titleParams);

        TextView subtitleView = new TextView(activity);
        subtitleView.setText(subtitle);
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        subtitleView.setTypeface(UpdateFont.customTypefaceOr(subtitleView.getTypeface()));
        subtitleView.setTextColor(themeSettings.secondaryText(activity));
        subtitleView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        subtitleParams.topMargin = dp(8f);
        card.addView(subtitleView, subtitleParams);

        if (actionLabel != null && onAction != null) {
            ButtonView actionButton = new ButtonView(activity, ButtonView.ButtonStyle.TONAL, actionLabel);
            actionButton.setOnClickListener(ignored -> onAction.run());
            LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            btnParams.topMargin = dp(16f);
            card.addView(actionButton, btnParams);
        }

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        int marginH = dp(16f);
        cardParams.setMargins(marginH, dp(8f), marginH, 0);
        bodyContainer.addView(card, cardParams);
    }

    private LinearLayout buildToolbar(String title) {
        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(themeSettings.surfaceContainer(activity));
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(52f)
        ));

        bar.addView(buildToolbarIconButton(
                IconView.IconType.ARROW_BACK,
                "Back",
                ignored -> handleBack()
        ));

        TextView titleView = new TextView(activity);
        titleView.setText(title);
        titleView.setTextColor(themeSettings.primaryText(activity));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        titleView.setTypeface(UpdateFont.customTypefaceOr(Typeface.DEFAULT_BOLD));
        titleView.setGravity(Gravity.CENTER_VERTICAL);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(titleView, new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.MATCH_PARENT,
                1f
        ));

        return bar;
    }

    private View buildToolbarIconButton(
            IconView.IconType iconType,
            String contentDescription,
            View.OnClickListener listener
    ) {
        FrameLayout container = new FrameLayout(activity);
        container.setLayoutParams(new LinearLayout.LayoutParams(dp(48f), dp(48f)));
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.BLACK);
        container.setBackground(new RippleDrawable(
                ColorStateList.valueOf(themeSettings.rippleColor(activity)),
                null,
                mask
        ));
        container.setContentDescription(contentDescription);
        container.setClickable(true);
        container.setFocusable(true);
        container.setOnClickListener(listener);

        IconView icon = new IconView(activity, iconType, themeSettings.primaryText(activity));
        FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(dp(22f), dp(22f));
        iconParams.gravity = Gravity.CENTER;
        container.addView(icon, iconParams);
        return container;
    }

    private View buildSmallIconButton(
            IconView.IconType iconType,
            String contentDescription,
            View.OnClickListener listener
    ) {
        FrameLayout container = new FrameLayout(activity);
        container.setLayoutParams(new LinearLayout.LayoutParams(dp(36f), dp(36f)));
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.BLACK);
        container.setBackground(new RippleDrawable(
                ColorStateList.valueOf(themeSettings.rippleColor(activity)),
                null,
                mask
        ));
        container.setContentDescription(contentDescription);
        container.setClickable(true);
        container.setFocusable(true);
        container.setOnClickListener(listener);

        IconView icon = new IconView(activity, iconType, themeSettings.secondaryText(activity));
        FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(dp(18f), dp(18f));
        iconParams.gravity = Gravity.CENTER;
        container.addView(icon, iconParams);
        return container;
    }

    private View buildSearchField(String hint) {
        LinearLayout pill = new LinearLayout(activity);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        pill.setPaddingRelative(dp(14f), 0, dp(6f), 0);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setColor(themeSettings.surfaceContainerHigh(activity));
        pillBg.setCornerRadius(dp(22f));
        pill.setBackground(pillBg);
        pill.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(44f)
        ));

        IconView searchIcon = new IconView(activity, IconView.IconType.SEARCH, themeSettings.secondaryText(activity));
        LinearLayout.LayoutParams searchIconParams = new LinearLayout.LayoutParams(dp(20f), dp(20f));
        searchIconParams.setMarginEnd(dp(10f));
        pill.addView(searchIcon, searchIconParams);

        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        input.setTextColor(themeSettings.primaryText(activity));
        input.setHintTextColor(themeSettings.secondaryText(activity));
        input.setHint(hint);
        input.setTypeface(UpdateFont.customTypefaceOr(input.getTypeface()));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setPadding(0, 0, 0, 0);
        input.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        if (!query.isEmpty()) {
            input.setText(query);
            input.setSelection(query.length());
        }
        input.setOnEditorActionListener((textView, actionId, event) -> {
            boolean enter = event != null
                    && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_UP;
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || enter) {
                hideKeyboard(input);
                input.clearFocus();
                return true;
            }
            return false;
        });
        pill.addView(input, new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.MATCH_PARENT,
                1f
        ));

        View clearButton = buildSmallIconButton(
                IconView.IconType.CLOSE,
                BookmarkFolderSheet.str("piko_newx_settings_search_clear"),
                ignored -> input.setText("")
        );
        clearButton.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
        pill.addView(clearButton);

        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s.toString();
                clearButton.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
                renderBody();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        return pill;
    }

    private TextView buildSectionHeader(String title) {
        TextView header = new TextView(activity);
        header.setText(title);
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        header.setTypeface(UpdateFont.customTypefaceOr(Typeface.DEFAULT_BOLD));
        header.setTextColor(themeSettings.primaryAccent(activity));
        header.setPadding(dp(16f), dp(14f), dp(16f), dp(6f));
        return header;
    }

    private void showRenameFolderDialog(BookmarkFolderStore.BookmarkFolder folder) {
        LinearLayout form = dialogForm();
        EditText input = SettingsUi.textInput(
                activity,
                BookmarkFolderSheet.str("piko_newx_bookmark_folders_name_hint"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        );
        input.setSingleLine(true);
        input.setText(folder.getName());
        input.setSelection(folder.getName().length());
        form.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        DialogView d = new DialogView(activity)
                .setTitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_rename_folder"))
                .setBodyView(form);
        d.getDialog().setCanceledOnTouchOutside(true);

        ButtonView cancel = SettingsUi.dialogButton(activity, BookmarkFolderSheet.str("piko_newx_settings_cancel"));
        cancel.setOnClickListener(ignored -> d.dismiss());

        ButtonView save = SettingsUi.dialogButton(activity, BookmarkFolderSheet.str("piko_newx_bookmark_folders_save"));
        save.setOnClickListener(ignored -> {
            if (BookmarkFolderStore.shared().renameFolder(activity, folder.getId(), input.getText().toString())) {
                d.dismiss();
                render();
            }
        });
        d.addButton(cancel).addButton(save).show();
    }

    private void showDeleteFolderDialog(BookmarkFolderStore.BookmarkFolder folder) {
        DialogView d = new DialogView(activity)
                .setTitle(BookmarkFolderSheet.format("piko_newx_bookmark_folders_delete_folder_title", folder.getName()))
                .setSubtitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_delete_folder_message"));
        d.getDialog().setCanceledOnTouchOutside(true);

        ButtonView cancel = SettingsUi.dialogButton(activity, BookmarkFolderSheet.str("piko_newx_settings_cancel"));
        cancel.setOnClickListener(ignored -> d.dismiss());

        ButtonView delete = SettingsUi.dialogButton(activity, BookmarkFolderSheet.str("piko_newx_bookmark_folders_delete"));
        delete.setTextColor(Color.rgb(244, 33, 46));
        delete.setOnClickListener(ignored -> {
            BookmarkFolderStore.shared().deleteFolder(activity, folder.getId());
            if (routeKind == ROUTE_FOLDER && folder.getId().equals(activeFolderId)) {
                routeKind = ROUTE_FOLDERS;
                activeFolderId = null;
                query = "";
            }
            d.dismiss();
            render();
        });
        d.addButton(cancel).addButton(delete).show();
    }

    private void showSortAndReorderPopup(View anchor) {
        PopupMenuView popup = new PopupMenuView(activity, themeSettings);
        popup.addItem(
                BookmarkFolderSheet.str("piko_newx_bookmark_folders_reorder"),
                null,
                IconView.IconType.DRAG_HANDLE,
                themeSettings.primaryAccent(activity),
                () -> {
                    query = "";
                    reorderMode = true;
                    render();
                }
        );
        popup.addDivider();
        addSortOption(popup, "piko_newx_bookmark_folders_sort_name_asc",
                BookmarkFolderStore.FolderSortOrder.NAME_ASC);
        addSortOption(popup, "piko_newx_bookmark_folders_sort_name_desc",
                BookmarkFolderStore.FolderSortOrder.NAME_DESC);
        addSortOption(popup, "piko_newx_bookmark_folders_sort_most_posts",
                BookmarkFolderStore.FolderSortOrder.MOST_POSTS);
        addSortOption(popup, "piko_newx_bookmark_folders_sort_newest",
                BookmarkFolderStore.FolderSortOrder.NEWEST_FIRST);
        addSortOption(popup, "piko_newx_bookmark_folders_sort_oldest",
                BookmarkFolderStore.FolderSortOrder.OLDEST_FIRST);
        showPopup(popup, anchor);
    }

    private void addSortOption(
            PopupMenuView popup,
            String labelKey,
            BookmarkFolderStore.FolderSortOrder order
    ) {
        popup.addItem(
                BookmarkFolderSheet.str(labelKey),
                IconView.IconType.SORT,
                () -> {
                    BookmarkFolderStore.shared().sortFolders(activity, order);
                    renderBody();
                }
        );
    }

    private void showFolderMenuPopup(View anchor, BookmarkFolderStore.BookmarkFolder folder) {
        PopupMenuView popup = new PopupMenuView(activity, themeSettings);

        List<BookmarkFolderStore.BookmarkFolder> allFolders = BookmarkFolderStore.shared().folders(activity);
        int folderIndex = -1;
        for (int i = 0; i < allFolders.size(); i++) {
            if (allFolders.get(i).getId().equals(folder.getId())) {
                folderIndex = i;
                break;
            }
        }
        if (allFolders.size() >= 2 && query.trim().isEmpty() && folderIndex >= 0) {
            if (folderIndex > 0) {
                popup.addItem(
                        BookmarkFolderSheet.str("piko_newx_bookmark_folders_move_up"),
                        IconView.IconType.CHEVRON_UP,
                        () -> {
                            BookmarkFolderStore.shared().moveFolderBy(activity, folder.getId(), -1);
                            renderBody();
                        }
                );
            }
            if (folderIndex < allFolders.size() - 1) {
                popup.addItem(
                        BookmarkFolderSheet.str("piko_newx_bookmark_folders_move_down"),
                        IconView.IconType.CHEVRON_DOWN,
                        () -> {
                            BookmarkFolderStore.shared().moveFolderBy(activity, folder.getId(), 1);
                            renderBody();
                        }
                );
            }
            popup.addItem(
                    BookmarkFolderSheet.str("piko_newx_bookmark_folders_reorder"),
                    IconView.IconType.DRAG_HANDLE,
                    () -> {
                        reorderMode = true;
                        render();
                    }
            );
            popup.addDivider();
        }

        popup.addItem(
                BookmarkFolderSheet.str("piko_newx_bookmark_folders_rename_folder"),
                IconView.IconType.PENCIL,
                () -> showRenameFolderDialog(folder)
        );
        popup.addDestructiveItem(
                BookmarkFolderSheet.str("piko_newx_bookmark_folders_delete"),
                IconView.IconType.TRASH,
                () -> showDeleteFolderDialog(folder)
        );
        showPopup(popup, anchor);
    }

    private void showBackupPopup(View anchor) {
        PopupMenuView popup = new PopupMenuView(activity, themeSettings);
        popup.addItem(
                BookmarkFolderSheet.str("piko_newx_bookmark_folders_export"),
                BookmarkFolderSheet.str("piko_newx_bookmark_folders_export_summary"),
                IconView.IconType.UPLOAD,
                null,
                () -> {
                    String json = BookmarkFolderStore.shared().exportJson(activity);
                    ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(ClipData.newPlainText("Piko bookmark folders", json));
                    }
                    Utils.showToastShort(BookmarkFolderSheet.str("piko_newx_bookmark_folders_exported"));
                }
        );
        popup.addItem(
                BookmarkFolderSheet.str("piko_newx_bookmark_folders_import"),
                BookmarkFolderSheet.str("piko_newx_bookmark_folders_import_summary"),
                IconView.IconType.DOWNLOAD,
                null,
                this::showImportDialog
        );
        showPopup(popup, anchor);
    }

    private void showImportDialog() {
        LinearLayout form = dialogForm();
        EditText input = SettingsUi.textInput(
                activity,
                BookmarkFolderSheet.str("piko_newx_bookmark_folders_import_hint"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
        );
        input.setSingleLine(false);
        input.setMinLines(5);
        input.setMaxLines(8);
        input.setGravity(Gravity.TOP | Gravity.START);
        form.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        DialogView d = new DialogView(activity)
                .setTitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_import"))
                .setBodyView(form);
        d.getDialog().setCanceledOnTouchOutside(true);

        ButtonView cancel = SettingsUi.dialogButton(activity, BookmarkFolderSheet.str("piko_newx_settings_cancel"));
        cancel.setOnClickListener(ignored -> d.dismiss());

        ButtonView importBtn = SettingsUi.dialogButton(activity, BookmarkFolderSheet.str("piko_newx_bookmark_folders_import_action"));
        importBtn.setOnClickListener(ignored -> {
            BookmarkFolderStore.ImportSummary summary =
                    BookmarkFolderStore.shared().importJson(activity, input.getText().toString());
            if (summary == null) {
                Utils.showToastShort(BookmarkFolderSheet.str("piko_newx_bookmark_folders_import_failed"));
            } else {
                d.dismiss();
                Utils.showToastShort(BookmarkFolderSheet.format(
                        "piko_newx_bookmark_folders_imported",
                        summary.getFoldersAdded(),
                        summary.getPostsAdded()
                ));
                render();
            }
        });
        d.addButton(cancel).addButton(importBtn).show();
    }

    private void openPostInX(BookmarkFolderStore.SavedPost post) {
        dialog.dismiss();
        BookmarkFolders.openPostNatively(activity, post.getId());
    }

    private void showPostActionsPopup(
            View anchor,
            BookmarkFolderStore.SavedPost post,
            @Nullable String folderId
    ) {
        PopupMenuView popup = new PopupMenuView(activity, themeSettings);
        popup.addItem(
                BookmarkFolderSheet.str("piko_newx_bookmark_folders_open_post"),
                IconView.IconType.EXTERNAL_LINK,
                () -> openPostInX(post)
        );
        popup.addItem(
                BookmarkFolderSheet.str("piko_newx_bookmark_folders_manage_folders"),
                IconView.IconType.FOLDER,
                () -> {
                    Window targetWindow = dialog.getWindow() != null ? dialog.getWindow() : activity.getWindow();
                    BookmarkFolderSheet.show(activity, post, targetWindow, false, null, this::render);
                }
        );
        popup.addItem(
                BookmarkFolderSheet.str("piko_newx_bookmark_folders_copy_link"),
                IconView.IconType.COPY_LINK,
                () -> {
                    ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(ClipData.newPlainText(
                                "Post link",
                                "https://x.com/i/status/" + post.getId()
                        ));
                    }
                    Utils.showToastShort(BookmarkFolderSheet.str("piko_newx_bookmark_folders_link_copied"));
                }
        );
        if (folderId != null) {
            popup.addDivider();
            popup.addDestructiveItem(
                    BookmarkFolderSheet.str("piko_newx_bookmark_folders_remove_from_folder"),
                    IconView.IconType.TRASH,
                    () -> {
                        BookmarkFolderStore.shared().removePostFromFolder(activity, folderId, post.getId());
                        render();
                    }
            );
        }
        showPopup(popup, anchor);
    }

    private LinearLayout dialogForm() {
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        int padH = dp(24f);
        form.setPadding(padH, 0, padH, 0);
        return form;
    }

    private void configureSystemBars(Window window) {
        try {
            boolean lightBars = !Theme.isDark(activity);
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Api30EdgeHelper.configureWindow(window, lightBars);
            } else {
                int barColor = themeSettings.surfaceContainer(activity);
                window.setStatusBarColor(barColor);
                window.setNavigationBarColor(barColor);
                View decor = window.getDecorView();
                int flags = decor.getSystemUiVisibility();
                int lightFlags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                decor.setSystemUiVisibility(lightBars ? (flags | lightFlags) : (flags & ~lightFlags));
            }
        } catch (Throwable ignored) {
        }
    }

    private static List<BookmarkFolderStore.SavedPost> filterPosts(
            List<BookmarkFolderStore.SavedPost> posts,
            String filter
    ) {
        if (filter.isEmpty()) return posts;
        List<BookmarkFolderStore.SavedPost> result = new ArrayList<>();
        for (BookmarkFolderStore.SavedPost post : posts) {
            if (post.matches(filter)) result.add(post);
        }
        return result;
    }

    private static String buildAuthorLine(BookmarkFolderStore.SavedPost post) {
        String name = post.getAuthorName() != null && !post.getAuthorName().trim().isEmpty()
                ? post.getAuthorName().trim()
                : null;
        String handle = post.getAuthorUsername() != null && !post.getAuthorUsername().trim().isEmpty()
                ? "@" + post.getAuthorUsername().trim()
                : null;
        if (name != null && handle != null) return name + " · " + handle;
        if (name != null) return name;
        if (handle != null) return handle;
        return BookmarkFolderSheet.format("piko_newx_bookmark_folders_post_fallback", post.getId());
    }

    private static void hideKeyboard(View view) {
        Object service = view.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (service instanceof InputMethodManager imm) {
            imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }

    private int dp(float value) {
        return Theme.dpToPx(activity, value);
    }

    private static final class ReorderRowViews {
        final View dragHandle;
        final View upButton;
        final View downButton;
        final View divider;

        ReorderRowViews(View dragHandle, View upButton, View downButton, View divider) {
            this.dragHandle = dragHandle;
            this.upButton = upButton;
            this.downButton = downButton;
            this.divider = divider;
        }
    }

    private final class ReorderListContainer extends LinearLayout {
        private final List<String> folderIds;
        private final Runnable onOrderChanged;
        private final int[] tempLocation = new int[2];
        private final int handleHitSlop;
        private final int edgeScrollZone;
        private final int maxEdgeScrollStep;

        @Nullable private View dragItem;
        private int dragIndex = -1;
        private float dragAnchorRawY;
        private int dragScrollOriginY;
        private float lastRawY;
        private boolean autoScrollScheduled = false;

        private final Runnable autoScrollRunnable = new Runnable() {
            @Override
            public void run() {
                autoScrollScheduled = false;
                if (dragItem == null) return;
                scrollView.getLocationOnScreen(tempLocation);
                int topEdge = tempLocation[1];
                int bottomEdge = topEdge + scrollView.getHeight();
                int scrollDelta = 0;
                if (lastRawY < topEdge + edgeScrollZone) {
                    float factor = Math.min(1f, (topEdge + edgeScrollZone - lastRawY) / Math.max(1f, edgeScrollZone));
                    scrollDelta = -Math.max(1, Math.round(maxEdgeScrollStep * factor));
                } else if (lastRawY > bottomEdge - edgeScrollZone) {
                    float factor = Math.min(1f, (lastRawY - (bottomEdge - edgeScrollZone)) / Math.max(1f, edgeScrollZone));
                    scrollDelta = Math.max(1, Math.round(maxEdgeScrollStep * factor));
                }
                if (scrollDelta != 0) {
                    int before = scrollView.getScrollY();
                    scrollView.scrollBy(0, scrollDelta);
                    if (scrollView.getScrollY() != before) {
                        updateDrag(lastRawY);
                    }
                }
                if (dragItem != null) {
                    autoScrollScheduled = true;
                    postOnAnimation(this);
                }
            }
        };

        ReorderListContainer(Context context, List<String> folderIds, Runnable onOrderChanged) {
            super(context);
            this.folderIds = folderIds;
            this.onOrderChanged = onOrderChanged;
            this.handleHitSlop = dp(10f);
            this.edgeScrollZone = dp(56f);
            this.maxEdgeScrollStep = dp(12f);
            setOrientation(LinearLayout.VERTICAL);
            setClipChildren(false);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN && dragItem == null) {
                int hitIndex = findHandleHitIndex(ev.getRawX(), ev.getRawY());
                if (hitIndex >= 0) {
                    startDrag(hitIndex, ev.getRawY());
                    return true;
                }
            }
            return super.onInterceptTouchEvent(ev);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (dragItem == null) return super.onTouchEvent(ev);
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_MOVE:
                    updateDrag(ev.getRawY());
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    finishDrag(true);
                    return true;
                default:
                    return true;
            }
        }

        void moveItemBy(View itemWrapper, int delta) {
            if (dragItem != null || delta == 0) return;
            int from = indexOfChild(itemWrapper);
            int to = from + delta;
            if (from < 0 || to < 0 || to >= getChildCount()) return;
            String movedId = folderIds.remove(from);
            folderIds.add(to, movedId);
            removeViewAt(from);
            addView(itemWrapper, to);
            itemWrapper.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            refreshRowControls();
            onOrderChanged.run();
        }

        void cancelDrag() {
            finishDrag(false);
        }

        void refreshRowControls() {
            int count = getChildCount();
            for (int i = 0; i < count; i++) {
                Object tag = getChildAt(i).getTag();
                if (!(tag instanceof ReorderRowViews views)) continue;
                boolean canMoveUp = i > 0;
                boolean canMoveDown = i < count - 1;
                views.upButton.setEnabled(canMoveUp);
                views.upButton.setAlpha(canMoveUp ? 1f : 0.28f);
                views.downButton.setEnabled(canMoveDown);
                views.downButton.setAlpha(canMoveDown ? 1f : 0.28f);
                views.divider.setVisibility(i < count - 1 ? View.VISIBLE : View.INVISIBLE);
            }
        }

        private int findHandleHitIndex(float rawX, float rawY) {
            int count = getChildCount();
            for (int i = 0; i < count; i++) {
                Object tag = getChildAt(i).getTag();
                if (!(tag instanceof ReorderRowViews views)) continue;
                View handle = views.dragHandle;
                handle.getLocationOnScreen(tempLocation);
                int left = tempLocation[0] - handleHitSlop;
                int top = tempLocation[1] - handleHitSlop;
                int right = tempLocation[0] + handle.getWidth() + handleHitSlop;
                int bottom = tempLocation[1] + handle.getHeight() + handleHitSlop;
                if (rawX >= left && rawX <= right && rawY >= top && rawY <= bottom) {
                    return i;
                }
            }
            return -1;
        }

        private void startDrag(int index, float rawY) {
            scrollView.requestDisallowInterceptTouchEvent(true);
            dragIndex = index;
            dragItem = getChildAt(index);
            dragAnchorRawY = rawY;
            dragScrollOriginY = scrollView.getScrollY();
            lastRawY = rawY;
            dragItem.setElevation(dp(6f));
            dragItem.setBackgroundColor(themeSettings.surfaceContainerHigh(activity));
            dragItem.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            if (!autoScrollScheduled) {
                autoScrollScheduled = true;
                postOnAnimation(autoScrollRunnable);
            }
        }

        private void updateDrag(float rawY) {
            if (dragItem == null || dragIndex < 0) return;
            lastRawY = rawY;
            float dy = computeClampedDy();
            dragItem.setTranslationY(dy);

            while (dragItem != null) {
                float visualCenter = childTopAt(dragIndex) + dragItem.getHeight() / 2f + dy;
                if (dragIndex > 0) {
                    View prev = getChildAt(dragIndex - 1);
                    float prevMid = childTopAt(dragIndex - 1) + prev.getHeight() / 2f;
                    if (visualCenter < prevMid) {
                        int shift = prev.getHeight();
                        String movedId = folderIds.remove(dragIndex);
                        folderIds.add(dragIndex - 1, movedId);
                        removeViewAt(dragIndex);
                        addView(dragItem, dragIndex - 1);
                        dragIndex--;
                        dragAnchorRawY -= shift;
                        dy = computeClampedDy();
                        dragItem.setTranslationY(dy);
                        dragItem.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        refreshRowControls();
                        continue;
                    }
                }
                if (dragIndex < getChildCount() - 1) {
                    View next = getChildAt(dragIndex + 1);
                    float nextMid = childTopAt(dragIndex + 1) + next.getHeight() / 2f;
                    if (visualCenter > nextMid) {
                        int shift = next.getHeight();
                        String movedId = folderIds.remove(dragIndex);
                        folderIds.add(dragIndex + 1, movedId);
                        removeViewAt(dragIndex);
                        addView(dragItem, dragIndex + 1);
                        dragIndex++;
                        dragAnchorRawY += shift;
                        dy = computeClampedDy();
                        dragItem.setTranslationY(dy);
                        dragItem.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        refreshRowControls();
                        continue;
                    }
                }
                break;
            }
        }

        private float computeClampedDy() {
            if (dragItem == null || dragIndex < 0) return 0f;
            float rawDy = (lastRawY - dragAnchorRawY) + (scrollView.getScrollY() - dragScrollOriginY);
            int top = childTopAt(dragIndex);
            int totalH = totalChildrenHeight();
            float minDy = -top;
            float maxDy = Math.max(0, totalH - top - dragItem.getHeight());
            return Math.max(minDy, Math.min(rawDy, maxDy));
        }

        private int childTopAt(int index) {
            int top = 0;
            for (int i = 0; i < index; i++) {
                top += getChildAt(i).getHeight();
            }
            return top;
        }

        private int totalChildrenHeight() {
            int total = 0;
            int count = getChildCount();
            for (int i = 0; i < count; i++) {
                total += getChildAt(i).getHeight();
            }
            return total;
        }

        private void finishDrag(boolean persist) {
            removeCallbacks(autoScrollRunnable);
            autoScrollScheduled = false;
            scrollView.requestDisallowInterceptTouchEvent(false);
            if (dragItem != null) {
                dragItem.setTranslationY(0f);
                dragItem.setElevation(0f);
                dragItem.setBackgroundColor(Color.TRANSPARENT);
                dragItem = null;
                dragIndex = -1;
            }
            refreshRowControls();
            if (persist) {
                onOrderChanged.run();
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private static final class Api30EdgeHelper {
        @DoNotInline
        static void applySystemBarInsets(View view) {
            view.setOnApplyWindowInsetsListener((target, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                target.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }

        @DoNotInline
        static void configureWindow(Window window, boolean lightBars) {
            window.setDecorFitsSystemWindows(false);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            window.setNavigationBarContrastEnforced(false);
            window.setStatusBarContrastEnforced(false);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(lightBars ? mask : 0, mask);
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private static final class Api33BackHelper {
        @DoNotInline
        static Object register(Dialog dialog, Runnable onBack) {
            android.window.OnBackInvokedCallback callback = onBack::run;
            try {
                dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                        callback
                );
            } catch (Throwable ignored) {
                return null;
            }
            return callback;
        }

        @DoNotInline
        static void unregister(Dialog dialog, Object callback) {
            if (callback instanceof android.window.OnBackInvokedCallback backCallback) {
                try {
                    dialog.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
