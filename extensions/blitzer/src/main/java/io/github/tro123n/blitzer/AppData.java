package io.github.tro123n.blitzer;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Blitzer.de's own data, as its app downloads it: the fixed cameras' SQLite database and, every five minutes,
 * the mobile cameras and hazards around a place. The app's key is in its properties file; the answers are the
 * same SQLite files the app itself stores (data-ssl.atudo.net).
 *
 * The app's own map (its WebView) draws hazards, closures and traffic messages from the website's map API,
 * not from the SQLite databases; extras() asks that same API with the app's user agent and cookie, so the app
 * source has their details too. The source choice "Website" still uses BlitzerDe's own web answer.
 */
final class AppData {
    private AppData() {}

    static final String STATIC_URL = "https://data-ssl.atudo.net/output/static.php?v=4";
    static final String MOBILE_URL = "https://data-ssl.atudo.net/output/mobile.php?v=4";
    /** The key in the app's res/raw/blitzerde.properties (de.blitzer 3.9.7); the bracket is sent encoded. */
    static final String APP_KEY = "AP5qnd%5D894FJ";
    static final String APP_VERSION = "3.9.7";
    private static final String AGENT = "Blitzer.de/" + APP_VERSION + " (Android)";
    private static final String PREF_SESSION = "blitzer_app_session", PREF_STATIC_AT = "blitzer_app_static_at",
            PREF_STATIC_ETAG = "blitzer_app_static_etag", PREF_STATIC_MOD = "blitzer_app_static_mod";
    /** The grid the app's mobile answers are kept by (the request goes to the middle of the box asked for). */
    static final double CELL = 0.2;
    static final long MOBILE_TTL = 5 * 60_000L;
    /** The app drops a mobile database older than this (MAXIMUM_AGE_OF_MOBILE_DB). */
    static final long MOBILE_MAX_AGE = 12L * 3600_000L;
    static final long STATIC_TTL = 7L * 24 * 3600_000L;
    private static final long STATIC_RETRY = 10 * 60_000L;
    private static final int HTTP_BUDGET = 60;
    private static final long HTTP_WINDOW = 5 * 60_000L;
    private static final long MAX_STATIC = 64L << 20, MAX_MOBILE = 8L << 20;

    private static final Object STATIC_LOCK = new Object();
    private static volatile SQLiteDatabase staticDb;
    private static volatile long staticAt, staticRetryAt;
    private static volatile String staticError;
    private static final AtomicBoolean STATIC_BUSY = new AtomicBoolean();

    private static final class Snap {
        final long at;
        final List<BlitzerDe.Cam> cams;
        /** The box the answer itself covers (empty: none). */
        final double s, w, n, e;

        Snap(long at, List<BlitzerDe.Cam> cams) {
            this.at = at;
            this.cams = cams;
            double a = Double.MAX_VALUE, b = Double.MAX_VALUE, c = -Double.MAX_VALUE, d = -Double.MAX_VALUE;
            for (BlitzerDe.Cam cam : cams) {
                a = Math.min(a, cam.lat);
                b = Math.min(b, cam.lng);
                c = Math.max(c, cam.lat);
                d = Math.max(d, cam.lng);
            }
            s = a;
            w = b;
            n = c;
            e = d;
        }

        boolean covers(double s0, double w0, double n0, double e0) {
            return s <= s0 && n >= n0 && w <= w0 && e >= e0;
        }
    }

    private static final Map<Long, Snap> SNAPS = new ConcurrentHashMap<>();
    private static volatile String mobileError;
    /** Map answers already fetched for a box: the app's map API, so not on every job. */
    private static final Map<String, Long> EXTRA_AT = new ConcurrentHashMap<>();

    private static final ArrayDeque<Long> SENT = new ArrayDeque<>();
    private static long lastHttp;

    // ---- one job answered from the app's databases -------------------------------------------------

