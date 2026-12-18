/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference.widgets;

import static app.morphe.extension.instagram.settings.preference.widgets.InstagramPreferenceStyle.dp;
import static app.morphe.extension.instagram.utils.IgStr.str;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.preference.DialogPreference;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckedTextView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.theme.MaterialYouTheme;
import app.morphe.extension.instagram.theme.MaterialYouTheme.ColorEdits;
import app.morphe.extension.instagram.theme.MaterialYouTheme.ColorTarget;
import app.morphe.extension.shared.Utils;

public final class SeedColorPreference extends DialogPreference implements TextWatcher {
    private enum Choice {
        COMMON("piko_material_you_seed_common", "common"),
        SYSTEM("piko_material_you_seed_summary_system", ""),
        RED("piko_material_you_seed_red", "f44336"),
        ORANGE("piko_material_you_seed_orange", "ff9800"),
        YELLOW("piko_material_you_seed_yellow", "ffeb3b"),
        GREEN("piko_material_you_seed_green", "4caf50"),
        CYAN("piko_material_you_seed_cyan", "00bcd4"),
        BLUE("piko_material_you_seed_blue", "2196f3"),
        PURPLE("piko_material_you_seed_purple", "9c27b0"),
        PINK("piko_material_you_seed_pink", "e91e63"),
        BROWN("piko_material_you_seed_brown", "795548"),
        GRAY("piko_material_you_seed_gray", "808080"),
        CUSTOM("piko_material_you_seed_custom", null),
        MODES("piko_material_you_seed_modes", null);

        final String label;
        final String seed;

        Choice(String label, String seed) {
            this.label = label;
            this.seed = seed;
        }

        static Choice from(String seed) {
            if (seed == null || seed.isEmpty()) return SYSTEM;
            for (Choice choice : values()) {
                if (seed.equals(choice.seed)) return choice;
            }
            return CUSTOM;
        }
    }

    private final EditText input;
    private String text;
    private ColorTarget target = ColorTarget.COMMON;
    private ColorEdits modeEdits;
    private SeedColorPickerView picker;
    private String openingColor;
    private boolean fromPicker;

    public SeedColorPreference(Context context, String title) {
        super(InstagramPreferenceStyle.dialogContext(context), null);
        setKey(Settings.MATERIAL_YOU_SEED_COLOR.key);
        setPersistent(false);
        setText(ColorTarget.COMMON.selection(context));
        setOnPreferenceChangeListener((pref, value) -> ColorTarget.COMMON.save(context, (String) value, picker != null));
        setTitle(title);
        setDialogTitle(title);
        setPositiveButtonText(android.R.string.ok);
        setNegativeButtonText(android.R.string.cancel);
        input = new EditText(getContext());
        input.setId(android.R.id.edit);
        input.setSingleLine();
        input.setHint(str("piko_material_you_seed_hint"));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setFilters(new InputFilter[]{new InputFilter.AllCaps(Locale.ROOT)});
    }

    public EditText getEditText() {
        return input;
    }

    public String getText() {
        return text;
    }

    void setText(String value) {
        text = value;
        notifyChanged();
    }

    @Override
    protected View onCreateView(ViewGroup parent) {
        return InstagramPreferenceStyle.createPreferenceView(getContext(), InstagramPreferenceStyle.TRAILING_CHEVRON);
    }

    @Override
    protected void onBindView(View view) {
        InstagramPreferenceStyle.bindText(this, view);
        if (Build.VERSION.SDK_INT >= 30) {
            String active = MaterialYouTheme.activeSeedColor(getContext());
            view.setStateDescription(active.isEmpty() ? str(Choice.SYSTEM.label) : "#" + active.toUpperCase(Locale.ROOT));
        }
    }

    @Override
    protected void onClick() {
        showChoices(ColorTarget.COMMON);
    }

    private CharSequence titleFor(ColorTarget mode) {
        if (mode == ColorTarget.COMMON) return getTitle();
        return str(mode == ColorTarget.LIGHT ? "piko_material_you_seed_light" : "piko_material_you_seed_dark");
    }

    private CharSequence backLabel() {
        Context context = getContext();
        int id = context.getResources().getIdentifier("back_button_label", "string", "android");
        return id != 0 ? context.getText(id) : str("piko_back");
    }

    private String selectedSeed() {
        return target == ColorTarget.COMMON ? text : modeEdits.selection(getContext(), target);
    }

    private String effectiveSeed(String choice) {
        return Choice.COMMON.seed.equals(choice) ? text : choice;
    }

