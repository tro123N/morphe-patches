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
 * Blitzer.de's own data, as its app downloads it: the fixed cameras' SQLite database and, every two minutes,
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
    /** The app's mobile database and the map's hazards are asked again this often while a place is watched. */
    static final long MOBILE_TTL = 2 * 60_000L;
    private static final long EXTRA_TTL = 2 * 60_000L;
    private static final int EXTRA_DEPTH = 4;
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

        Snap(long at, List<BlitzerDe.Cam> cams, double s, double w, double n, double e) {
            this.at = at;
            this.cams = cams;
            this.s = s;
            this.w = w;
            this.n = n;
            this.e = e;
        }

        boolean covers(double s0, double w0, double n0, double e0) {
            return s <= s0 && n >= n0 && w <= w0 && e >= e0;
        }
    }

    private static final Map<Long, Snap> SNAPS = new ConcurrentHashMap<>();
    private static volatile String mobileError;

    /** A complete or partial answer from the app's map API for one box. */
    static final class Extra {
        final long at;
        final List<BlitzerDe.Cam> cams;
        final boolean complete;

        Extra(long at, List<BlitzerDe.Cam> cams, boolean complete) {
            this.at = at;
            this.cams = Collections.unmodifiableList(cams);
            this.complete = complete;
        }
    }

    /** Map answers already fetched for a box: the app's map API, so not on every job. */
    private static final Map<String, Extra> EXTRAS = new ConcurrentHashMap<>();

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
            j.hazardsComplete = true;
            j.complete = true;
            BlitzerDe.store(j, Collections.singletonList(new double[]{s, w, n, e}), Collections.<double[]>emptyList(), got, touched, false);
            return;
        }
        fixed = j.family == BlitzerDe.F_ALL && openStatic(c);
        if (fixed) {
            List<BlitzerDe.Cam> fixedCams = staticCams(s, w, n, e);
            if (fixedCams == null) fixed = false;   // keep what was there; the query is tried again later
            else got.addAll(fixedCams);
        } else if (j.family == BlitzerDe.F_ALL) prefetch(c);
        // Ask every box, not only the ones near you: a route or a map moved far away needs its mobile cameras too.
        boolean mobile = j.collect == null;
        if (mobile) {
            full = ensureMobileForBox(c, s, w, n, e);
            got.addAll(mobileCams(s, w, n, e));
        } else {
            full = false;
        }
        if (got.isEmpty() && !full && mobileError != null) {
            throw new IOException(mobileError);
        }

        // The app's SQLite rows are shown first, so opening the map never waits for the slower map API. The hazards
        // already stored stay until the map answers; on a first load the app's own rows stand in for them.
        List<BlitzerDe.Cam> appHazards = new ArrayList<>();
        for (BlitzerDe.Cam cam : got) if (cam.hazard()) appHazards.add(cam);
        // A whole square is 0.5 degrees: its app database already has every hazard, and asking the map for all of
        // them would only send groups for hundreds of quarters. Its map answer is therefore limited to closures,
        // while a normal view or route box asks for the full hazard set.
        boolean closureOnly = (n - s) > 0.12 || (e - w) > 0.18;
        boolean fallback = !appHazards.isEmpty() && !BlitzerDe.hasHazards(new double[]{s, w, n, e});
        j.hazardsComplete = fallback;
        j.complete = false;
        BlitzerDe.store(j, Collections.singletonList(new double[]{s, w, n, e}), Collections.<double[]>emptyList(), got, touched,
                closureOnly || !full || (j.family == BlitzerDe.F_ALL && !fixed));

        boolean hazardsComplete;
        List<BlitzerDe.Cam> webHazards = null;
        try {
            Extra extra = extras(wk, !closureOnly);
            webHazards = extra.cams;
            hazardsComplete = extra.complete;
        } catch (BlitzerDe.Wait wait) {
            throw wait;
        } catch (Exception x) {
            BlitzerDe.log("app extras: " + shortText(x));
            hazardsComplete = false;
        }
        if (webHazards != null) {
            got.removeIf(BlitzerDe.Cam::hazard);
            got.addAll(mergeHazards(appHazards, webHazards));
        }
        j.hazardsClosureOnly = closureOnly;
        j.hazardsComplete = hazardsComplete;
        j.complete = full && hazardsComplete && (j.family != BlitzerDe.F_ALL || fixed);
        if (webHazards != null && hazardsComplete) j.firstAnswerAt = System.currentTimeMillis();
        BlitzerDe.store(j, Collections.singletonList(new double[]{s, w, n, e}), Collections.<double[]>emptyList(), got, touched,
                !full || (j.family == BlitzerDe.F_ALL && !fixed));
    }

    /**
     * Hazards, closures (with their polyline) and traffic messages from the app's map. The app's WebView loads
     * www.blitzer.de/karte; its map API is what draws those, so the same request, with the app's user agent
     * and the vl_einsatz=app cookie, gives the app source the same details (delay, length, report times,
     * "Pannenfahrzeug") as the website.
     */
    static Extra extras(BlitzerDe.Work wk, boolean allHazards) throws Exception {
        if (App.context() == null) throw new IOException("no context");
        double s = wk.s, w = wk.w, n = wk.n, e = wk.e;
        String box = num(s) + "," + num(w) + "," + num(n) + "," + num(e) + (allHazards ? "" : "|closure");
        long now = System.currentTimeMillis();
        Extra old = EXTRAS.get(box);
        if (old != null && now - old.at < EXTRA_TTL) return old;
        List<BlitzerDe.Cam> got = new ArrayList<>();
        boolean complete = fetchHazards(s, w, n, e, 0, got, new java.util.HashSet<>(), hazardTypes(allHazards));
        Extra extra = new Extra(now, got, complete);
        if (complete) {
            if (EXTRAS.size() > 5_000) EXTRAS.clear();
            EXTRAS.put(box, extra);
        }
        return extra;
    }

    /**
     * Blitzer.de's map sends a grouped point (type 1000) where many hazards lie close together. Ask the quarters it
     * covers until the points themselves come, as the website source does; [complete] is false when a group is still
     * left at the deepest level or the request limit stopped the walk.
     */
    private static boolean fetchHazards(double s, double w, double n, double e, int depth,
                                        List<BlitzerDe.Cam> out, Set<String> seen, String types) throws Exception {
        HttpURLConnection http = null;
        try {
            beforeHttp();
            String box = num(s) + "," + num(w) + "," + num(n) + "," + num(e);
            http = (HttpURLConnection) new URL(BlitzerDe.API + "?type=" + types + "&z=18&box=" + box).openConnection();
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
            if (pois == null) return true;
            List<BlitzerDe.Cam> got = new ArrayList<>();
            BlitzerDe.parse(pois, BlitzerDe.F_ALL, got);
            for (BlitzerDe.Cam cam : got) {
                if (!isHazard(cam.code)) continue;
                String key = cam.id + "@" + Math.round(cam.lat * 1e6) + "," + Math.round(cam.lng * 1e6);
                if (seen.add(key)) out.add(cam);
            }
            double mLat = (s + n) / 2, mLng = (w + e) / 2;
            double nearLat = (n - s) * 0.12, nearLng = (e - w) * 0.12;
            boolean[] quarters = new boolean[4];
            int groups = 0;
            for (int i = 0; i < pois.length(); i++) {
                JSONObject p = pois.optJSONObject(i);
                if (p == null || !isGroup(p.optString("type", "").trim())) continue;
                groups++;
                double lat, lng;
                try {
                    lat = Double.parseDouble(p.optString("lat"));
                    lng = Double.parseDouble(p.optString("lng"));
                } catch (Exception x) {
                    java.util.Arrays.fill(quarters, true);
                    continue;
                }
                boolean north = lat >= mLat, east = lng >= mLng;
                boolean nearH = Math.abs(lat - mLat) < nearLat, nearV = Math.abs(lng - mLng) < nearLng;
                for (int q = 0; q < 4; q++) {
                    boolean qNorth = q >= 2, qEast = (q & 1) == 1;
                    if ((qNorth == north || nearH) && (qEast == east || nearV)) quarters[q] = true;
                }
            }
            if (groups == 0) return true;
            if (depth >= EXTRA_DEPTH) return false;
            double[][] qs = {{s, w, mLat, mLng}, {s, mLng, mLat, e}, {mLat, w, n, mLng}, {mLat, mLng, n, e}};
            boolean complete = true;
            for (int q = 0; q < 4; q++) {
                if (quarters[q]) complete &= fetchHazards(qs[q][0], qs[q][1], qs[q][2], qs[q][3], depth + 1, out, seen, types);
            }
            return complete;
        } finally {
            if (http != null) http.disconnect();
        }
    }

    private static boolean isGroup(String code) {
        return "1000".equals(code) || "cluster".equals(code);
    }

    /** Keep every app hazard; where the map has the same point, its richer row (delay, length, times, name) wins. */
    static List<BlitzerDe.Cam> mergeHazards(List<BlitzerDe.Cam> app, List<BlitzerDe.Cam> map) {
        List<BlitzerDe.Cam> out = new ArrayList<>(app);
        boolean[] replaced = new boolean[app.size()];
        for (BlitzerDe.Cam web : map) {
            int match = -1;
            double best = 60;
            for (int i = 0; i < app.size(); i++) {
                if (replaced[i]) continue;
                BlitzerDe.Cam cam = app.get(i);
                if (!hazardKind(cam).equals(hazardKind(web))) continue;
                double d = BlitzerDe.metres(cam.lat, cam.lng, web.lat, web.lng);
                if (d < best) {
                    best = d;
                    match = i;
                }
            }
            if (match >= 0) {
                out.set(match, web);
                replaced[match] = true;
            } else {
                out.add(web);
            }
        }
        return out;
    }

    private static String hazardKind(BlitzerDe.Cam cam) {
        switch (cam.code) {
            case "22": case "26": return "roadworks";
            case "23": case "29": return "obstacle";
            case "20": return "jam";
            case "21": return "accident";
            case "24": return "ice";
            case "25": return "fog";
            default: return cam.code;
        }
    }

    private static String hazardTypes(boolean all) {
        if (!all) return "closure,vwd";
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

    /**
     * Downloads the app's mobile answers for every 0.2 degree cell the box touches; true when their answers cover
     * the whole box. A box within one cell needs one request; a wider view or a route's far part needs several.
     */
    private static boolean ensureMobileForBox(Context c, double s, double w, double n, double e) throws Exception {
        long now = System.currentTimeMillis();
        for (Snap snap : SNAPS.values()) {
            if (now - snap.at < MOBILE_TTL && snap.covers(s, w, n, e)) return true;
        }
        double lat = (s + n) / 2, lng = (w + e) / 2;
        Snap first = ensureMobile(c, cell(lat, lng), lat, lng);
        if (first != null && now - first.at < MOBILE_TTL && first.covers(s, w, n, e)) return true;
        long y0 = (long) Math.floor((s + 90) / CELL), y1 = (long) Math.floor((n + 90) / CELL - 1e-9);
        long x0 = (long) Math.floor((w + 180) / CELL), x1 = (long) Math.floor((e + 180) / CELL - 1e-9);
        if (y1 < y0 || x1 < x0 || (y1 - y0 + 1) * (x1 - x0 + 1) > 16) return false;
        boolean all = true;
        for (long y = y0; y <= y1; y++) {
            for (long x = x0; x <= x1; x++) {
                double cy = (y + 0.5) * CELL - 90, cx = (x + 0.5) * CELL - 180;
                double cs = cy - CELL / 2, cw = cx - CELL / 2, cn = cy + CELL / 2, ce = cx + CELL / 2;
                boolean covered = false;
                for (Snap snap : SNAPS.values()) {
                    if (now - snap.at < MOBILE_TTL && snap.covers(cs, cw, cn, ce)) {
                        covered = true;
                        break;
                    }
                }
                if (covered) continue;
                Snap snap = ensureMobile(c, cell(cy, cx), cy, cx);
                if (snap == null || now - snap.at >= MOBILE_TTL || !snap.covers(cs, cw, cn, ce)) all = false;
            }
        }
        return all;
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
            return new Snap(System.currentTimeMillis(), parseMobile(tmp),
                    lat - CELL / 2, lng - CELL / 2, lat + CELL / 2, lng + CELL / 2);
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
        EXTRAS.clear();
        mobileError = null;
        staticRetryAt = 0;
    }

    static void sourceChanged() {
        retry();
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
