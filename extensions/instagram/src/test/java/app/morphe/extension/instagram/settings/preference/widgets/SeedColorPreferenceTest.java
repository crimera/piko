/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.settings.preference.widgets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.os.Parcelable;
import android.preference.PreferenceActivity;
import android.preference.PreferenceScreen;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import android.widget.CheckedTextView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowToast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class SeedColorPreferenceTest {
    public static class SettingsActivity extends PreferenceActivity {}

    private final Context context = RuntimeEnvironment.getApplication();
    private final List<Object> changes = new ArrayList<>();
    private boolean acceptChanges = true;

    @Before
    public void setUp() {
        Utils.setContext(context);
    }

    private SeedColorPreference preference(String stored) {
        SeedColorPreference preference = preference(context);
        preference.setText(stored);
        return preference;
    }

    private SeedColorPreference preference(Context context) {
        SeedColorPreference preference = new SeedColorPreference(context, "Material You color");
        // Observe confirmations without rebuilding overlays on a device.
        preference.setOnPreferenceChangeListener((changed, value) -> {
            changes.add(value);
            return acceptChanges;
        });
        return preference;
    }

    private PreferenceScreen screenWithColor(String stored) {
        SettingsActivity activity = Robolectric.buildActivity(SettingsActivity.class).setup().get();
        PreferenceScreen screen = activity.getPreferenceManager().createPreferenceScreen(activity);
        SeedColorPreference preference = preference(activity);
        screen.addPreference(preference);
        preference.setText(stored);
        return screen;
    }

    private static ListView openChoices(PreferenceScreen screen) {
        screen.onItemClick(null, null, 0, 0);
        ListView choices = ShadowAlertDialog.getLatestAlertDialog().getListView();
        assertNotNull(choices);
        return choices;
    }

    private static void choose(ListView choices, String label, boolean selected) {
        for (int i = 0; i < choices.getCount(); i++) {
            TextView row = (TextView) choices.getAdapter().getView(i, null, choices);
            if (row.getText().toString().equals(str(label))) {
                if (!label.equals("piko_material_you_seed_modes")) {
                    assertNotNull(row.getCompoundDrawablesRelative()[0]);
                }
                assertEquals(selected, choices.isItemChecked(i));
                choices.performItemClick(row, i, choices.getItemIdAtPosition(i));
                return;
            }
        }
        throw new AssertionError("Missing color choice: " + label);
    }

    @Test
    @Config(sdk = 34)
    public void commonChoicesEndWithModeSettingsAndResetIsInTheButtonBar() {
        ListView choices = openChoices(screenWithColor(""));
        List<String> labels = List.of("summary_system", "red", "orange", "yellow", "green",
                "cyan", "blue", "purple", "pink", "brown", "gray", "custom");
        assertEquals(labels.size() + 1, choices.getCount());
        for (int i = 0; i < labels.size(); i++) {
            TextView row = (TextView) choices.getAdapter().getView(i, null, choices);
            assertEquals(str("piko_material_you_seed_" + labels.get(i)), row.getText());
            assertNotNull(row.getCompoundDrawablesRelative()[0]);
            assertNull(row.getCompoundDrawablesRelative()[2]);
        }
        TextView modes = (TextView) choices.getAdapter().getView(labels.size(), null, choices);
        assertEquals(str("piko_material_you_seed_modes"), modes.getText());
        assertNull(modes.getCompoundDrawablesRelative()[2]);
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals(str("piko_reset"), dialog.getButton(AlertDialog.BUTTON_NEUTRAL).getText());
        assertTrue(dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isShown());
    }

    @Test
    @Config(sdk = 34)
    public void appearanceRowUsesChevronAndKeepsTheColorAccessible() {
        SeedColorPreference preference = (SeedColorPreference) screenWithColor("").getPreference(0);
        FrameLayout parent = new FrameLayout(preference.getContext());
        LinearLayout row = (LinearLayout) preference.getView(null, parent);
        assertTrue(row.getChildAt(row.getChildCount() - 1) instanceof ImageView);
        assertEquals(str("piko_material_you_seed_summary_system"), row.getStateDescription());
        assertNull(preference.getSummary());
        preference.setEnabled(false);
        preference.getView(row, parent);
        assertFalse(row.isEnabled());
        assertEquals(.5f, row.getAlpha(), 0f);
        preference.setEnabled(true);
        preference.getView(row, parent);
        assertEquals(1f, row.getAlpha(), 0f);
    }

    @Test
    @Config(sdk = 34)
    public void customStartsWithPickerAndOnlySavesOnConfirmation() {
        PreferenceScreen screen = screenWithColor("4285f4");
        SeedColorPreference preference = (SeedColorPreference) screen.getPreference(0);
        for (boolean confirm : new boolean[]{false, true}) {
            choose(openChoices(screen), "piko_material_you_seed_custom", true);
            AlertDialog dialog = (AlertDialog) preference.getDialog();
            assertFalse(preference.getEditText().hasFocus());
            assertEquals("#4285F4", preference.getEditText().getText().toString());
            View picker = dialog.getWindow().getDecorView().findViewWithTag("piko_color_picker");
            assertNotNull(picker);
            assertEquals(picker, ((LinearLayout) picker.getParent()).getChildAt(0));
            picker.layout(0, 0, 400, 320);
            for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP}) {
                MotionEvent event = MotionEvent.obtain(0, 0, action, action == 0 ? 200 : 0, 0, 0);
                picker.dispatchTouchEvent(event);
                event.recycle();
            }
            assertEquals("#FFFFFF", preference.getEditText().getText().toString());
            assertTrue(changes.isEmpty());
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
            assertEquals("#4285F4", preference.getEditText().getText().toString());
            preference.getEditText().setText("#ffffff");
            dialog.getButton(confirm ? AlertDialog.BUTTON_POSITIVE : AlertDialog.BUTTON_NEGATIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(confirm ? "ffffff" : "4285f4", preference.getText());
        }
        assertEquals(List.of("ffffff"), changes);
    }

    @Test
    @Config(sdk = 34)
    public void typedColorMovesPickerAndGrayPreservesHue() {
        PreferenceScreen screen = screenWithColor("");
        SeedColorPreference preference = (SeedColorPreference) screen.getPreference(0);
        choose(openChoices(screen), "piko_material_you_seed_custom", false);
        AlertDialog dialog = (AlertDialog) preference.getDialog();
        SeedColorPickerView picker = dialog.getWindow().getDecorView().findViewWithTag("piko_color_picker");
        assertEquals("", preference.getEditText().getText().toString());
        preference.getEditText().setText("#0000ff");
        assertEquals(240, picker.hue.getProgress());
        preference.getEditText().setText("808080");
        assertEquals(240, picker.hue.getProgress());
        picker.layout(0, 0, 400, 320);
        MotionEvent touch = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 400, 0, 0);
        picker.dispatchTouchEvent(touch);
        touch.recycle();
        assertEquals("#0000FF", preference.getEditText().getText().toString());
        dialog.cancel();
        assertTrue(changes.isEmpty());
    }

    @Test
    @Config(sdk = 34)
    public void confirmingPickerWithDpadMovesToHueWithoutSaving() {
        SeedColorPreference preference = openCustom("ff0000", true);
        AlertDialog dialog = (AlertDialog) preference.getDialog();
        SeedColorPickerView picker = dialog.getWindow().getDecorView().findViewWithTag("piko_color_picker");
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(picker.requestFocusFromTouch());
        dialog.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT));
        dialog.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT));
        assertEquals("#FF0505", preference.getEditText().getText().toString());
        for (int key : new int[]{KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER}) {
            assertTrue(picker.requestFocus());
            dialog.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
            dialog.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
            assertTrue(picker.hue.isFocused());
            assertTrue(dialog.isShowing());
            assertEquals("#FF0505", preference.getEditText().getText().toString());
            assertTrue(changes.isEmpty());
        }
        dialog.cancel();
    }

    @Test
    @Config(sdk = 34)
    public void accessibilityAdjustmentsPreviewUntilConfirmed() {
        PreferenceScreen screen = screenWithColor("ff0000");
        SeedColorPreference preference = (SeedColorPreference) screen.getPreference(0);
        choose(openChoices(screen), "piko_material_you_seed_custom", true);
        AlertDialog dialog = (AlertDialog) preference.getDialog();
        View picker = dialog.getWindow().getDecorView().findViewWithTag("piko_color_picker");
        assertTrue(picker.performAccessibilityAction(AccessibilityAction.ACTION_SCROLL_LEFT.getId(), null));
        assertEquals("#FF0505", preference.getEditText().getText().toString());
        assertTrue(picker.performAccessibilityAction(AccessibilityAction.ACTION_SCROLL_DOWN.getId(), null));
        assertEquals("#FA0505", preference.getEditText().getText().toString());
        dialog.cancel();
        assertTrue(changes.isEmpty());
    }

    @Test
    @Config(sdk = 34)
    public void restoringDarkEditorKeepsPendingInputAndHueSeparateFromCommonColor() {
        PreferenceScreen screen = screenWithColor("4285f4");
        SeedColorPreference preference = (SeedColorPreference) screen.getPreference(0);
        choose(openModeChoices(screen, "light"), "piko_material_you_seed_cyan", false);
        choose(modeChoices("dark"), "piko_material_you_seed_custom", false);
        assertEquals("#4285F4", preference.getEditText().getText().toString());
        preference.getEditText().setText("#0000ff");
        preference.getEditText().setText("#808080");
        Parcelable state = preference.onSaveInstanceState();
        preference.getDialog().dismiss();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        SeedColorPreference restored = (SeedColorPreference) screenWithColor("4285f4").getPreference(0);
        restored.onRestoreInstanceState(state);
        assertEquals("#808080", restored.getEditText().getText().toString());
        AlertDialog dialog = (AlertDialog) restored.getDialog();
        assertEquals(str("piko_select"), dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText());
        SeedColorPickerView picker = dialog.getWindow().getDecorView().findViewWithTag("piko_color_picker");
        assertEquals(240, picker.hue.getProgress());
        assertTrue(changes.isEmpty());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(changes.isEmpty());
        choose(modeChoices("dark"), "piko_material_you_seed_gray", true);
        choose(modeChoices("light"), "piko_material_you_seed_cyan", true);
        assertEquals("4285f4", restored.getText());
    }

    private static ListView openModeChoices(PreferenceScreen screen, String mode) {
        choose(openChoices(screen), "piko_material_you_seed_modes", false);
        return modeChoices(mode);
    }

    private static ListView modeChoices(String mode) {
        assertTrue(ShadowAlertDialog.getLatestAlertDialog().isShowing());
        ListView modes = ShadowAlertDialog.getLatestAlertDialog().getListView();
        assertEquals(3, modes.getCount());
        choose(modes, "piko_material_you_seed_" + mode, false);
        return ShadowAlertDialog.getLatestAlertDialog().getListView();
    }

    @Test
    @Config(sdk = 34, qualifiers = "ja")
    public void customColorButtonsDistinguishSelectionFromApplyingChanges() {
        PreferenceScreen screen = screenWithColor("");
        SeedColorPreference preference = (SeedColorPreference) screen.getPreference(0);
        choose(openModeChoices(screen, "light"), "piko_material_you_seed_custom", false);
        AlertDialog editor = (AlertDialog) preference.getDialog();
        assertEquals(str("piko_select"), editor.getButton(AlertDialog.BUTTON_POSITIVE).getText());
        confirm(preference, "123456");
        AlertDialog modes = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals(str("piko_apply"), modes.getButton(AlertDialog.BUTTON_POSITIVE).getText());
        assertTrue(changes.isEmpty());

        choose(pressBackButton().getListView(), "piko_material_you_seed_custom", false);
        AlertDialog common = (AlertDialog) preference.getDialog();
        assertEquals(context.getText(android.R.string.ok), common.getButton(AlertDialog.BUTTON_POSITIVE).getText());
    }

    @Test
    @Config(sdk = 34, qualifiers = "ja")
    public void backReturnsOneLevelWithoutSavingAndCancelClosesTheChooser() {
        PreferenceScreen screen = screenWithColor("00bcd4");
        openModeChoices(screen, "light");
        AlertDialog modes = pressBackButton();
        choose(modes.getListView(), "piko_material_you_seed_dark", false);
        modes = pressBackButton();
        assertEquals(3, modes.getListView().getCount());
        AlertDialog common = pressBackButton();
        assertEquals(str("piko_reset"), common.getButton(AlertDialog.BUTTON_NEUTRAL).getText());
        assertTrue(changes.isEmpty());
        choose(common.getListView(), "piko_material_you_seed_cyan", true);
        assertEquals(List.of("00bcd4"), changes);

        choose(openChoices(screen), "piko_material_you_seed_modes", false);
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(ShadowAlertDialog.getLatestAlertDialog().isShowing());
        assertEquals(List.of("00bcd4"), changes);
    }

    private static AlertDialog pressBackButton() {
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        TextView back = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        assertTrue(back.isShown());
        assertEquals("戻る", back.getText().toString());
        back.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(dialog.isShowing());
        AlertDialog parent = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(parent.isShowing());
        return parent;
    }

    @Test
    @Config(sdk = 34, qualifiers = "ja")
    public void backKeepsPendingColorsAcrossRecreationAndCancelDiscardsThem() {
        PreferenceScreen screen = screenWithColor("");
        choose(openModeChoices(screen, "light"), "piko_material_you_seed_green", false);
        modeChoices("dark");
        AlertDialog modes = pressBackButton();
        choose(modes.getListView(), "piko_material_you_seed_white", false);
        Parcelable state = ((SeedColorPreference) screen.getPreference(0)).onSaveInstanceState();
        modes.dismiss();
        screen = screenWithColor("");
        ((SeedColorPreference) screen.getPreference(0)).onRestoreInstanceState(state);
        ListView list = ShadowAlertDialog.getLatestAlertDialog().getListView();
        assertTrue(((CheckedTextView) list.getAdapter().getView(2, null, list)).isChecked());
        ListView light = modeChoices("light");
        TextView selected = (TextView) light.getAdapter().getView(light.getCheckedItemPosition(), null, light);
        assertEquals(str("piko_material_you_seed_green"), selected.getText());
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(ShadowAlertDialog.getLatestAlertDialog().isShowing());
        assertEquals(0, openModeChoices(screen, "light").getCheckedItemPosition());
        list = pressBackButton().getListView();
        assertFalse(((CheckedTextView) list.getAdapter().getView(2, null, list)).isChecked());
        assertTrue(changes.isEmpty());
    }

    @Test
    @Config(sdk = 34)
    public void modeChoicesKeepTheirOwnHistoryAndCanFollowTheCommonColor() {
        context.getSharedPreferences(Constants.PIKO_SETTINGS, 0).edit()
                .putString("material_you_seed_color_light_custom", "6750a4")
                .putString("material_you_seed_color_dark", "795548").commit();
        PreferenceScreen screen = screenWithColor("00bcd4");
        SeedColorPreference preference = (SeedColorPreference) screen.getPreference(0);
        ListView light = openModeChoices(screen, "light");
        assertEquals(0, light.getCheckedItemPosition());
        choose(light, "piko_material_you_seed_custom", false);
        assertEquals("#6750A4", preference.getEditText().getText().toString());
        confirm(preference, "123456");
        choose(modeChoices("dark"), "piko_material_you_seed_brown", true);
        choose(modeChoices("dark"), "piko_material_you_seed_common", false);
        choose(modeChoices("dark"), "piko_material_you_seed_common", true);
        choose(modeChoices("light"), "piko_material_you_seed_custom", true);
        assertEquals("#123456", preference.getEditText().getText().toString());
        preference.getDialog().cancel();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog lightDialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(lightDialog.isShowing());
        lightDialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        choose(openModeChoices(screen, "dark"), "piko_material_you_seed_brown", true);
        choose(modeChoices("light"), "piko_material_you_seed_custom", false);
        assertEquals("#6750A4", preference.getEditText().getText().toString());
        assertTrue(changes.isEmpty());
        assertEquals("00bcd4", preference.getText());
    }

    @Test
    @Config(sdk = 34)
    public void customKeepsOldSwatchValueAndResetNeedsConfirmation() {
        SharedPreferences settings = context.getSharedPreferences(Constants.PIKO_SETTINGS, 0);
        settings.edit().putString("material_you_seed_color_custom", "00b8d4").commit();
        PreferenceScreen screen = screenWithColor("00bcd4");
        SeedColorPreference preference = (SeedColorPreference) screen.getPreference(0);
        choose(openChoices(screen), "piko_material_you_seed_custom", false);
        assertEquals("#00B8D4", preference.getEditText().getText().toString());
        preference.getDialog().cancel();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog reset = openReset(screen);
        assertTrue(reset.getButton(AlertDialog.BUTTON_POSITIVE).isShown());
        reset.cancel();
        assertEquals("00b8d4", settings.getString("material_you_seed_color_custom", null));
        assertEquals("00bcd4", preference.getText());
        assertTrue(changes.isEmpty());
    }

    private static AlertDialog openReset(PreferenceScreen screen) {
        openChoices(screen);
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    @Test
    @Config(sdk = 34)
    public void choosingPresetsAndSystemAppliesEachOnceWithoutOpeningTheEditor() {
        PreferenceScreen screen = screenWithColor("795548");
        SeedColorPreference preference = (SeedColorPreference) screen.getPreference(0);
        ListView choices = openChoices(screen);
        assertTrue(changes.isEmpty());
        choose(choices, "piko_material_you_seed_brown", true);
        choose(openChoices(screen), "piko_material_you_seed_cyan", false);
        choose(openChoices(screen), "piko_material_you_seed_gray", false);
        assertNull(preference.getDialog());
        assertEquals("808080", preference.getText());
        assertNull(preference.getSummary());

        choose(openChoices(screen), "piko_material_you_seed_summary_system", false);
        assertEquals(List.of("795548", "00bcd4", "808080", ""), changes);
        assertEquals("", preference.getText());
        assertNull(preference.getSummary());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, ShadowToast.shownToastCount());
    }

    @Test
    @Config(sdk = 34)
    public void customShowsSavedCodeAndOnlyAppliesValidInputOnConfirmation() {
        PreferenceScreen screen = screenWithColor("4285f4");
        SeedColorPreference preference = (SeedColorPreference) screen.getPreference(0);
        choose(openChoices(screen), "piko_material_you_seed_custom", true);
        AlertDialog editor = (AlertDialog) preference.getDialog();
        assertEquals("#4285F4", preference.getEditText().getText().toString());
        preference.getEditText().setText("#12");
        assertFalse(editor.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
        preference.getEditText().setText("#aBcDeF");
        assertEquals("#ABCDEF", preference.getEditText().getText().toString());
        assertTrue(changes.isEmpty());
        editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(List.of("abcdef"), changes);
        assertEquals("abcdef", preference.getText());
        assertNull(preference.getSummary());
    }

    @Test
    @Config(sdk = 34)
    public void cancelAndRejectedPresetKeepTheSavedColor() {
        PreferenceScreen screen = screenWithColor("808080");
        SeedColorPreference preference = (SeedColorPreference) screen.getPreference(0);
        ListView choices = openChoices(screen);
        assertEquals(str("piko_material_you_seed_gray"),
                ((TextView) choices.getAdapter().getView(choices.getCheckedItemPosition(), null, choices)).getText());
        ShadowAlertDialog.getLatestAlertDialog().cancel();
        assertTrue(changes.isEmpty());
        assertEquals(0, ShadowToast.shownToastCount());
        acceptChanges = false;
        choose(openChoices(screen), "piko_material_you_seed_blue", false);
        assertSaveFailureCount(1);
        choose(openChoices(screen), "piko_material_you_seed_summary_system", false);
        assertSaveFailureCount(2);
        assertEquals(List.of("2196f3", ""), changes);
        assertEquals("808080", preference.getText());
    }

    @Test
    @Config(sdk = 34)
    public void modeColorsAndWhiteBackgroundAlignIconsAndLabels() {
        choose(openChoices(screenWithColor("")), "piko_material_you_seed_modes", false);
        ListView modes = ShadowAlertDialog.getLatestAlertDialog().getListView();
        for (int direction : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
            int center = 0;
            int textStart = 0;
            for (int i = 0; i < modes.getCount(); i++) {
                TextView row = (TextView) modes.getAdapter().getView(i, null, modes);
                row.setLayoutDirection(direction);
                int width = InstagramPreferenceStyle.dp(context, 300);
                row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), 0);
                row.layout(0, 0, width, row.getMeasuredHeight());
                Drawable icon = row.getCompoundDrawablesRelative()[0];
                assertNotNull(icon);
                int iconCenter = row.getPaddingStart() + icon.getBounds().width() / 2;
                if (i == 0) {
                    center = iconCenter;
                    textStart = row.getCompoundPaddingStart();
                } else {
                    assertEquals(center, iconCenter);
                    assertEquals(textStart, row.getCompoundPaddingStart());
                }
            }
        }
    }

    @Test
    @Config(sdk = 34)
    public void whiteBackgroundDefaultsOffAndKeepsItsSavedStateOnFailure() {
        PreferenceScreen screen = screenWithColor("4285f4");
        SharedPreferences settings = context.getSharedPreferences(Constants.PIKO_SETTINGS, 0);
        for (boolean white : new boolean[]{false, true}) {
            if (white) settings.edit().putBoolean(Settings.MATERIAL_YOU_WHITE_BACKGROUND.key, true).commit();
            choose(openChoices(screen), "piko_material_you_seed_modes", false);
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            ListView modes = dialog.getListView();
            assertEquals(3, modes.getCount());
            CheckedTextView row = (CheckedTextView) modes.getAdapter().getView(2, null, modes);
            assertEquals(str("piko_material_you_seed_white"), row.getText());
            assertEquals(white, row.isChecked());
            Drawable check = row.getCompoundDrawablesRelative()[0];
            assertNotNull(check);
            assertEquals(white, Arrays.stream(check.getState()).anyMatch(state -> state == android.R.attr.state_checked));
            assertTrue(row.createAccessibilityNodeInfo().isCheckable());
            modes.performItemClick(row, 2, modes.getItemIdAtPosition(2));
            assertTrue(dialog.isShowing());
            assertEquals(!white, row.isChecked());
            assertEquals(white, settings.getBoolean(Settings.MATERIAL_YOU_WHITE_BACKGROUND.key, false));
            // No theme providers are initialized, so confirmation must roll back and allow retry.
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertSaveFailureCount(white ? 2 : 1);
            assertTrue(dialog.isShowing());
            assertEquals(!white, row.isChecked());
            assertEquals(white, settings.getBoolean(Settings.MATERIAL_YOU_WHITE_BACKGROUND.key, false));
            assertTrue(changes.isEmpty());
            dialog.cancel();
        }
    }

    @Test
    @Config(sdk = 34)
    public void failedResetNotifiesAndKeepsTheSavedSettings() {
        SharedPreferences settings = context.getSharedPreferences(Constants.PIKO_SETTINGS, 0);
        settings.edit().putString(Settings.MATERIAL_YOU_SEED_COLOR.key, "4285f4")
                .putBoolean(Settings.MATERIAL_YOU_WHITE_BACKGROUND.key, true).commit();
        PreferenceScreen screen = screenWithColor("4285f4");
        openReset(screen).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        assertSaveFailureCount(1);
        assertTrue(settings.getBoolean(Settings.MATERIAL_YOU_WHITE_BACKGROUND.key, false));
        assertEquals("4285f4", settings.getString(Settings.MATERIAL_YOU_SEED_COLOR.key, null));
    }

    private static void assertSaveFailureCount(int expected) {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(expected, ShadowToast.shownToastCount());
        assertEquals(str("piko_material_you_seed_save_failed"), ShadowToast.getTextOfLatestToast());
    }

    private SeedColorPreference openCustom(String stored, boolean selected) {
        PreferenceScreen screen = screenWithColor(stored);
        choose(openChoices(screen), "piko_material_you_seed_custom", selected);
        return (SeedColorPreference) screen.getPreference(0);
    }

    private static void confirm(SeedColorPreference preference) {
        AlertDialog editor = (AlertDialog) preference.getDialog();
        assertTrue(editor.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
        editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static void confirm(SeedColorPreference preference, String input) {
        preference.getEditText().setText(input);
        confirm(preference);
    }

    @Test
    public void usesSeedColorSetting() {
        SeedColorPreference preference = preference("");
        assertEquals(Settings.MATERIAL_YOU_SEED_COLOR.key, preference.getKey());
        assertEquals("", Settings.MATERIAL_YOU_SEED_COLOR.defaultValue);
    }

    @Test
    public void confirmingSendsAndKeepsNormalizedValue() {
        SeedColorPreference preference = openCustom("", false);
        confirm(preference, " #4285F4 ");
        assertEquals(List.of("4285f4"), changes);
        assertEquals("4285f4", preference.getText());
        assertNull(preference.getSummary());
    }

    @Test
    public void fullWidthSpacesAreIgnoredDuringEditingAndWhenSaving() {
        SeedColorPreference preference = openCustom("", false);
        preference.getEditText().setText("\u3000#42");
        assertNull(preference.getEditText().getError());
        confirm(preference, "\u3000#4285F4\u3000");
        confirm(openCustom("4285f4", true), "\u3000");
        assertEquals(List.of("4285f4", ""), changes);
    }

    @Test
    public void emptyInputMeansSystemColor() {
        SeedColorPreference preference = openCustom("4285f4", true);
        confirm(preference, "  ");
        assertEquals(List.of(""), changes);
        assertEquals("", preference.getText());
    }

    @Test
    public void invalidInputOnlyDisablesConfirmation() {
        SeedColorPreference preference = openCustom("4285f4", true);
        AlertDialog editor = (AlertDialog) preference.getDialog();
        for (String input : new String[]{"#", "#42", "4285f", "#12345", "red", "ああああ",
                "#12345g", "#80ff0000", "##42", "0x42", "42 85"}) {
            preference.getEditText().setText(input);
            assertNull(input, preference.getEditText().getError());
            assertFalse(editor.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
            assertEquals("4285f4", preference.getText());
        }
        assertTrue(changes.isEmpty());
        preference.getEditText().setText("abcdef");
        assertEquals("ABCDEF", preference.getEditText().getText().toString());
        confirm(preference);
        assertEquals(List.of("abcdef"), changes);
    }

    @Test
    @Config(sdk = 34)
    public void failedCustomSaveKeepsTheInputForRetry() {
        SeedColorPreference preference = openCustom("4285f4", true);
        AlertDialog editor = (AlertDialog) preference.getDialog();
        acceptChanges = false;
        confirm(preference, "#FF0000");
        assertTrue(editor.isShowing());
        assertSaveFailureCount(1);
        assertEquals("#FF0000", preference.getEditText().getText().toString());
        assertEquals(List.of("ff0000"), changes);
        assertEquals("4285f4", preference.getText());

        acceptChanges = true;
        confirm(preference);
        assertFalse(editor.isShowing());
        assertEquals(1, ShadowToast.shownToastCount());
        assertEquals(List.of("ff0000", "ff0000"), changes);
        assertEquals("ff0000", preference.getText());
    }

    @Test
    public void cancelKeepsPreviousValue() {
        SeedColorPreference preference = openCustom("4285f4", true);
        preference.getEditText().setText("#FF0000");
        preference.getDialog().cancel();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(changes.isEmpty());
        assertEquals("4285f4", preference.getText());
    }

    @Test
    public void dialogShowsStoredColorWithHashOrFormatHintWhenEmpty() {
        SeedColorPreference preference = openCustom("4285f4", true);
        assertEquals("#4285F4", preference.getEditText().getText().toString());
        preference.getDialog().cancel();
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        preference = openCustom("", false);
        assertEquals("", preference.getEditText().getText().toString());
        assertEquals(str("piko_material_you_seed_hint"), preference.getEditText().getHint());
        confirm(preference);
        assertEquals(List.of(""), changes);
    }
}
