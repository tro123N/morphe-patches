package io.github.tro123n.blitzer;

import java.util.ArrayList;
import java.util.List;

/**
 * What the card works out, without Android (tested on the JVM): which of Maps' symbols stands for a camera or an
 * emoji in its texts, the metres split into number and unit, how long until something, how far ahead the preview,
 * the strip and the warning reach, when the drive is quiet enough for the card to step back, the strip of what lies
 * ahead and how its marks glide, how two routes compare, whether it is night where you drive, and the card's texts as
 * TalkBack reads them.
 */
final class CardBrain {
    private CardBrain() {}

    // ---- symbols ------------------------------------------------------------------------------------

    /** The drive mode's car in the card's texts: not 🚗, which is a jam's end there. */
    static final String CAR = "\uE000";
    /** All cameras together in the card's texts (a route's count): the camera in the text's colour, no kind's disc. */
    static final String CAMS = "\uE001";

    /** Emoji in the card's texts and the symbol drawn for each (its optional U+FE0F goes with it). */
    private static final String[] EMOJI = {
            "📷", "🚨", "🚓", "🚐", "🚦", "⏱", "👮",
            "🚗", "💥", "🚧", "⚠", "🧊", "🌫", "🔧", "⛔",
            "🔵", "●", "✓", "🔇", "⏳", "📣", "ℹ", "✕", "🚫", "📋", "🔍", "⚙", "📍", "🔕", "🔊", "🗣", "📳", "🆕",
            CAR, CAMS, "⟳"};
    private static final int[] GLYPH = {
            Icons.CAMERA_FIXED, Icons.CAMERA_MOBILE, Icons.CAMERA_MOBILE, Icons.TRAILER, Icons.RED_LIGHT, Icons.SECTION, Icons.POLICE,
            Icons.JAM, Icons.CRASH, Icons.ROADWORKS, Icons.HAZARD, Icons.ICE, Icons.FOG, Icons.BREAKDOWN, Icons.CLOSURE,
            Icons.DOT, Icons.DOT, Icons.CHECK, Icons.MUTED, Icons.HOURGLASS, Icons.REPORT, Icons.INFO, Icons.CLOSE, Icons.BLOCK,
            Icons.LIST, Icons.SEARCH, Icons.SETTINGS, Icons.PIN, Icons.BELL_OFF, Icons.VOLUME, Icons.VOICE, Icons.VIBRATE, Icons.NEW,
            Icons.CAR, Icons.CAMERA_FIXED, Icons.REFRESH};
    /** A symbol's own colour where it has one whatever the text's (Waze's blue dot); 0: the text's colour. */
    static final int WAZE_BLUE = 0xFF33CCFF;

    /** The symbol drawn for [emoji] (a whole emoji, its U+FE0F or not); -1 for one the card has no symbol for. */
    static int glyphOf(String emoji) {
        if (emoji == null) return -1;
        String e = emoji.replace("\uFE0F", "").trim();
        for (int i = 0; i < EMOJI.length; i++) if (EMOJI[i].equals(e)) return GLYPH[i];
        return -1;
    }

    /**
     * The symbol for [cam]: by its kind -- a fixed camera, a mobile one, a trailer, a red light, a section control,
     * police -- and a hazard by its own (a traffic message by what it is about).
     */
    static int glyphOf(BlitzerDe.Cam cam) {
        if (cam == null) return -1;
        if ("vwd".equals(cam.code)) return glyphOf(BlitzerDe.emojiOf(cam));
        if (cam.hazard()) {
            switch (cam.group - 100) {
                case 0: return Icons.JAM;
                case 1: return Icons.CRASH;
                case 2: case 6: return Icons.ROADWORKS;
                case 4: return Icons.ICE;
                case 5: return Icons.FOG;
                case 7: return Icons.BREAKDOWN;
                case 8: return Icons.CLOSURE;
                default: return Icons.HAZARD;
            }
        }
        switch (cam.group) {
            case BlitzerDe.G_MOBILE: return Icons.CAMERA_MOBILE;
            case BlitzerDe.G_TRAILER: return Icons.TRAILER;
            case BlitzerDe.G_RED: return Icons.RED_LIGHT;
            case BlitzerDe.G_SECTION: return Icons.SECTION;
            case BlitzerDe.G_POLICE: return Icons.POLICE;
            default: return Icons.CAMERA_FIXED;
        }
    }

