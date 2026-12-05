/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference.widgets;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;

import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.theme.MaterialYouTheme;

/** Hex color that seeds the Material You palette; empty uses the system colors. */
public final class SeedColorPreference extends EditTextPref implements TextWatcher {
    public SeedColorPreference(Context context, String title) {
        super(context);
        setKey(Settings.MATERIAL_YOU_SEED_COLOR.key);
        setDefaultValue(Settings.MATERIAL_YOU_SEED_COLOR.defaultValue);
        setTitle(title);
        setDialogTitle(title);
        getEditText().setInputType(
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        );
    }

    @Override
    public CharSequence getSummary() {
        String color = displayedColor();
        return color.isEmpty() ? str("piko_material_you_seed_summary_system") : color;
    }

    @Override
    protected void onBindDialogView(View view) {
        super.onBindDialogView(view);
        getEditText().setText(displayedColor());
    }

    @Override
    protected void showDialog(Bundle state) {
        super.showDialog(state);
        EditText editText = getEditText();
        editText.setSelection(editText.length());
        editText.addTextChangedListener(this);
        afterTextChanged(editText.getText());
    }

    @Override
    public void beforeTextChanged(CharSequence text, int start, int count, int after) {
    }

    @Override
    public void onTextChanged(CharSequence text, int start, int before, int count) {
    }

    @Override
    public void afterTextChanged(Editable text) {
        boolean valid = MaterialYouTheme.normalizeSeedColor(text.toString()) != null;
        // OK stays disabled until the color is complete, but the error only shows up once
        // typing more cannot fix the text.
        getEditText().setError(
                canBecomeColor(text.toString()) ? null : str("piko_material_you_seed_invalid")
        );
        Dialog dialog = getDialog();
        if (dialog instanceof AlertDialog) {
            Button positiveButton = ((AlertDialog) dialog).getButton(AlertDialog.BUTTON_POSITIVE);
            if (positiveButton != null) {
                positiveButton.setEnabled(valid);
            }
        }
    }

    @Override
    protected void onDialogClosed(boolean positiveResult) {
        EditText editText = getEditText();
        editText.removeTextChangedListener(this);
        editText.setError(null);
        String color = positiveResult
                ? MaterialYouTheme.normalizeSeedColor(editText.getText().toString())
                : null;
        if (color == null) {
            super.onDialogClosed(false);
            return;
        }
        // Only the stored form reaches the change listener and gets persisted.
        editText.setText(color);
        super.onDialogClosed(true);
    }

    /** True when typing more characters could still turn {@code text} into a valid color. */
    private static boolean canBecomeColor(String text) {
        String value = text.trim();
        if (value.startsWith("#")) {
            value = value.substring(1);
        }
        return value.matches("[0-9a-fA-F]{0,6}");
    }

    /** The stored color as {@code #rrggbb}, or "" when the system colors are used. */
    private String displayedColor() {
        String color = MaterialYouTheme.normalizeSeedColor(getText());
        return color == null || color.isEmpty() ? "" : "#" + color;
    }
}
