package app.morphe.extension.newx.bookmarks;

import android.app.Activity;

import app.morphe.extension.crimera.settings.SettingsActionHandler;

/** Settings action that exports client-side bookmark folders to a SQLite database file. */
public final class ExportBookmarkFoldersAction implements SettingsActionHandler {
    @Override
    public void run(Activity activity) {
        BookmarkFoldersFilePicker.exportToFile(activity);
    }
}
