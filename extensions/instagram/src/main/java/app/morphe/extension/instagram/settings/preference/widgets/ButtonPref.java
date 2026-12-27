/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference.widgets;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.preference.Preference;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.instagram.patches.customise.emoji.EmojiFontStorage;
import app.morphe.extension.instagram.settings.ActivityHook;
import app.morphe.extension.instagram.settings.SettingsReset;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.settings.preference.fragments.FragmentHook;
import app.morphe.extension.instagram.patches.customise.font.FontStorage;
import app.morphe.extension.instagram.patches.download.DownloadMapping;
import app.morphe.extension.instagram.patches.devFlags.RecommendedFlags;
import app.morphe.extension.instagram.settings.preference.SettingsCategory;
import app.morphe.extension.instagram.utils.InstaUtils;
import app.morphe.extension.instagram.patches.focusLock.FocusLockDialogs;
import app.morphe.extension.instagram.patches.dm.HiddenChats;
import app.morphe.extension.instagram.patches.dm.SavedMessagesHook;

import static app.morphe.extension.instagram.utils.IgStr.str;

public class ButtonPref extends Preference {
    private final Context context;
    private boolean pressedHighlightEnabled;


    public ButtonPref(Context context) {
        super(context);
        this.context = context;
        init();
    }

    public ButtonPref(Context context, AttributeSet attrs) {
        super(context, attrs);
        this.context = context;
        init();
    }

    public ButtonPref(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        this.context = context;
        init();
    }


    private void confirmFontDeletion(Runnable deleteFont) {
        new AlertDialog.Builder(InstagramPreferenceStyle.dialogContext(context))
                .setMessage(getTitle())
                .setNegativeButton(str("piko_cancel"), null)
                .setPositiveButton(str("piko_delete"), (dialog, which) -> deleteFont.run())
                .show();
    }

    private static void showFontDeleteResult(FontStorage.DeleteResult result) {
        Utils.showToastShort(str(
                result == FontStorage.DeleteResult.DELETED ? "piko_pref_delete_font_success" :
                result == FontStorage.DeleteResult.NOT_FOUND ? "piko_pref_delete_font_warn" :
                        "piko_pref_delete_font_fail"));
    }

    private void init() {

        setOnPreferenceClickListener(new OnPreferenceClickListener() {
            @Override
            public boolean onPreferenceClick(Preference preference) {
                try {
                    String key = getKey();
                    if (key == null) {
                        return true;
                    }

                    if (key.equals("piko_export_dev_overrides") || key.equals("piko_import_dev_overrides") || key.equals("piko_import_id_mapping")
                            || key.equals("piko_export_pref") || key.equals("piko_import_pref")
                            || key.equals("piko_download_set_path") || key.equals("piko_pref_add_font")
                            || key.equals("piko_pref_add_emoji")) {
                        ActivityHook.launchFragment((Activity) context, key);

                    } else if (key.equals("piko_reset_pref")) {
                        SettingsReset.showConfirmationDialog(context);

                    } else if (key.equals("piko_focus_lock_action")) {
                        FocusLockDialogs.onActionPressed(context, ButtonPref.this);

                    } else if (key.equals("piko_pref_delete_font")) {
                        confirmFontDeletion(() -> showFontDeleteResult(FontStorage.delete()));
                    } else if (key.equals("piko_pref_delete_emoji")) {
                        confirmFontDeletion(() -> Utils.runOnBackgroundThread(() -> {
                            FontStorage.DeleteResult result = EmojiFontStorage.delete();
                            Utils.runOnMainThread(() -> showFontDeleteResult(result));
                        }));

                    } else if (key.equals("piko_export_experiment_list")) {
                        InstaUtils.exportExperiments(false);

                    } else if (key.equals("piko_export_experiment_mappings")) {
                        InstaUtils.exportExperiments(true);

                    } else if (key.equals("piko_download_id_mapping")) {
                        DownloadMapping.downloadMapping();

                    } else if (key.equals("piko_view_saved_instants")) {
                        ActivityHook.launchActivity(context,
                                app.morphe.extension.instagram.patches.instants.InstantsVaultActivity.class);

                    } else if (key.equals("view_hidden_chats")) {
                        HiddenChats.open((Activity) context);

                    } else if (key.equals("view_deleted_messages")) {
                        SavedMessagesHook.openDeletedMessages(context);

                    } else if (FragmentHook.isFragmentKey(key)) {
                        FragmentHook.startFragment(key);

                    } else if (key.equals("piko_rec_flags_refresh_file")) {
                        RecommendedFlags.downloadRecommendedFlagsFile();
                    }
                } catch (Exception e) {
                    Utils.showToastShort(e.getMessage());
                    Logger.printException(() -> "Preference button onclick failure", e);
                }
                return true;
            }
        });
    }

    @Override
    protected View onCreateView(ViewGroup parent) {
        return InstagramPreferenceStyle.createPreferenceView(context, InstagramPreferenceStyle.TRAILING_CHEVRON, SettingsCategory.iconResourceNameForKey(getKey()));
    }

    @Override
    protected void onBindView(View view) {
        String key = getKey();
        InstagramPreferenceStyle.bindText(this, view);
        InstagramPreferenceStyle.bindIcon(view, SettingsCategory.iconResourceNameForKey(key));
        InstagramPreferenceStyle.setTrailingVisible(view, hasVisibleTrail(key));
        InstagramPreferenceStyle.setPressedHighlightEnabled(
                view,
                pressedHighlightEnabled
        );
    }

    private static boolean hasVisibleTrail(String key) {
        return FragmentHook.isFragmentKey(key)
                || (key != null
                && (key.equals("piko_export_dev_overrides")
                || key.equals("piko_import_dev_overrides")
                || key.equals("piko_import_id_mapping")
                || key.equals("piko_export_pref")
                || key.equals("piko_import_pref")
                || key.equals("piko_reset_pref")
                || key.equals("piko_focus_lock_action")
                || key.equals("piko_download_set_path")
                || key.equals("piko_export_experiment_list")
                || key.equals("piko_export_experiment_mappings")
                || key.equals("piko_download_id_mapping")
                || key.equals("piko_rec_flags_refresh_file")
                || key.equals("piko_view_saved_instants")
                || key.equals("piko_pref_add_font")
                || key.equals("piko_pref_delete_font")
                || key.equals("piko_pref_add_emoji")
                || key.equals("piko_pref_delete_emoji")
                || key.equals("view_hidden_chats")
                || key.equals("view_deleted_messages")));
    }

    private static boolean hasPressedHighlight(String key) {
        return FragmentHook.isFragmentKey(key)
                && !Constants.PIKO_FRAGMENT_FOCUS_LOCK.equals(key)
                && !Constants.PIKO_FRAGMENT_REC_FLAGS.equals(key);
    }

    public void setPressedHighlightEnabled(boolean enabled) {
        if (pressedHighlightEnabled != enabled) {
            pressedHighlightEnabled = enabled;
            notifyChanged();
        }
    }
}