    /** A symbol's kind, for its colour (Look.categoryColor): what comes and goes red, fixed amber, hazards blue ... */
    static int category(int glyph) {
        switch (glyph) {
            case Icons.CAMERA_MOBILE: case Icons.POLICE: case Icons.TRAILER: case Icons.CLOSURE: case Icons.CRASH:
                return Look.CAT_RED;
            case Icons.CAMERA_FIXED: case Icons.RED_LIGHT: case Icons.SECTION:
                return Look.CAT_AMBER;
            case Icons.ROADWORKS:
                return Look.CAT_ORANGE;
            case Icons.JAM: case Icons.HAZARD: case Icons.ICE: case Icons.FOG: case Icons.BREAKDOWN:
                return Look.CAT_BLUE;
            default:
                return Look.CAT_NONE;
        }
    }

    /**
     * The symbols in [text]: {start, end, glyph, own colour (0: the text's), kind (Look.CAT_*: its disc's colour;
     * CAT_NONE: none)} each, in order -- an emoji with its U+FE0F as one.
     */
    static List<int[]> tokens(CharSequence text) {
        List<int[]> out = new ArrayList<>();
        if (text == null) return out;
        int n = text.length();
        for (int i = 0; i < n; ) {
            int found = -1, len = 0;
            for (int k = 0; k < EMOJI.length; k++) {
                String e = EMOJI[k];
                if (e.length() > len && regionMatches(text, i, e)) {
                    found = k;
                    len = e.length();
                }
            }
            if (found < 0) {
                i++;
                continue;
            }
            int end = i + len;
            if (end < n && text.charAt(end) == '\uFE0F') end++;
            String e = EMOJI[found];
            out.add(new int[]{i, end, GLYPH[found], "🔵".equals(e) ? WAZE_BLUE : 0, CAMS.equals(e) ? Look.CAT_NONE : category(GLYPH[found])});
            i = end;
        }
        return out;
    }

    private static boolean regionMatches(CharSequence text, int at, String s) {
        if (at + s.length() > text.length()) return false;
        for (int i = 0; i < s.length(); i++) if (text.charAt(at + i) != s.charAt(i)) return false;
        return true;
    }

    // ---- numbers ---------------------------------------------------------------------------------

    /** "450 m" as {"450", "m"}, "4,2 km" as {"4,2", "km"}: the number big, the unit small beside it. */
    static String[] distanceParts(String distance) {
        String d = distance == null ? "" : distance.trim();
        int space = d.lastIndexOf(' ');
        if (space <= 0) return new String[]{d, ""};
        return new String[]{d.substring(0, space), d.substring(space + 1)};
    }

    /**
     * How long until something [metres] ahead: at your speed while you drive ([kmh] from 15 on), else at the way's
     * usual speeds (BlitzerDe.etaMs). "< 1 Min.", "4 Min.", "1 Std. 5 Min."
     */
    static String eta(double metres, float kmh) {
        long ms = kmh >= 15 ? Math.round(Math.max(0, metres) / (kmh / 3.6) * 1000) : BlitzerDe.etaMs(metres);
        long minutes = Math.round(ms / 60_000.0);
        if (ms < 45_000) return BlitzerDe.t("< 1 Min.", "< 1 min");
        if (minutes < 60) return BlitzerDe.f("%s Min.", "%s min", Math.max(1, minutes));
        long h = minutes / 60, m = minutes % 60;
        return m == 0 ? BlitzerDe.f("%s Std.", "%s h", h) : BlitzerDe.f("%s Std. %s Min.", "%s h %s min", h, m);
    }

    /**
     * The seconds until the next try, small beside the card's dot: "36 s" up to 99 seconds, then whole minutes
     * rounded up ("4 min"); "" for none left.
     */
    static String waitShort(long ms) {
        if (ms <= 0) return "";
        long s = (ms + 999) / 1000;
        if (s < 100) return s + " s";
        return BlitzerDe.f("%s min", "%s min", (s + 59) / 60);
    }

