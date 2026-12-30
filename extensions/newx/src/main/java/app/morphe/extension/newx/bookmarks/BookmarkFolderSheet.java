package app.morphe.extension.newx.bookmarks;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import app.morphe.extension.crimera.settings.SettingsUi;
import app.morphe.extension.crimera.sheet.BottomSheetView;
import app.morphe.extension.crimera.sheet.IconView;
import app.morphe.extension.crimera.sheet.ListItem;
import app.morphe.extension.crimera.ui.ButtonView;
import app.morphe.extension.crimera.ui.TrayView;
import app.morphe.extension.newx.misc.UpdateFont;
import app.morphe.extension.newx.ui.Theme;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.shared.Utils;

/**
 * Bottom sheet shown when long-pressing an inline bookmark button (or managing a post's folders).
 * Built on NewX's {@link BottomSheetView}, {@link ListItem}, {@link IconView}, {@link ButtonView},
 * and {@link DialogView}. Mounted in the host window's decorView when opened mid-long-press so
 * sliding while still holding highlights the folder under the finger and releasing toggles it.
 */
final class BookmarkFolderSheet {

    private static final class FolderRowEntry {
        final BookmarkFolderStore.BookmarkFolder folder;
        final ListItem view;
        final boolean selected;

        FolderRowEntry(BookmarkFolderStore.BookmarkFolder folder, ListItem view, boolean selected) {
            this.folder = folder;
            this.view = view;
            this.selected = selected;
        }
    }

    interface FolderCreatedCallback {
        void onCreated(BookmarkFolderStore.BookmarkFolder folder);
    }

    private BookmarkFolderSheet() {
    }

    static void show(
            Activity activity,
            BookmarkFolderStore.SavedPost post,
            @Nullable Window hostWindow,
            boolean fromLongPress,
            @Nullable Runnable onAddedToFolder,
            @Nullable Runnable onFoldersChanged
    ) {
        show(activity, post, hostWindow, fromLongPress, onAddedToFolder, onFoldersChanged, null);
    }

    static void show(
            Activity activity,
            BookmarkFolderStore.SavedPost post,
            @Nullable Window hostWindow,
            boolean fromLongPress,
            @Nullable Runnable onAddedToFolder,
            @Nullable Runnable onFoldersChanged,
            @Nullable Runnable onDismissed
    ) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        Window targetWindow = hostWindow != null ? hostWindow : activity.getWindow();
        if (targetWindow == null) return;

        Theme.SettingsSnapshot themeSettings = Theme.snapshot();
        BottomSheetView sheet = new BottomSheetView(activity)
                .setFloatingTrayStyle(true);
        sheet.setTitle(str("piko_newx_bookmark_folders_title"));

        final boolean[] browseClicked = new boolean[]{false};
        ButtonView browseButton = new ButtonView(
                activity,
                ButtonView.ButtonStyle.TEXT,
                str("piko_newx_bookmark_folders_open_all")
        );
        browseButton.setPill(true);
        browseButton.setOnClickListener(ignored -> {
            browseClicked[0] = true;
            sheet.dismiss(() -> BookmarkFoldersScreen.show(activity));
        });
        sheet.setHeaderTrailingView(browseButton);

        LinearLayout listContainer = new LinearLayout(activity);
        listContainer.setOrientation(LinearLayout.VERTICAL);

        List<FolderRowEntry> folderRows = new ArrayList<>();
        final FolderRowEntry[] hoveredEntry = new FolderRowEntry[]{null};
        final Drawable[] hoveredSavedBackground = new Drawable[]{null};

        // Active hold-to-select state (when opened mid-long-press while finger is still down).
        final boolean[] holdingGesture = new boolean[]{fromLongPress};
        final boolean[] cancelledUnderlying = new boolean[]{false};
        final boolean[] dragSelecting = new boolean[]{false};
        final float[] anchor = new float[]{Float.NaN, Float.NaN};
        float dragSlop = ViewConfiguration.get(activity).getScaledTouchSlop();

        Runnable clearHoverHighlight = () -> {
            FolderRowEntry current = hoveredEntry[0];
            if (current == null) return;
            current.view.setBackground(hoveredSavedBackground[0]);
            hoveredEntry[0] = null;
            hoveredSavedBackground[0] = null;
        };

