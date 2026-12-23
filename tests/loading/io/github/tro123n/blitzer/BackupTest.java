package io.github.tro123n.blitzer;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;

import static io.github.tro123n.blitzer.BlitzerDe.*;

/** End-to-end v1 import/export. The test editor applies each put immediately, exposing premature mutations. */
public final class BackupTest {
    private static void check(String label, boolean ok) {
        if (!ok) throw new AssertionError(label);
        System.out.println("PASS " + label);
    }

    private static String file(String fields) {
        return "{\"app\":\"Blitzer.de for Maps\",\"version\":1,\"prefs\":{" + fields + "}}";
    }

    private static String field(String key, String type, String value) {
        return "\"" + key + "\":{\"t\":\"" + type + "\",\"v\":" + value + "}";
    }

    private static void rejected(Context c, String label, String json) throws Exception {
        Map<String, ?> before = prefs(c).getAll();
        try {
            Backup.restore(c, json);
            throw new AssertionError("Unexpected import: " + label);
        } catch (Backup.Invalid expected) {
            check("rejected without edits: " + label, before.equals(prefs(c).getAll())
                    && !expected.getMessage().contains("PRIVATE"));
        }
    }

    private static void invalidBytes(String label, byte[] bytes) throws Exception {
        try {
            Backup.read(new ByteArrayInputStream(bytes));
            throw new AssertionError(label);
        } catch (Backup.Invalid expected) {
            check(label, !expected.getMessage().isEmpty());
        }
    }

