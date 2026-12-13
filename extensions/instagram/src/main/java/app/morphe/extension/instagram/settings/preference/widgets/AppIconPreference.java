/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings.preference.widgets;

import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.graphics.drawable.Drawable;
import android.preference.DialogPreference;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckedTextView;

import java.util.List;

import app.morphe.extension.instagram.patches.customise.appicon.AppIcons;
import app.morphe.extension.instagram.settings.RestartPolicy;
import app.morphe.extension.instagram.settings.SettingsRestart;

import static app.morphe.extension.instagram.utils.IgStr.str;

public final class AppIconPreference extends DialogPreference {
    public AppIconPreference(Context context) {
        super(InstagramPreferenceStyle.dialogContext(context), null);
        setKey("piko_app_icon");
        setPersistent(false);
        setTitle(str("piko_app_icon"));
        setDialogTitle(getTitle());
        setNegativeButtonText(android.R.string.cancel);
    }

    @Override
    protected void onPrepareDialogBuilder(AlertDialog.Builder builder) {
        Context context = getContext();
        List<ActivityInfo> icons = AppIcons.choices(context);
        String current = AppIcons.current(context);
        int selected = -1;
        for (int i = 0; i < icons.size(); i++) {
            if (icons.get(i).name.equals(current)) selected = i;
        }

        ArrayAdapter<ActivityInfo> adapter = new ArrayAdapter<ActivityInfo>(context,
                android.R.layout.simple_list_item_single_choice, icons) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                CheckedTextView row = (CheckedTextView) super.getView(position, convertView, parent);
                ActivityInfo info = getItem(position);
                row.setText(AppIcons.label(info));
                row.setTextColor(InstagramPreferenceStyle.primaryTextColor());
                Drawable icon = info.loadIcon(context.getPackageManager()).mutate();
                int size = InstagramPreferenceStyle.dp(context, 36);
                icon.setBounds(0, 0, size, size);
                row.setCompoundDrawablesRelative(icon, null, null, null);
                row.setCompoundDrawablePadding(InstagramPreferenceStyle.dp(context, 12));
                return row;
            }
        };
        builder.setPositiveButton(null, null);
        builder.setSingleChoiceItems(adapter, selected, (dialog, index) -> {
            ActivityInfo icon = icons.get(index);
            if (!icon.name.equals(current)) {
                AppIcons.select(context, icon);
                SettingsRestart.markChanged(getKey(), RestartPolicy.REQUIRED, current, icon.name);
            }
            dialog.dismiss();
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
