/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.shared.Utils;

public final class ButtonLocationSetting extends StringSetting {
    public final boolean includesStories;
    private final Supplier<Set<String>> legacyLocations;

    ButtonLocationSetting(
            String key,
            String legacyKey,
            RestartPolicy restartPolicy,
            boolean includesStories
    ) {
        super(key, "", restartPolicy);
        this.includesStories = includesStories;

        BooleanSetting legacySwitch = new BooleanSetting(legacyKey, false, restartPolicy);
        Set<String> locations = new HashSet<>(Arrays.asList("posts", "reels"));
        if (includesStories) locations.add("stories");

        Set<String> allLocations = Collections.unmodifiableSet(locations);
        legacyLocations = () -> SharedPref.getBooleanPref(legacySwitch)
                ? allLocations
                : Collections.emptySet();
    }

    ButtonLocationSetting(
            String key,
            RestartPolicy restartPolicy,
            BooleanSetting legacyReelsSwitch,
            BooleanSetting legacyStorySwitch
    ) {
        super(key, "", restartPolicy);
        includesStories = true;

        legacyLocations = () -> {
            Set<String> locations = new HashSet<>();

            if (SharedPref.getBooleanPref(legacyReelsSwitch)) locations.add("reels");
            if (SharedPref.getBooleanPref(legacyStorySwitch)) locations.add("stories");

            return locations;
        };
    }

    public Set<String> selectedLocations() {
        Context context = Utils.getContext();
        if (context != null) {
            SharedPreferences preferences = context.getSharedPreferences(
                    Constants.SHARED_PREF_NAME, Context.MODE_PRIVATE
            );

            // An explicitly empty selection overrides an enabled switch from an older backup.
            if (!preferences.contains(key)) {
                return legacyLocations.get();
            }
        }

        return SharedPref.getSetPref(this);
    }
}
