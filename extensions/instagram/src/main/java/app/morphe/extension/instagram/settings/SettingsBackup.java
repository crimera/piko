/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.instagram.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Xml;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlSerializer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import app.morphe.extension.instagram.constants.Constants;
import app.morphe.extension.instagram.patches.devFlags.FlagType;

public final class SettingsBackup {
    private static final String FLAG_SNAPSHOT = "piko_backup_recommended_flags_v3";
    private static final String EXTENDED_FLAGS = "piko_backup_typed_flags";
    private static final String RESTORE_ID = "piko_flags_restore_id";

    private SettingsBackup() {}

    public static synchronized void write(Context context, OutputStream out) throws Exception {
        SharedPreferences settings = context.getSharedPreferences(Constants.PIKO_SETTINGS, Context.MODE_PRIVATE);
        SharedPreferences flags = context.getSharedPreferences(Constants.REC_FLAGS, Context.MODE_PRIVATE);
        if (settings.contains(EXTENDED_FLAGS)) finishPendingFlagRestore(context);
        XmlSerializer xml = Xml.newSerializer();
        xml.setOutput(out, "UTF-8");
        xml.startDocument("UTF-8", true);
        xml.startTag(null, "map");
        for (Map.Entry<String, ?> entry : settings.getAll().entrySet()) {
            if (!FLAG_SNAPSHOT.equals(entry.getKey()) && !EXTENDED_FLAGS.equals(entry.getKey())
                    && !RESTORE_ID.equals(entry.getKey())) {
                writeEntry(xml, entry.getKey(), entry.getValue());
            }
        }
        String restoreId = settings.getString(RESTORE_ID, null);
        String snapshot = settings.getString(FLAG_SNAPSHOT, null);
        if (snapshot == null || (restoreId != null && restoreId.equals(flags.getString(RESTORE_ID, null)))) {
            JSONObject choices = new JSONObject(flags.getAll());
            choices.remove(RESTORE_ID);
            snapshot = choices.toString();
        }
        // Store tagged decimal and string values separately so older readers can restore the other flags.
        JSONObject legacy = new JSONObject(snapshot);
        JSONObject extended = new JSONObject();
        for (Iterator<String> keys = legacy.keys(); keys.hasNext();) {
            String key = keys.next();
            String value = legacy.getString(key);
            if (FlagType.isExtendedValue(value)) {
                extended.put(key, value);
                keys.remove();
            }
        }
        writeEntry(xml, FLAG_SNAPSHOT, legacy.toString());
        if (extended.length() > 0) writeEntry(xml, EXTENDED_FLAGS, extended.toString());
        xml.endTag(null, "map");
        xml.endDocument();
    }

    private static void writeEntry(XmlSerializer xml, String name, Object value) throws IOException {
        String tag;
        if (value instanceof String) tag = "string";
        else if (value instanceof Set) tag = "set";
        else if (value instanceof Boolean) tag = "boolean";
        else if (value instanceof Integer) tag = "int";
        else if (value instanceof Long) tag = "long";
        else if (value instanceof Float) tag = "float";
        else throw new IOException("Unknown preference type for " + name);

        xml.startTag(null, tag).attribute(null, "name", name);
        if (value instanceof Set) {
            for (Object item : (Set<?>) value) {
                xml.startTag(null, "string");
                writeText(xml, (String) item);
                xml.endTag(null, "string");
            }
        } else if (value instanceof String) {
            writeText(xml, (String) value);
        } else {
            xml.attribute(null, "value", value.toString());
        }
        xml.endTag(null, tag);
    }

    private static void writeText(XmlSerializer xml, String value) throws IOException {
        // XML readers normalize literal carriage returns, including those in pasted text.
        int start = 0;
        for (int cr = value.indexOf('\r'); cr >= 0; cr = value.indexOf('\r', start)) {
            xml.text(value.substring(start, cr));
            xml.entityRef("#13");
            start = cr + 1;
        }
        xml.text(value.substring(start));
    }

