package io.github.tro123n.blitzer;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The settings as a file and back: after patching Maps anew, or on a new phone, everything as it was. Counters,
 * caches and what the patch keeps for itself (crash guards, statistics, the last position) are not part of it.
 */
final class Backup {
    private Backup() {}

    /** Kept for the patch itself, not a choice: never written into nor read from a file. */
    static boolean internal(String key) {
        // What bearinmind's Waze switches were before ours took them over: this phone's own, never another's.
        return key.startsWith("blitzer_stats") || key.contains("guard") || key.contains("crash")
                || (key.contains("_last") && !key.equals(BlitzerDe.KEY_LAST_AGAIN))
                || key.startsWith("waze_their_") || key.equals("blitzer_setup_pending") || key.equals("blitzer_learn_later")
                || key.equals("blitzer_app_session") || key.equals("blitzer_app_identity") || key.startsWith("blitzer_app_static_")
                || key.startsWith("blitzer_offline_") || key.startsWith("blitzer_view_") || key.startsWith("blitzer_fps_")
                || key.equals("blitzer_migrated") || key.equals("blitzer_card_maps_look") || key.equals("blitzer_lines_back")
                || key.equals("blitzer_one_warning") || key.equals("blitzer_avoid_on_demand") || key.equals("waze_alerts_from")
                // Old preview range and the retired floating trip button have no controls anymore.
                || key.equals("blitzer_badge_range") || key.equals("blitzer_trip_button")
                || key.equals("blitzer_trip_x") || key.equals("blitzer_trip_y")
                || key.contains("cache") || key.equals(BlitzerSettings.KEY_SETUP_DONE) || key.contains("muted_until")
                || key.startsWith("blitzer_update_") && !key.equals(Update.KEY_CHECK);
    }

    static String export(Context c) throws Exception {
        JSONObject prefs = new JSONObject();
        for (Map.Entry<String, ?> e : BlitzerDe.prefs(c).getAll().entrySet()) {
            if (internal(e.getKey()) || e.getValue() == null) continue;
            Object v = e.getValue();
            JSONObject o = new JSONObject();
            if (v instanceof Boolean) o.put("t", "b");
            else if (v instanceof Integer) o.put("t", "i");
            else if (v instanceof Long) o.put("t", "l");
            else if (v instanceof Float) o.put("t", "f");
            else if (v instanceof String) o.put("t", "s");
            else if (v instanceof Set) {
                o.put("t", "set");
                v = new JSONArray((Set<?>) v);
            } else continue;
            o.put("v", v instanceof Float ? (double) (Float) v : v);
            prefs.put(e.getKey(), o);
        }
        return new JSONObject().put("app", "Blitzer.de for Maps").put("version", 1).put("prefs", prefs).toString(2);
    }

    /** Reads [json] in; returns how many settings. Throws on a file that is no backup of these settings. */
    static int restore(Context c, String json) throws Exception {
        JSONObject root = new JSONObject(json);
        JSONObject prefs = root.getJSONObject("prefs");
        if (!"Blitzer.de for Maps".equals(root.optString("app"))) throw new IllegalArgumentException("not a Blitzer.de backup");
        SharedPreferences.Editor e = BlitzerDe.prefs(c).edit();
        int n = 0;
        for (java.util.Iterator<String> it = prefs.keys(); it.hasNext(); ) {
            String k = it.next();
            if (internal(k)) continue;
            JSONObject o = prefs.getJSONObject(k);
            switch (o.getString("t")) {
                case "b": e.putBoolean(k, o.getBoolean("v")); break;
                case "i": e.putInt(k, o.getInt("v")); break;
                case "l": e.putLong(k, o.getLong("v")); break;
                case "f": e.putFloat(k, (float) o.getDouble("v")); break;
                case "s": e.putString(k, o.getString("v")); break;
                case "set": {
                    JSONArray a = o.getJSONArray("v");
                    Set<String> s = new HashSet<>();
                    for (int i = 0; i < a.length(); i++) s.add(a.getString(i));
                    e.putStringSet(k, s);
                    break;
                }
                default: continue;
            }
            n++;
        }
        e.commit();
        // "bearinmind's Waze off" from the file: its switches go off now too (else only at Maps' next start).
        try {
            WazeHost.apply(c);
        } catch (Throwable t) {
            BlitzerDe.log("backup waze: " + t);
        }
        if (prefs.has(SpeedLimit.KEY_X) || prefs.has(SpeedLimit.KEY_Y)) SpeedLimit.forget();
        BlitzerDe.settingsChanged(c);
        return n;
    }
}
