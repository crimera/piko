/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.customise.appicon;

import android.app.Activity;
import android.os.Bundle;

public final class AppIconLauncherActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        startActivity(AppIcons.mainActivityIntent(this, getIntent()));
        finish();
    }
}
