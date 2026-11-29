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
import android.view.KeyEvent;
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
    private final LinearLayout bodyContainer;

    private int routeKind = ROUTE_FOLDERS;
    @Nullable private String activeFolderId;
    private String query = "";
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

        ScrollView scrollView = new ScrollView(activity);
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
        if (routeKind == ROUTE_FOLDERS) {
            dialog.dismiss();
        } else {
            routeKind = ROUTE_FOLDERS;
            activeFolderId = null;
            query = "";
            render();
        }
    }

    private void unregisterApi33BackCallback() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && api33BackCallback != null) {
            Api33BackHelper.unregister(dialog, api33BackCallback);
            api33BackCallback = null;
        }
    }

    private void render() {
        toolbarSlot.removeAllViews();
        searchSlot.removeAllViews();

        if (routeKind == ROUTE_FOLDERS) {
            LinearLayout bar = buildToolbar(BookmarkFolderSheet.str("piko_newx_bookmark_folders_title"));
            bar.addView(buildToolbarIconButton(
                    IconView.IconType.FOLDER_PLUS,
                    BookmarkFolderSheet.str("piko_newx_bookmark_folders_new_folder"),
                    ignored -> BookmarkFolderSheet.showCreateFolderDialog(activity, folder -> render())
            ));
            bar.addView(buildToolbarIconButton(
                    IconView.IconType.UPLOAD,
                    BookmarkFolderSheet.str("piko_newx_bookmark_folders_backup"),
                    ignored -> showBackupDialog()
            ));
            toolbarSlot.addView(bar);
            toolbarSlot.addView(SettingsUi.divider(activity));
            searchSlot.addView(buildSearchField(BookmarkFolderSheet.str("piko_newx_bookmark_folders_search_hint")));
        } else if (routeKind == ROUTE_ALL_SAVED) {
            LinearLayout bar = buildToolbar(BookmarkFolderSheet.str("piko_newx_bookmark_folders_all_saved"));
            toolbarSlot.addView(bar);
            toolbarSlot.addView(SettingsUi.divider(activity));
            searchSlot.addView(buildSearchField(BookmarkFolderSheet.str("piko_newx_bookmark_folders_search_posts_hint")));
        } else {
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
            searchSlot.addView(buildSearchField(BookmarkFolderSheet.str("piko_newx_bookmark_folders_search_posts_hint")));
        }

        renderBody();
    }

    private void renderBody() {
        bodyContainer.removeAllViews();
        String filter = query.trim().toLowerCase(Locale.ROOT);

        if (routeKind == ROUTE_FOLDERS) {
            renderFoldersHome(filter);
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
                row.createTrailingIconButton(
                        IconView.IconType.MORE,
                        themeSettings.secondaryText(activity),
                        ignored -> showFolderMenuDialog(folder)
                );
                row.setOnClickListener(ignored -> {
                    routeKind = ROUTE_FOLDER;
                    activeFolderId = folder.getId();
                    query = "";
                    render();
                });
                row.setOnLongClickListener(ignored -> {
                    showFolderMenuDialog(folder);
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
        card.setOnLongClickListener(ignored -> {
            showPostActionsDialog(post, folderId);
            return true;
        });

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

        topRow.addView(buildSmallIconButton(
                IconView.IconType.MORE,
                BookmarkFolderSheet.str("piko_newx_bookmark_folders_post_actions"),
                ignored -> showPostActionsDialog(post, folderId)
        ));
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

    private void showFolderMenuDialog(BookmarkFolderStore.BookmarkFolder folder) {
        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.VERTICAL);

        DialogView menu = new DialogView(activity)
                .setTitle(folder.getName())
                .setBodyView(actions);
        menu.getDialog().setCanceledOnTouchOutside(true);

        ListItem renameRow = new ListItem(activity, themeSettings);
        renameRow.setTitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_rename_folder"));
        renameRow.setBareLeadingIcon(IconView.IconType.PENCIL, themeSettings.primaryText(activity));
        renameRow.setOnClickListener(ignored -> {
            menu.dismiss();
            showRenameFolderDialog(folder);
        });
        actions.addView(renameRow);
        actions.addView(SettingsUi.divider(activity));

        ListItem deleteRow = new ListItem(activity, themeSettings);
        deleteRow.setTitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_delete"));
        deleteRow.setBareLeadingIcon(IconView.IconType.TRASH, Color.rgb(244, 33, 46));
        deleteRow.setOnClickListener(ignored -> {
            menu.dismiss();
            showDeleteFolderDialog(folder);
        });
        actions.addView(deleteRow);

        ButtonView cancel = SettingsUi.dialogButton(activity, BookmarkFolderSheet.str("piko_newx_settings_cancel"));
        cancel.setOnClickListener(ignored -> menu.dismiss());
        menu.addButton(cancel).show();
    }

    private void showBackupDialog() {
        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.VERTICAL);

        DialogView backupDialog = new DialogView(activity)
                .setTitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_backup"))
                .setBodyView(actions);
        backupDialog.getDialog().setCanceledOnTouchOutside(true);

        ListItem exportRow = new ListItem(activity, themeSettings);
        exportRow.setTitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_export"));
        exportRow.setSubtitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_export_summary"));
        exportRow.setBareLeadingIcon(IconView.IconType.UPLOAD, themeSettings.primaryAccent(activity));
        exportRow.setOnClickListener(ignored -> {
            backupDialog.dismiss();
            String json = BookmarkFolderStore.shared().exportJson(activity);
            ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("Piko bookmark folders", json));
            }
            Utils.showToastShort(BookmarkFolderSheet.str("piko_newx_bookmark_folders_exported"));
        });
        actions.addView(exportRow);
        actions.addView(SettingsUi.divider(activity));

        ListItem importRow = new ListItem(activity, themeSettings);
        importRow.setTitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_import"));
        importRow.setSubtitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_import_summary"));
        importRow.setBareLeadingIcon(IconView.IconType.DOWNLOAD, themeSettings.primaryAccent(activity));
        importRow.setOnClickListener(ignored -> {
            backupDialog.dismiss();
            showImportDialog();
        });
        actions.addView(importRow);

        ButtonView cancel = SettingsUi.dialogButton(activity, BookmarkFolderSheet.str("piko_newx_settings_cancel"));
        cancel.setOnClickListener(ignored -> backupDialog.dismiss());
        backupDialog.addButton(cancel).show();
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

    private void showPostActionsDialog(BookmarkFolderStore.SavedPost post, @Nullable String folderId) {
        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.VERTICAL);

        String title;
        if (post.getAuthorUsername() != null && !post.getAuthorUsername().trim().isEmpty()) {
            title = "@" + post.getAuthorUsername();
        } else if (post.getAuthorName() != null && !post.getAuthorName().trim().isEmpty()) {
            title = post.getAuthorName();
        } else {
            title = BookmarkFolderSheet.format("piko_newx_bookmark_folders_post_fallback", post.getId());
        }

        DialogView menu = new DialogView(activity)
                .setTitle(title)
                .setBodyView(actions);
        menu.getDialog().setCanceledOnTouchOutside(true);

        ListItem openRow = new ListItem(activity, themeSettings);
        openRow.setTitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_open_post"));
        openRow.setBareLeadingIcon(IconView.IconType.EXTERNAL_LINK, themeSettings.primaryText(activity));
        openRow.setOnClickListener(ignored -> {
            menu.dismiss();
            openPostInX(post);
        });
        actions.addView(openRow);
        actions.addView(SettingsUi.divider(activity));

        ListItem manageRow = new ListItem(activity, themeSettings);
        manageRow.setTitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_manage_folders"));
        manageRow.setBareLeadingIcon(IconView.IconType.FOLDER, themeSettings.primaryText(activity));
        manageRow.setOnClickListener(ignored -> {
            menu.dismiss();
            Window targetWindow = dialog.getWindow() != null ? dialog.getWindow() : activity.getWindow();
            BookmarkFolderSheet.show(activity, post, targetWindow, false, null, this::render);
        });
        actions.addView(manageRow);
        actions.addView(SettingsUi.divider(activity));

        ListItem copyRow = new ListItem(activity, themeSettings);
        copyRow.setTitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_copy_link"));
        copyRow.setBareLeadingIcon(IconView.IconType.COPY_LINK, themeSettings.primaryText(activity));
        copyRow.setOnClickListener(ignored -> {
            menu.dismiss();
            ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText(
                        "Post link",
                        "https://x.com/i/status/" + post.getId()
                ));
            }
            Utils.showToastShort(BookmarkFolderSheet.str("piko_newx_bookmark_folders_link_copied"));
        });
        actions.addView(copyRow);

        if (folderId != null) {
            actions.addView(SettingsUi.divider(activity));
            ListItem removeRow = new ListItem(activity, themeSettings);
            removeRow.setTitle(BookmarkFolderSheet.str("piko_newx_bookmark_folders_remove_from_folder"));
            removeRow.setBareLeadingIcon(IconView.IconType.TRASH, Color.rgb(244, 33, 46));
            removeRow.setOnClickListener(ignored -> {
                menu.dismiss();
                BookmarkFolderStore.shared().removePostFromFolder(activity, folderId, post.getId());
                render();
            });
            actions.addView(removeRow);
        }

        ButtonView cancel = SettingsUi.dialogButton(activity, BookmarkFolderSheet.str("piko_newx_settings_cancel"));
        cancel.setOnClickListener(ignored -> menu.dismiss());
        menu.addButton(cancel).show();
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
