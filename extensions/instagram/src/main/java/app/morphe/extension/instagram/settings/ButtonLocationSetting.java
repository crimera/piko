/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings;

import android.content.Context;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.shared.Utils;

public final class ButtonLocationSetting extends StringSetting {
    private final BooleanSetting legacySwitch;
    public final boolean includesStories;
    private final Set<String> legacyLocations;

    ButtonLocationSetting(String key, String legacyKey, RestartPolicy restartPolicy, boolean includesStories) {
        super(key, "", restartPolicy);
        this.legacySwitch = new BooleanSetting(legacyKey, false, restartPolicy);
        this.includesStories = includesStories;
        Set<String> locations = new HashSet<>(Arrays.asList("posts", "reels"));
        if (includesStories) locations.add("stories");
        this.legacyLocations = Collections.unmodifiableSet(locations);
    }

    public Set<String> selectedLocations() {
        Context context = Utils.getContext();
        // An explicitly empty selection overrides an enabled switch from an older backup.
        if (context != null && !context.getSharedPreferences(Constants.SHARED_PREF_NAME, Context.MODE_PRIVATE).contains(key)
                && SharedPref.getBooleanPref(legacySwitch)) {
            return legacyLocations;
        }
        return SharedPref.getSetPref(this);
    }
}