    /**
     * A route's line in the card, from its summary (BlitzerDe.routeSummary: cameras, closures, roadworks, other
     * hazards, the jams' delay in seconds, the fixed cameras among them): the cameras by kind as on the map --
     * [fixed]/[mobile] symbols, or all of them as one ([byKind]: the map's symbols are per kind) --, the hazards there
     * are, the delay. Parts apart by [sep].
     */
    static String routeCounts(int[] n, boolean byKind, String fixed, String mobile, String sep) {
        StringBuilder s = new StringBuilder();
        if (byKind) {
            s.append(CAMS).append(' ').append(n[0]);
        } else {
            int f = n.length > 5 ? Math.max(0, Math.min(n[0], n[5])) : 0;
            s.append(fixed).append(' ').append(f).append(sep).append(mobile).append(' ').append(n[0] - f);
        }
        if (n[1] > 0) s.append(sep).append("⛔ ").append(n[1]);
        if (n[2] > 0) s.append(sep).append("🚧 ").append(n[2]);
        if (n[3] > 0) s.append(sep).append("⚠️ ").append(n[3]);
        if (n[4] >= 60) s.append(sep).append("+").append(Math.round(n[4] / 60.0)).append(BlitzerDe.t(" Min.", " min"));
        return s.toString();
    }

    /** Whether a route's summary has anything on it at all: cameras or hazards. */
    static boolean anything(int[] n) {
        return n[0] + n[1] + n[2] + n[3] > 0;
    }

    // ---- when what comes: the distances --------------------------------------------------------------

    /**
     * By themselves the distances go by the time it takes to get there: the preview and the strip about a minute
     * ahead, the warning about 25 seconds -- less far in town than on the motorway.
     */
    static final double LEAD_S = 60, WARN_S = 25;
    /** The automatic preview's lengths (metres): a round number at the strip's end, and few changes on the way. */
    static final int[] LEAD_STEPS = {1000, 1500, 2000, 2500, 3000};

    /** How far ahead the preview and the strip reach by themselves at [mps] (m/s): a minute's drive, 1 to 3 km. */
    static int autoLead(double mps) {
        double want = Double.isNaN(mps) ? 0 : Math.max(0, mps) * LEAD_S;
        for (int s : LEAD_STEPS) if (s >= want - 1e-6) return s;
        return LEAD_STEPS[LEAD_STEPS.length - 1];
    }

    /** How long a sheet settles after a release at [vy] px/s: 300 ms for a slow pull, down to 140 ms for a hard flick. */
    static long settleMs(float vy) {
        return Math.max(140, Math.min(300, Math.round(300 - Math.abs(vy) / 20f)));
    }

    /** [base] ms at town speed ([mps]), down to 60 % of it from 110 km/h on: calm in town, brisk at speed. */
    static long easeFor(long base, double mps) {
        double kmh = Double.isNaN(mps) ? 0 : mps * 3.6;
        double pace = Math.max(0, Math.min(1, (kmh - 50) / 60));
        return Math.round(base * (1 - 0.4 * pace));
    }

    /**
     * The small card's ring for the next camera [metres] ahead, the card reaching [lead]: empty from twice the reach
     * on, full at the reach (the card grows there); -1 for no reach.
     */
    static float ringOf(double metres, int lead) {
        if (lead <= 0 || Double.isNaN(metres)) return -1f;
        if (metres >= 2.0 * lead) return 0f;
        return (float) Math.max(0, Math.min(1, (2.0 * lead - metres) / lead));
    }

    /** How far ahead the warning comes by itself at [mps]: 25 seconds' drive, 300 m to 1.2 km, to 10 m. */
    static int autoWarn(double mps) {
        double m = Math.max(300, Math.min(1200, (Double.isNaN(mps) ? 0 : Math.max(0, mps)) * WARN_S));
        return (int) (Math.round(m / 10) * 10);
    }

    /**
     * The speed the automatic distances go by (m/s): the speed [now] when it is faster than [was], else falling from
     * [was] by at most 1 km/h a second (over [seconds]) -- braking for a camera, a light or a jam pulls no warning in
     * and no preview back; a while slower, and they follow.
     */
    static double cruise(double was, double now, double seconds) {
        double v = Double.isNaN(now) || now < 0 ? 0 : now;
        if (Double.isNaN(was) || v >= was) return v;
        double s = Double.isNaN(seconds) ? 0 : Math.max(0, seconds);
        return Math.max(v, was - s / 3.6);
    }

    // ---- the quiet drive --------------------------------------------------------------------------

