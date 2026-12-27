package app.morphe.extension.instagram.settings;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.theme.MaterialYouTheme.ColorTarget;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class SettingsBackupTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final SharedPreferences settings = context.getSharedPreferences(Constants.PIKO_SETTINGS, 0);
    private final SharedPreferences flags = context.getSharedPreferences(Constants.REC_FLAGS, 0);

    @Test
    public void legacyColorAppliesToBothModes() throws Exception {
        settings.edit().putString("material_you_seed_color_light", "ffffff").commit();
        restoreXml("<map><string name='material_you_seed_color'>4285f4</string></map>");
        assertEquals("4285f4", ColorTarget.COMMON.selection(context));
        assertEquals("common", ColorTarget.LIGHT.selection(context));
        assertEquals("common", ColorTarget.DARK.selection(context));
        restoreXml("<map><string name='material_you_seed_color'></string></map>");
        assertEquals("", ColorTarget.COMMON.selection(context));
        assertEquals("common", ColorTarget.DARK.selection(context));
    }

    @Test
    public void customSurvivesPresetAndBackup() throws Exception {
        settings.edit().putString("material_you_seed_color_custom", "2196f3")
                .putString("material_you_seed_color", "808080")
                .putBoolean("material_you_white_background", true)
                .putString("material_you_seed_color_dark", "")
                .putString("material_you_seed_color_dark_custom", "6750a4").commit();
        ByteArrayOutputStream xml = new ByteArrayOutputStream();
        SettingsBackup.write(context, xml);
        settings.edit().clear().commit();
        SettingsBackup.restore(context, new ByteArrayInputStream(xml.toByteArray()));
        assertEquals("808080", ColorTarget.COMMON.selection(context));
        assertEquals("2196f3", ColorTarget.COMMON.lastCustom(context));
        assertEquals("", ColorTarget.DARK.selection(context));
        assertEquals("6750a4", ColorTarget.DARK.lastCustom(context));
        assertTrue(settings.getBoolean(Settings.MATERIAL_YOU_WHITE_BACKGROUND.key, false));
    }

    @Test
    public void oneBackupRestoresSettingsAndExactFlagChoices() throws Exception {
        settings.edit().putBoolean("dark", true).putStringSet("tabs", Set.of("a&b", "b\rc"))
                .putString("text", "<price>€5\r\n😀").putFloat("float", 1.5f).putInt("int", 4)
                .putLong("long", Long.MAX_VALUE).commit();
        flags.edit().putString("1::0", "enable").putString("1::1", "disable")
                .putString("1::0,1::1", "default").putString("2::0", "-9223372036854775808")
                .putString("3::0", "").putString("109125::1", "double:1.25")
                .putString("90917::0", "string:default\r\n42<&>").commit();
        Map<String, ?> expectedSettings = settings.getAll();
        Map<String, ?> expectedFlags = flags.getAll();
        ByteArrayOutputStream backup = new ByteArrayOutputStream();
        SettingsBackup.write(context, backup);
        settings.edit().clear().putString("later", "remove").commit();
        flags.edit().clear().putString("4::0", "enable").commit();

        SettingsBackup.restore(context, new ByteArrayInputStream(backup.toByteArray()));

        assertEquals(expectedSettings, settings.getAll());
        for (Map.Entry<String, ?> entry : expectedFlags.entrySet()) {
            assertEquals(entry.getValue(), flags.getString(entry.getKey(), null));
        }
        assertFalse(flags.contains("4::0"));
    }

    @Test
    public void upgradeAfterRestoringOnOlderVersionKeepsTypedAndNewerChoices() throws Exception {
        settings.edit().putString("piko_backup_typed_flags", "{\"90917::0\":\"string:42\"}").commit();
        flags.edit().putString("1::0", "disable").commit();
        ByteArrayOutputStream backup = new ByteArrayOutputStream();
        SettingsBackup.write(context, backup);
        flags.edit().clear().commit();
        SettingsBackup.restore(context, new ByteArrayInputStream(backup.toByteArray()));
        assertEquals("string:42", flags.getString("90917::0", null));
        assertEquals("disable", flags.getString("1::0", null));
        assertFalse(settings.contains("piko_backup_typed_flags"));
    }

    @Test
    public void legacyXmlReplacesOnlyOrdinarySettings() throws Exception {
        flags.edit().putString("1::0", "disable").commit();
        settings.edit().putBoolean("later", true).commit();
        restoreXml("<map><string name='text'>old</string></map>");
        assertEquals(Map.of("text", "old"), settings.getAll());
        assertEquals(Map.of("1::0", "disable"), flags.getAll());
    }

    @Test
    public void resetClearsSettingsAndFlagChoicesButKeepsTheDownloadedCatalog() throws Exception {
        Path catalog = context.getFilesDir().toPath().resolve("piko_recommended_flags_458.0.0.58.163.json");
        byte[] contents = "{\"version\":\"458.0.0.58.163\",\"flags\":[{\"code\":\"1::0\"}]}".getBytes(StandardCharsets.UTF_8);
        Files.write(catalog, contents);
        settings.edit().putBoolean("dark", true)
                .putString("piko_backup_recommended_flags_v3", "{\"1::0\":\"disable\"}").commit();
        flags.edit().putString("1::0", "enable").putString("2::0,2::1", "default")
                .putString("3::0", "12").commit();

        SettingsBackup.reset(context);

        assertEquals(Map.of(), settings.getAll());
        assertFalse(flags.contains("1::0"));
        assertFalse(flags.contains("2::0,2::1"));
        assertFalse(flags.contains("3::0"));
        assertArrayEquals(contents, Files.readAllBytes(catalog));
    }

    @Test
    public void emptyFlagSnapshotClearsDestinationOverrides() throws Exception {
        ByteArrayOutputStream backup = new ByteArrayOutputStream();
        SettingsBackup.write(context, backup);
        flags.edit().putString("1::0", "enable").commit();
        SettingsBackup.restore(context, new ByteArrayInputStream(backup.toByteArray()));
        assertFalse(flags.contains("1::0"));
    }

    @Test
    public void interruptedRestoreFinishesOnceBeforeFlagsAreLoaded() throws Exception {
        settings.edit().putString("piko_backup_recommended_flags_v3", "{\"1::0\":\"disable\"}").commit();
        flags.edit().putString("obsolete", "enable").commit();

        SettingsBackup.finishPendingFlagRestore(context);
        assertEquals("disable", flags.getString("1::0", null));
        assertFalse(flags.contains("obsolete"));
        flags.edit().putString("1::0", "enable").commit();
        SettingsBackup.finishPendingFlagRestore(context);
        assertEquals("enable", flags.getString("1::0", null));
    }

    @Test
    public void interruptedCleanupPreservesLaterEditsOnExportAndRestart() throws Exception {
        settings.edit().putString("piko_backup_recommended_flags_v3", "{\"1::0\":\"disable\"}")
                .putString("piko_flags_restore_id", "last-import").commit();
        flags.edit().putString("1::0", "enable").putString("piko_flags_restore_id", "last-import").commit();
        ByteArrayOutputStream backup = new ByteArrayOutputStream();
        SettingsBackup.write(context, backup);
        assertFalse(backup.toString("UTF-8").contains("last-import"));
        SettingsBackup.finishPendingFlagRestore(context);
        assertEquals("enable", flags.getString("1::0", null));

        flags.edit().putString("1::0", "default").commit();
        SettingsBackup.restore(context, new ByteArrayInputStream(backup.toByteArray()));
        assertEquals("enable", flags.getString("1::0", null));
    }

    @Test
    public void malformedBackupLeavesBothStoresIntact() {
        flags.edit().putString("1::0", "disable").commit();
        settings.edit().putBoolean("current", true).commit();
        String prefix = "<map><string name='text'>incoming</string>";
        for (String broken : new String[] {
                "<string name='piko_backup_recommended_flags_v3'>{\"1::0\":42}</string></map>",
                "<string name='piko_backup_recommended_flags_v3'>{\"1::0\":\"maybe\"}</string></map>",
                "<string name='piko_backup_recommended_flags_v3'>{}</string>"
                        + "<string name='piko_backup_typed_flags'>{\"109125::1\":\"double:0.5\"}</string></map>",
                "<boolean name='x' value='true'>bad</boolean></map>",
                "<int name='x' value='1'/><string name='x'>duplicate</string></map>",
                "</map><map/>", "<set name='x'>"
        }) {
            assertThrows(Exception.class, () -> restoreXml(prefix + broken));
            assertEquals(Map.of("current", true), settings.getAll());
            assertEquals(Map.of("1::0", "disable"), flags.getAll());
        }
    }

    private void restoreXml(String xml) throws Exception {
        SettingsBackup.restore(context, new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }
}
