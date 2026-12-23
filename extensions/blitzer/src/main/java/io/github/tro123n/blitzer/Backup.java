package io.github.tro123n.blitzer;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/** Versioned, portable user choices. Device identifiers, caches and temporary state stay on the phone. */
final class Backup {
    private Backup() {}

    private static final String APP = "Blitzer.de for Maps";
    private static final int VERSION = 1;
    static final int MAX_BYTES = 1 << 20;

    /** Only safe, localized messages reach the UI. A JSON parser error can contain the entire file. */
    static final class Invalid extends IOException {
        Invalid() {
            this(BlitzerDe.t("Ungültige Blitzer.de-Sicherung. Bitte eine JSON-Datei der Version 1 wählen.",
                    "Invalid Blitzer.de backup. Choose a version 1 JSON file."));
        }
        Invalid(String message) { super(message); }
    }

    private static Invalid tooLarge() {
        return new Invalid(BlitzerDe.t("Die Sicherung ist größer als 1 MiB.", "The backup exceeds 1 MiB."));
    }

    static boolean internal(String key) {
        return BackupSchema.type(key) == null;
    }

    /** Test for EOF past the limit. A valid-looking prefix of a larger file must never be applied. */
    static String read(InputStream in) throws IOException {
        if (in == null) throw new IOException();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer, 0, Math.min(buffer.length, MAX_BYTES + 1 - out.size()))) != -1; ) {
            if (n == 0) throw new IOException();
            if (out.size() + n > MAX_BYTES) throw tooLarge();
            out.write(buffer, 0, n);
        }
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(out.toByteArray())).toString();
        } catch (CharacterCodingException e) {
            throw new Invalid();
        }
    }

    static String export(Context c) throws Exception {
        JSONObject prefs = new JSONObject();
        for (Map.Entry<String, ?> entry : BlitzerDe.prefs(c).getAll().entrySet()) {
            String key = entry.getKey(), type = BackupSchema.type(key);
            if (type == null) continue;
            Object value = entry.getValue();
            if (value instanceof Set) {
                JSONArray list = new JSONArray();
                for (Object member : (Set<?>) value) list.put(member);
                value = list;
            }
            BackupSchema.checked(key, type, value);
            if (value instanceof Float) value = ((Float) value).doubleValue();
            prefs.put(key, new JSONObject().put("t", type).put("v", value));
        }
        String json = new JSONObject().put("app", APP).put("version", Integer.valueOf(VERSION))
                .put("prefs", prefs).toString(2);
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) throw tooLarge();
        return json;
    }

    /** Bound recursion before Android's recursive parser, and detect ignored suffixes and duplicate fields. */
    private static int checkStructure(String json) throws Invalid {
        if (json == null) throw new Invalid();
        if (json.length() > MAX_BYTES || json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) throw tooLarge();
        int depth = 0, fields = 0;
        boolean quoted = false, complete = false;
        for (int i = 0; i < json.length(); i++) {
            char ch = json.charAt(i);
            if (quoted) {
                if (ch == '\\') i++;
                else if (ch == '"') quoted = false;
                else if (ch < 32) throw new Invalid();
                continue;
            }
            if (ch == ' ' || ch == '\r' || ch == '\n' || ch == '\t') continue;
            if (complete || (depth == 0 && ch != '{')) throw new Invalid();
            if (ch == '"') quoted = true;
            else if (ch == '{' || ch == '[') {
                if (++depth > 4) throw new Invalid(); // root, prefs, typed setting, optional string array
            } else if (ch == '}' || ch == ']') {
                complete = --depth == 0;
            } else if (ch == ':') fields++;
            else if (ch == '/' || ch == '#' || ch == '\'' || ch == '=' || ch == ';') throw new Invalid();
        }
        if (!complete) throw new Invalid();
        return fields;
    }

    private static Map<String, Object> parse(String json) throws Invalid {
        int fields = checkStructure(json);
        Map<String, Object> values = new HashMap<>();
        try {
            JSONObject root = new JSONObject(json);
            Object version = root.opt("version");
            JSONObject prefs = root.optJSONObject("prefs");
            if (root.length() != 3 || !APP.equals(root.opt("app")) || prefs == null
                    || !(version instanceof Integer || version instanceof Long)
                    || ((Number) version).longValue() != VERSION) throw new Invalid();
            fields -= root.length() + prefs.length();
            for (Iterator<String> it = prefs.keys(); it.hasNext(); ) {
                String key = it.next();
                JSONObject field = prefs.optJSONObject(key);
                if (field == null || field.length() != 2) throw new Invalid();
                fields -= field.length();
                if (internal(key) && BackupSchema.legacy(key)) continue;
                values.put(key, BackupSchema.checked(key, field.opt("t"), field.opt("v")));
            }
        } catch (JSONException | RuntimeException e) {
            throw new Invalid();
        }
        if (fields != 0 || values.isEmpty()) throw new Invalid();
        return values;
    }

    /** Validate every field before touching preferences. Apply all approved choices in one editor transaction. */
    @SuppressWarnings("unchecked")
    static int restore(Context c, String json) throws Exception {
        Map<String, Object> values = parse(json);
        SharedPreferences.Editor editor = BlitzerDe.prefs(c).edit();
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
            else if (value instanceof Integer) editor.putInt(key, (Integer) value);
            else if (value instanceof Float) editor.putFloat(key, (Float) value);
            else if (value instanceof String) editor.putString(key, (String) value);
            else if (value instanceof Set) editor.putStringSet(key, (Set<String>) value);
        }
        if (!editor.commit()) throw new Invalid(BlitzerDe.t("Die Einstellungen konnten nicht gespeichert werden.",
                "Could not save the settings."));
        boolean moved = values.containsKey(SpeedLimit.KEY_X) || values.containsKey(SpeedLimit.KEY_Y);
        BlitzerDe.MAIN.post(() -> afterRestore(c, moved));
        return values.size();
    }

    /** Settings have been committed on the file worker. UI-related changes run on the main looper. */
    private static void afterRestore(Context c, boolean moved) {
        try {
            WazeHost.apply(c);
        } catch (Throwable t) {
            BlitzerDe.log("backup waze: " + t.getClass().getSimpleName());
        }
        if (moved) SpeedLimit.forget();
        BlitzerDe.settingsChanged(c);
    }
}
