/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference.widgets;

import android.content.Context;
import android.preference.MultiSelectListPreference;
import android.preference.Preference;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.patches.devFlags.HookFlags.ActionBarButton;
import app.morphe.extension.instagram.patches.navigation.NavigationBarPatch;
import app.morphe.extension.shared.ResourceUtils;
import app.morphe.extension.instagram.settings.ButtonLocationSetting;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.SettingsStatus;
import app.morphe.extension.instagram.settings.StringSetting;
import app.morphe.extension.instagram.settings.preference.PreferenceHelper;
import app.morphe.extension.instagram.settings.preference.widgets.NavigationSettingsAccessPolicy.ActionBar;
import app.morphe.extension.instagram.utils.Pref;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;


public class MultiSelectListPref extends MultiSelectListPreference {
    private static PreferenceHelper helper;
    private ActionBarButton[] nativeButtons;

    public MultiSelectListPref(Context context) {
        super(InstagramPreferenceStyle.dialogContext(context));
        helper = new PreferenceHelper(context);
        init();
    }
    
    public MultiSelectListPref(Context context, AttributeSet attrs) {
        super(context, attrs);
        helper = new PreferenceHelper(context);
        init();
    }

    public MultiSelectListPref(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        helper = new PreferenceHelper(context);
        init();
    }

    private void init() {
        setOnPreferenceChangeListener(new OnPreferenceChangeListener() {
            @Override
            public boolean onPreferenceChange(Preference preference, Object newValue) {
                ActionBar changed = actionBarForKey(preference.getKey());
                HashSet<String> proposed = changed == null ? null : copyStringSet(newValue);
                if (changed != null && needsSettingsLockoutWarning(changed, proposed)) {
                    NavigationSettingsAccessWarning.show(getContext(), () -> {
                        if (proposed == null) return false;
                        if (!helper.setValue(preference, proposed)) return false;
                        setValues(proposed);
                        return true;
                    });
                    return false;
                }
                return helper.setValue(preference, newValue);
            }
        });
    }

    private static boolean needsSettingsLockoutWarning(
            ActionBar changed,
            Set<String> proposed
    ) {
        try {
            return proposed == null || !NavigationSettingsAccessPolicy
                    .hasDirectAccessAfterActionBarChange(
                            NavigationBarPatch.loadConfig().visible(),
                            changed,
                            proposed.contains(Constants.AB_SETTINGS_ICON)
                    );
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static ActionBar actionBarForKey(String key) {
        if (Settings.ACTION_BAR_MAIN_FEED.key.equals(key)) return ActionBar.MAIN_FEED;
        if (Settings.ACTION_BAR_USER_PROFILE.key.equals(key)) return ActionBar.PROFILE;
        if (Settings.ACTION_BAR_INBOX.key.equals(key)) return ActionBar.INBOX;
        if (Settings.ACTION_BAR_CHAT.key.equals(key)) return ActionBar.CHAT;
        return null;
    }

    private static HashSet<String> copyStringSet(Object value) {
        if (!(value instanceof Set<?>)) return null;

        HashSet<String> copy = new HashSet<>();
        for (Object entry : (Set<?>) value) {
            if (!(entry instanceof String)) return null;
            copy.add((String) entry);
        }
        return copy;
    }

    private void setActionBarButtons(Set<String> buttons, ActionBarButton... nativeButtons) {
        this.nativeButtons = nativeButtons;
        Set<String> displayed = new HashSet<>(buttons);
        for (ActionBarButton button : nativeButtons) {
            if (!Boolean.FALSE.equals(button.override())) displayed.add(button.name());
        }
        setValues(displayed);
    }

    @Override
    protected boolean shouldPersist() {
        // Native buttons and layout buttons have separate stores. Keep Android's dialog state handling.
        return nativeButtons == null && super.shouldPersist();
    }

    public boolean saveSelection(Set<String> selected) {
        if (nativeButtons == null) return SharedPref.setSetPref(getKey(), selected);
        Set<String> buttons = new HashSet<>(selected);
        for (ActionBarButton button : nativeButtons) buttons.remove(button.name());
        if (!SharedPref.setSetPref(getKey(), buttons)) return false;
        for (ActionBarButton button : nativeButtons) {
            boolean shown = selected.contains(button.name());
            if (shown != getValues().contains(button.name())) button.setShown(shown);
        }
        return true;
    }

    public void setInitialValue(StringSetting setting) {
        String key = setting.key;
        CharSequence[] entries = new CharSequence[]{};
        CharSequence[] entriesValues = new CharSequence[]{};
        // Migrate legacy action visibility before the preference reads its saved selection.
        if (key == Settings.ACTION_BAR_MAIN_FEED.key) {
            Pref.mainFeedActionBarButtons();
            entries = ResourceUtils.getStringArray("piko_array_action_bar_main_feed");
            entriesValues = ResourceUtils.getStringArray("piko_array_action_bar_main_feed_val");
            if (!SettingsStatus.customizeNavigationBar) {
                // The Saved button needs the bridges from "Customize navigation bar".
                List<CharSequence> keptEntries = new ArrayList<>();
                List<CharSequence> keptValues = new ArrayList<>();
                for (int i = 0; i < entriesValues.length; i++) {
                    if (Constants.AB_SAVED_ICON.contentEquals(entriesValues[i])) continue;
                    keptEntries.add(entries[i]);
                    keptValues.add(entriesValues[i]);
                }
                entries = keptEntries.toArray(new CharSequence[0]);
                entriesValues = keptValues.toArray(new CharSequence[0]);
            }
        }
        else if (key == Settings.ACTION_BAR_USER_PROFILE.key) {
            setActionBarButtons(Pref.userProfileActionBarButtons(), ActionBarButton.MUSE, ActionBarButton.THREADS);
            entries = ResourceUtils.getStringArray("piko_array_action_bar_user_profile");
            entriesValues = ResourceUtils.getStringArray("piko_array_action_bar_user_profile_val");
        }
        else if (key == Settings.ACTION_BAR_CHAT.key) {
            setActionBarButtons(Pref.chatActionsWithCallDefaults(), ActionBarButton.BLENDS);
            entries = ResourceUtils.getStringArray("piko_array_action_bar_chat");
            entriesValues = ResourceUtils.getStringArray("piko_array_action_bar_chat_val");
        }
        else if (key == Settings.ACTION_BAR_INBOX.key) {
            entries = ResourceUtils.getStringArray("piko_array_action_bar_inbox");
            entriesValues = ResourceUtils.getStringArray("piko_array_action_bar_inbox_val");
        }
        else if (key == Settings.FILTER_STORY_BY_TYPE.key) {
            entries = ResourceUtils.getStringArray("piko_array_reel_type");
            entriesValues = ResourceUtils.getStringArray("piko_array_reel_type_val");
        }
        else if (key == Settings.FILTER_STORY_BY_USER_TYPE.key) {
            entries = ResourceUtils.getStringArray("piko_array_user_type");
            entriesValues = ResourceUtils.getStringArray("piko_array_user_type_val");
        }
        else if (setting instanceof ButtonLocationSetting) {
            ButtonLocationSetting button = (ButtonLocationSetting) setting;
            String array = button.includesStories ? "piko_array_post_reel_story_buttons" : "piko_array_post_reel_buttons";
            entries = ResourceUtils.getStringArray(array);
            entriesValues = ResourceUtils.getStringArray(array + "_val");
            setValues(button.selectedLocations());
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
