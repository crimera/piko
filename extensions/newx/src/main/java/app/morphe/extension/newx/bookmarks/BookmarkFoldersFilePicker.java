package app.morphe.extension.newx.bookmarks;

import android.app.Activity;
import android.app.Fragment;
import android.app.FragmentManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.shared.Utils;

/**
 * Headless fragment that runs the system document picker for SQLite bookmark folder backups. It is
 * a fragment rather than an activity result on the caller because the folders screen also opens
 * over X's own activities, whose onActivityResult Piko does not own.
 */
@SuppressWarnings("deprecation")
public final class BookmarkFoldersFilePicker extends Fragment {
    private static final String TAG = "piko_newx_bookmark_folders_file_picker";
    private static final int EXPORT_REQUEST_CODE = 1;
    private static final int IMPORT_REQUEST_CODE = 2;

    static void exportToFile(Activity activity) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");
        String timestamp = new SimpleDateFormat("yyyy_MM_dd_HH_mm_ss", Locale.US).format(new Date());
        intent.putExtra(Intent.EXTRA_TITLE, "piko_newx_bookmark_folders_" + timestamp + ".db");
        launch(activity, intent, EXPORT_REQUEST_CODE, "piko_newx_bookmark_folders_export_failed");
    }

    static void importFromFile(Activity activity) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        // Providers report .db files with varying MIME types, so accept any type.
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
            try (OutputStream stream = context.getContentResolver().openOutputStream(uri, "wt")) {
                if (stream == null) throw new IOException("Could not open bookmark folders export destination");
                BookmarkFolderStore.shared().exportDatabase(context, stream);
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
            BookmarkFolderStore.ImportSummary summary;
            try (InputStream stream = context.getContentResolver().openInputStream(uri)) {
                if (stream == null) throw new IOException("Could not open bookmark folders import source");
                summary = BookmarkFolderStore.shared().importDatabase(context, stream);
            }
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
}
