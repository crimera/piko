package app.morphe.extension.newx.bookmarks;

import android.app.Activity;

import app.morphe.extension.crimera.settings.SettingsActionHandler;

/** Settings action that opens the client-side bookmark folders manager. */
public final class OpenBookmarkFoldersAction implements SettingsActionHandler {
    @Override
    public void run(Activity activity) {
        BookmarkFolders.openFoldersIn(activity);
    }
}