    static void answer(BlitzerDe.Work wk, Set<Long> touched) throws Exception {
        Context c = App.context();
        if (c == null) throw new IOException("no context");
        BlitzerDe.Job j = wk.job;
        double s = wk.s, w = wk.w, n = wk.n, e = wk.e;
        List<BlitzerDe.Cam> got = new ArrayList<>();
        boolean full = true, fixed = false;
        if (j.family == BlitzerDe.F_FIXED) {
            if (!ensureStatic(c, true)) throw new IOException(staticError != null ? staticError : "fixed database not available");
            List<BlitzerDe.Cam> fixedCams = staticCams(s, w, n, e);
            if (fixedCams == null) throw new IOException(staticError != null ? staticError : "fixed database not readable");
            got.addAll(fixedCams);
        } else {
            fixed = j.family == BlitzerDe.F_ALL && openStatic(c);
            if (fixed) {
                List<BlitzerDe.Cam> fixedCams = staticCams(s, w, n, e);
                if (fixedCams == null) fixed = false;   // keep what was there; the query is tried again later
                else got.addAll(fixedCams);
            } else if (j.family == BlitzerDe.F_ALL) prefetch(c);
            // Whole squares far from you get the fixed cameras only: the app itself has mobile data around your place,
            // not along a route hundreds of kilometres ahead. Live jobs (block -1) always ask for it.
            boolean mobile = true;
            if (j.block >= 0) {
                double[] g = BlitzerDe.gpsPosition();
                if (g != null) mobile = BlitzerDe.metres(g[0], g[1], (s + n) / 2, (w + e) / 2) <= 60_000;
            }
            if (mobile) {
                full = ensureMobileForBox(c, s, w, n, e);
                got.addAll(mobileCams(s, w, n, e));
            } else {
                full = false;   // keep what mobile data was there; it is refreshed when the square comes near
            }
            if (got.isEmpty() && !full) {
                throw new IOException(staticError != null ? staticError : mobileError != null ? mobileError : "no app data");
            }
        }
        BlitzerDe.store(j, Collections.singletonList(new double[]{s, w, n, e}), Collections.<double[]>emptyList(), got, touched,
                !full || (j.family == BlitzerDe.F_ALL && !fixed));
    }

    /**
     * Hazards, closures (with their polyline) and traffic messages from the app's map. The app's WebView loads
     * www.blitzer.de/karte; its map API is what draws those, so the same request, with the app's user agent
     * and the vl_einsatz=app cookie, gives the app source the same details (delay, length, report times,
     * "Pannenfahrzeug") as the website.
     */
    static void extras(BlitzerDe.Work wk, Set<Long> touched) throws Exception {
        if (App.context() == null) return;
        double s = wk.s, w = wk.w, n = wk.n, e = wk.e;
        String box = num(s) + "," + num(w) + "," + num(n) + "," + num(e);
        long now = System.currentTimeMillis();
        Long at = EXTRA_AT.get(box);
        if (at != null && now - at < MOBILE_TTL) return;
        HttpURLConnection http = null;
        try {
            beforeHttp();
            http = (HttpURLConnection) new URL(BlitzerDe.API + "?type=" + hazardTypes() + "&z=18&box=" + box).openConnection();
            http.setConnectTimeout(8000);
            http.setReadTimeout(15000);
            http.setRequestMethod("GET");
            http.setRequestProperty("User-Agent", AGENT);
            http.setRequestProperty("Accept", "application/json, text/plain, */*");
            http.setRequestProperty("Accept-Encoding", "identity");
            http.setRequestProperty("Referer", "https://www.blitzer.de/karte/");
            http.setRequestProperty("Cookie", "vl_einsatz=app");
            int code = http.getResponseCode();
            if (code == 429) {
                long seconds = 120;
                try {
                    String after = http.getHeaderField("Retry-After");
                    if (after != null) seconds = Long.parseLong(after.trim());
                } catch (Exception ignored) {
                }
                throw new BlitzerDe.Wait(Math.max(60, Math.min(3600, seconds)) * 1000L, false);
            }
            if (code != 200) throw new IOException("HTTP " + code);
            String body = text(http.getInputStream()).trim();
            if (!body.startsWith("{")) throw new IOException("not JSON");
            JSONArray pois = new JSONObject(body).optJSONArray("pois");
            if (pois != null) {
                List<BlitzerDe.Cam> got = new ArrayList<>();
                BlitzerDe.parse(pois, BlitzerDe.F_ALL, got);
                got.removeIf(cam -> !isHazard(cam.code));
                if (!got.isEmpty()) BlitzerDe.replaceHazards(new double[]{s, w, n, e}, got, touched);
            }
            if (EXTRA_AT.size() > 5_000) EXTRA_AT.clear();
            EXTRA_AT.put(box, now);
        } catch (BlitzerDe.Wait wait) {
            throw wait;
        } catch (Exception x) {
            BlitzerDe.log("app extras: " + shortText(x));
        } finally {
            if (http != null) http.disconnect();
        }
    }

