/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference.widgets;

import android.content.Context;
import android.graphics.PorterDuff;
import android.preference.Preference;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.Nullable;

import app.morphe.extension.crimera.sharedPreference.SharedPref;
import app.morphe.extension.instagram.patches.navigation.LiquidGlassDock;
import app.morphe.extension.instagram.settings.SettingsRestart;
import app.morphe.extension.instagram.settings.StringSetting;
import app.morphe.extension.instagram.utils.Pref;

/**
 * Inline slider preference for Liquid Glass dock customization (Height, Max width, Spacing, Frost, Rim).
 */
public final class GlassSliderPreference extends Preference {
    private final StringSetting setting;
    private final int minValue;
    private final int maxValue;
    private final int defaultValue;
    private final String unit;
    @Nullable
    private final String zeroLabel;

    private TextView titleView;
    private TextView valueView;
    private TextView summaryView;
    private SeekBar seekBar;
    private boolean dragging;

    public GlassSliderPreference(
            Context context,
            StringSetting setting,
            String title,
            @Nullable String summary,
            int minValue,
            int maxValue,
            String unit,
            @Nullable String zeroLabel
    ) {
        super(context);
        this.setting = setting;
        this.minValue = minValue;
        this.maxValue = Math.max(minValue + 1, maxValue);
        this.defaultValue = Pref.parseClampedInt(setting.defaultValue, minValue, minValue, this.maxValue);
        this.unit = unit != null ? unit : "";
        this.zeroLabel = zeroLabel;

        setKey(setting.key);
        setTitle(title);
        if (summary != null && !summary.isEmpty()) {
            setSummary(summary);
        }
        setPersistent(false);
        setSelectable(false);
    }

    public void syncFromPrefs() {
        notifyChanged();
    }

    @Override
    protected View onCreateView(ViewGroup parent) {
        Context context = getContext();

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(
                InstagramPreferenceStyle.dp(context, 15),
                InstagramPreferenceStyle.dp(context, 12),
                InstagramPreferenceStyle.dp(context, 15),
                InstagramPreferenceStyle.dp(context, 12)
        );
        row.setBackgroundColor(InstagramPreferenceStyle.backgroundColor());
        row.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        header.addView(titleView, new LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
        ));

        valueView = new TextView(context);
        valueView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        header.addView(valueView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        summaryView = new TextView(context);
        summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        summaryView.setPadding(0, InstagramPreferenceStyle.dp(context, 2), 0, 0);
        row.addView(summaryView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        seekBar = new SeekBar(context);
        seekBar.setMax(maxValue - minValue);
        seekBar.setPadding(
                seekBar.getPaddingLeft(),
                InstagramPreferenceStyle.dp(context, 8),
                seekBar.getPaddingRight(),
                0
        );
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                int val = minValue + progress;
                updateValueText(val);
                if (!dragging) {
                    persistValue(val);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                int val = minValue + bar.getProgress();
                updateValueText(val);
                persistValue(val);
            }
        });
        row.addView(seekBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        ));

        return row;
    }

    @Override
    protected void onBindView(View view) {
        super.onBindView(view);

        boolean enabled = isEnabled();
        int titleColor = enabled
                ? InstagramPreferenceStyle.primaryTextColor()
                : InstagramPreferenceStyle.disabledTextColor();
        int secondaryColor = enabled
                ? InstagramPreferenceStyle.secondaryTextColor()
                : InstagramPreferenceStyle.disabledTextColor();
        int valueColor = enabled
                ? InstagramPreferenceStyle.selectionColor()
                : InstagramPreferenceStyle.disabledTextColor();

        if (titleView != null) {
            titleView.setText(getTitle());
            titleView.setTextColor(titleColor);
        }
        if (valueView != null) {
            valueView.setTextColor(valueColor);
        }
        if (summaryView != null) {
            CharSequence summary = getSummary();
            if (summary != null && summary.length() > 0) {
                summaryView.setVisibility(View.VISIBLE);
                summaryView.setText(summary);
                summaryView.setTextColor(secondaryColor);
            } else {
                summaryView.setVisibility(View.GONE);
            }
        }

        int current = currentValue();
        if (seekBar != null) {
            seekBar.setEnabled(enabled);
            seekBar.setProgress(current - minValue);
            if (seekBar.getProgressDrawable() != null) {
                seekBar.getProgressDrawable().setColorFilter(valueColor, PorterDuff.Mode.SRC_IN);
            }
            if (seekBar.getThumb() != null) {
                seekBar.getThumb().setColorFilter(valueColor, PorterDuff.Mode.SRC_IN);
            }
        }
        updateValueText(current);
        view.setEnabled(enabled);
    }

    private int currentValue() {
        return Pref.parseClampedInt(SharedPref.getStringPref(setting), defaultValue, minValue, maxValue);
    }

    private void persistValue(int val) {
        String previous = SharedPref.getStringPref(setting);
        String next = String.valueOf(val);
        SharedPref.setStringPref(setting.key, next);
        SettingsRestart.markChanged(setting.key, previous, next);
        LiquidGlassDock.refreshAllControllers();
    }

    private void updateValueText(int val) {
        if (valueView == null) return;
        if (val == 0 && zeroLabel != null) {
            valueView.setText(zeroLabel);
        } else {
            valueView.setText(val + unit);
        }
    }
}