    /**
     * Whether the card steps back while navigating: nothing on the route within the preview's reach ([lead] metres;
     * [next]: the nearest thing, below 0 nothing at all). It comes out as something comes within [lead] -- at the
     * moment the preview opens, so it grows once -- and steps back only once nothing is nearer than half as far again
     * (at least 500 m more), so it does not flicker at the border.
     */
    static boolean quiet(boolean wasQuiet, double next, double lead) {
        if (next < 0) return true;
        double back = Math.max(500, lead), away = back + Math.max(500, back / 2);
        return wasQuiet ? next > back : next > away;
    }

    /** "Frei für 12 km": how far the way is clear, in whole kilometres (rounded down). */
    static String clearFor(double next) {
        long km = (long) Math.floor(Math.max(0, next) / 1000);
        return km > 0 ? BlitzerDe.f("Keine Meldung auf %s km", "No reports for %s km", km)
                : BlitzerDe.t("Keine Meldung in der Nähe", "No nearby reports");
    }

    // ---- the strip of what lies ahead ----------------------------------------------------------------

    /** "1 km", "1,5 km", "800 m": the strip's end, [metres] from you. */
    static String spanLabel(int metres) {
        if (metres < 1000) return Math.max(100, Math.round(metres / 100.0) * 100) + " m";
        long tenths = Math.round(metres / 100.0);
        if (tenths % 10 == 0) return tenths / 10 + " km";
        return tenths / 10 + (BlitzerDe.GERMAN || Fr.ON ? "," : ".") + tenths % 10 + " km";
    }

    /**
     * The strip's length now: [held] (metres; 0: none yet) while something is on it ([onIt]) -- its marks move
     * towards you, not the strip's scale under them -- or longer, should the [lead] have grown; once it is empty, the
     * lead's own.
     */
    static int span(int held, int lead, boolean onIt) {
        if (held <= 0 || !onIt) return Math.max(1, lead);
        return Math.max(held, lead);
    }

    /**
     * Whether the strip shows, the nearest thing on it [nearest] metres ahead (below 0: nothing) on a strip [span]
     * long: from the moment it comes onto the strip, and until it is a tenth past its end (no blinking at the border).
     */
    static boolean bandShows(boolean was, double nearest, int span) {
        if (nearest < 0 || span <= 0) return false;
        return was ? nearest <= span * 1.1 + 50 : nearest <= span;
    }

    /**
     * Where a mark of the strip is now: [metres] ahead at the last update, [secs] ago, at [mps] -- driven on since,
     * for 6 s at most (a late update does not run it past) -- never behind you.
     */
    static double glide(double metres, double secs, double mps) {
        double s = Double.isNaN(secs) ? 0 : Math.max(0, Math.min(secs, 6));
        double v = Double.isNaN(mps) ? 0 : Math.max(0, mps);
        return Math.max(0, metres - v * s);
    }

    /**
     * What is left after [ms] of a step of [offset] metres between where a mark was drawn and where an update put it:
     * gone within [total] ms, fast at first -- the mark slides over instead of jumping.
     */
    static double settle(double offset, long ms, long total) {
        if (total <= 0 || ms >= total) return 0;
        double f = 1 - Math.max(0, ms) / (double) total;
        return offset * f * f;
    }

    /**
     * Symbols at [xs] (ascending) closer together than [gap] drawn as one: {first index, how many} each, drawn at the
     * first one's place -- so no two drawn are closer than [gap].
     */
    static int[][] groups(float[] xs, float gap) {
        List<int[]> out = new ArrayList<>();
        int start = 0;
        for (int i = 1; i <= xs.length; i++) {
            if (i == xs.length || xs[i] - xs[start] >= gap) {
                out.add(new int[]{start, i - start});
                start = i;
            }
        }
        return out.toArray(new int[0][]);
    }

    // ---- routes compared --------------------------------------------------------------------------

