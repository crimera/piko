/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.patches.devFlags;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.morphe.extension.instagram.settings.SettingsStatus;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class RecommendedFlagsCatalogTest {
    private static final String VERSION_FILE =
            "patches/src/main/kotlin/app/crimera/patches/instagram/utils/Constants.kt";

    private String version;
    private JSONObject source;
    private JSONObject catalog;
    private Map<String, String> mapped;

    @Before
    public void loadCatalog() throws Exception {
        Path root = repositoryRoot();
        version = recommendedVersion(root);
        FeatureFlagsTest.Host host = FeatureFlagsTest.createHost(version);
        Path directory = root.resolve("docs/mappings");
        Path mapping = directory.resolve(version + ".json");
        mapped = mappedNames(readArray(mapping));
        source = readCatalog(directory.resolve("recommended_flags.json"));
        Path published = directory.resolve("recommended_flags").resolve(version + ".json");
        catalog = readCatalog(published);
        FeatureFlagsTest.installCatalog(host, Files.readAllBytes(published));
    }

    @After
    public void resetPatchStatus() {
        SettingsStatus.recommendedFlags = false;
    }

    @Test
    public void buildPublishesOnlyMappedIdsForTheRecommendedVersion() throws Exception {
        assertEquals(version, catalog.getString("version"));
        JSONArray flags = catalog.getJSONArray("flags");
        assertTrue(flags.length() > 0);
        Map<String, String> active = new HashMap<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < flags.length(); i++) {
            JSONObject flag = flags.getJSONObject(i);
            String code = flag.getString("code");
            String key = flag.optString("key", code);
            assertTrue("Duplicate preference " + key, active.put(key, code) == null);
            for (String id : code.split(",", -1)) {
                assertTrue("Unmapped ID " + id, mapped.containsKey(id));
                assertTrue("Duplicate ID " + id, seen.add(id));
            }
        }
        RecommendedFlags.Catalog bundled = RecommendedFlags.readCatalog(false);
        assertEquals(seen, bundled.activeIds);

        JSONArray originals = source.getJSONArray("flags");
        Set<String> disabled = excludedIds(originals);
        for (int i = 0; i < originals.length(); i++) {
            JSONObject original = originals.getJSONObject(i);
            String key = original.getString("code");
            List<String> supported = new ArrayList<>();
            for (String id : key.split(",", -1)) {
                if (isSupported(id, disabled, bundled)) supported.add(id);
            }
            assertEquals(original.getString("name"), supported.isEmpty() ? null : String.join(",", supported),
                    active.remove(key));
        }
        assertTrue("Unexpected preferences " + active, active.isEmpty());
    }

    private boolean isSupported(String id, Set<String> disabled, RecommendedFlags.Catalog bundled) {
        if (disabled.contains(id)) return false;
        if (id.contains("::") || disabled.stream().noneMatch(field -> field.startsWith(id + "::"))) return true;

        Set<String> fields = new HashSet<>();
        for (String field : mapped.keySet()) {
            if (field.startsWith(id + "::") && !disabled.contains(field)) fields.add(field);
        }
        Map<String, Boolean> choice = new HashMap<>(Map.of(id, true));
        bundled.filterOverrides(choice, Set.of());
        assertEquals("Group override " + id, fields, choice.keySet());
        return !fields.isEmpty();
    }

    private Set<String> excludedIds(JSONArray originals) throws Exception {
        JSONArray excluded = source.getJSONObject("exclude").optJSONArray(version);
        Set<String> disabled = new HashSet<>();
        if (excluded != null) {
            for (int i = 0; i < excluded.length(); i++) disabled.add(excluded.getString(i));
        }
        for (int i = 0; i < originals.length(); i++) {
            JSONObject original = originals.getJSONObject(i);
            JSONObject names = original.getJSONObject("_comment");
            for (String id : original.getString("code").split(",", -1)) {
                if (!names.getString(id).equals(mapped.get(id))) disabled.add(id);
            }
        }
        return disabled;
    }

    @Test
    public void bundledFlagsKeepTheirOriginalKeysAndSkipSeparateFeatures() throws Exception {
        List<String> expected = new ArrayList<>();
        JSONArray entries = catalog.getJSONArray("flags");
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.getJSONObject(i);
            String key = entry.optString("key", entry.getString("code"));
            if (!HookFlags.ownsCatalogEntry(key)) expected.add(key);
        }
        List<String> visible = new ArrayList<>();
        for (Flag flag : RecommendedFlags.getFlags(false)) visible.add(flag.getCode().key);
        assertFalse("No recommended flags loaded for " + version, visible.isEmpty());
        assertEquals(expected, visible);
    }

    private static JSONObject readCatalog(Path file) throws Exception {
        assertTrue("Missing " + file, Files.isRegularFile(file));
        return new JSONObject(new String(Files.readAllBytes(file), UTF_8));
    }

    private static Path repositoryRoot() {
        Path path = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (path != null) {
            if (Files.isRegularFile(path.resolve(VERSION_FILE))) return path;
            path = path.getParent();
        }
        throw new AssertionError("Could not find " + VERSION_FILE);
    }

    private static String recommendedVersion(Path root) throws Exception {
        String source = new String(Files.readAllBytes(root.resolve(VERSION_FILE)), UTF_8);
        Matcher compatibility = Pattern.compile("(?s)\\bval\\s+COMPATIBILITY_INSTAGRAM\\b(.*?)(?=\\bval\\s|\\z)")
                .matcher(source);
        assertTrue("Missing COMPATIBILITY_INSTAGRAM in " + VERSION_FILE, compatibility.find());
        Matcher target = Pattern.compile("\\bAppTarget\\s*\\([^)]*?\\bversion\\s*=\\s*\"([^\"]+)\"")
                .matcher(compatibility.group(1));
        List<String> versions = new ArrayList<>();
        while (target.find()) versions.add(target.group(1));
        assertEquals("Expected one AppTarget version in " + VERSION_FILE + ", found " + versions,
                1, versions.size());
        return versions.get(0);
    }

    private static JSONArray readArray(Path file) throws Exception {
        assertTrue("Missing " + file.getFileName(), Files.isRegularFile(file));
        JSONArray rows = new JSONArray(new String(Files.readAllBytes(file), UTF_8));
        assertTrue("Empty " + file.getFileName(), rows.length() > 0);
        return rows;
    }

    private static Map<String, String> mappedNames(JSONArray rows) throws Exception {
        Map<String, String> names = new HashMap<>();
        for (int i = 0; i < rows.length(); i++) {
            // Each row holds groupId:name followed by pairs of fieldId:name.
            String[] fields = rows.getString(i).split(":", -1);
            assertFalse("Empty group ID at row " + i, fields[0].isEmpty());
            names.put(fields[0], fields[1]);
            for (int j = 2; j < fields.length; j += 2) {
                assertFalse("Empty field ID in group " + fields[0], fields[j].isEmpty());
                names.put(fields[0] + "::" + fields[j], fields[1] + "::" + fields[j + 1]);
            }
        }
        return names;
    }
}
