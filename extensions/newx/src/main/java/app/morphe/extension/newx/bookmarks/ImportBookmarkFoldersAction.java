package app.morphe.extension.newx.bookmarks;

import android.app.Activity;

import app.morphe.extension.crimera.settings.SettingsActionHandler;

/** Settings action that imports client-side bookmark folders from a SQLite database file. */
public final class ImportBookmarkFoldersAction implements SettingsActionHandler {
    @Override
    public void run(Activity activity) {
        BookmarkFoldersFilePicker.importFromFile(activity);
    }
}