    /**
     * Route [mine] against the first one, [base] (BlitzerDe.routeSummary: cameras, closures, roadworks, other hazards,
     * the jams' delay in seconds): "2 Blitzer weniger", "1 Sperrung mehr · 1 Blitzer weniger", "gleich viele Blitzer",
     * "+6 Min. Stau".
     */
    static String compare(int[] mine, int[] base) {
        List<String> parts = new ArrayList<>();
        int closures = mine[1] - base[1], cameras = mine[0] - base[0];
        if (closures != 0) {
            int n = Math.abs(closures);
            parts.add(closures < 0
                    ? (n == 1 ? BlitzerDe.t("1 Sperrung weniger", "1 closure fewer") : BlitzerDe.f("%s Sperrungen weniger", "%s closures fewer", n))
                    : (n == 1 ? BlitzerDe.t("1 Sperrung mehr", "1 closure more") : BlitzerDe.f("%s Sperrungen mehr", "%s closures more", n)));
        }
        if (cameras != 0) {
            int n = Math.abs(cameras);
            parts.add(cameras < 0
                    ? (n == 1 ? BlitzerDe.t("1 Blitzer weniger", "1 camera fewer") : BlitzerDe.f("%s Blitzer weniger", "%s cameras fewer", n))
                    : (n == 1 ? BlitzerDe.t("1 Blitzer mehr", "1 camera more") : BlitzerDe.f("%s Blitzer mehr", "%s cameras more", n)));
        } else if (closures == 0) {
            parts.add(BlitzerDe.t("gleich viele Blitzer", "as many cameras"));
        }
        long delay = Math.round((mine[4] - base[4]) / 60.0);
        if (Math.abs(delay) >= 2) {
            parts.add(delay > 0 ? BlitzerDe.f("+%s Min. Stau", "+%s min jam", delay) : BlitzerDe.f("%s Min. weniger Stau", "%s min less jam", -delay));
        }
        return String.join(" · ", parts);
    }

    // ---- night where you drive ---------------------------------------------------------------------

    /** Whether the sun is set at [lat], [lng] at [utcMillis] (its centre 0.833° under the horizon, as almanacs reckon). */
    static boolean night(double lat, double lng, long utcMillis) {
        return sunAltitude(lat, lng, utcMillis) < -0.833;
    }

    /** The sun's height over the horizon in degrees (the US Naval Observatory's short formula, a few tenths exact). */
    static double sunAltitude(double lat, double lng, long utcMillis) {
        double d = utcMillis / 86_400_000.0 + 2440587.5 - 2451545.0;   // days since J2000.0
        double g = Math.toRadians(357.529 + 0.98560028 * d);           // mean anomaly
        double q = 280.459 + 0.98564736 * d;                           // mean longitude
        double l = Math.toRadians(q + 1.915 * Math.sin(g) + 0.020 * Math.sin(2 * g));
        double e = Math.toRadians(23.439 - 0.00000036 * d);
        double ra = Math.atan2(Math.cos(e) * Math.sin(l), Math.cos(l));
        double dec = Math.asin(Math.sin(e) * Math.sin(l));
        double gmst = 18.697374558 + 24.06570982441908 * d;              // hours
        double hourAngle = Math.toRadians(gmst * 15 + lng) - ra;
        double phi = Math.toRadians(lat);
        return Math.toDegrees(Math.asin(Math.sin(phi) * Math.sin(dec) + Math.cos(phi) * Math.cos(dec) * Math.cos(hourAngle)));
    }

    // ---- read aloud -------------------------------------------------------------------------------

    /** The card's text as TalkBack reads it: its symbols as words, its dots as pauses. */
    static String spoken(CharSequence text) {
        if (text == null) return "";
        StringBuilder s = new StringBuilder();
        List<int[]> tokens = tokens(text);
        int at = 0;
        for (int[] t : tokens) {
            s.append(text, at, t[0]);
            String word = CAMS.contentEquals(text.subSequence(t[0], t[1])) ? BlitzerDe.t("Blitzer", "cameras") : word(t[2]);
            if (!word.isEmpty()) s.append(word).append(' ');
            at = t[1];
        }
        s.append(text, at, text.length());
        return s.toString().replace(" · ", ", ").replace("\u2003", ", ").replace('\n', ',').replaceAll(" {2,}", " ").trim();
    }