    private void showChoices(ColorTarget mode) {
        target = mode;
        if (mode == ColorTarget.COMMON) modeEdits = null;
        Context context = getContext();
        String seed = selectedSeed();
        Choice selected = Choice.from(seed);
        List<Choice> choices = new ArrayList<>(Arrays.asList(Choice.values()));
        choices.remove(mode == ColorTarget.COMMON ? Choice.COMMON : Choice.MODES);
        ArrayAdapter<Choice> adapter = new ArrayAdapter<Choice>(context,
                android.R.layout.simple_list_item_single_choice, choices) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                Choice choice = getItem(position);
                if (choice == Choice.MODES) {
                    TextView action = (TextView) View.inflate(context, android.R.layout.simple_list_item_1, null);
                    action.setText(str(choice.label));
                    GradientDrawable divider = new GradientDrawable();
                    divider.setColor(action.getCurrentTextColor());
                    divider.setAlpha(0x20);
                    divider.setSize(-1, Math.max(1, dp(context, 1)));
                    action.setForegroundGravity(Gravity.TOP | Gravity.FILL_HORIZONTAL);
                    action.setForeground(divider);
                    return action;
                }
                CheckedTextView row = (CheckedTextView) super.getView(position,
                        convertView instanceof CheckedTextView ? convertView : null, parent);
                row.setText(str(choice.label));
                String color = choice == Choice.CUSTOM && selected == choice ? seed : effectiveSeed(choice.seed);
                setLeadingIcon(row, swatch(color));
                return row;
            }
        };
        AlertDialog.Builder builder = new AlertDialog.Builder(context)
                .setTitle(titleFor(mode))
                .setSingleChoiceItems(adapter, choices.indexOf(selected), (dialog, position) -> {
                    dialog.dismiss();
                    Choice choice = adapter.getItem(position);
                    if (choice == Choice.MODES) {
                        modeEdits = new ColorEdits();
                        showModes();
                    } else if (choice == Choice.CUSTOM) super.onClick();
                    else applyChoice(choice.seed);
                });
        if (mode == ColorTarget.COMMON) {
            builder.setNeutralButton(str("piko_reset"), (dialog, which) -> confirmReset())
                    .setNegativeButton(android.R.string.cancel, null);
        } else {
            builder.setNeutralButton(backLabel(), (dialog, which) -> showModes())
                    .setNegativeButton(android.R.string.cancel, (dialog, which) -> modeEdits = null)
                    .setOnCancelListener(dialog -> showModes());
        }
        builder.show();
    }

    private void showModes() {
        target = ColorTarget.COMMON;
        Context context = getContext();
        ColorEdits edits = modeEdits;
        ColorTarget[] modes = {ColorTarget.LIGHT, ColorTarget.DARK};
        CharSequence[] labels = {titleFor(modes[0]), titleFor(modes[1]), str("piko_material_you_seed_white")};
        ArrayAdapter<CharSequence> adapter = new ArrayAdapter<CharSequence>(context,
                android.R.layout.simple_list_item_1, labels) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView row = (TextView) super.getView(position, null, parent);
                if (position == modes.length) {
                    CheckedTextView toggle = (CheckedTextView) View.inflate(context,
                            android.R.layout.simple_list_item_multiple_choice, null);
                    toggle.setText(row.getText());
                    toggle.setChecked(edits.whiteBackground(context));
                    // Vendor check marks reserve different space. Use the same icon slot as the swatches.
                    Drawable check = toggle.getCheckMarkDrawable();
                    if (check != null) {
                        toggle.setCheckMarkDrawable(null);
                        toggle.setPaddingRelative(row.getPaddingStart(), row.getPaddingTop(),
                                row.getPaddingEnd(), row.getPaddingBottom());
                        setLeadingIcon(toggle, check);
                    }
                    return toggle;
                }
                String seed = effectiveSeed(edits.selection(context, modes[position]));
                setLeadingIcon(row, swatch(seed));
                return row;
            }
        };
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(str(Choice.MODES.label))
                .setAdapter(adapter, null)
                .setNeutralButton(backLabel(), (d, which) -> showChoices(ColorTarget.COMMON))
                .setNegativeButton(android.R.string.cancel, (d, which) -> modeEdits = null)
                .setOnCancelListener(d -> modeEdits = null)
                .setPositiveButton(str("piko_apply"), null)
                .show();
        dialog.getListView().setOnItemClickListener((parent, view, position, id) -> {
            if (position < modes.length) {
                dialog.dismiss();
                showChoices(modes[position]);
            } else {
                CheckedTextView toggle = (CheckedTextView) view;
                toggle.toggle();
                edits.setWhiteBackground(toggle.isChecked());
            }
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (edits.save(context)) {
                modeEdits = null;
                dialog.dismiss();
                notifyChanged();
            } else showSaveFailure();
        });
    }

    private void confirmReset() {
        new AlertDialog.Builder(getContext())
                .setTitle(str("piko_material_you_seed_reset"))
                .setMessage(str("piko_material_you_seed_reset_confirm"))
                .setPositiveButton(str("piko_reset"), (dialog, which) -> {
                    if (MaterialYouTheme.resetColors(getContext())) {
                        setText(ColorTarget.COMMON.selection(getContext()));
                    } else {
                        showSaveFailure();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void showSaveFailure() {
        Utils.showToastShort(str("piko_material_you_seed_save_failed"));
    }

    private boolean applyChoice(String seed) {
        if (target != ColorTarget.COMMON) {
            if (!modeEdits.select(target, seed, picker != null)) return false;
            showModes();
        } else if (callChangeListener(seed)) {
            setText(seed);
        } else {
            showSaveFailure();
            return false;
        }
        return true;
    }

    private int colorOf(String seed) {
        if (!seed.isEmpty()) return Color.parseColor("#" + seed);
        return Build.VERSION.SDK_INT >= 31 ? getContext().getColor(android.R.color.system_accent1_500)
                : InstagramPreferenceStyle.selectionColor();
    }

    private static void setLeadingIcon(TextView row, Drawable icon) {
        int size = dp(row.getContext(), 24);
        icon.setBounds(0, 0, size, size);
        row.setCompoundDrawablesRelative(icon, null, null, null);
        row.setCompoundDrawablePadding(dp(row.getContext(), 12));
    }

    private GradientDrawable swatch(String seed) {
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        if (seed == null) {
            dot.setColors(new int[]{0xfff44336, 0xffffeb3b, 0xff4caf50, 0xff2196f3});
            dot.setOrientation(GradientDrawable.Orientation.TL_BR);
        } else {
            dot.setColor(colorOf(seed));
        }
        dot.setStroke(dp(getContext(), 1),
                Color.luminance(InstagramPreferenceStyle.backgroundColor()) < .5 ? 0x66ffffff : 0x44000000);
        return dot;
    }

    @Override
    protected View onCreateDialogView() {
        Context context = getContext();
        ScrollView scroll = new ScrollView(context);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(context, 16);
        content.setPadding(pad, pad, pad, 0);
        content.setFocusableInTouchMode(true);
        scroll.addView(content);
        picker = new SeedColorPickerView(context, color -> {
            fromPicker = true;
            setInput(String.format(Locale.ROOT, "%06X", color & 0xffffff));
            fromPicker = false;
        });
        content.addView(picker, -1, dp(context, 162));
        content.addView(picker.hue, -1, dp(context, 48));
        if (input.getParent() != null) ((ViewGroup) input.getParent()).removeView(input);
        content.addView(input);
        content.requestFocus();
        return scroll;
    }

    private void setInput(String seed) {
        input.setText(seed.isEmpty() ? "" : "#" + seed);
        input.setSelection(input.length());
    }

    @Override
    protected void onBindDialogView(View view) {
        super.onBindDialogView(view);
        openingColor = modeEdits == null ? target.lastCustom(getContext()) : modeEdits.lastCustom(getContext(), target);
        if (openingColor == null) openingColor = effectiveSeed(selectedSeed());
        setInput(openingColor);
    }

    @Override
    protected void onPrepareDialogBuilder(AlertDialog.Builder builder) {
        builder.setTitle(titleFor(target));
        if (target != ColorTarget.COMMON) builder.setPositiveButton(str("piko_select"), this);
        builder.setNeutralButton(str("piko_reset"), null);
    }

    @Override
    protected void showDialog(Bundle state) {
        super.showDialog(state);
        AlertDialog dialog = (AlertDialog) getDialog();
        if (target != ColorTarget.COMMON) {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> dialog.cancel());
            dialog.setOnCancelListener(d -> showChoices(target));
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> setInput(openingColor));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String seed = MaterialYouTheme.normalizeSeedColor(input.getText().toString());
            if (seed == null) return;
            if (applyChoice(seed)) dialog.dismiss();
        });
        input.addTextChangedListener(this);
        afterTextChanged(input.getText());
    }

    @Override
    public void beforeTextChanged(CharSequence text, int start, int count, int after) {
    }

    @Override
    public void onTextChanged(CharSequence text, int start, int before, int count) {
    }

    @Override
    public void afterTextChanged(Editable text) {
        String seed = MaterialYouTheme.normalizeSeedColor(text.toString());
        boolean valid = seed != null;
        if (valid && picker != null && !fromPicker) picker.setColor(colorOf(seed));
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
        input.removeTextChangedListener(this);
        if (input.getParent() != null) ((ViewGroup) input.getParent()).removeView(input);
        picker = null;
    }

    @Override
    protected Parcelable onSaveInstanceState() {
        Bundle state = new Bundle();
        state.putString("target", target.name());
        if (modeEdits != null) state.putBundle("edits", modeEdits.snapshot());
        if (picker != null) state.putFloatArray("selection", picker.selection());
        state.putParcelable("parent", super.onSaveInstanceState());
        return state;
    }

    @Override
    protected void onRestoreInstanceState(Parcelable state) {
        float[] selection = null;
        if (state instanceof Bundle) {
            Bundle saved = (Bundle) state;
            // DialogPreference reopens the editor inside its restore callback.
            target = ColorTarget.valueOf(saved.getString("target", ColorTarget.COMMON.name()));
            if (saved.containsKey("edits")) {
                modeEdits = new ColorEdits();
                modeEdits.restore(saved.getBundle("edits"));
            }
            selection = saved.getFloatArray("selection");
            state = saved.getParcelable("parent");
        }
        super.onRestoreInstanceState(state);
        if (picker != null && selection != null) picker.restoreSelection(selection);
        if (modeEdits != null && picker == null) {
            if (target == ColorTarget.COMMON) showModes();
            else showChoices(target);
        }
    }
}