        sheet.setOnOverlayCleanup(() -> {
            holdingGesture[0] = false;
            clearHoverHighlight.run();
            if (onDismissed != null && !browseClicked[0]) {
                onDismissed.run();
            }
        });

        final Runnable[] rebuildFolders = new Runnable[1];

        java.util.function.BiConsumer<BookmarkFolderStore.BookmarkFolder, Boolean> toggleMembershipWithToast =
                (folder, announce) -> {
                    Set<String> currentIds = BookmarkFolderStore.shared().folderIdsForPost(activity, post.getId());
                    boolean currentlyInFolder = currentIds.contains(folder.getId());
                    if (currentlyInFolder) {
                        BookmarkFolderStore.shared().removePostFromFolder(activity, folder.getId(), post.getId());
                        if (announce) {
                            Utils.showToastShort(format("piko_newx_bookmark_folders_removed_from", folder.getName()));
                        }
                    } else {
                        boolean added = BookmarkFolderStore.shared().addPostToFolder(activity, folder.getId(), post);
                        if (added && onAddedToFolder != null) {
                            onAddedToFolder.run();
                        }
                        if (added && announce) {
                            Utils.showToastShort(format("piko_newx_bookmark_folders_added_to", folder.getName()));
                        }
                    }
                    if (onFoldersChanged != null) onFoldersChanged.run();
                    rebuildFolders[0].run();
                };

