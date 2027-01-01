/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference.widgets;

import android.content.Context;
import android.preference.EditTextPreference;
import android.util.AttributeSet;
import android.preference.Preference;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import java.util.Arrays;
import app.morphe.extension.instagram.patches.Links;
import app.morphe.extension.instagram.patches.story.StoryTrayOrder;
import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.settings.preference.PreferenceHelper;

public class EditTextPref extends EditTextPreference {
    private static final InputFilter SINGLE_LINE_FILTER = (source, start, end, dest, dstart, dend) -> {
        CharSequence input = source.subSequence(start, end);
        String sanitized = removeLineBreaks(input.toString());
        return sanitized.contentEquals(input) ? null : sanitized;
    };
    private static PreferenceHelper helper;

    private static String removeLineBreaks(String value) {
        return value.replace("\r", "").replace("\n", "");
    }

    public EditTextPref(Context context) {
        super(InstagramPreferenceStyle.dialogContext(context));
        helper = new PreferenceHelper(context);
        init();
    }
    public EditTextPref(Context context, AttributeSet attrs) {
        super(context, attrs);
        helper = new PreferenceHelper(context);
        init();
    }

    public EditTextPref(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        helper = new PreferenceHelper(context);
        init();
    }
    public void setNumericOnly(boolean numericOnly) {
        if (numericOnly) {
            getEditText().setInputType(InputType.TYPE_CLASS_NUMBER);
            getEditText().setSingleLine(true);
        } else {
            getEditText().setInputType(InputType.TYPE_CLASS_TEXT);
        }
    }

    protected void allowLineBreaks() {
        EditText input = getEditText();
        input.setSingleLine(false);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setFilters(Arrays.stream(input.getFilters()).filter(filter -> filter != SINGLE_LINE_FILTER)
                .toArray(InputFilter[]::new));
    }

    private void init() {
        getEditText().setSingleLine(true);
        InputFilter[] filters = getEditText().getFilters();
        InputFilter[] singleLineFilters = Arrays.copyOf(filters, filters.length + 1);
        singleLineFilters[filters.length] = SINGLE_LINE_FILTER;
        getEditText().setFilters(singleLineFilters);

        setOnPreferenceChangeListener(new OnPreferenceChangeListener() {
            @Override
            public boolean onPreferenceChange(Preference preference, Object newValue) {
                String value = (String) newValue;
                if (!helper.setValue(preference, value)) return false;
                //TODO: Implement better soution for summary.
                String summary = value;
                if (Settings.CUSTOM_SHARING_DOMAIN.key.equals(preference.getKey())) {
                    summary = Links.customSharingDomainSummary(summary);
                } else if (Settings.STORY_TRAY_PINNED_ACCOUNTS.key.equals(preference.getKey())) {
                    summary = StoryTrayOrder.pinnedAccountsSummary(summary);
                    StoryTrayOrder.onPinnedAccountsSaved();
                }
                preference.setSummary(summary);
                return true;
            }
        });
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