    public static synchronized void restore(Context context, InputStream in) throws Exception {
        SharedPreferences settings = context.getSharedPreferences(Constants.PIKO_SETTINGS, Context.MODE_PRIVATE);
        SharedPreferences.Editor editor = settings.edit().clear();
        XmlPullParser xml = Xml.newPullParser();
        xml.setInput(in, null);
        xml.nextTag();
        xml.require(XmlPullParser.START_TAG, null, "map");
        Set<String> names = new HashSet<>();
        JSONObject choices = new JSONObject();
        while (xml.nextTag() == XmlPullParser.START_TAG) {
            String name = xml.getAttributeValue(null, "name");
            if (name == null || name.isEmpty() || !names.add(name)) throw new IOException("Invalid preference name");
            if (FLAG_SNAPSHOT.equals(name) || EXTENDED_FLAGS.equals(name)) {
                xml.require(XmlPullParser.START_TAG, null, "string");
                JSONObject part = parseFlags(xml.nextText());
                for (Iterator<String> keys = part.keys(); keys.hasNext();) {
                    String key = keys.next();
                    String value = part.getString(key);
                    if (choices.has(key) || FlagType.isExtendedValue(value) != EXTENDED_FLAGS.equals(name)) {
                        throw new IOException("Invalid flag snapshot entry");
                    }
                    choices.put(key, value);
                }
            } else {
                readEntry(xml, name, editor);
            }
        }
        xml.require(XmlPullParser.END_TAG, null, "map");
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            if (xml.getEventType() != XmlPullParser.TEXT || !xml.isWhitespace()) {
                throw new IOException("Unexpected content after preferences");
            }
        }
        boolean hasFlags = names.contains(FLAG_SNAPSHOT);
        if (names.contains(EXTENDED_FLAGS) && !hasFlags) throw new IOException("Missing flag snapshot");
        if (hasFlags) editor.putString(FLAG_SNAPSHOT, choices.toString());
        commitSettings(context, editor, hasFlags);
    }

    public static synchronized void reset(Context context) throws IOException, JSONException {
        SharedPreferences settings = context.getSharedPreferences(Constants.PIKO_SETTINGS, Context.MODE_PRIVATE);
        commitSettings(context, settings.edit().clear().putString(FLAG_SNAPSHOT, "{}"), true);
    }

    private static void commitSettings(Context context, SharedPreferences.Editor editor, boolean hasFlagSnapshot)
            throws IOException, JSONException {
        if (hasFlagSnapshot) {
            editor.putString(RESTORE_ID, UUID.randomUUID().toString());
        } else {
            finishPendingFlagRestore(context);
        }
        if (!editor.commit()) throw new IOException("Could not save settings");
        finishPendingFlagRestore(context);
    }

    private static void readEntry(XmlPullParser xml, String name, SharedPreferences.Editor editor) throws Exception {
        String tag = xml.getName();
        if (RESTORE_ID.equals(name)) {
            throw new IOException("Invalid backup metadata");
        }
        String value = xml.getAttributeValue(null, "value");
        switch (tag) {
            case "string":
                editor.putString(name, xml.nextText());
                return;
            case "set":
                Set<String> values = new HashSet<>();
                while (xml.nextTag() == XmlPullParser.START_TAG) {
                    xml.require(XmlPullParser.START_TAG, null, "string");
                    values.add(xml.nextText());
                }
                editor.putStringSet(name, values);
                return;
            case "boolean":
                if (!"true".equals(value) && !"false".equals(value)) throw new IOException("Invalid boolean");
                editor.putBoolean(name, Boolean.parseBoolean(value));
                break;
            case "int":
                editor.putInt(name, Integer.parseInt(value));
                break;
            case "long":
                editor.putLong(name, Long.parseLong(value));
                break;
            case "float":
                float number = Float.parseFloat(value);
                if (!Float.isFinite(number)) throw new IOException("Invalid float");
                editor.putFloat(name, number);
                break;
            default:
                throw new IOException("Unknown preference type " + tag);
        }
        xml.next();
        xml.require(XmlPullParser.END_TAG, null, tag);
    }

    // The two stores cannot commit together. Keep the snapshot in ordinary settings until
    // all flag choices reach disk, so startup can finish an interrupted import before loading flags.
    public static synchronized void finishPendingFlagRestore(Context context) throws IOException, JSONException {
        SharedPreferences settings = context.getSharedPreferences(Constants.PIKO_SETTINGS, Context.MODE_PRIVATE);
        String snapshot = settings.getString(FLAG_SNAPSHOT, null);
        String carried = settings.getString(EXTENDED_FLAGS, null);
        if (snapshot == null && carried == null) return;
        SharedPreferences flags = context.getSharedPreferences(Constants.REC_FLAGS, Context.MODE_PRIVATE);
        String restoreId = settings.getString(RESTORE_ID, null);
        if (carried != null) {
            // An older version restored the extra XML field as an ordinary string preference.
            boolean applied = restoreId != null && restoreId.equals(flags.getString(RESTORE_ID, null));
            JSONObject combined = snapshot == null || applied ? new JSONObject(flags.getAll()) : parseFlags(snapshot);
            combined.remove(RESTORE_ID);
            JSONObject extra = parseFlags(carried);
            for (Iterator<String> keys = extra.keys(); keys.hasNext();) {
                String key = keys.next();
                String value = extra.getString(key);
                if (!FlagType.isExtendedValue(value)) throw new IOException("Invalid typed flag");
                if (!combined.has(key)) combined.put(key, value);
            }
            snapshot = combined.toString();
            restoreId = UUID.randomUUID().toString();
            if (!settings.edit().remove(EXTENDED_FLAGS).putString(FLAG_SNAPSHOT, snapshot)
                    .putString(RESTORE_ID, restoreId).commit()) throw new IOException("Could not migrate typed flags");
        }
        if (restoreId == null) {
            restoreId = UUID.randomUUID().toString();
            if (!settings.edit().putString(RESTORE_ID, restoreId).commit()) throw new IOException("Could not mark restore");
        }
        SharedPreferences.Editor editor = flags.edit();
        // Cleanup can fail after flags have reached disk. Preserve any edits made since then.
        if (!restoreId.equals(flags.getString(RESTORE_ID, null))) {
            JSONObject choices = parseFlags(snapshot);
            editor.clear();
            for (Iterator<String> keys = choices.keys(); keys.hasNext();) {
                String key = keys.next();
                editor.putString(key, choices.getString(key));
            }
            editor.putString(RESTORE_ID, restoreId);
        }
        if (!editor.commit() || !settings.edit().remove(FLAG_SNAPSHOT).remove(RESTORE_ID).commit()) {
            throw new IOException("Could not finish restoring recommended flags");
        }
    }

    private static JSONObject parseFlags(String snapshot) throws JSONException, IOException {
        JSONTokener tokens = new JSONTokener(snapshot);
        Object parsed = tokens.nextValue();
        if (!(parsed instanceof JSONObject) || tokens.nextClean() != 0) throw new IOException("Invalid flag snapshot");
        JSONObject flags = (JSONObject) parsed;
        for (Iterator<String> keys = flags.keys(); keys.hasNext();) {
            String key = keys.next();
            Object raw = flags.get(key);
            if (key.isEmpty() || RESTORE_ID.equals(key) || !(raw instanceof String)) throw new IOException("Invalid flag preference");
            String value = (String) raw;
            switch (value) {
                case "":
                case "default":
                case "enable":
                case "disable":
                    break;
                default:
                    if (FlagType.isExtendedValue(value)) FlagType.validateExtendedValue(key, value);
                    else Long.parseLong(value);
            }
        }
        return flags;
    }
}
