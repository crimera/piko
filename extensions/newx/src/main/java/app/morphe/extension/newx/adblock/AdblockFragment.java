/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.List;

import app.morphe.extension.crimera.settings.CustomScreenFragment;
import app.morphe.extension.crimera.settings.SettingsUi;
import app.morphe.extension.crimera.ui.ButtonView;
import app.morphe.extension.crimera.ui.DialogView;
import app.morphe.extension.newx.settings.NewXSettingsActivity;
import app.morphe.extension.newx.ui.Theme;
import app.morphe.extension.shared.StringRef;

/** Settings screen of the in-app browser's ad blocker: its switch, its filter lists and own filters. */
@SuppressWarnings("deprecation")
public final class AdblockFragment extends CustomScreenFragment {
    private static final int ERROR_COLOR = Color.rgb(244, 33, 46);

    private final AdblockSettings settings = AdblockSettings.shared();
    private final FilterUpdater updater = FilterUpdater.shared();
    private LinearLayout listsContainer;
    private ButtonView updateButton;
    private TextView updateStatus;

    /** Creates the settings so that a backup includes them even if this screen was never opened. */
    public static void loadSettings() {
        AdblockSettings.shared();
    }

    @Override
    public View onCreateView(
            LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        Context context = getActivity();
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(SettingsUi.backgroundColor(context));

        SettingsUi.SwitchRow masterSwitch = SettingsUi.switchRow(
                context,
                text("piko_newx_adblock_enabled_title"),
                text("piko_newx_adblock_enabled_summary"),
                settings.isEnabled()
        );
        masterSwitch.setOnCheckedChangeListener(this::setBlockingEnabled);
        root.addView(masterSwitch, fullWidth());
        root.addView(SettingsUi.divider(context));

        ScrollView scroll = new ScrollView(context);
        listsContainer = new LinearLayout(context);
        listsContainer.setOrientation(LinearLayout.VERTICAL);
        listsContainer.setPadding(0, dp(12f), 0, dp(32f));
        scroll.addView(listsContainer, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        refresh();
        return root;
    }

    @Override
    public void onResume() {
        super.onResume();
        Activity activity = getActivity();
        if (activity instanceof NewXSettingsActivity settingsActivity) {
            settingsActivity.setPageTitle(text("piko_newx_adblock_title"));
        }
    }

    @Override
    public void onDestroyView() {
        listsContainer = null;
        updateButton = null;
        updateStatus = null;
        super.onDestroyView();
    }

    private void setBlockingEnabled(boolean enabled) {
        settings.setEnabled(enabled);
        if (enabled) updater.prepare();
        applyEnabledState();
    }

    // region screen

    private void refresh() {
        if (listsContainer == null) return;
        listsContainer.removeAllViews();
        addUpdateSection();

        FilterListCatalog.Group group = null;
        for (FilterList list : FilterListCatalog.LISTS) {
            if (list.group != group) {
                group = list.group;
                addHeader(groupTitle(group));
            }
            addListRow(list);
        }

        addHeader("piko_newx_adblock_group_custom");
        List<FilterList> customLists = settings.customLists();
        for (FilterList list : customLists) addListRow(list);
        addAction("piko_newx_adblock_add_list", this::showAddListDialog);

        addHeader("piko_newx_adblock_group_own_filters");
        addAction("piko_newx_adblock_edit_filters", this::showOwnFiltersDialog);
        applyEnabledState();
    }

    private void addUpdateSection() {
        Context context = getActivity();
        updateButton = SettingsUi.sheetButton(context, text("piko_newx_adblock_update"));
        updateButton.setGravity(Gravity.CENTER);
        updateButton.setOnClickListener(ignored -> updateEnabledLists());
        LinearLayout.LayoutParams buttonParams = fullWidth();
        buttonParams.setMargins(dp(20f), dp(4f), dp(20f), 0);
        listsContainer.addView(updateButton, buttonParams);

        updateStatus = SettingsUi.summaryText(context);
        updateStatus.setPadding(dp(20f), dp(8f), dp(20f), 0);
        updateStatus.setText(text("piko_newx_adblock_update_summary"));
        listsContainer.addView(updateStatus, fullWidth());
    }

    private void addHeader(String titleResource) {
        TextView header = SettingsUi.summaryText(getActivity());
        header.setTextColor(Theme.primaryAccent(getActivity()));
        header.setText(text(titleResource));
        header.setPadding(dp(20f), dp(24f), dp(20f), dp(4f));
        listsContainer.addView(header, fullWidth());
    }

    private void addListRow(FilterList list) {
        SettingsUi.SwitchRow row = SettingsUi.switchRow(
                getActivity(),
                list.title,
                listStatus(list),
                settings.isListEnabled(list)
        );
        row.setOnCheckedChangeListener(enabled -> {
            settings.setListEnabled(list, enabled);
            if (enabled) updater.onListEnabled(list, (done, total, failed) -> onListDownloaded(done, total));
            else updater.rebuild();
        });
        if (list.isCustom()) {
            row.setOnLongClickListener(ignored -> {
                showRemoveListDialog(list);
                return true;
            });
        }
        listsContainer.addView(row, fullWidth());
        if (list.isCustom()) {
            ButtonView remove = new ButtonView(
                    getActivity(), ButtonView.ButtonStyle.TEXT, text("piko_newx_adblock_remove"));
            remove.setTextColor(ERROR_COLOR);
            remove.setOnClickListener(ignored -> showRemoveListDialog(list));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMarginStart(dp(12f));
            listsContainer.addView(remove, params);
        }
    }

    private void addAction(String titleResource, Runnable action) {
        TextView row = SettingsUi.titleText(getActivity());
        row.setText(text(titleResource));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinHeight(dp(56f));
        row.setPadding(dp(20f), dp(10f), dp(20f), dp(10f));
        SettingsUi.applyRippleBackground(row);
        row.setOnClickListener(ignored -> action.run());
        listsContainer.addView(row, fullWidth());
    }

    @Nullable
    private String listStatus(FilterList list) {
        long updatedAt = updater.updatedAt(list);
        if (updater.hasFailed(list)) return text("piko_newx_adblock_list_failed");
        if (updatedAt == 0) {
            return settings.isListEnabled(list) ? text("piko_newx_adblock_list_missing") : null;
        }
        CharSequence age = DateUtils.getRelativeTimeSpanString(
                updatedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS);
        return String.format(text("piko_newx_adblock_list_updated"), age);
    }

    private void applyEnabledState() {
        if (listsContainer != null) listsContainer.setAlpha(settings.isEnabled() ? 1f : 0.45f);
    }

    private static String groupTitle(FilterListCatalog.Group group) {
        return switch (group) {
            case DEFAULT -> "piko_newx_adblock_group_default";
            case ADS -> "piko_newx_adblock_group_ads";
            case PRIVACY -> "piko_newx_adblock_group_privacy";
            case SECURITY -> "piko_newx_adblock_group_security";
            case ANNOYANCES -> "piko_newx_adblock_group_annoyances";
            case REGIONS -> "piko_newx_adblock_group_regions";
            case CUSTOM -> "piko_newx_adblock_group_custom";
        };
    }

    // endregion

    // region updates

    private void updateEnabledLists() {
        if (!updater.updateEnabled(this::onUpdateProgress)) {
            updateStatus.setText(text("piko_newx_adblock_update_running"));
            return;
        }
        updateButton.setEnabled(false);
    }

    private void onUpdateProgress(int done, int total, int failed) {
        // The screen may have been closed while the lists were downloading.
        if (listsContainer == null) return;
        if (done < total) {
            updateStatus.setText(String.format(text("piko_newx_adblock_update_progress"), done + 1, total));
            return;
        }
        refresh();
        updateStatus.setText(failed == 0
                ? String.format(text("piko_newx_adblock_update_done"), total)
                : String.format(text("piko_newx_adblock_update_partial"), total - failed, failed));
    }

    private void onListDownloaded(int done, int total) {
        if (done == total) refresh();
    }

    // endregion

    // region dialogs

    private void showAddListDialog() {
        Context context = getActivity();
        LinearLayout form = form(context);
        EditText url = SettingsUi.textInput(
                context,
                text("piko_newx_adblock_list_url_hint"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
        );
        form.addView(url, fullWidth());
        EditText title = SettingsUi.textInput(
                context,
                text("piko_newx_adblock_list_name_hint"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        );
        LinearLayout.LayoutParams titleParams = fullWidth();
        titleParams.topMargin = dp(12f);
        form.addView(title, titleParams);
        TextView error = SettingsUi.summaryText(context);
        error.setTextColor(ERROR_COLOR);
        error.setPadding(0, dp(8f), 0, 0);
        error.setVisibility(View.GONE);
        form.addView(error, fullWidth());

        DialogView dialog = dialog("piko_newx_adblock_add_list", form);
        addDialogButton(dialog, "piko_newx_adblock_cancel", dialog::dismiss);
        addDialogButton(dialog, "piko_newx_adblock_add", () -> {
            try {
                FilterList list = settings.addCustomList(url.getText().toString(), title.getText().toString());
                updater.onListEnabled(list, (done, total, failed) -> onListDownloaded(done, total));
                dialog.dismiss();
                refresh();
            } catch (AdblockSettings.InvalidUrlException exception) {
                error.setText(text(exception.error == AdblockSettings.UrlError.DUPLICATE
                        ? "piko_newx_adblock_url_duplicate"
                        : "piko_newx_adblock_url_invalid"));
                error.setVisibility(View.VISIBLE);
            }
        });
        dialog.show();
    }

    private void showRemoveListDialog(FilterList list) {
        LinearLayout body = form(getActivity());
        TextView message = SettingsUi.summaryText(getActivity());
        message.setText(list.urls.get(0));
        body.addView(message, fullWidth());
        DialogView dialog = dialog("piko_newx_adblock_remove_list", body);
        addDialogButton(dialog, "piko_newx_adblock_cancel", dialog::dismiss);
        addDialogButton(dialog, "piko_newx_adblock_remove", () -> {
            settings.removeCustomList(list);
            updater.rebuild();
            updater.delete(list);
            dialog.dismiss();
            refresh();
        }).setTextColor(ERROR_COLOR);
        dialog.show();
    }

    private void showOwnFiltersDialog() {
        Context context = getActivity();
        LinearLayout form = form(context);
        EditText filters = SettingsUi.textInput(
                context,
                text("piko_newx_adblock_filters_hint"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        );
        filters.setMinLines(6);
        filters.setGravity(Gravity.TOP | Gravity.START);
        filters.setText(settings.userFilters());
        form.addView(filters, fullWidth());

        DialogView dialog = dialog("piko_newx_adblock_edit_filters", form);
        addDialogButton(dialog, "piko_newx_adblock_cancel", dialog::dismiss);
        addDialogButton(dialog, "piko_newx_adblock_save", () -> {
            settings.setUserFilters(filters.getText().toString());
            updater.rebuild();
            dialog.dismiss();
        });
        dialog.show();
    }

    private LinearLayout form(Context context) {
        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(24f), dp(8f), dp(24f), 0);
        return form;
    }

    private DialogView dialog(String titleResource, View body) {
        DialogView dialog = new DialogView(getActivity())
                .setTitle(text(titleResource))
                .setScrollableBodyView(body);
        dialog.getDialog().setCanceledOnTouchOutside(true);
        return dialog;
    }

    private ButtonView addDialogButton(DialogView dialog, String titleResource, Runnable action) {
        ButtonView button = new ButtonView(getActivity(), ButtonView.ButtonStyle.TEXT, text(titleResource));
        button.setOnClickListener(ignored -> action.run());
        dialog.addButton(button);
        return button;
    }

    // endregion

    private int dp(float value) {
        return Theme.dpToPx(getActivity(), value);
    }

    private static String text(String resource) {
        return StringRef.str(resource);
    }

    private static LinearLayout.LayoutParams fullWidth() {
        return new LinearLayout.LayoutParams(-1, -2);
    }
}