    private static String hazardTypes() {
        StringBuilder b = new StringBuilder();
        for (String code : BlitzerDe.HAZARD_CODES) {
            if (b.length() > 0) b.append(',');
            b.append(code);
        }
        return b.toString();
    }

    private static boolean isHazard(String code) {
        for (String known : BlitzerDe.HAZARD_CODES) if (known.equals(code)) return true;
        return false;
    }

    // ---- the fixed cameras' database ---------------------------------------------------------------

    private static File staticFile(Context c) {
        return new File(c.getFilesDir(), "blitzer_app_static.sqlite");
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(App.PREFS, Context.MODE_PRIVATE);
    }

    private static boolean staticFresh(Context c) {
        File f = staticFile(c);
        if (!f.isFile() || f.length() < 1024 || !isSqlite(f)) return false;
        long at = prefs(c).getLong(PREF_STATIC_AT, f.lastModified());
        return System.currentTimeMillis() - at < STATIC_TTL;
    }

    private static boolean openStatic(Context c) {
        if (staticDb != null) return true;
        synchronized (STATIC_LOCK) {
            if (staticDb != null) return true;
            File f = staticFile(c);
            if (!f.isFile() || f.length() < 1024) return false;
            try {
                staticDb = SQLiteDatabase.openDatabase(f.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
                staticAt = prefs(c).getLong(PREF_STATIC_AT, f.lastModified());
                staticError = null;
                return true;
            } catch (Throwable t) {
                staticError = shortText(t);
                BlitzerDe.log("app: fixed database: " + staticError);
                return false;
            }
        }
    }

    /** Starts the fixed database's download in the background (on start, and when a job finds it missing). */
    static void prefetch(Context c) {
        if (c == null || !BlitzerDe.APP || !BlitzerDe.ON) return;
        if (staticFresh(c)) return;
        long now = System.currentTimeMillis();
        if (now < staticRetryAt) return;
        if (!STATIC_BUSY.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            try {
                downloadStatic(c);
                BlitzerDe.log("app: fixed database updated");
                BlitzerDe.MAIN.post(BlitzerDe::refreshNow);
            } catch (Throwable e) {
                staticError = shortText(e);
                staticRetryAt = System.currentTimeMillis() + STATIC_RETRY;
                BlitzerDe.log("app: fixed database: " + staticError);
            } finally {
                STATIC_BUSY.set(false);
            }
        }, "blitzer-app-fixed");
        t.setDaemon(true);
        t.start();
    }

    private static boolean ensureStatic(Context c, boolean wait) throws Exception {
        if (openStatic(c)) {
            if (staticFresh(c)) return true;
            prefetch(c);
            return true;
        }
        if (!wait) {
            prefetch(c);
            return false;
        }
        if (!STATIC_BUSY.compareAndSet(false, true)) {
            // A download is running already: wait for it rather than ask the server twice.
            for (int i = 0; i < 120 && STATIC_BUSY.get(); i++) Thread.sleep(500);
            return openStatic(c);
        }
        try {
            downloadStatic(c);
            return openStatic(c);
        } catch (Throwable t) {
            staticError = shortText(t);
            staticRetryAt = System.currentTimeMillis() + STATIC_RETRY;
            BlitzerDe.log("app: fixed database: " + staticError);
            return false;
        } finally {
            STATIC_BUSY.set(false);
        }
    }