        rebuildFolders[0] = () -> {
            clearHoverHighlight.run();
            folderRows.clear();
            listContainer.removeAllViews();

            List<BookmarkFolderStore.BookmarkFolder> folders = BookmarkFolderStore.shared().folders(activity);
            Set<String> memberships = BookmarkFolderStore.shared().folderIdsForPost(activity, post.getId());

            if (folders.isEmpty()) {
                listContainer.addView(buildEmptyCard(activity, themeSettings));
                return;
            }

            int rowPadH = Theme.dpToPx(activity, 24f);
            int rowPadV = Theme.dpToPx(activity, 8f);
            int rowMinH = Theme.dpToPx(activity, 60f);

            for (int i = 0; i < folders.size(); i++) {
                BookmarkFolderStore.BookmarkFolder folder = folders.get(i);
                boolean selected = memberships.contains(folder.getId());

                ListItem row = new ListItem(activity, themeSettings);
                row.setMinimumHeight(rowMinH);
                row.setPadding(rowPadH, rowPadV, rowPadH, rowPadV);
                row.setTitle(folder.getName());
                row.setSubtitle(postCountLabel(folder.getPostIds().size()));
                row.setLeadingIcon(
                        IconView.IconType.FOLDER,
                        selected ? themeSettings.onPrimaryContainer(activity) : themeSettings.primaryAccent(activity),
                        selected ? themeSettings.primaryContainer(activity) : themeSettings.surfaceVariant(activity)
                );

                IconView checkbox = new IconView(
                        activity,
                        selected ? IconView.IconType.CHECKBOX_CHECKED : IconView.IconType.CHECKBOX_UNCHECKED,
                        selected ? themeSettings.checkboxChecked(activity) : themeSettings.secondaryText(activity)
                );
                int checkSize = Theme.dpToPx(activity, 24f);
                checkbox.setLayoutParams(new ViewGroup.LayoutParams(checkSize, checkSize));
                row.setTrailingView(checkbox);

                row.setOnClickListener(ignored -> toggleMembershipWithToast.accept(folder, false));
                listContainer.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                ));
                folderRows.add(new FolderRowEntry(folder, row, selected));
            }
        };

        rebuildFolders[0].run();
        sheet.setScrollableBodyView(listContainer);

        ButtonView newFolderBtn = new ButtonView(
                activity,
                ButtonView.ButtonStyle.TONAL,
                str("piko_newx_bookmark_folders_new_folder")
        );
        newFolderBtn.setPill(true);
        newFolderBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        newFolderBtn.setOnClickListener(ignored -> showCreateFolderDialog(activity, created -> {
            boolean added = BookmarkFolderStore.shared().addPostToFolder(activity, created.getId(), post);
            if (added && onAddedToFolder != null) onAddedToFolder.run();
            if (onFoldersChanged != null) onFoldersChanged.run();
            rebuildFolders[0].run();
        }));

        ButtonView doneBtn = new ButtonView(
                activity,
                ButtonView.ButtonStyle.FILLED,
                str("piko_newx_bookmark_folders_done")
        );
        doneBtn.setPill(true);
        doneBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        doneBtn.setOnClickListener(ignored -> sheet.dismiss());

        sheet.addButton(newFolderBtn);
        sheet.addButton(doneBtn);

        if (fromLongPress) {
            sheet.showInWindow(targetWindow, (event, delegate) -> {
                if (!holdingGesture[0] || !sheet.isShowing()) return false;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        // Finger was already lifted before the next touch started.
                        holdingGesture[0] = false;
                        return false;
                    case MotionEvent.ACTION_MOVE: {
                        cancelUnderlyingGesture(event, delegate, cancelledUnderlying);
                        if (Float.isNaN(anchor[0])) {
                            anchor[0] = event.getRawX();
                            anchor[1] = event.getRawY();
                        }
                        if (!dragSelecting[0]
                                && Math.hypot(event.getRawX() - anchor[0], event.getRawY() - anchor[1]) > dragSlop) {
                            dragSelecting[0] = true;
                        }
                        if (dragSelecting[0] && !folderRows.isEmpty()) {
                            ScrollView scrollBody = sheet.getScrollableBody();
                            if (scrollBody != null) {
                                autoScrollIfNeeded(activity, scrollBody, event.getRawY());
                                FolderRowEntry hit = hitTestFolder(scrollBody, folderRows, event.getRawX(), event.getRawY());
                                applyHoverHighlight(activity, themeSettings, hit, hoveredEntry, hoveredSavedBackground, clearHoverHighlight);
                            }
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP: {
                        holdingGesture[0] = false;
                        cancelUnderlyingGesture(event, delegate, cancelledUnderlying);
                        FolderRowEntry picked = dragSelecting[0] ? hoveredEntry[0] : null;
                        clearHoverHighlight.run();
                        if (picked != null) {
                            int haptic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                                    ? HapticFeedbackConstants.CONFIRM
                                    : HapticFeedbackConstants.VIRTUAL_KEY;
                            picked.view.performHapticFeedback(haptic);
                            toggleMembershipWithToast.accept(picked.folder, true);
                            sheet.dismiss();
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_CANCEL:
                        holdingGesture[0] = false;
                        clearHoverHighlight.run();
                        return true;
                    default:
                        return false;
                }
            });
        } else {
            sheet.showInWindow(targetWindow, null);
        }
    }

    static void showCreateFolderDialog(Activity activity, FolderCreatedCallback onCreated) {
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dpToPx(activity, 24f);
        form.setPadding(pad, pad, pad, 0);

        EditText input = SettingsUi.textInput(
                activity,
                str("piko_newx_bookmark_folders_name_hint"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        );
        input.setSingleLine(true);
        form.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        TrayView tray = new TrayView(activity)
                .setTitle(str("piko_newx_bookmark_folders_new_folder"))
                .setBodyView(form);
        Window trayWindow = tray.getDialog().getWindow();
        if (trayWindow != null) {
            trayWindow.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }

        ButtonView create = SettingsUi.sheetButton(activity, str("piko_newx_bookmark_folders_create"));
        create.setOnClickListener(ignored -> {
            BookmarkFolderStore.BookmarkFolder created =
                    BookmarkFolderStore.shared().createFolder(activity, input.getText().toString());
            if (created != null) {
                tray.dismiss();
                onCreated.onCreated(created);
            }
        });

        tray.addButton(create).show();
    }

    private static View buildEmptyCard(Context context, Theme.SettingsSnapshot themeSettings) {
        LinearLayout wrapper = new LinearLayout(context);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        int marginH = Theme.dpToPx(context, 16f);
        int marginV = Theme.dpToPx(context, 12f);
        wrapper.setPadding(marginH, marginV, marginH, marginV);

        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Theme.dpToPx(context, 20f);
        box.setPadding(pad, pad, pad, pad);

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Theme.dpToPx(context, 16f));
        bg.setColor(themeSettings.surfaceVariant(context));
        box.setBackground(bg);

        TextView title = new TextView(context);
        title.setText(str("piko_newx_bookmark_folders_empty_sheet_title"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTypeface(UpdateFont.customTypefaceOr(Typeface.DEFAULT_BOLD));
        title.setTextColor(themeSettings.primaryText(context));
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        TextView hint = new TextView(context);
        hint.setText(str("piko_newx_bookmark_folders_empty_sheet_hint"));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        hint.setTypeface(UpdateFont.customTypefaceOr(hint.getTypeface()));
        hint.setTextColor(themeSettings.secondaryText(context));
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        hintParams.topMargin = Theme.dpToPx(context, 6f);
        box.addView(hint, hintParams);

        wrapper.addView(box, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        return wrapper;
    }

    private static void applyHoverHighlight(
            Context context,
            Theme.SettingsSnapshot themeSettings,
            @Nullable FolderRowEntry entry,
            FolderRowEntry[] hoveredEntry,
            Drawable[] hoveredSavedBackground,
            Runnable clearHoverHighlight
    ) {
        String currentId = hoveredEntry[0] != null ? hoveredEntry[0].folder.getId() : null;
        String nextId = entry != null ? entry.folder.getId() : null;
        if (currentId == null ? nextId == null : currentId.equals(nextId)) return;

        clearHoverHighlight.run();
        if (entry == null) return;

        hoveredEntry[0] = entry;
        hoveredSavedBackground[0] = entry.view.getBackground();

        GradientDrawable highlight = new GradientDrawable();
        highlight.setColor(themeSettings.primaryContainer(context));
        highlight.setStroke(Theme.dpToPx(context, 2f), themeSettings.primaryAccent(context));
        entry.view.setBackground(highlight);
        entry.view.performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE);
    }

    private static void cancelUnderlyingGesture(
            MotionEvent event,
            Window.Callback delegate,
            boolean[] cancelledUnderlying
    ) {
        if (cancelledUnderlying[0] || delegate == null) return;
        cancelledUnderlying[0] = true;
        MotionEvent cancel = MotionEvent.obtain(event);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        delegate.dispatchTouchEvent(cancel);
        cancel.recycle();
    }

    @Nullable
    private static FolderRowEntry hitTestFolder(
            ScrollView scrollBody,
            List<FolderRowEntry> rows,
            float rawX,
            float rawY
    ) {
        if (!isInside(scrollBody, rawX, rawY)) return null;
        for (FolderRowEntry entry : rows) {
            if (isInside(entry.view, rawX, rawY)) return entry;
        }
        return null;
    }

    private static void autoScrollIfNeeded(Context context, ScrollView scrollBody, float rawY) {
        int[] loc = new int[2];
        scrollBody.getLocationOnScreen(loc);
        int top = loc[1];
        int bottom = top + scrollBody.getHeight();
        int edge = Theme.dpToPx(context, 36f);
        int step = Theme.dpToPx(context, 8f);
        if (rawY < top + edge && scrollBody.canScrollVertically(-1)) {
            scrollBody.scrollBy(0, -step);
        } else if (rawY > bottom - edge && scrollBody.canScrollVertically(1)) {
            scrollBody.scrollBy(0, step);
        }
    }

    private static boolean isInside(View view, float rawX, float rawY) {
        int[] loc = new int[2];
        view.getLocationOnScreen(loc);
        return rawX >= loc[0]
                && rawX <= loc[0] + view.getWidth()
                && rawY >= loc[1]
                && rawY <= loc[1] + view.getHeight();
    }

    static String postCountLabel(int count) {
        String key = count == 1
                ? "piko_newx_bookmark_folders_post_count_one"
                : "piko_newx_bookmark_folders_post_count_other";
        return format(key, count);
    }

    static String str(String name) {
        return ResourceUtils.getStringOrThrow(name);
    }

    static String format(String name, Object... args) {
        return String.format(Locale.getDefault(), str(name), args);
    }
}