    private static String word(int glyph) {
        switch (glyph) {
            case Icons.CAMERA_FIXED: return BlitzerDe.t("feste Blitzer", "fixed cameras");
            case Icons.CAMERA_MOBILE: return BlitzerDe.t("mobile Blitzer", "mobile cameras");
            case Icons.TRAILER: return BlitzerDe.t("Blitzer-Anhänger", "camera trailers");
            case Icons.RED_LIGHT: return BlitzerDe.t("Rotlicht-Blitzer", "red light cameras");
            case Icons.SECTION: return BlitzerDe.t("Abschnittskontrolle", "section control");
            case Icons.POLICE: return BlitzerDe.t("Polizeikontrollen", "police checks");
            case Icons.JAM: return BlitzerDe.t("Stau", "jam");
            case Icons.CRASH: return BlitzerDe.t("Unfall", "accident");
            case Icons.ROADWORKS: return BlitzerDe.t("Baustellen", "roadworks");
            case Icons.HAZARD: return BlitzerDe.t("Gefahren", "hazards");
            case Icons.ICE: return BlitzerDe.t("Glätte", "slippery road");
            case Icons.FOG: return BlitzerDe.t("Sichtbehinderung", "poor visibility");
            case Icons.BREAKDOWN: return BlitzerDe.t("Pannenfahrzeug", "broken-down vehicle");
            case Icons.CLOSURE: return BlitzerDe.t("Sperrungen", "closures");
            case Icons.MUTED: return BlitzerDe.t("stumm", "muted");
            case Icons.CAR: return BlitzerDe.t("Fahrmodus", "drive mode");
            default: return "";
        }
    }

    // ---- sizes -------------------------------------------------------------------------------------

    /** The card's texts grow with Android's font size, up to 1.3 times: larger still, they would cover the map. */
    static float fontScale(float system) {
        if (Float.isNaN(system) || system <= 0) return 1f;
        return Math.max(0.85f, Math.min(1.3f, system));
    }

    /**
     * The card's width in pixels for a window [w] x [h]: 240 dp (times [scale], the size chosen), at most three quarters
     * of an upright window and 40 % of one lying on its side (the map needs the room), at least 196 dp where it fits.
     */
    static int cardWidth(int w, int h, float density, float scale) {
        int want = Math.round(240 * density * scale);
        float share = w > h ? 0.40f : 0.74f;
        want = Math.min(want, Math.round(w * share));
        int least = Math.min(Math.round(196 * density), w - Math.round(16 * density));
        return Math.max(Math.max(1, least), want);
    }

    /** Only the notice currently on the card can make it small. A preview must never shrink another warning. */
    static boolean worksBadge(boolean navigating, int glyph, boolean actions, boolean reporting) {
        return navigating && glyph == Icons.ROADWORKS && !actions && !reporting;
    }

    /** Keep the route down the middle clear, including at the largest card setting. */
    static int worksWidth(int screen, float density, float scale) {
        int want = Math.round(density * Math.max(112f, Math.min(132f, 124f * scale)));
        return screen > 0 ? Math.min(want, Math.round(screen * 0.38f)) : want;
    }

    /** A badge must fit in full above the sheet, with room to read the metres even in a small window. */
    static int worksTop(int home, int width, int height, int bar, int sheet, int screenHeight, float density, List<int[]> spans) {
        if (width < Math.round(100 * density)) return NOWHERE;
        int gap = Math.round(8 * density);
        int start = Math.max(bar, Math.round(24 * density)) + gap;
        int end = (sheet > 0 ? sheet : screenHeight - Math.round(96 * density)) - gap;
        return clearTop(home, height, start, end, spans, gap);
    }

    /** A small window (split screen, a pop-up): narrower than 360 dp or lower than 400 dp. */
    static boolean compact(int w, int h, float density) {
        return w < 360 * density || h < 400 * density;
    }

    /**
     * A spring's way from 0 to 1 at [t] (0 to 1): past 1 a little, then back -- as Android's OvershootInterpolator, the
     * more the higher [tension] (0: none). Out of range [t] is held to it.
     */
    static float springOut(float t, float tension) {
        float x = (Float.isNaN(t) ? 1f : Math.max(0f, Math.min(1f, t))) - 1f;
        float k = Math.max(0f, tension);
        return x * x * ((k + 1f) * x + k) + 1f;
    }

    /** [text] with every number as "#" ("Frei für 12,5 km" -> "Frei für # km"): what a message says, its numbers aside. */
    static String skeleton(CharSequence text) {
        if (text == null) return "";
        return NUMBER.matcher(text).replaceAll("#");
    }

