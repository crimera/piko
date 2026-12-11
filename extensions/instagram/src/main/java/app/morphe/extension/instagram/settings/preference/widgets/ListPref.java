/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
*/


package app.morphe.extension.instagram.settings.preference.widgets;

import android.content.Context;
import android.preference.ListPreference;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.shared.ResourceUtils;
import android.preference.Preference;
import app.morphe.extension.instagram.settings.preference.Helper;

public class ListPref extends ListPreference {
    private static Helper helper;

    public ListPref(Context context) {
        super(InstagramPreferenceStyle.dialogContext(context));
        helper = new Helper(context);
        init();
    }

    public ListPref(Context context, AttributeSet attrs) {
        super(context, attrs);
        helper = new Helper(context);
        init();
    }

    public ListPref(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        helper = new Helper(context);
        init();
    }

    private void init() {
        setOnPreferenceChangeListener(new OnPreferenceChangeListener() {
            @Override
            public boolean onPreferenceChange(Preference preference, Object newValue) {
                helper.setValue(preference,newValue);
                return true;
            }
        });
    }

    @Override
    protected void onSetInitialValue(boolean restoreValue, Object defaultValue) {
        super.onSetInitialValue(restoreValue, defaultValue);
        String key = getKey();

        CharSequence[] entries = new CharSequence[]{};
        CharSequence[] entriesValues = new CharSequence[]{};
        // Flag codes doesnt have _ in them
        if(key.contains("_")){
            if (key == Settings.CUSTOMISE_STORY_TIMESTAMP.key) {
                entries = ResourceUtils.getStringArray("piko_array_customise_story_timestamp");
                entriesValues = ResourceUtils.getStringArray("piko_array_customise_story_timestamp_val");
            } else if (Settings.DOWNLOAD_CONFLICT_POLICY.key.equals(key)) {
                entries = ResourceUtils.getStringArray("piko_array_download_conflict_policy");
                entriesValues = ResourceUtils.getStringArray("piko_array_download_conflict_policy_val");
            } else if (Settings.GLASS_NAVIGATION_BAR_BLUR.key.equals(key)) {
                entries = ResourceUtils.getStringArray("piko_array_glass_navigation_bar_blur");
                entriesValues = ResourceUtils.getStringArray("piko_array_glass_navigation_bar_blur_val");
            } else if (Settings.GLASS_NAVIGATION_BAR_OPACITY.key.equals(key)) {
                entries = ResourceUtils.getStringArray("piko_array_glass_navigation_bar_opacity");
                entriesValues = ResourceUtils.getStringArray("piko_array_glass_navigation_bar_opacity_val");
            } else if (Settings.GLASS_NAVIGATION_BAR_TONE.key.equals(key)) {
                entries = ResourceUtils.getStringArray("piko_array_glass_navigation_bar_tone");
                entriesValues = ResourceUtils.getStringArray("piko_array_glass_navigation_bar_tone_val");
            } else if (Settings.GLASS_NAVIGATION_BAR_HEIGHT.key.equals(key)) {
                entries = ResourceUtils.getStringArray("piko_array_glass_navigation_bar_height");
                entriesValues = ResourceUtils.getStringArray("piko_array_glass_navigation_bar_height_val");
            } else if (Settings.GLASS_NAVIGATION_BAR_GAP.key.equals(key)) {
                entries = ResourceUtils.getStringArray("piko_array_glass_navigation_bar_gap");
                entriesValues = ResourceUtils.getStringArray("piko_array_glass_navigation_bar_gap_val");
            } else if (key == Settings.CHANGE_LIKE_ANIMATION.key) {
                entries = ResourceUtils.getStringArray("piko_array_change_like_animation");
                entriesValues = ResourceUtils.getStringArray("piko_array_change_like_animation_val");
            }
        } else {
            entries = ResourceUtils.getStringArray("piko_array_recmd_flag_states");
            entriesValues = ResourceUtils.getStringArray("piko_array_recmd_flag_states_val");
        }

        setEntries(entries);
        setEntryValues(entriesValues);
    }

    @Override
    protected View onCreateView(ViewGroup parent) {
        return InstagramPreferenceStyle.createPreferenceView(getContext(), InstagramPreferenceStyle.TRAILING_CHEVRON);
    }

    @Override
    protected void onBindView(View view) {
        InstagramPreferenceStyle.bindText(this, view);
    }
}
