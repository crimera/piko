/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
*/


package app.morphe.extension.instagram.settings.preference;

import android.app.Activity;
import android.content.Context;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;
import android.preference.SwitchPreference;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

import app.morphe.extension.instagram.patches.ReelsPlayback;
import app.morphe.extension.instagram.patches.dm.InboxLock;

import app.morphe.extension.instagram.settings.preference.widgets.SwitchPref;
import app.morphe.extension.instagram.settings.preference.widgets.ListPref;
import app.morphe.extension.instagram.settings.preference.widgets.LikeAnimationPreference;
import app.morphe.extension.instagram.settings.preference.widgets.ButtonPref;
import app.morphe.extension.instagram.settings.preference.widgets.CategoryPref;
import app.morphe.extension.instagram.settings.preference.widgets.EditTextPref;
import app.morphe.extension.instagram.settings.preference.widgets.DownloadFileNameTemplatePref;
import app.morphe.extension.instagram.settings.preference.widgets.MultiSelectListPref;
import app.morphe.extension.instagram.settings.preference.widgets.NavigationBarPreference;
import app.morphe.extension.instagram.settings.preference.widgets.NavigationStartupPreference;
import app.morphe.extension.instagram.settings.SettingsRestart;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.theme.MaterialYouTheme;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.Logger;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.settings.BooleanSetting;
import app.morphe.extension.instagram.settings.StringSetting;

import  app.morphe.extension.instagram.patches.devFlags.FlagsSharedPref;

public class PreferenceHelper {
    private final Context context;
    private final Map<Preference, Runnable> dependencyUpdates = new LinkedHashMap<>();

    public PreferenceHelper(Context context) {
        this.context = context;
    }

    public Preference availableWhen(Preference preference, BooleanSupplier condition) {
        return withDependency(preference, () -> updateAvailability(preference, condition.getAsBoolean()));
    }

    private Preference withDependency(Preference preference, Runnable update) {
        dependencyUpdates.put(preference, update);
        update.run();
        return preference;
    }

    public void updateDependencies(PreferenceScreen screen) {
        if (screen == null) return;

        for (Map.Entry<Preference, Runnable> entry : dependencyUpdates.entrySet()) {
            Preference preference = entry.getKey();
            if (screen.findPreference(preference.getKey()) == preference) {
                entry.getValue().run();
            }
        }
    }

    private static void updateAvailability(Preference preference, boolean enabled) {
        // Only presentation changes; the saved child value returns when its parent is enabled.
        if (preference instanceof SwitchPref) {
            ((SwitchPref) preference).setSwitchInteractionEnabled(enabled);
        } else {
            preference.setEnabled(enabled);
        }
    }

    public Preference switchPreference(String title, String summary, BooleanSetting setting) {
        SwitchPref preference = new SwitchPref(context);
        preference.setTitle(title);
        preference.setSummary(summary);
        preference.setKey(setting.key);
        preference.setDefaultValue(setting.defaultValue);
        return preference;
    }

    /**
     * A switch whose value is currently forced on by another feature.
     *
     * When {@code forced} the switch is shown checked and non-interactive with
     * {@code forcedSummary}, without writing to the stored value, so the user's own choice
     * returns once the feature releases it.
     * Not specific to any patch: any feature that overrides a setting can use it.
     */
    public Preference forcedSwitchPreference(
            String title,
            String summary,
            BooleanSetting setting,
            boolean forced,
            String forcedSummary
    ) {
        SwitchPref preference = (SwitchPref) switchPreference(title, forced ? forcedSummary : summary, setting);
        if (forced) updateForcedSwitch(preference, setting, true, false);
        return preference;
    }

    public Preference forcedSwitchPreference(
            String title, String summary, BooleanSetting setting,
            BooleanSupplier forced, BooleanSupplier available
    ) {
        SwitchPref preference = (SwitchPref) switchPreference(title, summary, setting);
        return withDependency(preference, () -> updateForcedSwitch(
                preference, setting, forced.getAsBoolean(), available.getAsBoolean()));
    }

    private static void updateForcedSwitch(SwitchPref preference, BooleanSetting setting,
                                           boolean forced, boolean available) {
        if (forced || !preference.isPersistent()) {
            // Attachment reads the default. Neither the override nor its removal should persist a value.
            preference.setPersistent(false);
            preference.setDefaultValue(forced || setting.defaultValue);
            preference.setChecked(forced || SharedPref.getBooleanPref(setting));
            preference.setPersistent(!forced);
        }
        preference.setSwitchInteractionEnabled(!forced && available);
    }

    public Preference listPreference(String title, String summary, StringSetting setting) {
        ListPref preference = setting == Settings.CHANGE_LIKE_ANIMATION
                ? new LikeAnimationPreference(context) : new ListPref(context);
        String key = setting.key;
        preference.setTitle(title);
        preference.setDialogTitle(title);
        preference.setSummary(summary);
        preference.setKey(key);
        preference.setDefaultValue(setting.defaultValue);
        return preference;
    }

    public ButtonPref buttonPreference(String title, String summary, String setting) {
        ButtonPref preference = new ButtonPref(context);
        preference.setTitle(title);
        preference.setSummary(summary);
        preference.setKey(setting);
        return preference;
    }

