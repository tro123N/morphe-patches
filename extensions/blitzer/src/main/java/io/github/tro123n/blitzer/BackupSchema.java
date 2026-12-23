package io.github.tro123n.blitzer;

import org.json.JSONArray;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static io.github.tro123n.blitzer.BlitzerDe.*;

/** Portable v1 settings. The file's type tag must agree with the setting and the actual JSON value. */
final class BackupSchema {
    private BackupSchema() {}

    private static final Map<String, String> TYPES = new HashMap<>();
    private static final Map<String, Integer> MAX = new HashMap<>();
    private static final Set<String> COUNTRIES = new HashSet<>(Arrays.asList(Locale.getISOCountries()));
    private static final Pattern SPOT = Pattern.compile("-?[0-9]{1,2}\\.[0-9]{4},-?[0-9]{1,3}\\.[0-9]{4}");

    private static void fields(String type, String... keys) {
        for (String key : keys) TYPES.put(key, type);
    }

    /** All masks currently use consecutive bits starting at bit zero. */
    private static void integers(int maximum, String... keys) {
        fields("i", keys);
        for (String key : keys) MAX.put(key, maximum);
    }

    static {
        fields("b", KEY_ON, KEY_MAP, KEY_ALERT, KEY_FOLLOW, KEY_CONFIRMED, KEY_FLASH, KEY_HAZARD_WARN,
                KEY_LAST_AGAIN, KEY_VOICE, KEY_CHIME, KEY_VIBRATE, KEY_SPEED_CARD, KEY_SECTION, KEY_BACKGROUND,
                KEY_SERVICE, KEY_CHIP, KEY_NEW, KEY_MERGE, KEY_ALTERNATIVES, KEY_AVOID, KEY_AVOID_ALL, KEY_SAVER,
                KEY_GERMAN, KEY_BADGE, KEY_BADGE_LIMIT, KEY_BADGE_FREE, KEY_GLOW, KEY_DRAG, KEY_LIVE,
                KEY_ONLY, KEY_AVOID_CLOSURES, KEY_CLOSURE_LINES, KEY_SEARCH_BUTTON, KEY_NAV_PINS, KEY_NAV_MODELS,
                KEY_BUILDINGS, KEY_AVOID_BUTTON, KEY_CARD_BURST, KEY_PIN_DETAILS, KEY_REPORT_HOLD, KEY_POCKET,
                KEY_CARD_MINI, KEY_CARD_BAND, KEY_CARD_QUIET, KEY_MENU_FR, KEY_DRIVE_LINE, KEY_DRIVE_FOLLOW,
                KEY_DRIVE_AWAKE, KEY_DIRECTION, KEY_DIRECTION_OSM, KEY_APP, KEY_COMMENTS, KEY_FALLBACK,
                KEY_CARD_STATUS_TEXT, KEY_CARD_IN_VIEW, SpeedLimit.KEY_SHOW, SpeedLimit.KEY_MAPS, SpeedLimit.KEY_BACKUP,
                WazeAlerts.KEY_ON, WazeAlerts.KEY_MAP, WazeAlerts.KEY_CHIME, WazeAlerts.KEY_START, WazeHost.KEY_ONLY,
                QuickRide.SOUND, QuickRide.BUZZ, Messradar.ENABLE, Messradar.MAP, Messradar.NAV, Messradar.NUMBERS,
                Messradar.SHARE, Messradar.DIRECTION, Notices.KEY_NO_LEZ, Update.KEY_CHECK);
        fields("f", KEY_BADGE_X, KEY_BADGE_Y, KEY_CHIP_X, KEY_CHIP_Y, KEY_CHIP_NAV_X, KEY_CHIP_NAV_Y,
                KEY_SEARCH_X, KEY_SEARCH_Y, KEY_DRIVE_X, KEY_DRIVE_Y, SpeedLimit.KEY_X, SpeedLimit.KEY_Y);
        fields("set", KEY_COUNTRIES, KEY_MUTED);
        fields("s", Notices.CUSTOM, KEY_EMOJI + "fixed", KEY_EMOJI + "mobile");
        for (int i = 0; i < KIND_EMOJI.length; i++) fields("s", KEY_EMOJI + i);

        integers(SHOW_ALL, KEY_SHOW, KEY_CARD_KINDS, KEY_WARN_KINDS);
        integers(H_ALL, KEY_HAZARDS, KEY_CARD_HAZARDS, KEY_WARN_HAZARDS, KEY_HAZARD_NOWARN);
        integers(Notices.ALL, Notices.KEY);
        integers(WazeAlerts.ALL_KINDS, WazeAlerts.KEY_SHOWN);
        integers(1, KEY_BADGE_VERTICAL, KEY_CHIP_VERTICAL, KEY_NAV_PIN_LOOK, KEY_POCKET_WHEN, KEY_DRIVE_STYLE);
        integers(2, KEY_CARD_POS, KEY_CHIP_POS, KEY_CARD_SIZE, KEY_SYMBOLS, KEY_REPORT_CHANNEL,
                KEY_POCKET_PATTERN, KEY_DRIVE_HOW, Messradar.LEVEL);
        integers(3, KEY_DRIVE_BUTTON_AT, KEY_CARD_LOOK);
        integers(INTERVAL_MINUTES.length - 1, KEY_INTERVAL);
        integers(WARN_METRES.length - 1, KEY_WARN);
        integers(HAZARD_METRES.length - 1, KEY_CLOSURE_REACH, KEY_HAZARD_REACH);
        integers(SPEEDING_TOLERANCE.length - 1, KEY_SPEEDING);
        integers(VOLUME_PERCENT.length - 1, KEY_VOLUME);
        integers(NavPins.CAMERA_SCALES.length - 1, KEY_NAV_CAM_SIZE);
        integers(CARD_ALPHA_PERCENT.length - 1, KEY_CARD_ALPHA);
        integers(MAX_AGE_MINUTES.length - 1, KEY_MAX_AGE);
        integers(LEAD_METRES.length - 1, KEY_LEAD);
        integers(BADGE_TOP.length - 1, KEY_BADGE_POS);
        integers(STRETCH_METRES.length - 1, KEY_STRETCH);
        integers(STRETCH_COLORS.length - 1, KEY_STRETCH_COLOR);
        integers(BlitzerRoute.COLOURS.length - 1, KEY_ROUTE_COLOUR);
        integers(BlitzerRoute.WIDTHS.length - 1, KEY_ROUTE_WIDTH);
        integers(PIN_ZOOMS.length - 1, KEY_PIN_ZOOM);
        integers(SpeedLimit.TONES.length - 1, SpeedLimit.KEY_TONE);
        integers(QuickRide.METRES.length - 1, QuickRide.RANGE);
    }