    public static void main(String[] args) throws Exception {
        android.util.Log.QUIET = true;
        // Never start the downloader as a side effect of refreshing the settings.
        java.lang.reflect.Field background = BlitzerDe.class.getDeclaredField("background");
        background.setAccessible(true);
        background.setBoolean(null, true);
        Context c = new Context();
        App.migrate(c);
        SharedPreferences p = prefs(c);
        String preset = Backup.export(c);
        check("all preset choices portable", new JSONObject(preset).optJSONObject("prefs").length() == 51);
        check("battery migration flag is local", !preset.contains("blitzer_nav_default_applied"));
        String continuous = file(field(KEY_BACKGROUND, "b", "true") + "," + field(KEY_POCKET, "b", "false")
                + "," + field(KEY_SERVICE, "b", "true"));
        check("explicit continuous GPS backup accepted", Backup.restore(c, continuous) == 3);
        App.migrate(c);
        check("explicit import survives restart", BackgroundMode.selected(c) == BackgroundMode.ALWAYS);
        check("new preset restores battery profile", Backup.restore(c, preset) == 51
                && BackgroundMode.selected(c) == BackgroundMode.NAV);
        p.edit().putString("blitzer_app_session", "PRIVATE").putString("blitzer_app_identity", "PRIVATE")
                .putBoolean("blitzer_performance", true).putString("unknown", "PRIVATE")
                .putBoolean(KEY_LAST_AGAIN, true).putBoolean(SpeedLimit.KEY_BACKUP, false)
                .putString(KEY_EMOJI + "0", "🚓").putInt(KEY_CARD_LOOK, 3)
                .putString(Notices.CUSTOM, "A notice: {quoted}\nAnother notice")
                .putStringSet(KEY_COUNTRIES, new HashSet<>(Arrays.asList("DE", "AT")))
                .putStringSet(KEY_MUTED, new HashSet<>(Arrays.asList("51.4000,6.7000", "-1.3000,-45.1234"))).apply();
        String full = Backup.export(c);
        check("local and removed fields stay out", !full.contains("PRIVATE") && !full.contains("blitzer_performance"));
        Context other = new Context();
        App.migrate(other);
        int restored = Backup.restore(other, Backup.read(new ByteArrayInputStream(full.getBytes(StandardCharsets.UTF_8))));
        SharedPreferences dest = prefs(other);
        check("all five portable additions import", restored == 56 && dest.getBoolean(KEY_LAST_AGAIN, false)
                && !dest.getBoolean(SpeedLimit.KEY_BACKUP, true) && dest.getInt(KEY_CARD_LOOK, -1) == 3);
        check("strings and sets round trip", dest.getString(Notices.CUSTOM, "").equals(p.getString(Notices.CUSTOM, ""))
                && "🚓".equals(dest.getString(KEY_EMOJI + "0", ""))
                && stringSet(other, KEY_COUNTRIES).equals(stringSet(c, KEY_COUNTRIES))
                && stringSet(other, KEY_MUTED).equals(stringSet(c, KEY_MUTED)));
        String voice = field(KEY_VOICE, "b", "false");
        String old = file(voice + "," + field("blitzer_performance", "b", "true") + ","
                + field("blitzer_app_session", "s", "\"foreign\"") + "," + field("blitzer_offline_at", "l", "1234"));
        dest.edit().remove("blitzer_performance").putString("blitzer_app_session", "local").apply();
        check("legacy file ignores device data and retired options", Backup.restore(other, old) == 1
                && !dest.getBoolean(KEY_VOICE, true) && "local".equals(dest.getString("blitzer_app_session", ""))
                && !dest.contains("blitzer_performance") && !dest.contains("blitzer_offline_at"));
        check("preset restores supported values", Backup.restore(other, preset) == 51 && dest.getBoolean(KEY_VOICE, false));

        rejected(c, "other app", file(voice).replace("Blitzer.de for Maps", "other"));
        rejected(c, "newer version", file(voice).replace("version\":1", "version\":2"));
        rejected(c, "coerced version", file(voice).replace("version\":1", "version\":\"1\""));
        rejected(c, "empty preferences", file(""));
        rejected(c, "nonportable fields only", file(field("blitzer_app_session", "s", "\"PRIVATE\"")));
        rejected(c, "trailing data", file(voice) + " {}");
        rejected(c, "duplicate setting", file(voice + "," + voice));
        rejected(c, "oversized string", file(voice) + " ".repeat(Backup.MAX_BYTES));
        rejected(c, "deeply nested", file(field(KEY_COUNTRIES, "set", "[[[[]]]]")));
        for (String invalid : new String[]{
                field("unknown", "s", "\"PRIVATE\""), field(KEY_CHIME, "i", "1"), field(KEY_CHIME, "b", "\"true\""),
                field(KEY_CHIME, "b", "null"), field(KEY_CARD_LOOK, "i", "4"), field(KEY_CARD_ALPHA, "i", "1.5"),
                field(KEY_CARD_LOOK, "i", "4294967296"), field(KEY_SHOW, "i", "64"), field(KEY_HAZARDS, "i", "1024"),
                field(Notices.KEY, "i", "16384"), field(KEY_CHIP_X, "f", "-0.01"), field(KEY_CHIP_Y, "f", "1.01"),
                field(KEY_CHIP_Y, "f", "1e999"), field(KEY_EMOJI + "0", "s", "\"123456789\""),
                field(KEY_COUNTRIES, "set", "[\"DE\",1]"), field(KEY_COUNTRIES, "set", "[\"XX\"]"),
                field(KEY_MUTED, "set", "[\"91.0000,1.0000\"]"), field(KEY_MUTED, "set", "[\"NaN,NaN\"]")
        }) rejected(c, invalid.split(":")[0], file(voice + "," + invalid));
        invalidBytes("malformed UTF-8 rejected", new byte[]{(byte) 0xc3, (byte) 0x28});
        byte[] limit = new byte[Backup.MAX_BYTES];
        Arrays.fill(limit, (byte) ' ');
        check("size limit accepted", Backup.read(new ByteArrayInputStream(limit)).length() == limit.length);
        invalidBytes("file one byte above limit rejected", Arrays.copyOf(limit, limit.length + 1));
    }
}
