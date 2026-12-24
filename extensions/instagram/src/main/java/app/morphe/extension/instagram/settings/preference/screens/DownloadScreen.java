/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference.screens;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.content.Context;
import android.preference.PreferenceScreen;

import app.morphe.extension.crimera.legacydownloader.StorageUtils;
import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.settings.preference.PreferenceHelper;
import app.morphe.extension.instagram.settings.preference.widgets.DownloadButtonPreference;
import app.morphe.extension.instagram.utils.Pref;

public final class DownloadScreen {
    private final Context context;
    private final PreferenceScreen screen;
    private final PreferenceHelper helper;

    public DownloadScreen(Context context, PreferenceScreen screen, PreferenceHelper helper) {
        this.context = context;
        this.screen = screen;
        this.helper = helper;
    }

    public static boolean isAvailable() {
        return SettingsStatus.downloadMedia || SettingsStatus.saveMediaCommentButton
                || SettingsStatus.downloadVoiceMessage || SettingsStatus.downloadWithExternalDownloader;
    }

    public void build() {
        boolean mediaDownloads = SettingsStatus.downloadMedia || SettingsStatus.saveMediaCommentButton;
        if (mediaDownloads) {
            addInternalDownloadPreferences();
        }
        if (mediaDownloads || SettingsStatus.downloadVoiceMessage) {
            addDownloadFilePreferences(mediaDownloads);
        }
        if (!SettingsStatus.downloadWithExternalDownloader) return;

        screen.addPreference(helper.switchPreference(
                str("piko_download_with_external_downloader"), "", Settings.DOWNLOAD_WITH_EXTERNAL_DOWNLOADER));
        screen.addPreference(helper.availableWhen(
                helper.editTextPreference(
                        str("piko_external_downloader_package_name"),
                        Pref.externalDownloaderPackageName(),
                        Settings.EXTERNAL_DOWNLOADER_PACKAGE_NAME),
                () -> SharedPref.getBooleanPref(Settings.DOWNLOAD_WITH_EXTERNAL_DOWNLOADER)));
    }

    private void addInternalDownloadPreferences() {
        screen.addPreference(helper.switchPreference(
                str("piko_enable_download"), "", Settings.ENABLE_DOWNLOAD));

        if (SettingsStatus.feedDownloadButton || SettingsStatus.reelDownloadButton
                || SettingsStatus.storyDownloadButton) {
            screen.addPreference(helper.availableWhen(
                    new DownloadButtonPreference(context),
                    () -> SharedPref.getBooleanPref(Settings.ENABLE_DOWNLOAD)));
        }

        if (SettingsStatus.downloadMedia) {
            screen.addPreference(helper.switchPreference(
                    str("piko_enable_direct_download"),
                    str("piko_enable_direct_download_desc"),
                    Settings.ENABLE_DIRECT_DOWNLOAD));
        }

        screen.addPreference(helper.switchPreference(
                str("piko_download_username_folder"),
                str("piko_download_username_folder_desc"),
                Settings.DOWNLOAD_USERNAME_FOLDER));

        screen.addPreference(helper.switchPreference(
                str("piko_prefer_dash_format"),
                str("piko_prefer_dash_format_desc"),
                Settings.PREFER_DASH_FORMAT));

        screen.addPreference(helper.availableWhen(
                helper.switchPreference(
                        str("piko_dash_audio_aac_lc"),
                        str("piko_dash_audio_aac_lc_desc"),
                        Settings.DASH_AUDIO_AAC_LC),
                () -> SharedPref.getBooleanPref(Settings.PREFER_DASH_FORMAT)));

        screen.addPreference(helper.switchPreference(
                str("piko_embed_download_metadata"),
                str("piko_embed_download_metadata_desc"),
                Settings.EMBED_DOWNLOAD_METADATA));
    }

    private void addDownloadFilePreferences(boolean showNameTemplate) {
        screen.addPreference(helper.listPreference(
                str("piko_download_conflict_policy"),
                str("piko_download_conflict_policy_desc"),
                Settings.DOWNLOAD_CONFLICT_POLICY));

        if (showNameTemplate) {
            screen.addPreference(helper.downloadFileNameTemplatePreference(
                    str("piko_download_file_name_template"),
                    Pref.downloadFileNameTemplate(),
                    Settings.DOWNLOAD_FILE_NAME_TEMPLATE));
        }

        screen.addPreference(helper.buttonPreference(
                str("piko_download_set_path"),
                StorageUtils.getCustomPathForDisplay(), "piko_download_set_path"));

    }
}