    private static final java.util.regex.Pattern NUMBER = java.util.regex.Pattern.compile("\\d+(?:[.,]\\d+)*");

    /**
     * Without fixes, where the metres [from] coast down to at [mps] (your last speed): only driving on (from about
     * 30 km/h -- crawling, a stop is near) and not far (6 s or 120 m: standing in a tunnel's jam must not count it down
     * by hundreds of metres), never below 15 m. NaN: no coasting.
     */
    static double coastTo(double from, float mps) {
        if (Double.isNaN(from) || Float.isNaN(mps) || mps < 8f || from < 20) return Double.NaN;
        return Math.max(15, from - Math.min(120, mps * 6.0));
    }

    /** How much of a wait [total] ms long is over after [gone] ms: 0 to 1 (never more, never less). */
    static float waitOver(long gone, long total) {
        if (total <= 0) return 1f;
        return (float) Math.max(0.0, Math.min(1.0, gone / (double) total));
    }

    // ---- the designs' movements ------------------------------------------------------------------

    /**
     * CSS's "ease" (cubic-bezier .25, .1, .25, 1) at [x] (0 to 1): how the designs' movements run between their
     * keyframes -- quick off the mark, gently in.
     */
    static float ease(float x) {
        return bezier(x, 0.25f, 0.1f, 0.25f, 1f);
    }

    /**
     * The cubic bezier from (0, 0) to (1, 1) through ([x1], [y1]) and ([x2], [y2]) -- as CSS's cubic-bezier() -- at
     * [x] (0 to 1): its y there (above 1 or below 0 where the curve overshoots).
     */
    static float bezier(float x, float x1, float y1, float x2, float y2) {
        if (!(x > 0f)) return 0f;   // NaN too
        if (x >= 1f) return 1f;
        float t = x;
        for (int i = 0; i < 8; i++) {
            float d = slope(t, x1, x2), e = coord(t, x1, x2) - x;
            if (Math.abs(e) < 1e-5f) break;
            if (Math.abs(d) < 1e-6f) break;
            t -= e / d;
        }
        if (!(t >= 0f && t <= 1f) || Math.abs(coord(t, x1, x2) - x) > 1e-3f) {
            // Newton's steps strayed: halving instead (x along the curve only grows: one t for each x).
            float lo = 0f, hi = 1f;
            t = x;
            for (int i = 0; i < 40; i++) {
                if (coord(t, x1, x2) < x) lo = t;
                else hi = t;
                t = (lo + hi) / 2f;
            }
        }
        return coord(t, y1, y2);
    }

    private static float coord(float t, float p1, float p2) {
        float u = 1f - t;
        return 3f * u * u * t * p1 + 3f * u * t * t * p2 + t * t * t;
    }

    private static float slope(float t, float p1, float p2) {
        float u = 1f - t;
        return 3f * u * u * p1 + 6f * u * t * (p2 - p1) + 3f * t * t * (1f - p2);
    }

    /**
     * The camera symbol stepping out of the card, as the "Heraustreten" design has it: at [t] (0 to 1 of the whole
     * movement) its size -- from [from] up to [peak] in the first [rise] of the time, then back to [rest]; each part
     * eased as the design's keyframes (a little spring you see: 1 to 1.24 to 1.16 there).
     */
    static float stepScale(float t, float rise, float from, float peak, float rest) {
        if (!(t > 0f)) return from;
        if (t >= 1f) return rest;
        float r = Math.max(0.05f, Math.min(0.95f, rise));
        if (t < r) return from + (peak - from) * bezier(t / r, 0.19f, 0.08f, 0.29f, 1f);
        return peak + (rest - peak) * CardDynamics.smooth((t - r) / (1f - r));
    }

    /**
     * Let go, springing back (the "Federnd" design): at [t] (0 to 1) the size on the way from [from] to [to] -- past
     * it by [over] of the way, back short of it by [under], then still: 0.86 to 1.07 to 0.98 to 1 there.
     */
    static float springBack(float t, float from, float to, float over, float under) {
        if (!(t > 0f)) return from;
        if (t >= 1f) return to;
        float way = to - from, hi = to + way * over, lo = to - way * under;
        // The design's beats: 14, 10 and 8 parts of its 2.6 s.
        if (t < 0.4375f) return from + (hi - from) * bezier(t / 0.4375f, 0.21f, 0.55f, 0.38f, 1f);
        if (t < 0.75f) return hi + (lo - hi) * CardDynamics.smooth((t - 0.4375f) / 0.3125f);
        return lo + (to - lo) * CardDynamics.smooth((t - 0.75f) / 0.25f);
    }

