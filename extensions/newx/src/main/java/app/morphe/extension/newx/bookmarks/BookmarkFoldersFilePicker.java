package app.morphe.extension.newx.bookmarks;

import android.app.Activity;
import android.app.Fragment;
import android.app.FragmentManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.shared.Utils;

/**
 * Headless fragment that runs the system document picker for bookmark folder backups. It is a
 * fragment rather than an activity result on the caller because the folders screen also opens
 * over X's own activities, whose onActivityResult Piko does not own.
 */
@SuppressWarnings("deprecation")
public final class BookmarkFoldersFilePicker extends Fragment {
    private static final String TAG = "piko_newx_bookmark_folders_file_picker";
    private static final int EXPORT_REQUEST_CODE = 1;
    private static final int IMPORT_REQUEST_CODE = 2;
    private static final int MAX_IMPORT_BYTES = 64 * 1024 * 1024;

    static void exportToFile(Activity activity) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        String timestamp = new SimpleDateFormat("yyyy_MM_dd_HH_mm_ss", Locale.US).format(new Date());
        intent.putExtra(Intent.EXTRA_TITLE, "piko_newx_bookmark_folders_" + timestamp + ".json");
        launch(activity, intent, EXPORT_REQUEST_CODE, "piko_newx_bookmark_folders_export_failed");
    }

    static void importFromFile(Activity activity) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        // Some providers don't report .json as application/json, so accept any type.
        intent.setType("*/*");
        launch(activity, intent, IMPORT_REQUEST_CODE, "piko_newx_bookmark_folders_import_failed");
    }

    private static void launch(Activity activity, Intent intent, int requestCode, String failureString) {
        try {
            FragmentManager fm = activity.getFragmentManager();
            BookmarkFoldersFilePicker fragment = (BookmarkFoldersFilePicker) fm.findFragmentByTag(TAG);
            if (fragment == null) {
                fragment = new BookmarkFoldersFilePicker();
                fm.beginTransaction().add(fragment, TAG).commitAllowingStateLoss();
                fm.executePendingTransactions();
            }
            fragment.startActivityForResult(intent, requestCode);
        } catch (RuntimeException exception) {
            NewXLogger.printException(() -> "Failed to open bookmark folders file picker", exception);
            Utils.showToastShort(BookmarkFolderSheet.str(failureString));
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != Activity.RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        if (requestCode != EXPORT_REQUEST_CODE && requestCode != IMPORT_REQUEST_CODE) return;

        Context app = getActivity().getApplicationContext();
        if (requestCode == EXPORT_REQUEST_CODE) {
            Utils.runOnBackgroundThread(() -> export(app, uri));
        } else {
            Utils.runOnBackgroundThread(() -> importFile(app, uri));
        }
    }

    private static void export(Context context, Uri uri) {
        try {
            String json = BookmarkFolderStore.shared().exportJson(context);
            if ("{}".equals(json)) throw new IOException("Bookmark folders export returned no data");
            try (OutputStream stream = context.getContentResolver().openOutputStream(uri, "wt")) {
                if (stream == null) throw new IOException("Could not open bookmark folders export destination");
                stream.write(json.getBytes(StandardCharsets.UTF_8));
            }
            // Shown only after the stream is closed, so the file is complete when the user sees it.
            Utils.showToastShort(BookmarkFolderSheet.str("piko_newx_bookmark_folders_file_exported"));
        } catch (Exception exception) {
            NewXLogger.printException(() -> "Failed to export bookmark folders to file", exception);
            Utils.showToastShort(BookmarkFolderSheet.str("piko_newx_bookmark_folders_export_failed"));
        }
    }

    private static void importFile(Context context, Uri uri) {
        try {
            String text;
            try (InputStream stream = context.getContentResolver().openInputStream(uri)) {
                if (stream == null) throw new IOException("Could not open bookmark folders import source");
                text = readBoundedUtf8(stream);
            }
            BookmarkFolderStore.ImportSummary summary = BookmarkFolderStore.shared().importJson(context, text);
            if (summary == null) {
                Utils.showToastShort(BookmarkFolderSheet.str("piko_newx_bookmark_folders_import_failed"));
                return;
            }
            Utils.showToastShort(BookmarkFolderSheet.format(
                    "piko_newx_bookmark_folders_imported",
                    summary.getFoldersAdded(),
                    summary.getPostsAdded()
            ));
            Utils.runOnMainThread(BookmarkFoldersScreen::refreshActive);
        } catch (Exception exception) {
            NewXLogger.printException(() -> "Failed to import bookmark folders from file", exception);
            Utils.showToastShort(BookmarkFolderSheet.str("piko_newx_bookmark_folders_import_failed"));
        }
    }

    private static String readBoundedUtf8(InputStream stream) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = stream.read(buffer)) != -1) {
            total += read;
            if (total > MAX_IMPORT_BYTES) {
                throw new IOException("Bookmark folders import file is larger than " + MAX_IMPORT_BYTES + " bytes");
            }
            output.write(buffer, 0, read);
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }
}
