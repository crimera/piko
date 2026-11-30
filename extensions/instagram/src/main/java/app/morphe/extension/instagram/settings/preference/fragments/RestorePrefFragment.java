/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference.fragments;

import app.morphe.extension.instagram.utils.InstaUtils;
import static app.morphe.extension.instagram.utils.IgStr.str;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import android.app.Fragment;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import app.morphe.extension.instagram.patches.customise.emoji.EmojiFontStorage;
import app.morphe.extension.instagram.patches.customise.font.FontStorage;
import app.morphe.extension.instagram.patches.dm.InboxLock;
import app.morphe.extension.instagram.patches.focusLock.FocusLock;
import app.morphe.extension.instagram.settings.SettingsBackup;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

public class RestorePrefFragment extends Fragment {

    private static final int READ_REQUEST_CODE = 42;
    private static final long MAX_RESTORE_BYTES = 16L * 1024 * 1024;

    private static final String[] FONT_MIME_TYPES = {
            "font/ttf",
            "font/otf",
            "application/x-font-ttf",
            "application/octet-stream"
    };

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private File destinationFile;
    private Context context;
    private boolean isSettingsImport;
    private boolean isFontImport;
    private boolean isEmojiFontImport;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        context = getActivity() != null ? getActivity() : Utils.getContext();
        Bundle args = getArguments();

        if (args != null) {
            if (args.containsKey("piko_import_dev_overrides")) {
                destinationFile = new File(context.getFilesDir() + "/mobileconfig", "mc_overrides.json");
            } else if (args.containsKey("piko_import_id_mapping")) {
                destinationFile = new File(context.getFilesDir() + "/mobileconfig", "id_name_mapping.json");
            } else if (args.containsKey("piko_import_pref")) {
                // Importing an older settings file would drop an active Focus Lock.
                if (FocusLock.isActive()) {
                    toast(str("piko_focus_lock_blocked_action"));
                    finishHost();
                    return;
                }
                isSettingsImport = true;
            } else if (args.containsKey("piko_pref_add_font")) {
                // FontStorage decides where the font goes, and validates it first.
                isFontImport = true;
            } else if (args.containsKey("piko_pref_add_emoji")) {
                isFontImport = true;
                isEmojiFontImport = true;
            }
        }
        if (savedInstanceState == null) {
            if (destinationFile != null || isSettingsImport || isFontImport) {
                // An imported file can turn Inbox lock off, so it has to be confirmed first while the lock is up.
                if (isSettingsImport && getActivity() != null) {
                    InboxLock.confirmIfLocked(getActivity(), this::requestFileForRestore, this::finishHost);
                } else {
                    requestFileForRestore();
                }
            } else {
                toast(str("piko_import_fail"));
                finishHost();
            }
        }
    }

    public void requestFileForRestore() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            if (isFontImport) {
                intent.putExtra(Intent.EXTRA_MIME_TYPES, FONT_MIME_TYPES);
            }
            startActivityForResult(intent, READ_REQUEST_CODE);
        } catch (Exception e) {
            Logger.printException(() -> "requestFileForRestore failure", e);
            toast(str(e instanceof ActivityNotFoundException
                    ? "piko_file_picker_unavailable"
                    : "piko_import_fail"));
            finishHost();
        }
    }

    /**
     * Imports a picked font off the main thread: a font can be several
     * megabytes and often comes from a cloud-backed provider, which could otherwise cause an ANR.
     */
    private void receiveFont(Context ctx, Uri uri) {
        new Thread(() -> {
            FontStorage.ImportResult result = isEmojiFontImport
                    ? EmojiFontStorage.importFrom(ctx, uri) : FontStorage.importFrom(ctx, uri);

            mainHandler.post(() -> {
                switch (result) {
                    case ADDED:
                        toast(str("piko_pref_add_font_success"));
                        break;
                    case NOT_A_FONT:
                        toast(str("piko_pref_add_font_invalid"));
                        break;
                    case TOO_LARGE:
                        toast(str("piko_pref_add_font_too_large"));
                        break;
                    default:
                        toast(str("piko_pref_add_font_fail"));
                        break;
                }
                finishHost();
            });
        }).start();
    }

    private void receiveFileForRestore(Context ctx, Uri uri) {
        File tempFile = null;
        try {
            File parent = isSettingsImport ? ctx.getCacheDir() : destinationFile.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            tempFile = File.createTempFile("piko-import-", ".tmp", parent);
            long total = 0;
            try (InputStream in = ctx.getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(tempFile)) {
                if (in == null) throw new IOException("Could not open " + uri);
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_RESTORE_BYTES) throw new IOException("File is too large to restore");
                    out.write(buffer, 0, read);
                }
            }

            if (isSettingsImport) {
                try (InputStream in = new FileInputStream(tempFile)) {
                    SettingsBackup.restore(ctx, in);
                }
            } else if (!isValidRestoreFile(tempFile) || !tempFile.renameTo(destinationFile)) {
                throw new IOException("Could not replace " + destinationFile);
            }
        } catch (Exception e) {
            toast(str("piko_import_fail"));
            Logger.printException(() -> "import failure", e);
            return;
        } finally {
            if (tempFile != null) tempFile.delete();
        }
        toast(str("piko_import_success"));
        InstaUtils.restartApp(ctx);
    }

    private boolean isValidRestoreFile(File file) {
        try {
            byte[] bytes = new byte[(int) file.length()];
            try (InputStream in = new FileInputStream(file)) {
                int offset = 0;
                while (offset < bytes.length) {
                    int read = in.read(bytes, offset, bytes.length - offset);
                    if (read < 0) return false;
                    offset += read;
                }
            }
            JSONTokener tokener = new JSONTokener(new String(bytes, StandardCharsets.UTF_8));
            Object json = tokener.nextValue();
            if (tokener.nextClean() != 0) return false;
            if (destinationFile.getName().equals("id_name_mapping.json")) {
                if (!(json instanceof JSONArray) || ((JSONArray) json).length() == 0) return false;
                JSONArray array = (JSONArray) json;
                for (int i = 0; i < array.length(); i++) {
                    if (!(array.get(i) instanceof String) || ((String) array.get(i)).isEmpty()) return false;
                }
                return true;
            }
            return json instanceof JSONObject || json instanceof JSONArray;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent intent) {
        super.onActivityResult(requestCode, resultCode, intent);

        if (resultCode == Activity.RESULT_CANCELED) {
            finishHost();
            return;
        }

        if (requestCode == READ_REQUEST_CODE && resultCode == Activity.RESULT_OK && intent != null) {
            Uri uri = intent.getData();
            Context ctx = getActivity() != null ? getActivity() : context;
            if (uri == null) {
                toast(str("piko_fail_no_path"));
            } else if (isFontImport) {
                // Finishes itself once the font is imported off the main thread.
                receiveFont(ctx, uri);
                return;
            } else {
                receiveFileForRestore(ctx, uri);
            }
        }
        finishHost();
    }

    private void finishHost() {
        if (getActivity() != null) {
            getActivity().finish();
        }
    }

    private static void toast(String msg) {
        Utils.showToastShort(msg);
    }
}