    /**
     * The button growing into the card ([grow]) or the card shrinking back into it, as the "Fließend" design has it, at
     * [u] (0 to 1 of the time), starting from where it is ([k0] its shape, [bare0] its symbol, [a0] its contents'
     * alpha, [s0] their slide -- a turn half way goes on from there): {shape (0 the button, 1 the card), symbol (0 on
     * its disc, 1 bare as the button shows it), contents' alpha, their slide (0 in place, 1 the whole way to the
     * right)}. Growing, the shape leads and the contents follow late, sliding in; shrinking, the contents go first,
     * sliding away, and the shape closes round the symbol after them.
     */
    static float[] morphAt(boolean grow, float u, float k0, float bare0, float a0, float s0) {
        float[] frame = new float[4];
        morphFrame(frame, grow, false, u, k0, bare0, a0, s0);
        return frame;
    }

    static void morphFrame(float[] frame, boolean grow, boolean urgent, float u, float k0, float bare0, float a0, float s0) {
        float t = Float.isNaN(u) ? 1f : Math.max(0f, Math.min(1f, u));
        if (grow) {
            float in = CardDynamics.reveal(t, urgent);
            frame[0] = k0 + (1f - k0) * bezier(span(t, 0f, 0.8f), 0.2f, 0f, 0f, 1f);
            frame[1] = bare0 * (1f - ease(span(t, 0.15f, 0.75f)));
            frame[2] = a0 + (1f - a0) * in;
            frame[3] = s0 * (1f - in);
        } else {
            float out = ease(span(t, 0f, 0.3f));
            frame[0] = k0 * (1f - bezier(span(t, 0.12f, 1f), 0.2f, 0f, 0f, 1f));
            frame[1] = bare0 + (1f - bare0) * ease(span(t, 0.2f, 0.75f));
            frame[2] = a0 * (1f - out);
            frame[3] = s0 + (1f - s0) * out;
        }
    }

    /** [a] to [b] by [t]. */
    static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** [x] between [lo] and [hi] as 0 to 1 (outside: 0 or 1; NaN: 0) -- a part of a longer movement. */
    static float span(float x, float lo, float hi) {
        if (!(x > lo)) return 0f;
        if (x >= hi || hi <= lo) return 1f;
        return (x - lo) / (hi - lo);
    }

    /** No place found (clearTop). */
    static final int NOWHERE = Integer.MIN_VALUE;

    /**
     * Where the card's top goes so that all of it -- [h] high, wanting its top at [home] -- stays clear by [gap] of what
     * stands in its stretch of the screen ([spans]: {top, bottom} of each, in any order) and inside [minTop]..[maxBottom]:
     * in the free stretch nearest its own place, as near to it as that allows; of two as near, the upper one (the card
     * grows upwards rather than down over Maps' buttons). NOWHERE: no free stretch is high enough.
     */
    static int clearTop(int home, int h, int minTop, int maxBottom, List<int[]> spans, int gap) {
        if (h <= 0 || maxBottom - minTop < h) return NOWHERE;
        List<int[]> s = new ArrayList<>();
        if (spans != null) {
            for (int[] r : spans) {
                if (r == null || r.length < 2 || r[1] <= r[0]) continue;
                s.add(new int[]{r[0] - gap, r[1] + gap});
            }
        }
        java.util.Collections.sort(s, (x, y) -> Integer.compare(x[0], y[0]));
        int best = NOWHERE;
        long bestD = Long.MAX_VALUE;
        int from = minTop;
        for (int i = 0; i <= s.size(); i++) {
            int to = i < s.size() ? Math.min(maxBottom, s.get(i)[0]) : maxBottom;
            if (to - from >= h) {
                int t = Math.max(from, Math.min(to - h, home));
                long d = Math.abs((long) t - home);
                if (d < bestD || (d == bestD && t < best)) {
                    bestD = d;
                    best = t;
                }
            }
            if (i < s.size()) from = Math.max(from, s.get(i)[1]);
            if (from >= maxBottom) break;
        }
        return best;
    }
}
