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
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.morphe.extension.instagram.constants.Constants;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, manifest = Config.NONE)
public class RecommendedFlagsCatalogTest {
    private static final String VERSION_FILE =
            "patches/src/main/kotlin/app/crimera/patches/instagram/utils/Constants.kt";

    private String version;
    private FeatureFlagsTest.Host host;
    private Path catalogFile;
    private JSONArray catalog;
    private Set<String> mapped;

    @Before
    public void loadCatalog() throws Exception {
        Path root = repositoryRoot();
        version = recommendedVersion(root);
        host = FeatureFlagsTest.createHost(version);
        Path directory = root.resolve("docs/mappings");
        Path mapping = directory.resolve(version + ".json");
        mapped = mappedIds(readArray(mapping));
        catalogFile = directory.resolve(Constants.REC_FLAGS + ".json");
        catalog = readArray(catalogFile);
    }

    @Test
    public void catalogExclusionsMatchRecommendedVersion() throws Exception {
        Set<String> excluded = RecommendedFlags.unavailableFlags();
        List<String> differences = new ArrayList<>();
        for (int i = 0; i < catalog.length(); i++) {
            JSONObject entry = catalog.getJSONObject(i);
            checkExclusions(entry, excluded, differences);
            JSONArray parameters = entry.optJSONArray("parameters");
            if (parameters == null) continue;
            for (int j = 0; j < parameters.length(); j++) {
                checkExclusions(parameters.getJSONObject(j), excluded, differences);
            }
        }
        assertTrue("Instagram " + version + "\n" + String.join("\n", differences), differences.isEmpty());
    }

    private void checkExclusions(JSONObject entry, Set<String> excluded, List<String> differences)
            throws Exception {
        String name = entry.getString("name");
        for (String id : entry.getString("code").split(",", -1)) {
            assertFalse("Empty flag ID in " + name, id.trim().isEmpty());
            if (!mapped.contains(id) && !excluded.contains(id)) {
                differences.add("Missing exclusion: " + id + " (" + name + ")");
            } else if (mapped.contains(id) && excluded.contains(id)) {
                differences.add("Incorrect exclusion: " + id + " (" + name + ")");
            }
        }
    }

    @Test
    public void catalogShowsOnlySupportedChoices() throws Exception {
        Files.copy(catalogFile, host.getFilesDir().toPath().resolve(catalogFile.getFileName()),
                StandardCopyOption.REPLACE_EXISTING);
        Set<String> visible = new HashSet<>();
        List<String> errors = new ArrayList<>();
        for (Flag flag : RecommendedFlags.getFlags(false)) {
            String code = flag.getCode().key;
            visible.add(code);
            if (supportedCount(code) == 0) errors.add("Unsupported choice: " + code);
        }
        assertFalse("No recommended flags loaded for " + version, visible.isEmpty());

        // Saved choices use the original group key even when only some IDs survive a bump.
        for (int i = 0; i < catalog.length(); i++) {
            JSONObject entry = catalog.getJSONObject(i);
            String code = entry.getString("code");
            int supported = supportedCount(code);
            if (supported > 0 && supported < code.split(",").length
                    && !HookFlags.ownsCatalogEntry(code) && !visible.contains(code)) {
                errors.add("Missing group: " + code + " (" + entry.getString("name") + ")");
            }
        }
        assertTrue("Instagram " + version + "\n" + String.join("\n", errors), errors.isEmpty());
    }

    private int supportedCount(String code) {
        int count = 0;
        for (String id : code.split(",")) {
            if (mapped.contains(id)) count++;
        }
        return count;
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

    private static Set<String> mappedIds(JSONArray rows) throws Exception {
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            // Each row holds groupId:name followed by pairs of fieldId:name.
            String[] fields = rows.getString(i).split(":", -1);
            assertFalse("Empty group ID at row " + i, fields[0].isEmpty());
            ids.add(fields[0]);
            for (int j = 2; j < fields.length; j += 2) {
                assertFalse("Empty field ID in group " + fields[0], fields[j].isEmpty());
                ids.add(fields[0] + "::" + fields[j]);
            }
        }
        return ids;
    }
}
