package io.github.tro123n.blitzer;

import android.content.Context;
import android.content.SharedPreferences;

import static io.github.tro123n.blitzer.BlitzerDe.*;

/** Exercise the actual first-start migration and preferences reader with in-memory storage. */
public final class PresetTest {
    private static void check(String label, boolean ok) {
        if (!ok) throw new AssertionError(label);
        System.out.println("PASS " + label);
    }

    public static void main(String[] args) throws Exception {
        Context c = new Context();
        App.migrate(c);
        SharedPreferences p = prefs(c);
        check("all 51 user choices available before setup", p.getAll().keySet().stream()
                .filter(key -> !Backup.internal(key)).count() == 51 && !p.contains(BlitzerSettings.KEY_SETUP_DONE));
        check("no Waze startup or alerts", !p.getBoolean(WazeAlerts.KEY_ON, true) && !p.getBoolean(WazeAlerts.KEY_START, true)
                && p.getBoolean(WazeAlerts.KEY_MAP, false) && !p.getBoolean(WazeHost.KEY_ONLY, true));
        check("background and comments", BackgroundMode.selected(c) == BackgroundMode.ALWAYS && pref(c, KEY_COMMENTS));
        check("Messradar download and counts", pref(c, Messradar.SHARE) && pref(c, Messradar.NUMBERS));
        for (String key : new String[]{"blitzer_app_session", "blitzer_app_identity", "blitzer_app_static_etag",
                "blitzer_view_0", "blitzer_offline_queue", "blitzer_fps_saver_day"}) {
            check("device-only, excluded from presets and backups: " + key, !p.contains(key) && Backup.internal(key));
        }

        // Read settings in the background without any network downloads.
        java.lang.reflect.Field background = BlitzerDe.class.getDeclaredField("background");
        background.setAccessible(true);
        background.setBoolean(null, true);
        java.lang.reflect.Method read = BlitzerDe.class.getDeclaredMethod("read", Context.class);
        read.setAccessible(true);
        read.invoke(null, c);
        check("cameras and silent hazards", ON && MAP && ALERT && SHOW == 63 && CARD_KINDS == 63 && WARN_KINDS == 63
                && HAZARDS == 1023 && CARD_HAZARDS == 1023 && WARN_HAZARDS == 0);
        check("voice and vibration", VOICE && VIBRATE && !CHIME && !FLASH && !GLOW && !POCKET && BACKGROUND && SERVICE);
        check("app source and fallback", APP && FALLBACK && LIVE);
        check("retired mode absent from defaults and backups", !p.contains("blitzer_performance")
                && Backup.internal("blitzer_performance"));
        p.edit().putBoolean("blitzer_performance", true).putBoolean("high_refresh", true).apply();
        App.migrate(c);
        check("upgrade releases old forced refresh", !p.contains("blitzer_performance")
                && !p.getBoolean("high_refresh", false));
        p.edit().putBoolean("high_refresh", true).apply();
        App.migrate(c);
        check("later manual refresh choice survives", p.getBoolean("high_refresh", false));
        p.edit().putBoolean("blitzer_performance", false).apply();
        App.migrate(c);
        check("inactive legacy mode leaves independent refresh setting alone", p.getBoolean("high_refresh", false));
        check("route and display", LEAD == 0 && STRETCH == 3 && STRETCH_COLOR == 3 && BADGE && SEARCH_BUTTON
                && !AVOID_BUTTON && !AVOID_CLOSURES && CLOSURE_LINES && Notices.hidden == 16383);
        check("dark 60% card", !CARD_BURST && CARD_LOOK == 1 && CARD_ALPHA_PERCENT[CARD_ALPHA] == 60);
        check("expanded card positions", Preset.defaultCardPosition(p) && CHIP_X == 1f && CHIP_NAV_X == 1f
                && CHIP_Y == 0.2954545319080353f && CHIP_NAV_Y == 0.2579365074634552f);
        check("drive mode and limits off", !Drive.ENABLED && !Drive.AUTO && !Drive.BUTTON_CARD && !Drive.BUTTON_MAP
                && Drive.STYLE == 1 && !SpeedLimit.SHOW && !SpeedLimit.mapsEnabled && SpeedLimit.TONE_OVER == SpeedLimit.TONES[3]);
        p.edit().putInt(KEY_CARD_LOOK, 3).apply();
        read.invoke(null, c);
        check("navigation-only dark mode remains selectable", CARD_LOOK == 3);
        check("repeat warning is a choice, not a timestamp", !Backup.internal(KEY_LAST_AGAIN));
        p.edit().putBoolean(KEY_VOICE, false).putFloat(KEY_CHIP_NAV_X, .35f).remove(KEY_CHIP_Y).apply();
        App.migrate(c);
        check("restart preserves edits and removed keys", !pref(c, KEY_VOICE) && !p.contains(KEY_CHIP_Y)
                && !Preset.defaultCardPosition(p) && p.getFloat(KEY_CHIP_NAV_X, -1) == .35f);
        SharedPreferences.Editor e = p.edit();
        Preset.positions(e);
        e.apply();
        check("reset only the positions", !pref(c, KEY_VOICE) && Preset.defaultCardPosition(p)
                && p.getFloat(SpeedLimit.KEY_X, -1) == 0.01808176189661026f
                && p.getFloat(SpeedLimit.KEY_Y, -1) == 0.8322510719299316f);

        Context legacy = new Context();
        prefs(legacy).edit().putBoolean(KEY_VOICE, false).putBoolean(KEY_CHIME, true).apply();
        Context upgrade = new Context() {
            @Override public SharedPreferences getSharedPreferences(String file, int mode) {
                return App.PREFS.equals(file) ? super.getSharedPreferences(file, mode) : prefs(legacy);
            }
        };
        App.migrate(upgrade);
        check("migration preserves previous preferences and implicit defaults", !pref(upgrade, KEY_VOICE)
                && pref(upgrade, KEY_CHIME) && !prefs(upgrade).contains(KEY_SERVICE));
    }
}