    public PreferenceCategory addCategory(PreferenceScreen screen, String title) {
        CategoryPref preferenceCategory = new CategoryPref(context);
        preferenceCategory.setFirstCategory(screen.getPreferenceCount() == 0);
        preferenceCategory.setTitle(title);
        screen.addPreference(preferenceCategory);
        return preferenceCategory;
    }

    public Preference categoryPreference(String title, String summary, String setting) {
        ButtonPref preference = buttonPreference(title, summary, setting);
        // Among rows with a chevron (>), only top-level Piko categories get a pressed highlight.
        // Other chevron rows keep the chevron without a pressed highlight.
        preference.setPressedHighlightEnabled(true);
        return preference;
    }

    public Preference navigationBarPreference(String title, String summary) {
        NavigationBarPreference preference = new NavigationBarPreference(context);
        preference.setPersistent(false);
        preference.setKey("piko_navigation_tabs");
        preference.setTitle(title);
        preference.setSummary(summary);
        preference.setSingleLineTitle(false);
        return preference;
    }

    public Preference navigationStartupPreference(String title, String summary) {
        NavigationStartupPreference preference = new NavigationStartupPreference(context);
        preference.setKey("piko_navigation_startup_tab");
        preference.setTitle(title);
        preference.setDialogTitle(title);
        preference.setSummary(summary);
        preference.setSingleLineTitle(false);
        return preference;
    }

    public Preference editTextPreference(String title, String summary, StringSetting setting) {
        EditTextPref preference = new EditTextPref(context);
        preference.setTitle(title);
        preference.setDialogTitle(title);
        preference.setSummary(summary);
        preference.setKey(setting.key);
        preference.setDefaultValue(setting.defaultValue);
        return preference;
    }

    public Preference downloadFileNameTemplatePreference(
            String title,
            String summary,
            StringSetting setting
    ) {
        DownloadFileNameTemplatePref preference = new DownloadFileNameTemplatePref(context);
        preference.setTitle(title);
        preference.setDialogTitle(title);
        preference.setSummary(summary);
        preference.setKey(setting.key);
        preference.setDefaultValue(setting.defaultValue);
        return preference;
    }

    public Preference multiSelectListPref(String title, String summary, StringSetting setting) {
        MultiSelectListPref preference = new MultiSelectListPref(context);
        preference.setTitle(title);
        preference.setDialogTitle(title);
        preference.setSummary(summary);
        preference.setKey(setting.key);
        preference.setInitialValue(setting);
        return preference;
    }

    public boolean setValue(Preference preference, Object newValue) {
        String key = preference.getKey();
        try {
            if (newValue != null) {
                Object previousValue = getValue(preference);
                String newValClass = newValue.getClass().getSimpleName();
                boolean saved = false;

                if (newValClass.equals("Boolean")) {
                    Boolean val = (Boolean) newValue;
                    if (Settings.AMOLED_THEME.key.equals(key)) {
                        return MaterialYouTheme.requestAmoledChange(context, val);
                    }
                    if (Settings.MATERIAL_YOU_THEME.key.equals(key)) {
                        return MaterialYouTheme.requestMaterialYouChange(context, val);
                    }
                    boolean lockedKey = Settings.INBOX_LOCK.key.equals(key)
                            || Settings.INBOX_LOCK_NOTIFICATIONS.key.equals(key)
                            || Settings.HIDDEN_CHATS.key.equals(key);
                    if (lockedKey && !val && InboxLock.mustConfirmToDisable() && context instanceof Activity) {
                        // Reject for now; the switch turns off once the device lock confirms it, so cancelling can't bypass the lock.
                        InboxLock.confirm((Activity) context, () -> {
                            if (setValue(preference, newValue)) ((SwitchPreference) preference).setChecked(false);
                        });
                        return false;
                    }
                    saved = SharedPref.setBooleanPref(key, val);
                } else if (newValClass.equals("String")) {
                    String val = (String) newValue;
                    if(key.contains("_")) {
                        saved = SharedPref.setStringPref(key, val);
                    }else{
                        saved = FlagsSharedPref.setStringPref(key, val);
                    }
                } else if (preference instanceof MultiSelectListPref && newValue instanceof Set<?>) {
                    saved = ((MultiSelectListPref) preference).saveSelection((Set<String>) newValue);
                }

                if (saved) {
                    if (Settings.RESUME_REELS_AFTER_SCROLLING.key.equals(key)) {
                        ReelsPlayback.onSettingChanged();
                    }
                    SettingsRestart.markChanged(key, previousValue, newValue);
                }
                return saved;
            }
            return false;
        } catch (Exception ex) {
            Utils.showToastShort(ex.toString());
            Logger.printException(() -> "Failed setting pref: ", ex);
            return false;
        }
    }

    private Object getValue(Preference preference) {
        if (preference instanceof SwitchPref) {
            return ((SwitchPref) preference).isChecked();
        }
        if (preference instanceof ListPref) {
            return ((ListPref) preference).getValue();
        }
        if (preference instanceof EditTextPref) {
            return ((EditTextPref) preference).getText();
        }
        if (preference instanceof MultiSelectListPref) {
            return ((MultiSelectListPref) preference).getValues();
        }
        return null;
    }
}