    private static void downloadStatic(Context c) throws Exception {
        HttpURLConnection http = null;
        File tmp = new File(c.getFilesDir(), "blitzer_app_static.sqlite.tmp");
        try {
            beforeHttp();
            http = (HttpURLConnection) new URL(STATIC_URL).openConnection();
            http.setConnectTimeout(10_000);
            http.setReadTimeout(120_000);
            http.setRequestMethod("GET");
            http.setRequestProperty("User-Agent", AGENT);
            http.setRequestProperty("Accept-Encoding", "identity");
            String etag = prefs(c).getString(PREF_STATIC_ETAG, null);
            String mod = prefs(c).getString(PREF_STATIC_MOD, null);
            if (!isSqlite(staticFile(c))) {
                etag = null;   // a broken file must be fetched whole, not answered with 304
                mod = null;
            }
            if (etag != null && !etag.isEmpty()) http.setRequestProperty("If-None-Match", etag);
            if (mod != null && !mod.isEmpty()) http.setRequestProperty("If-Modified-Since", mod);
            int code = http.getResponseCode();
            if (code == 304) {
                long now = System.currentTimeMillis();
                prefs(c).edit().putLong(PREF_STATIC_AT, now).apply();
                staticAt = now;
                staticError = null;
                return;
            }
            if (code != 200) throw new IOException("HTTP " + code);
            copy(http.getInputStream(), tmp, MAX_STATIC);
            if (!isSqlite(tmp)) throw new IOException("not a SQLite database");
            synchronized (STATIC_LOCK) {
                if (staticDb != null) {
                    staticDb.close();
                    staticDb = null;
                }
                File target = staticFile(c);
                if (!tmp.renameTo(target)) {
                    target.delete();
                    if (!tmp.renameTo(target)) throw new IOException("cannot replace fixed database");
                }
                indexStatic(c);
            }
            long now = System.currentTimeMillis();
            prefs(c).edit().putLong(PREF_STATIC_AT, now)
                    .putString(PREF_STATIC_ETAG, header(http, "ETag"))
                    .putString(PREF_STATIC_MOD, header(http, "Last-Modified")).apply();
            staticAt = now;
            staticError = null;
            staticRetryAt = 0;
        } finally {
            if (http != null) http.disconnect();
            tmp.delete();
        }
    }

