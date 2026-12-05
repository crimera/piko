/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */
package app.morphe.extension.instagram.settings.preference.widgets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import static app.morphe.extension.instagram.utils.IgStr.str;

import android.content.Context;
import android.widget.FrameLayout;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.instagram.settings.Settings;
import app.morphe.extension.shared.Utils;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class SeedColorPreferenceTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final List<Object> changes = new ArrayList<>();
    private boolean acceptChanges = true;

    @Before
    public void setUp() {
        Utils.setContext(context);
    }

    private SeedColorPreference preference(String stored) {
        SeedColorPreference preference = new SeedColorPreference(context, "Material You color");
        preference.setText(stored);
        // Stands in for Helper.setValue, which applies the color on a device.
        preference.setOnPreferenceChangeListener((changed, value) -> {
            changes.add(value);
            return acceptChanges;
        });
        return preference;
    }

    private static void confirm(SeedColorPreference preference, String input) {
        preference.getEditText().setText(input);
        preference.onDialogClosed(true);
    }

    private static CharSequence errorWhileTyping(SeedColorPreference preference, String input) {
        preference.getEditText().setText(input);
        preference.afterTextChanged(preference.getEditText().getText());
        return preference.getEditText().getError();
    }

    @Test
    public void usesSeedColorSetting() {
        SeedColorPreference preference = preference("");
        assertEquals(Settings.MATERIAL_YOU_SEED_COLOR.key, preference.getKey());
        assertEquals("", Settings.MATERIAL_YOU_SEED_COLOR.defaultValue);
    }

    @Test
    public void confirmingSendsAndKeepsNormalizedValue() {
        SeedColorPreference preference = preference("");
        confirm(preference, " #4285F4 ");
        assertEquals(List.of("4285f4"), changes);
        assertEquals("4285f4", preference.getText());
        assertEquals("#4285f4", preference.getSummary().toString());
    }

    @Test
    public void emptyInputMeansSystemColor() {
        SeedColorPreference preference = preference("4285f4");
        confirm(preference, "  ");
        assertEquals(List.of(""), changes);
        assertEquals("", preference.getText());
        assertEquals(
                str("piko_material_you_seed_summary_system"),
                preference.getSummary().toString()
        );
    }

    @Test
    public void invalidInputKeepsPreviousValue() {
        for (String input : new String[]{"red", "#12345", "#80ff0000"}) {
            SeedColorPreference preference = preference("4285f4");
            confirm(preference, input);
            assertEquals("4285f4", preference.getText());
        }
        assertTrue(changes.isEmpty());
    }

    @Test
    public void rejectedChangeKeepsPreviousValue() {
        acceptChanges = false;
        SeedColorPreference preference = preference("4285f4");
        confirm(preference, "#FF0000");
        assertEquals(List.of("ff0000"), changes);
        assertEquals("4285f4", preference.getText());
        assertEquals("#4285f4", preference.getSummary().toString());
    }

    @Test
    public void cancelKeepsPreviousValue() {
        SeedColorPreference preference = preference("4285f4");
        preference.getEditText().setText("#FF0000");
        preference.onDialogClosed(false);
        assertTrue(changes.isEmpty());
        assertEquals("4285f4", preference.getText());
    }

    @Test
    public void dialogShowsStoredColorWithHash() {
        SeedColorPreference preference = preference("4285f4");
        preference.onBindDialogView(new FrameLayout(context));
        assertEquals("#4285f4", preference.getEditText().getText().toString());

        preference = preference("");
        preference.onBindDialogView(new FrameLayout(context));
        assertEquals("", preference.getEditText().getText().toString());
    }

    @Test
    public void partialColorShowsNoError() {
        SeedColorPreference preference = preference("");
        for (String input : new String[]{"", "#", "#42", "4285f", " #4285F4 ", "#4285f4"}) {
            assertNull(input, errorWhileTyping(preference, input));
        }
    }

    @Test
    public void textThatCannotBecomeColorShowsError() {
        SeedColorPreference preference = preference("");
        for (String input : new String[]{"red", "#12345g", "#4285f4a", "##42", "0x42", "42 85"}) {
            CharSequence error = errorWhileTyping(preference, input);
            assertNotNull(input, error);
            assertEquals(input, str("piko_material_you_seed_invalid"), error.toString());
        }
    }
}
