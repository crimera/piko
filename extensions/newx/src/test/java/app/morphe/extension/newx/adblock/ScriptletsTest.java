/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */


package app.morphe.extension.newx.adblock;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class ScriptletsTest {
    private static final String HOST = "www.example.com";
    private static AdblockResources resources;

    @BeforeClass
    public static void readBundledResources() throws Exception {
        Path file = Path.of("../../patches/src/main/resources/newx/adblock/resources.json");
        resources = AdblockResources.parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    }

    @Test
    public void argumentsMayBeQuotedOrEscaped() {
        assertEquals(List.of("set", "a.b", "", "1"), ScriptletFilter.parseCall("set, a.b, , 1"));
        assertEquals(List.of("rmnt", "script", "/a\\.b,c/"), ScriptletFilter.parseCall("rmnt, script, /a\\.b\\,c/"));
        assertEquals(List.of("rmnt", "a, \"b\""), ScriptletFilter.parseCall("rmnt, 'a, \"b\"'"));
        assertEquals(List.of("rmnt", "'a' b", "c"), ScriptletFilter.parseCall("rmnt, 'a' b, c"));
        assertEquals(List.of(), ScriptletFilter.parseCall(""));
    }

    @Test
    public void scriptRunsTheScriptletWithItsDependenciesOnThisHostOnly() {
        String script = script(true, "example.com##+js(aopr, adBlockDetected)");

        assertTrue(script.contains("host!==\"www.example.com\""));
        assertTrue(script.contains("abortOnPropertyRead(\"adBlockDetected\")"));
        assertTrue(script.contains("function safeSelf("));
        assertNull(script(true, "example.org##+js(aopr, adBlockDetected)"));
        assertNull(script(true, "example.com##+js(no-such-scriptlet)"));
    }

    @Test
    public void entitiesMatchAndUnsupportedDomainsAreSkipped() {
        assertNotNull(script(true, "example.*##+js(nowebrtc)"));
        assertNotNull(script(true, "example.com/path,example.com##+js(nowebrtc)"));
        assertNull(script(true, "example.com/path##+js(nowebrtc)"));
        assertNull(script(true, "/example\\.com/##+js(nowebrtc)"));
        assertNull(script(true, "##+js(nowebrtc)"));
    }

    @Test
    public void exceptionsStopScriptlets() {
        String filter = "example.com##+js(aopr, a)";

        assertNull(script(true, filter, "www.example.com#@#+js(abort-on-property-read.js, a)"));
        assertNull(script(true, filter, "example.com#@#+js()"));
        assertNull(script(true, filter, "#@#+js(aopr, a)"));
        assertNull(script(true, "example.com,~www.example.com##+js(aopr, a)"));
        assertNotNull(script(true, filter, "example.com#@#+js(aopr, b)"));
    }

    @Test
    public void onlyTrustedListsMayUseTrustedScriptlets() {
        String filter = "example.com##+js(trusted-set-cookie, a, b)";

        assertNotNull(script(true, filter));
        assertNull(script(false, filter));
        assertNotNull(script(false, "example.com##+js(set-cookie, a, true)"));
    }

    @Test
    public void standInsAreFoundByAliasAndRunAsScriptlets() {
        assertEquals("application/javascript", resources.standIn("noopjs").type);
        assertTrue(resources.standIn("google-ima.js").body.length > 1_000);
        assertEquals(43, resources.standIn("1x1.gif").body.length);
        assertNull(resources.standIn("no-such-file"));
        assertNotNull(script(true, "example.com##+js(nofab)"));
        assertFalse(script(true, "example.com##+js(noeval)").contains("nofab"));
    }

    private static String script(boolean trusted, String... lines) {
        return resources.script(HOST, FilterEngineTest.engine(trusted, lines).scriptlets(HOST));
    }
}