    /** An index on the coordinates: the app's database has none, and a query would scan 195,000 rows. */
    private static void indexStatic(Context c) {
        SQLiteDatabase db = null;
        try {
            db = SQLiteDatabase.openDatabase(staticFile(c).getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_blitzerstat_latlong ON blitzerstat(lat, \"long\")");
        } catch (Throwable t) {
            BlitzerDe.log("app: fixed database index: " + shortText(t));
        } finally {
            if (db != null) try {
                db.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static List<BlitzerDe.Cam> staticCams(double s, double w, double n, double e) {
        List<BlitzerDe.Cam> out = new ArrayList<>();
        synchronized (STATIC_LOCK) {
            SQLiteDatabase db = staticDb;
            if (db == null) return out;
            Cursor cur = null;
            try {
                cur = db.rawQuery("SELECT lat, \"long\", id, spd, type, street FROM blitzerstat"
                                + " WHERE lat>=? AND lat<=? AND \"long\">=? AND \"long\"<=?",
                        new String[]{num(s), num(n), num(w), num(e)});
                while (cur.moveToNext()) {
                    int type = cur.getInt(4);
                    BlitzerDe.Cam cam = camera(cur.getLong(2), cur.getDouble(0), cur.getDouble(1), type,
                            cur.isNull(3) ? "" : cur.getString(3), cur.isNull(5) ? "" : cur.getString(5), 0, true);
                    if (cam != null) out.add(cam);
                    else unknown("app:fixed:" + type);
                }
            } catch (Throwable t) {
                staticError = shortText(t);
                BlitzerDe.log("app: fixed query: " + staticError);
                return null;
            } finally {
                if (cur != null) cur.close();
            }
        }
        return out;
    }

    // ---- the mobile cameras and hazards around a place ---------------------------------------------

    private static long cell(double lat, double lng) {
        long y = (long) Math.floor((lat + 90) / CELL), x = (long) Math.floor((lng + 180) / CELL);
        return y << 32 | (x & 0xffffffffL);
    }

    /** Downloads the app's mobile answer around the box's middle; true when it covers the whole box. */
    private static boolean ensureMobileForBox(Context c, double s, double w, double n, double e) throws Exception {
        long now = System.currentTimeMillis();
        for (Snap snap : SNAPS.values()) {
            if (now - snap.at < MOBILE_TTL && snap.covers(s, w, n, e)) return true;
        }
        double lat = (s + n) / 2, lng = (w + e) / 2;
        Snap snap = ensureMobile(c, cell(lat, lng), lat, lng);
        return snap != null && snap.covers(s, w, n, e);
    }

    private static Snap ensureMobile(Context c, long key, double lat, double lng) throws Exception {
        Snap old = SNAPS.get(key);
        long now = System.currentTimeMillis();
        if (old != null && now - old.at < MOBILE_TTL) return old;
        try {
            Snap snap = downloadMobile(c, lat, lng);
            SNAPS.put(key, snap);
            evictSnaps();
            mobileError = null;
            return snap;
        } catch (BlitzerDe.Wait wait) {
            throw wait;
        } catch (Throwable t) {
            mobileError = shortText(t);
            BlitzerDe.log("app: mobile " + String.format(Locale.ROOT, "%.3f,%.3f", lat, lng) + ": " + mobileError);
            return old != null && now - old.at <= MOBILE_MAX_AGE ? old : null;
        }
    }

    private static void evictSnaps() {
        while (SNAPS.size() > 64) {
            long oldestKey = 0, oldestAt = Long.MAX_VALUE;
            for (Map.Entry<Long, Snap> e : SNAPS.entrySet()) {
                if (e.getValue().at < oldestAt) {
                    oldestAt = e.getValue().at;
                    oldestKey = e.getKey();
                }
            }
            if (oldestAt == Long.MAX_VALUE) return;
            SNAPS.remove(oldestKey);
        }
    }

    private static List<BlitzerDe.Cam> mobileCams(double s, double w, double n, double e) {
        List<Snap> snaps = new ArrayList<>(SNAPS.values());
        Collections.sort(snaps, (a, b) -> Long.compare(a.at, b.at));   // the newest wins for a point in both
        Map<Long, BlitzerDe.Cam> best = new HashMap<>();
        long now = System.currentTimeMillis();
        for (Snap snap : snaps) {
            if (now - snap.at > MOBILE_MAX_AGE) continue;
            for (BlitzerDe.Cam cam : snap.cams) {
                if (cam.lat < s || cam.lat > n || cam.lng < w || cam.lng > e) continue;
                best.put(cam.id, cam);
            }
        }
        return new ArrayList<>(best.values());
    }

    private static Snap downloadMobile(Context c, double lat, double lng) throws Exception {
        HttpURLConnection http = null;
        File tmp = new File(c.getCacheDir(), "blitzer_app_mobile.tmp");
        try {
            beforeHttp();
            http = (HttpURLConnection) new URL(mobileUrl(c, lat, lng)).openConnection();
            http.setConnectTimeout(8000);
            http.setReadTimeout(15000);
            http.setRequestMethod("GET");
            http.setRequestProperty("User-Agent", AGENT);
            http.setRequestProperty("Accept-Encoding", "identity");
            int code = http.getResponseCode();
            if (code == 429) {
                long seconds = 120;
                try {
                    String after = http.getHeaderField("Retry-After");
                    if (after != null) seconds = Long.parseLong(after.trim());
                } catch (Exception ignored) {
                }
                throw new BlitzerDe.Wait(Math.max(60, Math.min(3600, seconds)) * 1000L, false);
            }
            if (code != 200) throw new IOException("HTTP " + code);
            copy(http.getInputStream(), tmp, MAX_MOBILE);
            if (!isSqlite(tmp)) throw new IOException("not a SQLite database");
            return new Snap(System.currentTimeMillis(), parseMobile(tmp));
        } finally {
            if (http != null) http.disconnect();
            tmp.delete();
        }
    }

    private static List<BlitzerDe.Cam> parseMobile(File f) throws Exception {
        List<BlitzerDe.Cam> out = new ArrayList<>();
        SQLiteDatabase db = SQLiteDatabase.openDatabase(f.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
        Cursor cur = null;
        try {
            cur = db.rawQuery("SELECT lat, \"long\", id, spd, type, street, count FROM blitzermob", null);
            while (cur.moveToNext()) {
                int type = cur.getInt(4);
                BlitzerDe.Cam cam = camera(cur.getLong(2), cur.getDouble(0), cur.getDouble(1), type,
                        cur.isNull(3) ? "" : cur.getString(3), cur.isNull(5) ? "" : cur.getString(5),
                        cur.isNull(6) ? 0 : cur.getInt(6), false);
                if (cam != null) out.add(cam);
                else unknown("app:mobile:" + type);
            }
        } finally {
            if (cur != null) cur.close();
            db.close();
        }
        return out;
    }

    static String mobileUrl(Context c, double lat, double lng) {
        return MOBILE_URL + "?v=4&lat=" + num(lat) + "&lon=" + num(lng)
                + "&session=" + session(c) + "&ver=" + APP_VERSION + "&cspeed=0&direction=0&key=" + APP_KEY;
    }

    private static String session(Context c) {
        SharedPreferences p = prefs(c);
        String s = p.getString(PREF_SESSION, null);
        if (s == null || s.isEmpty()) {
            s = UUID.randomUUID().toString().replace("-", "");
            p.edit().putString(PREF_SESSION, s).apply();
        }
        return s;
    }

    // ---- one row of either database -----------------------------------------------------------------

    /**
     * A row's type from the app's database as the kind the patch already knows (BlitzerDe.groupOf, nameOf,
     * HAZARD_CODES). The fixed and mobile databases use different type tables: fixed rows get the website's
     * 1xx codes, mobile rows its 1-6 codes, and the app's dangers 20-26.
     */
    static String codeOf(int type, boolean fixed) {
        if (type == -2 || type == -1) return "23";       // children / other danger: shown as an obstacle
        if (type == 0) return null;                       // the app's "unknown"
        if (type >= 20 && type <= 26) return String.valueOf(type);
        if (fixed) {
            // The fixed database's own type table: 1 Abstand ... 15 Ueberholverbot, 99 Alkohol.
            if (type >= 1 && type <= 17) return "1" + (type < 10 ? "0" : "") + type;
            if (type == 99) return "5";                   // alcohol, the website's mobile check
            return null;
        }
        // The mobile database's type table is different: 1 Geschwindigkeit, 2 Ampel, 3 Gewicht,
        // 4 allg. Verkehrskontrolle, 5 Alkohol, 6 Abstand. Its codes are the website's mobile codes.
        switch (type) {
            case 1: case 2: case 3: case 4: case 5: case 6: return String.valueOf(type);
            case 7: return "1";                           // speed
            case 8: return "3";                           // weight
            case 9: return "109";                         // height (rare in the mobile database)
            case 10: case 11: return "2";                 // red light / combined
            case 12: return "12";                         // section start
            case 13: return "113";                        // section end (rare)
            case 14: return "114";                        // tunnel (rare)
            case 15: return "115";                        // no overtaking (rare)
            case 99: return "5";                          // alcohol
            default: return null;
        }
    }

    /** A row of the app's database as the patch's camera; null for a type not known here. */
    static BlitzerDe.Cam camera(long id, double lat, double lng, int type, String spd, String street, int count, boolean fixed) {
        String code = codeOf(type, fixed);
        if (code == null) return null;
        int group = BlitzerDe.groupFor(code, BlitzerDe.F_ALL);
        if (group < 0) return null;
        int vmax = 0;
        if (spd != null) {
            spd = spd.trim();
            if (spd.matches("\\d{1,3}")) {
                try {
                    vmax = Integer.parseInt(spd);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        // The app's ids are its own; a source bit keeps the fixed and the mobile ones apart, and both from the website's.
        long source = fixed ? (1L << 41) : (1L << 42);
        long camId = BlitzerDe.FLAG | source | (id & ((1L << 40) - 1));
        BlitzerDe.Cam cam = new BlitzerDe.Cam(camId, lat, lng, code, vmax, 0, true,
                street == null ? "" : street.trim(), group);
        cam.confirmations = Math.max(0, count);
        return cam;
    }

    // ---- the app's own request limit, and the state for Diagnose ------------------------------------

    private static synchronized void beforeHttp() throws Exception {
        long now = System.currentTimeMillis();
        while (!SENT.isEmpty() && now - SENT.peekFirst() > HTTP_WINDOW) SENT.pollFirst();
        if (SENT.size() >= HTTP_BUDGET) {
            throw new BlitzerDe.Wait(SENT.peekFirst() + HTTP_WINDOW - now + 1000, true);
        }
        long gap = BlitzerDe.GAP_MS - (now - lastHttp);
        if (gap > 0) Thread.sleep(gap);
        lastHttp = System.currentTimeMillis();
        SENT.addLast(lastHttp);
    }

    static void retry() {
        SNAPS.clear();
        EXTRA_AT.clear();
        mobileError = null;
        staticRetryAt = 0;
    }

    static void sourceChanged() {
        retry();
        EXTRA_AT.clear();
        staticError = null;
        synchronized (AppData.class) {
            SENT.clear();
        }
    }

    static String status(Context c) {
        long now = System.currentTimeMillis();
        long at = staticAt;
        if (at == 0) at = prefs(c).getLong(PREF_STATIC_AT, 0);
        String fixed = at > 0 ? BlitzerDe.span(now - at) + BlitzerDe.t(" alt", " old")
                : staticError != null ? BlitzerDe.t("nicht geladen", "not loaded") : BlitzerDe.t("lädt", "loading");
        StringBuilder b = new StringBuilder(BlitzerDe.t("App-Daten: fest ", "app data: fixed ")).append(fixed)
                .append(BlitzerDe.t(", mobil ", ", mobile ")).append(SNAPS.size()).append(BlitzerDe.t(" Gebiete", " areas"));
        if (mobileError != null) b.append(" · ").append(mobileError);
        else if (at == 0 && staticError != null) b.append(" · ").append(staticError);
        return b.toString();
    }

    // ---- small helpers ------------------------------------------------------------------------------

    private static String num(double v) {
        return String.format(Locale.ROOT, "%.7f", v);
    }

    private static String header(HttpURLConnection http, String name) {
        try {
            return http.getHeaderField(name);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String text(InputStream in) throws IOException {
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = is.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.size() > (4 << 20)) throw new IOException("answer too big");
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String shortText(Throwable t) {
        String m = t.getMessage();
        if (m == null || m.isEmpty()) m = t.getClass().getSimpleName();
        return m.length() > 160 ? m.substring(0, 157) + "..." : m;
    }

    private static void unknown(String code) {
        boolean first = !BlitzerDe.UNKNOWN_CODES.containsKey(code);
        BlitzerDe.UNKNOWN_CODES.merge(code, 1, Integer::sum);
        if (first) BlitzerDe.log("app: unknown type " + code);
    }

    private static void copy(InputStream in, File out, long max) throws IOException {
        try (InputStream is = in; OutputStream os = new FileOutputStream(out)) {
            byte[] buf = new byte[16384];
            long total = 0;
            for (int n; (n = is.read(buf)) > 0; ) {
                total += n;
                if (total > max) throw new IOException("answer too big");
                os.write(buf, 0, n);
            }
        }
    }

    private static boolean isSqlite(File f) {
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[16];
            int n = 0;
            for (int r; n < 16 && (r = in.read(b, n, 16 - n)) > 0; ) n += r;
            return n == 16 && new String(b, StandardCharsets.US_ASCII).startsWith("SQLite format 3");
        } catch (Throwable t) {
            return false;
        }
    }
}
