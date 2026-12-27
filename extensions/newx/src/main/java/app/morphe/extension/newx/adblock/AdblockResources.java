/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.adblock;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.morphe.extension.newx.settings.NewXLogger;
import app.morphe.extension.shared.Utils;

/**
 * uBlock Origin's scriptlets and stand-in files. Sites notice when their ad scripts are missing;
 * scriptlets switch such checks off, and stand-ins answer them like the real script would.
 */
final class AdblockResources {
    /** Keep in sync with the patch. */
    private static final String ASSET = "piko/adblock_resources.json";

    static final class StandIn {
        final String type;
        final byte[] body;

        StandIn(String type, byte[] body) {
            this.type = type;
            this.body = body;
        }
    }

    private static final class Function {
        final String code;
        final List<String> uses;

        Function(String code, List<String> uses) {
            this.code = code;
            this.uses = uses;
        }
    }

    private static final class Scriptlet {
        final String name;
        final String function;
        final boolean trusted;

        Scriptlet(String name, String function, boolean trusted) {
            this.name = name;
            this.function = function;
            this.trusted = trusted;
        }
    }

    private final Map<String, Function> functions = new HashMap<>();
    private final Map<String, Scriptlet> scriptlets = new HashMap<>();
    private final Map<String, StandIn> standIns = new HashMap<>();

    private AdblockResources() {
    }

    /** Reads the resources at the first call, so that call belongs on a background thread. */
    static AdblockResources shared() {
        return Holder.INSTANCE;
    }

    static AdblockResources parse(String json) throws JSONException {
        AdblockResources resources = new AdblockResources();
        JSONObject root = new JSONObject(json);

        JSONObject functions = root.getJSONObject("functions");
        for (Iterator<String> names = functions.keys(); names.hasNext(); ) {
            String name = names.next();
            JSONObject function = functions.getJSONObject(name);
            resources.functions.put(
                    name, new Function(function.getString("code"), strings(function.getJSONArray("uses"))));
        }

        JSONObject scriptlets = root.getJSONObject("scriptlets");
        for (Iterator<String> names = scriptlets.keys(); names.hasNext(); ) {
            String name = names.next();
            JSONObject entry = scriptlets.getJSONObject(name);
            Scriptlet scriptlet = new Scriptlet(name, entry.getString("function"), entry.getBoolean("trusted"));
            resources.scriptlets.put(name, scriptlet);
            for (String alias : strings(entry.getJSONArray("aliases"))) resources.scriptlets.put(alias, scriptlet);
        }

        JSONObject files = root.getJSONObject("files");
        for (Iterator<String> names = files.keys(); names.hasNext(); ) {
            String name = names.next();
            JSONObject file = files.getJSONObject(name);
            String type = file.getString("type");
            byte[] body = file.has("base64")
                    ? Base64.getDecoder().decode(file.getString("base64"))
                    : file.getString("text").getBytes(StandardCharsets.UTF_8);
            StandIn standIn = new StandIn(type, body);
            List<String> allNames = strings(file.getJSONArray("aliases"));
            allNames.add(name);
            for (String standInName : allNames) resources.standIns.put(standInName, standIn);
            // Lists can also run a stand-in script as a scriptlet.
            if (type.equals("application/javascript")) resources.addStandInScriptlet(name, allNames, file.getString("text"));
        }
        return resources;
    }

    private void addStandInScriptlet(String file, List<String> names, String code) {
        String function = "standIn" + standIns.size();
        functions.put(function, new Function("function " + function + "(){\n" + code + "\n}", List.of()));
        Scriptlet scriptlet = new Scriptlet(file, function, false);
        for (String name : names) scriptlets.putIfAbsent(withoutExtension(name), scriptlet);
    }

    @Nullable
    StandIn standIn(String name) {
        return standIns.get(name);
    }

    /**
     * The script that runs the scriptlets of a page, or null when there are none.
     *
     * <p>It runs once per document, so it can be sent again when it may have come too late before.
     *
     * @param host    limits the script to documents of this host, as it reaches every frame. Blank
     *                frames belong to the host that made them.
     * @param filters what {@link FilterEngine#scriptlets} returns for that host.
     */
    @Nullable
    String script(String host, List<ScriptletFilter> filters) {
        Set<List<String>> stopped = new HashSet<>();
        for (ScriptletFilter filter : filters) {
            if (!filter.exception) continue;
            if (filter.call.isEmpty()) return null;
            stopped.add(canonical(filter.call));
        }

        Set<List<String>> calls = new LinkedHashSet<>();
        for (ScriptletFilter filter : filters) {
            if (filter.exception || filter.call.isEmpty()) continue;
            Scriptlet scriptlet = scriptlets.get(withoutExtension(filter.call.get(0)));
            if (scriptlet == null || scriptlet.trusted && !filter.trusted) continue;
            List<String> call = canonical(filter.call);
            if (!stopped.contains(call)) calls.add(call);
        }
        if (calls.isEmpty()) return null;

        Map<String, String> code = new LinkedHashMap<>();
        StringBuilder invocations = new StringBuilder();
        for (List<String> call : calls) {
            String function = scriptlets.get(call.get(0)).function;
            collectCode(function, code);
            invocations.append("try{").append(function).append('(');
            for (int index = 1; index < call.size(); index++) {
                if (index > 1) invocations.append(',');
                invocations.append(JSONObject.quote(call.get(index)));
            }
            invocations.append(")}catch(e){}\n");
        }
        return "(function(){let host=location.hostname;\n"
                + "if(!host)try{host=parent.location.hostname}catch(e){}\n"
                + "const ran=Symbol.for('piko.scriptlets');\n"
                + "if(host!==" + JSONObject.quote(host) + "||document[ran])return;\n"
                + "Object.defineProperty(document,ran,{value:true});\n"
                + "const scriptletGlobals={};\n"
                + String.join("\n", code.values()) + '\n' + invocations + "})()";
    }

    private void collectCode(String name, Map<String, String> code) {
        if (code.containsKey(name)) return;
        Function function = functions.get(name);
        if (function == null) return;
        code.put(name, function.code);
        for (String used : function.uses) collectCode(used, code);
    }

    /** Replaces an alias, so that an exception also matches a filter that uses another name. */
    private List<String> canonical(List<String> call) {
        String name = withoutExtension(call.get(0));
        Scriptlet scriptlet = scriptlets.get(name);
        List<String> canonical = new ArrayList<>(call);
        canonical.set(0, scriptlet == null ? name : withoutExtension(scriptlet.name));
        return canonical;
    }

    private static String withoutExtension(String name) {
        return name.endsWith(".js") ? name.substring(0, name.length() - 3) : name;
    }

    private static List<String> strings(JSONArray array) throws JSONException {
        List<String> strings = new ArrayList<>(array.length());
        for (int index = 0; index < array.length(); index++) strings.add(array.getString(index));
        return strings;
    }

    private static final class Holder {
        private static final AdblockResources INSTANCE = load();

        private static AdblockResources load() {
            try (InputStream input = Utils.getContext().getAssets().open(ASSET)) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[16 * 1024];
                for (int count = input.read(buffer); count >= 0; count = input.read(buffer)) {
                    output.write(buffer, 0, count);
                }
                return parse(new String(output.toByteArray(), StandardCharsets.UTF_8));
            } catch (IOException | JSONException exception) {
                NewXLogger.printException(() -> "Failed to read the ad blocking scripts", exception);
                return new AdblockResources();
            }
        }
    }
}