    static String type(String key) {
        return TYPES.get(key);
    }

    /** Older exporters included local metadata and retired options. Never restore them on another phone. */
    static boolean legacy(String key) {
        return key.equals("blitzer_performance") || key.startsWith("blitzer_app_") || key.startsWith("blitzer_offline_")
                || key.startsWith("blitzer_view_") || key.startsWith("blitzer_fps_") || key.startsWith("blitzer_learn_")
                || key.startsWith("blitzer_stats_") || key.startsWith("blitzer_guard_") || key.startsWith("blitzer_update_")
                || key.startsWith("blitzer_last_crash") || key.startsWith("waze_their_") || key.equals("waze_alerts_from")
                || key.equals("blitzer_setup_pending") || key.equals("blitzer_setup_done") || key.equals("blitzer_migrated")
                || key.equals("blitzer_card_maps_look") || key.equals("blitzer_avoid_on_demand") || key.equals("blitzer_lines_back")
                || key.equals("blitzer_one_warning") || key.equals("blitzer_badge_range") || key.equals("blitzer_trip_button")
                || key.equals("blitzer_trip_x") || key.equals("blitzer_trip_y") || key.equals(KEY_MUTED_UNTIL)
                || key.equals(KEY_CARD) || key.equals(KEY_DRIVE) || key.equals(KEY_SECOND) || key.equals(WazeAlerts.KEY_KINDS);
    }

    /** Returns the native SharedPreferences type. Never use JSON's coercing getters on untrusted data. */
    static Object checked(String key, Object tag, Object value) throws Backup.Invalid {
        String type = type(key);
        if (type == null || !type.equals(tag)) throw new Backup.Invalid();
        switch (type) {
            case "b":
                if (value instanceof Boolean) return value;
                break;
            case "i":
                if (value instanceof Integer || value instanceof Long) {
                    long n = ((Number) value).longValue();
                    if (n >= 0 && n <= MAX.get(key)) return (int) n;
                }
                break;
            case "f":
                if (value instanceof Number) {
                    double n = ((Number) value).doubleValue();
                    if (n >= 0 && n <= 1) return (float) n;
                }
                break;
            case "s":
                if (value instanceof String && validText(key, (String) value)) return value;
                break;
            case "set":
                if (value instanceof JSONArray) {
                    JSONArray a = (JSONArray) value;
                    boolean countries = KEY_COUNTRIES.equals(key);
                    if (a.length() > (countries ? COUNTRIES.size() : 4096)) throw new Backup.Invalid();
                    Set<String> values = new HashSet<>();
                    for (int i = 0; i < a.length(); i++) {
                        Object item = a.opt(i);
                        if (!(item instanceof String)) throw new Backup.Invalid();
                        String s = (String) item;
                        if (!(countries ? COUNTRIES.contains(s) : validSpot(s)) || !values.add(s)) throw new Backup.Invalid();
                    }
                    return values;
                }
                break;
        }
        throw new Backup.Invalid();
    }

    private static boolean validSpot(String s) {
        if (!SPOT.matcher(s).matches()) return false;
        int comma = s.indexOf(',');
        return Math.abs(Double.parseDouble(s.substring(0, comma))) <= 90
                && Math.abs(Double.parseDouble(s.substring(comma + 1))) <= 180;
    }

    private static boolean validText(String key, String text) {
        boolean notices = Notices.CUSTOM.equals(key);
        if (text.length() > (notices ? 32768 : 16)) return false;
        // Preferences are persisted as XML. Reject control characters and unpaired UTF-16 surrogates.
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if ((cp < 32 && !(notices && (cp == '\t' || cp == '\r' || cp == '\n')))
                    || (cp >= 0xd800 && cp <= 0xdfff) || cp == 0xfffe || cp == 0xffff) return false;
            i += Character.charCount(cp);
        }
        if (!notices) return text.codePointCount(0, text.length()) <= 8;
        for (String line : text.split("\\r?\\n")) {
            int size = line.trim().length();
            if (size > 350 || (size > 0 && size < 8)) return false;
        }
        return true;
    }
}
