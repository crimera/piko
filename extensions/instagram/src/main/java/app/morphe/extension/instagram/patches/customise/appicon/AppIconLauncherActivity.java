/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.customise.appicon;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

public final class AppIconLauncherActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent intent = AppIcons.mainActivityIntent(this, getIntent());
        // This activity only forwards to Instagram's main activity. Without this, Android plays
        // the default slide transition between the two, so the splash screen swipes away sideways.
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivity(intent);
        finish();
    }
}
