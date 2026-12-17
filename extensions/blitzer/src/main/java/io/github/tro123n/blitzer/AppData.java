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
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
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
    static final String MOBILE_URL = "https://data-ssl.atudo.net/output/mobile.php";
    /** The key in the app's res/raw/blitzerde.properties (de.blitzer 3.9.7); the bracket is sent encoded. */
    static final String APP_KEY = "AP5qnd%5D894FJ";
    /** The same key as the app's properties hold it, for callers that encode query parameters themselves. */
    static final String APP_KEY_RAW = "AP5qnd]894FJ";
    static final String APP_VERSION = "3.9.7";
    private static final String AGENT = "Blitzer.de/" + APP_VERSION + " (Android)";
    private static final String PREF_SESSION = "blitzer_app_session", PREF_STATIC_AT = "blitzer_app_static_at",
            PREF_STATIC_ETAG = "blitzer_app_static_etag", PREF_STATIC_MOD = "blitzer_app_static_mod";
    /** Use the cell centre both on first download and when restoring its saved snapshot. */
    static final double CELL = 0.2;
    /** The app's mobile database and the map's hazards are asked again this often while a place is watched. */
    static final long MOBILE_TTL = 2 * 60_000L;
    private static final int EXTRA_DEPTH = 4;
    /** The app drops a mobile database older than this (MAXIMUM_AGE_OF_MOBILE_DB). */
    static final long MOBILE_MAX_AGE = 12L * 3600_000L;
    static final long STATIC_TTL = 24L * 3600_000L;
    private static final long STATIC_RETRY = 10 * 60_000L;
    private static final RequestBudget BUDGET = new RequestBudget();
    private static final long MAX_STATIC = 64L << 20, MAX_MOBILE = 8L << 20, MAX_EXTRA = 4L << 20;
    /** Every request is tried this often for a dropped connection, a timeout or a 5xx; 4xx except 401/403/429 is final. */
    private static final int MAX_TRIES = 3;
    private static final long RETRY_BASE = 800L, RETRY_MAX = 8_000L;
    /** The database's schema and the app identity are versioned: an update starts from fresh files. */
    private static final int CACHE_VERSION = 2;
    private static final String PREF_CACHE_VERSION = "blitzer_app_cache_version",
            PREF_APP_IDENTITY = "blitzer_app_identity";
    /** Stagger neighbouring cells, keeping the oldest reusable mobile result below two minutes. */
    private static final long JITTER_MS = 10_000L;
    private static final int MAX_ROWS = 50_000;
    private static final AreaCache.Locks MOBILE_LOCKS = new AreaCache.Locks(), EXTRA_LOCKS = new AreaCache.Locks();
    /** One background worker for app database work: no duplicate downloads, clean shutdown with the process. */
    private static final java.util.concurrent.ExecutorService APP_WORK =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "blitzer-app-work");
                t.setDaemon(true);
                return t;
            });

    private static final Object STATIC_LOCK = new Object();
    private static volatile SQLiteDatabase staticDb;
    private static volatile long staticAt, staticRetryAt;
    private static final Map<Long, Long> FIXED_ROWS = AreaCache.lru(50_000);
    private static volatile String staticError;
    private static final AtomicBoolean STATIC_BUSY = new AtomicBoolean();
    /** Bumped on retry/source change: answers from an older generation are dropped, never stored. */
    private static volatile int GENERATION;
    private static volatile String keyError;
    private static volatile long lastSuccessAt;
    private static volatile int unknownCount;
    private static final java.util.concurrent.atomic.AtomicInteger requests = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger failures = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger hits = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger misses = new java.util.concurrent.atomic.AtomicInteger();

    private static final class Snap {
        final long at;
        final List<BlitzerDe.Cam> cams;
        final boolean intact;
        final Map<Long, BlitzerDe.Cam> reports;
        /** The box the answer itself covers (empty: none). */
        final double s, w, n, e;
        final int generation;

        Snap(long at, List<BlitzerDe.Cam> cams, double s, double w, double n, double e, int generation, boolean intact) {
            this.at = at;
            this.cams = cams;
            this.intact = intact;
            reports = new HashMap<>();
            for (BlitzerDe.Cam cam : cams) reports.put(cam.id, cam);
            this.s = s;
            this.w = w;
            this.n = n;
            this.e = e;
            this.generation = generation;
        }

        boolean covers(double s0, double w0, double n0, double e0) {
            return intact && s <= s0 + 1e-9 && n >= n0 - 1e-9 && w <= w0 + 1e-9 && e >= e0 - 1e-9;
        }
    }

    private static final Map<Long, Snap> SNAPS = new ConcurrentHashMap<>();

    static boolean withinAge(long at, long now, long ttl) {
        return at > 0 && at <= now && now - at < ttl;
    }

    static boolean fixedCurrent(long now) {
        return staticDb != null && withinAge(staticAt, now, STATIC_TTL);
    }

    static long fixedTime() { return staticAt; }

    /** O(1) against the home grid cell, including a complete empty reply. A point seen in a
     * neighbouring database is not independent confirmation. A changed location or speed
     * limit must not trigger the old warning while a route is being rebuilt. */
    static boolean currentMobile(BlitzerDe.Cam cam) {
        if (!BlitzerDe.APP || (cam.id & (1L << 42)) == 0) return true;
        Snap snap = SNAPS.get(cell(cam.lat, cam.lng));
        if (snap == null || snap.generation != GENERATION
                || !withinAge(snap.at, System.currentTimeMillis(), BlitzerDe.GREEN_MS)) return false;
        BlitzerDe.Cam row = snap.reports.get(cam.id);
        return row != null && Math.abs(row.lat - cam.lat) < .00001 && Math.abs(row.lng - cam.lng) < .00001
                && (row.vmax == 0 || row.vmax == cam.vmax) && row.code.equals(cam.code)
                && (row.trafficHeading < 0 || row.trafficHeading == cam.trafficHeading);
    }

    /** Fixed offline cameras keep their separate policy. A manual app-source trip requires
     * a current local edition. Navigation also checks new app editions for withdrawals. */
    static boolean currentForRide(BlitzerDe.Cam cam) {
        if (!BlitzerDe.APP) return true;
        if (cam.hazard()) return currentMobile(cam);
        if (!BlitzerDe.fromApp(cam)) return !QuickRide.running();
        if ((cam.id & (1L << 41)) == 0) return currentMobile(cam);
        if (!QuickRide.running() && !fixedCurrent(System.currentTimeMillis())) return true;
        Long edition = FIXED_ROWS.get(cam.id);
        if (edition == null) return !QuickRide.running();
        return fixedCurrent(System.currentTimeMillis()) && edition == staticAt;
    }

    private static volatile String mobileError;
    private static volatile String extraError;

    /** Only the areas requested by the user bypass an older cache entry.
     * Keep the entry available if the refresh fails. Bounds are immutable after planning. */
    private static final class Refresh {
        final long at;
        final List<double[]> areas;

        Refresh(long at, List<double[]> boxes, List<double[]> ahead) {
            this.at = at;
            areas = new ArrayList<>(boxes);
            areas.addAll(ahead);
        }
    }

    private static volatile Refresh requested;

    static void requestRefresh(long at, List<double[]> boxes, List<double[]> ahead) {
        requested = new Refresh(at, boxes, ahead);
    }

    private static boolean reusable(long at, long now, long key, double s, double w, double n, double e) {
        if (!withinAge(at, now, ttl(key))) return false;
        Refresh r = requested;
        if (r != null && at < r.at) {
            for (double[] b : r.areas) {
                if (b[0] < n && b[2] > s && b[1] < e && b[3] > w) return false;
            }
        }
        return true;
    }

    private static boolean reusable(Snap snap, long now) {
        return snap.generation == GENERATION && reusable(snap.at, now, snapKey(snap), snap.s, snap.w, snap.n, snap.e);
    }

    /** A complete or partial answer from the app's map API for one box. */
    static final class Extra {
        final long at;
        final List<BlitzerDe.Cam> cams;
        final boolean complete;
        final int generation;

        Extra(long at, List<BlitzerDe.Cam> cams, boolean complete, int generation) {
            this.at = at;
            this.cams = Collections.unmodifiableList(cams);
            this.complete = complete;
            this.generation = generation;
        }
    }

    /** Map answers already fetched for a box: the app's map API, so not on every job. */
    private static final Map<String, Extra> EXTRAS = AreaCache.lru(512);
    private static final Map<String, Progress> IN_PROGRESS = AreaCache.lru(24);

    /** Checkpoints are private to the box lock. Never let a mutable result escape. */
    private static final class Progress {
        final long started;
        final int generation;
        final List<BlitzerDe.Cam> cams = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        final ArrayDeque<Area> remaining = new ArrayDeque<>();

        Progress(Area root, long now, int gen) {
            started = now;
            generation = gen;
            remaining.add(root);
        }

        Extra result(boolean complete) {
            return new Extra(started, new ArrayList<>(cams), complete, generation);
        }
    }

    static RequestBudget.Lane lane(BlitzerDe.Job j) {
        if (j.kind == BlitzerDe.K_GPS || j.kind == BlitzerDe.K_VIEW && j.prio == BlitzerDe.P_VIEW) return RequestBudget.Lane.NEAR;
        if (j.kind <= BlitzerDe.K_ROUTE) return RequestBudget.Lane.ROUTE;
        return RequestBudget.Lane.TILE;
    }

    // ---- one job answered from the app's databases -------------------------------------------------

    static void answer(BlitzerDe.Work wk, Set<Long> touched) throws Exception {
        Context c = App.context();
        if (c == null) throw new IOException("no context");
        BlitzerDe.Job j = wk.job;
        if (j.dropped) return;
        ensureCacheVersion(c);
        double s = wk.s, w = wk.w, n = wk.n, e = wk.e;
        List<BlitzerDe.Cam> got = new ArrayList<>();
        boolean full = true, fixed = false;
        long edition = 0;
        if (j.family == BlitzerDe.F_FIXED) {
            if (!ensureStatic(c, true)) throw new IOException(staticError != null ? staticError : "fixed database not available");
            List<BlitzerDe.Cam> fixedCams = staticCams(s, w, n, e);
            if (fixedCams == null) throw new IOException(staticError != null ? staticError : "fixed database not readable");
            got.addAll(fixedCams);
            for (BlitzerDe.Cam cam : fixedCams) FIXED_ROWS.put(cam.id, staticAt);
            j.hazardsComplete = true;
            j.complete = true;
            BlitzerDe.store(j, Collections.singletonList(new double[]{s, w, n, e}), Collections.<double[]>emptyList(), got, touched, false);
            return;
        }
        fixed = j.family == BlitzerDe.F_ALL && openStatic(c);
        if (fixed) {
            edition = staticAt;
            if (!fixedCurrent(System.currentTimeMillis())) prefetch(c);
            List<BlitzerDe.Cam> fixedCams = staticCams(s, w, n, e);
            if (fixedCams == null || edition != staticAt) fixed = false;
            else {
                got.addAll(fixedCams);
                for (BlitzerDe.Cam cam : fixedCams) FIXED_ROWS.put(cam.id, edition);
                if (!fixedCurrent(System.currentTimeMillis())) fixed = false;
            }
        } else if (j.family == BlitzerDe.F_ALL) prefetch(c);
        // Ask every box, not only the ones near you: a route or a map moved far away needs its mobile cameras too.
        boolean mobile = j.collect == null;
        if (mobile) {
            if (j.kind <= BlitzerDe.K_AHEAD) preview(c, wk, got, touched);
            j.dataAt = ensureMobileForBox(c, s, w, n, e, j);
            full = j.dataAt > 0;
            got.addAll(mobileCams(s, w, n, e));
        } else {
            full = false;
        }
        if (j.dropped) return;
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
        // A missing hazard API reply cannot undo an authoritative SQLite withdrawal. In
        // particular a complete, empty mobile response must evict the previous mobile pins.
        if (mobile && full && !j.dropped && j.collect == null) {
            BlitzerDe.replaceAppCameras(new double[]{s,w,n,e}, got, fixed, touched);
        }
        BlitzerDe.store(j, Collections.singletonList(new double[]{s, w, n, e}), Collections.<double[]>emptyList(), got, touched,
                got.isEmpty() || closureOnly || !full || (j.family == BlitzerDe.F_ALL && !fixed));

        // The committed camera rows have their own age. Extra hazards may fail or arrive much later.
        if (full && !j.dropped && j.collect == null && (fixed || j.family == BlitzerDe.F_LIVE))
            BlitzerDe.cameraRows(new double[]{s,w,n,e}, j.dataAt, fixed, edition);
        if (j.kind <= BlitzerDe.K_AHEAD) BlitzerDe.showPreview(j, touched);

        boolean hazardsComplete;
        List<BlitzerDe.Cam> webHazards = null;
        try {
            Extra extra = extras(wk, !closureOnly);
            webHazards = extra.cams;
            if (extra.complete && full) j.dataAt = Math.min(j.dataAt, extra.at);
            hazardsComplete = extra.complete;
            extraError = hazardsComplete ? null : BlitzerDe.t("nicht alles geladen", "not all loaded");
        } catch (BlitzerDe.Wait wait) {
            throw wait;
        } catch (RequestBudget.Deferred held) {
            throw held;
        } catch (InterruptedException cancelled) {
            // Moving the map cancels old boxes. It says nothing about the health of the source.
            throw cancelled;
        } catch (Exception x) {
            extraError = LoadDiagnostics.reason(x);
            logLimited("app extras: " + extraError);
            hazardsComplete = false;
        }
        if (webHazards != null) {
            got.removeIf(BlitzerDe.Cam::hazard);
            got.addAll(mergeHazards(appHazards, webHazards));
        }
        j.hazardsClosureOnly = closureOnly;
        j.hazardsComplete = hazardsComplete;
        j.complete = full && hazardsComplete && (j.family != BlitzerDe.F_ALL || fixed);
        if (j.complete) j.firstAnswerAt = j.dataAt;
        BlitzerDe.store(j, Collections.singletonList(new double[]{s, w, n, e}), Collections.<double[]>emptyList(), got, touched,
                got.isEmpty() || !full || !hazardsComplete || (j.family == BlitzerDe.F_ALL && !fixed));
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
        String types = hazardTypes(allHazards);
        String box = num(s) + "," + num(w) + "," + num(n) + "," + num(e) + "|" + types;
        int gen = GENERATION;
        synchronized (EXTRA_LOCKS.forKey(box)) {
            long now = System.currentTimeMillis();
            Extra old = EXTRAS.get(box);
            if (old != null && old.generation == gen && reusable(old.at, now, box.hashCode(), s, w, n, e)) {
                hits.incrementAndGet();
                return old;
            }
            misses.incrementAndGet();
            Progress p = IN_PROGRESS.get(box);
            if (p == null || p.generation != gen || !reusable(p.started, now, box.hashCode(), s, w, n, e)) {
                p = new Progress(new Area(s, w, n, e, 0), now, gen);
            }
            int limit = wk.job.kind <= BlitzerDe.K_AHEAD ? NEAR_AREAS : OTHER_AREAS;
            boolean usable = true;
            try {
                for (int i = 0; i < limit && !p.remaining.isEmpty(); i++) {
                    if (gen != GENERATION || wk.job.dropped || !BlitzerDe.ON) return p.result(false);
                    // Peek first. A timeout or Retry-After must leave this very quarter at the front.
                    Area a = p.remaining.getFirst();
                    try {
                        usable = fetchHazards(a, p.remaining, p.cams, p.seen, types,
                                a.depth == 0 ? lane(wk.job) : RequestBudget.Lane.DETAIL, wk.job);
                    } catch (RequestBudget.Deferred held) {
                        if (a.depth == 0) throw held;
                        break;
                    }
                    p.remaining.removeFirst();
                    if (!usable) break; // malformed group, max depth or row cap: never cache as complete
                }
                Extra result = p.result(usable && p.remaining.isEmpty() && gen == GENERATION && !wk.job.dropped);
                if (result.complete) EXTRAS.put(box, result);
                return result;
            } finally {
                if (usable && gen == GENERATION && !p.remaining.isEmpty() && p.remaining.peekFirst().depth > 0
                        && p.cams.size() < MAX_ROWS) IN_PROGRESS.put(box, p);
                else IN_PROGRESS.remove(box);
            }
        }
    }

    /** Breadth first, so that one crowded quarter cannot consume the entire job. Only
     * the first layer is guaranteed for background blocks. A truncated result stays
     * incomplete and is never published as a full response in EXTRAS. */
    private static final int NEAR_AREAS = 8, OTHER_AREAS = 5;

    private static final class Area {
        final double s, w, n, e;
        final int depth;

        Area(double s, double w, double n, double e, int depth) {
            this.s = s;
            this.w = w;
            this.n = n;
            this.e = e;
            this.depth = depth;
        }
    }

    private static boolean fetchHazards(Area area, ArrayDeque<Area> remaining, List<BlitzerDe.Cam> out,
                                        Set<String> seen, String types, RequestBudget.Lane lane, BlitzerDe.Job job) throws Exception {
        double s = area.s, w = area.w, n = area.n, e = area.e;
        String box = num(s) + "," + num(w) + "," + num(n) + "," + num(e);
        Map<String, String> headers = new HashMap<>();
        headers.put("Accept", "application/json, text/plain, */*");
        headers.put("Referer", "https://www.blitzer.de/karte/");
        headers.put("Cookie", "vl_einsatz=app");
        Reply reply = request(BlitzerDe.API + "?type=" + types + "&z=18&box=" + box,
                "hazards", headers, MAX_EXTRA, 8_000, 15_000, lane, job);
        String body = new String(reply.body, StandardCharsets.UTF_8).trim();
        if (!body.startsWith("{")) throw new IOException("not JSON");
        JSONObject root = new JSONObject(body);
        if (root.opt("pois") == JSONObject.NULL) return true;
        JSONArray pois = root.optJSONArray("pois");
        if (pois == null) throw new IOException("invalid pois in map reply");
        List<BlitzerDe.Cam> got = new ArrayList<>();
        BlitzerDe.parse(pois, BlitzerDe.F_ALL, got);
        for (BlitzerDe.Cam cam : got) {
            if (!isHazard(cam.code)) continue;
            String key = cam.id + "@" + Math.round(cam.lat * 1e6) + "," + Math.round(cam.lng * 1e6);
            if (seen.add(key)) {
                if (out.size() >= MAX_ROWS) return false;
                out.add(cam);
            }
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
                // Invalid cluster metadata cannot identify a quarter. Expanding every
                // quarter recursively would spend the whole request window on bad data.
                return false;
            }
            if (!validCoord(lat, lng) || lat < s - 1e-6 || lat > n + 1e-6 || lng < w - 1e-6 || lng > e + 1e-6) return false;
            boolean north = lat >= mLat, east = lng >= mLng;
            boolean nearH = Math.abs(lat - mLat) < nearLat, nearV = Math.abs(lng - mLng) < nearLng;
            for (int q = 0; q < 4; q++) {
                boolean qNorth = q >= 2, qEast = (q & 1) == 1;
                if ((qNorth == north || nearH) && (qEast == east || nearV)) quarters[q] = true;
            }
        }
        if (groups == 0) return true;
        if (area.depth >= EXTRA_DEPTH) return false;
        double[][] qs = {{s, w, mLat, mLng}, {s, mLng, mLat, e}, {mLat, w, n, mLng}, {mLat, mLng, n, e}};
        for (int q = 0; q < 4; q++) {
            if (quarters[q]) remaining.addLast(new Area(qs[q][0], qs[q][1], qs[q][2], qs[q][3], area.depth + 1));
        }
        return true;
    }

    /** One HTTP answer, already capped and read; 304 has no body. */
    private static final class Reply {
        final int code;
        final byte[] body;
        final String etag, lastModified;

        final long receivedAt;
        Reply(int code, byte[] body, String etag, String lastModified, long receivedAt) {
            this.receivedAt = receivedAt;
            this.code = code;
            this.body = body;
            this.etag = etag;
            this.lastModified = lastModified;
        }
    }

    /** 401/403: the app key or the app identity is no longer accepted; the fallback, if enabled, takes over. */
    static final class KeyExpired extends IOException {
        KeyExpired(String message) { super(message); }
    }

    /**
     * One app request with the app's identity, a timeout, conditional headers where the caller has them, and up to
     * three tries for a dropped connection, a timeout or a 5xx. 401/403 is permanent and marks the key expired;
     * 429 and 503 are handed to the global request-limit wait (Retry-After honoured).
     */
    private static Reply request(String url, String what, Map<String, String> headers, long max,
                                 int connectMs, int readMs, RequestBudget.Lane lane, BlitzerDe.Job job) throws Exception {
        Exception last = null;
        for (int attempt = 1; attempt <= MAX_TRIES; attempt++) {
            HttpURLConnection http = null;
            try {
                BUDGET.acquire(lane, job);
                requests.incrementAndGet();
                http = (HttpURLConnection) new URL(url).openConnection();
                http.setConnectTimeout(connectMs);
                http.setReadTimeout(readMs);
                http.setRequestMethod("GET");
                // Local reuse is handled by the area cache. A transparent HTTP cache must not
                // turn a previous database into a new observation after a user refresh.
                http.setUseCaches(false);
                http.setRequestProperty("Cache-Control", "no-cache");
                http.setRequestProperty("User-Agent", AGENT);
                http.setRequestProperty("Accept", "*/*");
                http.setRequestProperty("Accept-Encoding", "identity");
                http.setRequestProperty("Referer", "https://www.blitzer.de/karte/");
                http.setRequestProperty("Cookie", "vl_einsatz=app");
                if (headers != null) for (Map.Entry<String, String> e : headers.entrySet()) {
                    if (e.getValue() != null) http.setRequestProperty(e.getKey(), e.getValue());
                }
                int code = http.getResponseCode();
                if (code == 304) {
                    long received = System.currentTimeMillis();
                    lastSuccessAt = received;
                    return new Reply(304, new byte[0], header(http, "ETag"), header(http, "Last-Modified"), received);
                }
                if (code == 401 || code == 403) {
                    failures.incrementAndGet();
                    keyError = BlitzerDe.t("App-Schlüssel abgelaufen – Website verwenden",
                            "app key expired -- use the website");
                    throw new KeyExpired(keyError + " (HTTP " + code + ")");
                }
                if (code == 429 || code == 503) {
                    failures.incrementAndGet();
                    throw RetryPolicy.pause(http.getHeaderField("Retry-After"), code);
                }
                if (code != 200) {
                    throw new IOException("HTTP " + code);
                }
                byte[] body = read(http.getInputStream(), max);
                if (body.length == 0) throw new IOException("empty answer");
                long received = System.currentTimeMillis();
                lastSuccessAt = received;
                keyError = null;
                return new Reply(200, body, header(http, "ETag"), header(http, "Last-Modified"),
                        responseTime(received, header(http, "Age")));
            } catch (BlitzerDe.Wait | KeyExpired | RequestBudget.Deferred | InterruptedException e) {
                throw e;
            } catch (Exception e) {
                failures.incrementAndGet();
                last = e;
                // A 4xx other than 408 is not made better by asking again.
                String message = String.valueOf(e.getMessage());
                boolean permanent = message.startsWith("HTTP 4") && !message.startsWith("HTTP 408");
                if (permanent || attempt >= MAX_TRIES) throw e;
                long wait = Math.min(RETRY_MAX, RETRY_BASE << (attempt - 1)) + (long) (Math.random() * 250);
                logLimited(what + ": " + shortText(e) + ", again in " + wait + " ms");
                Thread.sleep(wait);
            } finally {
                if (http != null) http.disconnect();
            }
        }
        throw last != null ? last : new IOException(what + " failed");
    }

    /** RFC 9111 Age counts seconds spent in shared caches, not the age of a report. */
    static long responseTime(long receivedAt, String age) {
        if (age == null || age.trim().isEmpty()) return receivedAt;
        try {
            String digits = age.trim();
            for (int i = 0; i < digits.length(); i++) {
                if (digits.charAt(i) < '0' || digits.charAt(i) > '9') return 0;
            }
            long seconds = Long.parseLong(digits);
            if (seconds >= receivedAt / 1000) return 0;
            return receivedAt - 1000 * seconds;
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static byte[] read(InputStream in, long max) throws IOException {
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            long total = 0;
            for (int n; (n = is.read(buf)) > 0; ) {
                total += n;
                if (total > max) throw new IOException("answer too big");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    /** A cache lifetime with a little per-key jitter, so requests do not look machine-timed. */
    private static long ttl(long key) {
        long stagger = ((key ^ (key >>> 32)) * 997L & 0xffffL) % (JITTER_MS + 1);
        return MOBILE_TTL - stagger;
    }

    private static void logLimited(String message) {
        long now = System.currentTimeMillis();
        if (now - lastLogAt < 5_000L) return;
        lastLogAt = now;
        BlitzerDe.log(message);
    }

    private static volatile long lastLogAt;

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
                if (!BlitzerDe.hazardFamily(cam.code).equals(BlitzerDe.hazardFamily(web.code))) continue;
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

    private static boolean cacheCurrent(Context c) {
        String identity = APP_VERSION + "|" + APP_KEY;
        SharedPreferences p = prefs(c);
        return p.getInt(PREF_CACHE_VERSION, 0) == CACHE_VERSION && identity.equals(p.getString(PREF_APP_IDENTITY, ""));
    }

    /** Deletes the app's cached databases when this build's schema or the app identity changes. */
    static synchronized void ensureCacheVersion(Context c) {
        if (c == null) return;
        if (cacheCurrent(c)) return;
        String identity = APP_VERSION + "|" + APP_KEY;
        SharedPreferences p = prefs(c);
        synchronized (STATIC_LOCK) {
            if (staticDb != null) {
                staticDb.close();
                staticDb = null;
            }
            staticAt = 0;
            staticError = null;
            staticFile(c).delete();
            deleteMobileCaches(c);
        }
        p.edit().putInt(PREF_CACHE_VERSION, CACHE_VERSION).putString(PREF_APP_IDENTITY, identity)
                .remove(PREF_STATIC_AT).remove(PREF_STATIC_ETAG).remove(PREF_STATIC_MOD).apply();
        BlitzerDe.log("app: cache schema " + CACHE_VERSION + " for " + APP_VERSION + ", fresh files");
    }

    private static void deleteMobileCaches(Context c) {
        File[] files = c.getCacheDir().listFiles((d, n) -> n.startsWith("blitzer_app_mobile_"));
        if (files != null) for (File f : files) f.delete();
    }

    private static boolean staticFresh(Context c) {
        File f = staticFile(c);
        if (!f.isFile() || f.length() < 1024 || !isSqlite(f)) return false;
        long at = prefs(c).getLong(PREF_STATIC_AT, f.lastModified());
        return withinAge(at, System.currentTimeMillis(), STATIC_TTL);
    }

    private static boolean openStatic(Context c) {
        if (staticDb != null) return true;
        synchronized (STATIC_LOCK) {
            if (staticDb != null) return true;
            File f = staticFile(c);
            if (!f.isFile() || f.length() < 1024) return false;
            try {
                staticDb = SQLiteDatabase.openDatabase(f.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
                staticDb.rawQuery("PRAGMA busy_timeout=3000", null).close();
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
        if (c == null || !BlitzerDe.appSource() || !BlitzerDe.canDownload()) return;
        if (cacheCurrent(c) && staticFresh(c)) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now < staticRetryAt) return;
        if (!STATIC_BUSY.compareAndSet(false, true)) return;
        APP_WORK.execute(() -> {
            try {
                ensureCacheVersion(c);
                if (staticFresh(c)) return;
                downloadStatic(c);
                BlitzerDe.log("app: fixed database updated");
                BlitzerDe.MAIN.post(BlitzerDe::fixedReady);
            } catch (BlitzerDe.Wait | RequestBudget.Deferred pause) {
                long delay = pause instanceof BlitzerDe.Wait ? ((BlitzerDe.Wait) pause).waitMs : ((RequestBudget.Deferred) pause).ms;
                staticRetryAt = android.os.SystemClock.elapsedRealtime() + delay;
                staticError = pause.getMessage();
                BlitzerDe.MAIN.postDelayed(() -> {
                    if (BlitzerDe.canDownload()) prefetch(c);
                }, delay + 100);
            } catch (Throwable e) {
                staticError = shortText(e);
                staticRetryAt = android.os.SystemClock.elapsedRealtime() + STATIC_RETRY;
                BlitzerDe.log("app: fixed database: " + staticError);
            } finally {
                STATIC_BUSY.set(false);
            }
        });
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
        } catch (BlitzerDe.Wait | RequestBudget.Deferred pause) {
            throw pause;
        } catch (Throwable t) {
            staticError = shortText(t);
            staticRetryAt = android.os.SystemClock.elapsedRealtime() + STATIC_RETRY;
            BlitzerDe.log("app: fixed database: " + staticError);
            return false;
        } finally {
            STATIC_BUSY.set(false);
        }
    }

    private static void downloadStatic(Context c) throws Exception {
        File target = staticFile(c);
        File tmp = new File(c.getFilesDir(), "blitzer_app_static.sqlite.tmp");
        String etag = prefs(c).getString(PREF_STATIC_ETAG, null);
        String mod = prefs(c).getString(PREF_STATIC_MOD, null);
        if (!isSqlite(target)) {
            etag = null;   // a broken file must be fetched whole, not answered with 304
            mod = null;
        }
        Map<String, String> headers = new HashMap<>();
        if (etag != null && !etag.isEmpty()) headers.put("If-None-Match", etag);
        if (mod != null && !mod.isEmpty()) headers.put("If-Modified-Since", mod);
        Reply reply = request(STATIC_URL, "fixed database", headers, MAX_STATIC, 10_000, 120_000, RequestBudget.Lane.NEAR, null);
        if (reply.code == 304) {
            long now = System.currentTimeMillis();
            prefs(c).edit().putLong(PREF_STATIC_AT, now).apply();
            staticAt = now;
            staticError = null;
            return;
        }
        writeTemp(reply.body, tmp, MAX_STATIC);
        if (!isValidDb(tmp)) {
            tmp.delete();
            throw new IOException("fixed database failed its integrity check");
        }
        synchronized (STATIC_LOCK) {
            if (staticDb != null) {
                staticDb.close();
                staticDb = null;
            }
            replaceFile(tmp, target);
            indexStatic(c);
        }
        long now = System.currentTimeMillis();
        prefs(c).edit().putLong(PREF_STATIC_AT, now)
                .putString(PREF_STATIC_ETAG, reply.etag)
                .putString(PREF_STATIC_MOD, reply.lastModified).apply();
        staticAt = now;
        staticError = null;
        staticRetryAt = 0;
    }

    /** An index on the coordinates: the app's database has none, and a query would scan 195,000 rows. */
    private static void indexStatic(Context c) {
        SQLiteDatabase db = null;
        try {
            db = SQLiteDatabase.openDatabase(staticFile(c).getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE);
            db.rawQuery("PRAGMA journal_mode=WAL", null).close();
            db.rawQuery("PRAGMA busy_timeout=3000", null).close();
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
                Set<String> cols = columns(db, "blitzerstat");
                if (!cols.containsAll(java.util.Arrays.asList("lat", "long", "id", "type"))) {
                    staticError = "fixed database: required columns missing (" + cols + ")";
                    BlitzerDe.log("app: " + staticError);
                    return null;
                }
                StringBuilder q = new StringBuilder("SELECT lat, \"long\", id");
                q.append(cols.contains("spd") ? ", spd" : ", NULL AS spd");
                q.append(", type");
                q.append(cols.contains("street") ? ", street" : ", NULL AS street");
                q.append(", NULL AS count");   // keeps the optional columns at index 7, as in the mobile query
                List<String> optional = new ArrayList<>();
                for (String name : new String[]{"desc", "description", "info", "note", "traffic_heading", "created", "reported", "reported_at",
                        "confirm_date", "confirmed_at", "count"}) {
                    if (cols.contains(name)) {
                        optional.add(name);
                        q.append(", \"").append(name).append("\"");
                    }
                }
                q.append(" FROM blitzerstat WHERE lat>=? AND lat<=? AND \"long\">=? AND \"long\"<=?");
                cur = db.rawQuery(q.toString(), new String[]{num(s), num(n), num(w), num(e)});
                Map<Long, BlitzerDe.Cam> byId = new LinkedHashMap<>();
                long now = System.currentTimeMillis();
                int scanned = 0;
                while (cur.moveToNext()) {
                    if (++scanned > MAX_ROWS) throw new IOException("fixed database: more than " + MAX_ROWS + " rows in view");
                    try {
                        int type = (int) requiredInteger(cur, 4, -2, 255);
                        BlitzerDe.Cam cam = camera(requiredInteger(cur, 2, 0, (1L << 40) - 1),
                                requiredNumber(cur, 0), requiredNumber(cur, 1), type,
                                str(cur, 3), str(cur, 5), optionalInt(cur, optional, "count", 0), true);
                        if (cam == null) {
                            unknown("app:fixed:" + type);
                            continue;
                        }
                        cam.trafficHeading = NavigationModels.heading(strOptional(cur, optional, "traffic_heading"));
                        cam.desc = first(strOptional(cur, optional, "desc"), strOptional(cur, optional, "description"),
                                strOptional(cur, optional, "info"));
                        cam.reported = firstTime(now, curOptional(cur, optional, "reported"),
                                curOptional(cur, optional, "reported_at"), curOptional(cur, optional, "created"));
                        cam.confirmedAt = firstTime(now, curOptional(cur, optional, "confirm_date"),
                                curOptional(cur, optional, "confirmed_at"));
                        if (byId.putIfAbsent(cam.id, cam) == null) out.add(cam);
                    } catch (Throwable row) {
                        // A single malformed row never takes the rest of the database with it.
                        BlitzerDe.log("app: fixed row skipped: " + shortText(row));
                    }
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

    /** Cold start in a dead spot: publish locally available data before waiting
     * for the first HTTP request. This preview cannot mark a cell complete. */
    private static void preview(Context c, BlitzerDe.Work wk, List<BlitzerDe.Cam> fixed, Set<Long> touched) {
        long key = cell((wk.s + wk.n) / 2, (wk.w + wk.e) / 2);
        Snap old = SNAPS.get(key);
        if (old == null) {
            old = loadCachedMobile(c, key);
            if (old != null) {
                SNAPS.put(key, old);
                evictSnaps();
            }
        }
        long now = System.currentTimeMillis();
        if (old != null && reusable(old, now) && old.covers(wk.s, wk.w, wk.n, wk.e)) return;
        List<BlitzerDe.Cam> cached = new ArrayList<>(fixed);
        if (old != null) cached.addAll(mobileCams(wk.s, wk.w, wk.n, wk.e));
        if (cached.isEmpty() || wk.job.dropped) return;
        double[] r = {wk.s, wk.w, wk.n, wk.e};
        wk.job.complete = false;
        wk.job.hazardsComplete = !BlitzerDe.hasHazards(r);
        BlitzerDe.store(wk.job, Collections.singletonList(r), Collections.emptyList(), cached, touched, true);
        BlitzerDe.showPreview(wk.job, touched);
    }

    /**
     * Returns the oldest mobile answer time across the 0.2 degree cells, or zero unless their answers cover
     * the whole box. A box within one cell needs one request; a wider view or a route's far part needs several.
     */
    private static long ensureMobileForBox(Context c, double s, double w, double n, double e, BlitzerDe.Job job) throws Exception {
        long now = System.currentTimeMillis();
        for (Snap snap : SNAPS.values()) {
            if (reusable(snap, now) && snap.covers(s, w, n, e)) return snap.at;
        }
        long centre = cell((s + n) / 2, (w + e) / 2);
        double lat = ((centre >>> 32) + 0.5) * CELL - 90, lng = ((centre & 0xffffffffL) + 0.5) * CELL - 180;
        Snap first = ensureMobile(c, centre, lat, lng, job);
        now = System.currentTimeMillis();
        if (first != null && reusable(first, now) && first.covers(s, w, n, e)) return first.at;
        long y0 = (long) Math.floor((s + 90) / CELL), y1 = (long) Math.floor((n + 90) / CELL - 1e-9);
        long x0 = (long) Math.floor((w + 180) / CELL), x1 = (long) Math.floor((e + 180) / CELL - 1e-9);
        if (y1 < y0 || x1 < x0 || (y1 - y0 + 1) * (x1 - x0 + 1) > 16) return 0;
        long oldest = Long.MAX_VALUE;
        for (long y = y0; y <= y1; y++) {
            for (long x = x0; x <= x1; x++) {
                double cy = (y + 0.5) * CELL - 90, cx = (x + 0.5) * CELL - 180;
                double cs = cy - CELL / 2, cw = cx - CELL / 2, cn = cy + CELL / 2, ce = cx + CELL / 2;
                boolean covered = false;
                for (Snap snap : SNAPS.values()) {
                    if (reusable(snap, now) && snap.covers(cs, cw, cn, ce)) {
                        oldest = Math.min(oldest, snap.at);
                        covered = true;
                        break;
                    }
                }
                if (covered) continue;
                long key = cell(cy, cx);
                Snap snap = key == centre ? first : ensureMobile(c, key, cy, cx, job);
                now = System.currentTimeMillis();
                if (snap == null || !reusable(snap, now) || !snap.covers(cs, cw, cn, ce)) oldest = 0;
                else oldest = Math.min(oldest, snap.at);
            }
        }
        return oldest == Long.MAX_VALUE ? 0 : oldest;
    }

    /** A stable key for a snapshot's box, used only for the jittered lifetime. */
    private static long snapKey(Snap snap) {
        return cell((snap.s + snap.n) / 2, (snap.w + snap.e) / 2);
    }

    private static Snap ensureMobile(Context c, long key, double lat, double lng, BlitzerDe.Job job) throws Exception {
        Snap old = SNAPS.get(key);
        long now = System.currentTimeMillis();
        if (old != null && reusable(old, now)) return old;
        if (old == null) {
            old = loadCachedMobile(c, key);
            if (old != null) {
                SNAPS.put(key, old);
                evictSnaps();
                if (reusable(old, now)) return old;
            }
        }
        Object lock = MOBILE_LOCKS.forKey(key);
        synchronized (lock) {
            now = System.currentTimeMillis();
            Snap again = SNAPS.get(key);
            if (again != null && reusable(again, now)) return again;
            Snap before = again != null ? again : old;
            try {
                Snap snap = downloadMobile(c, key, lat, lng, job);
                if (snap.generation != GENERATION) return old;
                try {
                    // What came and what was confirmed since the area's last answer: the times the app's rows lack.
                    boolean previous = before != null && before.intact && before.generation == snap.generation;
                    if (snap.intact) AppHistory.observe(previous ? before.cams : null, previous ? before.at : 0, snap.cams, snap.at, lat, lng);
                } catch (Throwable t) {
                    logLimited("app: history: " + shortText(t));
                }
                SNAPS.put(key, snap);
                evictSnaps();
                mobileError = snap.intact ? null : BlitzerDe.t("nicht alles geladen", "not all loaded");
                return snap;
            } catch (BlitzerDe.Wait | KeyExpired | RequestBudget.Deferred | InterruptedException wait) {
                throw wait;
            } catch (Throwable t) {
                mobileError = LoadDiagnostics.reason(t);
                logLimited("app: mobile " + t.getClass().getSimpleName());
                return before != null && before.generation == GENERATION
                        && withinAge(before.at, now, MOBILE_MAX_AGE) ? before : null;
            }
        }
    }

    private static File mobileCacheFile(Context c, long key) {
        return new File(c.getCacheDir(), "blitzer_app_mobile_v2_" + Long.toHexString(key) + ".sqlite");
    }

    private static Snap loadCachedMobile(Context c, long key) {
        File f = mobileCacheFile(c, key);
        if (!f.isFile() || f.length() < 1024) return null;
        long at = f.lastModified();
        long now = System.currentTimeMillis();
        if (at > now || now - at > MOBILE_MAX_AGE || !isValidDb(f)) {
            f.delete();
            return null;
        }
        try {
            double lat = ((key >>> 32) + 0.5) * CELL - 90, lng = ((key & 0xffffffffL) + 0.5) * CELL - 180;
            boolean[] intact = {true};
            return new Snap(at, parseMobile(f, intact), lat - CELL / 2, lng - CELL / 2,
                    lat + CELL / 2, lng + CELL / 2, GENERATION, intact[0]);
        } catch (Throwable t) {
            f.delete();
            return null;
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
            Context c = App.context();
            if (c != null) mobileCacheFile(c, oldestKey).delete();
        }
    }

    private static List<BlitzerDe.Cam> mobileCams(double s, double w, double n, double e) {
        List<Snap> snaps = new ArrayList<>(SNAPS.values());
        Collections.sort(snaps, (a, b) -> Long.compare(b.at, a.at));   // the newest wins for a point in both
        Map<Long, BlitzerDe.Cam> best = new HashMap<>();
        Set<String> positions = new HashSet<>();
        long now = System.currentTimeMillis();
        for (Snap snap : snaps) {
            if (snap.generation != GENERATION || snap.at > now || now - snap.at > MOBILE_MAX_AGE) continue;
            for (BlitzerDe.Cam cam : snap.cams) {
                if (cam.lat < s || cam.lat > n || cam.lng < w || cam.lng > e) continue;
                // Prefer the fresh home snapshot, even if a neighbour sent a conflicting
                // copy later. This must agree with the snapshot used by currentMobile().
                Snap home = SNAPS.get(cell(cam.lat, cam.lng));
                if (home != null && home != snap && home.generation == GENERATION && home.at <= now
                        && (home.at >= snap.at || withinAge(home.at, now, BlitzerDe.GREEN_MS))) continue;
                // Never overwrite the newest ID with an older location. A hazard and a camera
                // can occupy the same spot and must survive the position de-duplication.
                if (best.containsKey(cam.id)) continue;
                String position = cam.code + ":" + Math.round(cam.lat * 1e6) + "," + Math.round(cam.lng * 1e6);
                if (positions.add(position)) best.put(cam.id, cam);
            }
        }
        List<BlitzerDe.Cam> out = new ArrayList<>(best.size());
        for (BlitzerDe.Cam cam : best.values()) out.add(decorate(cam));
        return out;
    }

    /**
     * A mobile row with what is known beyond the app's database: this phone's times (AppHistory) and the website's
     * details where they were fetched (BlitzerDe.withTwin). The row as it is when either fails.
     */
    static BlitzerDe.Cam decorate(BlitzerDe.Cam cam) {
        try {
            return BlitzerDe.withTwin(AppHistory.apply(cam));
        } catch (Throwable t) {
            return cam;
        }
    }

    private static Snap downloadMobile(Context c, long key, double lat, double lng, BlitzerDe.Job job) throws Exception {
        int generation = GENERATION;
        Reply reply = request(mobileUrl(c, lat, lng), "mobile", null, MAX_MOBILE, 8_000, 15_000, lane(job), job);
        long at = reply.receivedAt;
        Snap previous = SNAPS.get(key);
        if (!withinAge(at, System.currentTimeMillis(), MOBILE_TTL)
                || previous != null && previous.generation == generation && previous.at > at)
            throw new IOException("mobile database: stale HTTP response");
        File cache = mobileCacheFile(c, key);
        File tmp = new File(c.getCacheDir(), "blitzer_app_mobile_" + Long.toHexString(key) + ".tmp");
        writeTemp(reply.body, tmp, MAX_MOBILE);
        if (!isValidDb(tmp)) {
            tmp.delete();
            throw new IOException("mobile database failed its integrity check");
        }
        try {
            boolean[] intact = {true};
            List<BlitzerDe.Cam> cams = parseMobile(tmp, intact);
            if (generation != GENERATION || job.dropped) throw new InterruptedException("source changed");
            noteReach(lat, lng, cams);
            if (intact[0]) {
                replaceFile(tmp, cache);
                if (!cache.setLastModified(at)) cache.delete();
            } else tmp.delete();
            try {
                Messradar.observe(at, lat, lng, cams, intact[0]);
            } catch (Throwable ignored) {
                // Optional statistics must never delay or invalidate the live answer.
            }
            return new Snap(at, cams,
                    lat - CELL / 2, lng - CELL / 2, lat + CELL / 2, lng + CELL / 2, generation, intact[0]);
        } catch (Throwable t) {
            tmp.delete();
            throw t;
        }
    }

    private static List<BlitzerDe.Cam> parseMobile(File f, boolean[] intact) throws Exception {
        List<BlitzerDe.Cam> out = new ArrayList<>();
        SQLiteDatabase db = SQLiteDatabase.openDatabase(f.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
        Cursor cur = null;
        try {
            db.rawQuery("PRAGMA busy_timeout=3000", null).close();
            Set<String> cols = columns(db, "blitzermob");
            if (!cols.containsAll(java.util.Arrays.asList("lat", "long", "id", "type"))) {
                throw new IOException("mobile database: required columns missing (" + cols + ")");
            }
            StringBuilder q = new StringBuilder("SELECT lat, \"long\", id");
            q.append(cols.contains("spd") ? ", spd" : ", NULL AS spd");
            q.append(", type");
            q.append(cols.contains("street") ? ", street" : ", NULL AS street");
            q.append(cols.contains("count") ? ", count" : ", NULL AS count");
            List<String> optional = new ArrayList<>();
            for (String name : new String[]{"desc", "description", "info", "note", "traffic_heading", "created", "reported", "reported_at",
                    "confirm_date", "confirmed_at"}) {
                if (cols.contains(name)) {
                    optional.add(name);
                    q.append(", \"").append(name).append("\"");
                }
            }
            q.append(" FROM blitzermob");
            cur = db.rawQuery(q.toString(), null);
            Map<Long, BlitzerDe.Cam> byId = new LinkedHashMap<>();
            long now = System.currentTimeMillis();
            int scanned = 0;
            Set<Long> conflicts = new HashSet<>();
            while (cur.moveToNext()) {
                if (++scanned > MAX_ROWS) throw new IOException("mobile database: more than " + MAX_ROWS + " rows");
                try {
                    int type = (int) requiredInteger(cur, 4, -2, 255);
                    BlitzerDe.Cam cam = camera(requiredInteger(cur, 2, 0, (1L << 40) - 1),
                            requiredNumber(cur, 0), requiredNumber(cur, 1), type,
                            str(cur, 3), str(cur, 5), confirmations(cur, 6), false);
                    if (cam == null) {
                        intact[0] = false;
                        unknown("app:mobile:" + type);
                        continue;
                    }
                    cam.trafficHeading = NavigationModels.heading(strOptional(cur, optional, "traffic_heading"));
                    cam.desc = first(strOptional(cur, optional, "desc"), strOptional(cur, optional, "description"),
                            strOptional(cur, optional, "info"));
                    cam.reported = firstTime(now, curOptional(cur, optional, "reported"),
                            curOptional(cur, optional, "reported_at"), curOptional(cur, optional, "created"));
                    cam.confirmedAt = firstTime(now, curOptional(cur, optional, "confirm_date"),
                            curOptional(cur, optional, "confirmed_at"));
                    if (conflicts.contains(cam.id)) continue;
                    BlitzerDe.Cam old = byId.get(cam.id);
                    if (old == null) {
                        byId.put(cam.id, cam);
                    } else if (old.reported > 0 && cam.reported > 0 && old.reported != cam.reported) {
                        if (cam.reported > old.reported) byId.put(cam.id, cam);
                    } else if (!old.code.equals(cam.code) || Math.abs(old.lat - cam.lat) >= .00001
                            || Math.abs(old.lng - cam.lng) >= .00001 || old.vmax != cam.vmax
                            || old.trafficHeading != cam.trafficHeading) {
                        // No reliable ordering of two contradictory records. Neither can
                        // justify an alert or make this snapshot a complete negative sample.
                        intact[0] = false;
                        byId.remove(cam.id);
                        conflicts.add(cam.id);
                    } else if (cam.confirmations > old.confirmations || (cam.confirmations == old.confirmations
                            && cam.confirmedAt > old.confirmedAt)) byId.put(cam.id, cam);
                } catch (RuntimeException row) {
                    if (intact[0]) BlitzerDe.log("app: malformed mobile row skipped");
                    intact[0] = false;
                }
            }
            out.addAll(byId.values());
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

    static String session(Context c) {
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
            case 12: return "112";                        // section start (the app's mobile section code)
            case 13: return "113";                        // section end (rare)
            case 14: return "114";                        // tunnel (rare)
            case 15: return "115";                        // no overtaking (rare)
            case 99: return "5";                          // alcohol
            default: return null;
        }
    }

    /**
     * "Teilst. - Katharinenstraße": the app marks a semi-stationary camera (a trailer) in the street's words, not in
     * its type. The abbreviation only with its dot -- a "Teilstraße" is a street.
     */
    private static final java.util.regex.Pattern TRAILER = java.util.regex.Pattern.compile(
            "^\\s*(?:teilst\\.|teilstation(?:ä|ae)r\\w*)\\s*(?:[-–—:]\\s*)?",
            java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
    /** Any other such mark ("Xyz. - Straße"): written to the log once, to learn what else the app puts there. */
    private static final java.util.regex.Pattern MARK = java.util.regex.Pattern.compile(
            "^\\s*([A-Za-zÄÖÜäöüß]{2,12}\\.)\\s*[-–—]\\s+\\S");
    private static final Set<String> MARKS = Collections.synchronizedSet(new LinkedHashSet<>());

    /** Whether the app's street words mark a trailer ("Teilst. - ..."). */
    static boolean trailerMark(String street) {
        return street != null && TRAILER.matcher(street).find();
    }

    /** The street without the app's trailer mark: "Teilst. - Katharinenstraße" -> "Katharinenstraße". */
    static String withoutMark(String street) {
        if (street == null) return "";
        String s = street.trim();
        java.util.regex.Matcher m = TRAILER.matcher(s);
        return m.find() ? s.substring(m.end()).trim() : s;
    }

    /**
     * A row of the app's database as the patch's camera; null for a type not known here. Confirmed: a fixed camera
     * always (as on the website); a mobile row only with at least one confirmation -- being in the app's list says it
     * is there, not that anyone confirmed it.
     */
    static BlitzerDe.Cam camera(long id, double lat, double lng, int type, String spd, String street, int count, boolean fixed) {
        String code = codeOf(type, fixed);
        if (code == null || !validCoord(lat, lng)) return null;
        String where = street == null ? "" : street.trim();
        if (trailerMark(where)) {
            where = withoutMark(where);
            // A mobile speed camera the app calls semi-stationary is Blitzer.de's trailer; a fixed row keeps its kind.
            if (!fixed && "1".equals(code)) code = "ts";
        } else {
            java.util.regex.Matcher mark = MARK.matcher(where);
            if (mark.find() && MARKS.size() < 30 && MARKS.add(mark.group(1))) BlitzerDe.log("app: street mark '" + mark.group(1) + "'");
        }
        int group = BlitzerDe.groupFor(code, BlitzerDe.F_ALL);
        if (group < 0) return null;
        int vmax = number(spd, 0);
        if (vmax < 0 || vmax > 300) vmax = 0;   // 0: unknown; no real limit is above 300
        count = Math.max(0, Math.min(1_000_000, count));
        // The app's ids are its own; a source bit keeps the fixed and the mobile ones apart, and both from the website's.
        long source = fixed ? (1L << 41) : (1L << 42);
        long camId = BlitzerDe.FLAG | source | (id & ((1L << 40) - 1));
        BlitzerDe.Cam cam = new BlitzerDe.Cam(camId, lat, lng, code, vmax, 0, fixed || count > 0, where, group);
        cam.confirmations = count;
        return cam;
    }

    // ---- the app's own request limit, and the state for Diagnose ------------------------------------

    static String mapDetails(String url) throws Exception {
        Reply reply=request(url,"details",Collections.singletonMap("Accept","application/json, text/plain, */*"),
                MAX_EXTRA,8000,15000,RequestBudget.Lane.DETAIL,null);
        return new String(reply.body,StandardCharsets.UTF_8).trim();
    }

    static void acquireDetail() throws Exception {
        BUDGET.acquire(RequestBudget.Lane.DETAIL, null);
    }

    static void sourceChanged() {
        GENERATION++;
        requested = null;
        extraError = null;
        FIXED_ROWS.clear();
        SNAPS.clear();
        EXTRAS.clear();
        IN_PROGRESS.clear();
        mobileError = null;
        staticRetryAt = 0;
        keyError = null;
        // Mobile files are already scoped to this source and schema. Preserve
        // them for offline starts, subject to the same age checks on read.
        staticError = null;
        lastSuccessAt = 0;
        hits.set(0);
        misses.set(0);
        // HTTP limits survive a source switch.
    }

    /** For the card and Diagnose: the app key's state, so 401/403 does not look like a random network error. */
    static String keyError() {
        return keyError;
    }

    static boolean keyExpired() {
        return keyError != null;
    }

    static String diagnostics(long now) {
        long newest = 0;
        for (Snap snap : SNAPS.values()) if (snap.generation == GENERATION) newest = Math.max(newest, snap.at);
        int hit = hits.get(), total = hit + misses.get();
        return BlitzerDe.t("Letzter HTTP-Erfolg ", "Last HTTP success ") + LoadDiagnostics.age(lastSuccessAt, now)
                + BlitzerDe.t(" · neueste Mobilzelle ", " · newest mobile cell ") + LoadDiagnostics.age(newest, now)
                + "\n" + BlitzerDe.t("App-Anfragen in 5 min ", "App requests in 5 min ")
                + BUDGET.size(android.os.SystemClock.elapsedRealtime()) + "/" + RequestBudget.LIMIT
                + BlitzerDe.t(" · Fehler insgesamt ", " · total failures ") + failures.get()
                + "\n" + BlitzerDe.t("Kartencache ", "Map cache ") + hit + "/" + total
                + (total == 0 ? "" : " (" + (100L * hit / total) + " %)")
                + BlitzerDe.t(" · fortsetzbare Gebiete ", " · resumable areas ") + IN_PROGRESS.size()
                + (extraError == null ? "" : "\n" + BlitzerDe.t("Kartenzusätze", "Map details") + " " + extraError);
    }

    static String status(Context c) {
        long now = System.currentTimeMillis();
        long at = staticAt;
        if (at == 0) at = prefs(c).getLong(PREF_STATIC_AT, 0);
        String fixed = at > 0 ? BlitzerDe.span(now - at) + BlitzerDe.t(" alt", " old")
                : STATIC_BUSY.get() ? BlitzerDe.t("lädt", "loading") : BlitzerDe.t("nicht geladen", "not loaded");
        StringBuilder b = new StringBuilder(BlitzerDe.t("App-Daten: fest ", "app data: fixed ")).append(fixed)
                .append(BlitzerDe.t(", mobil ", ", mobile ")).append(SNAPS.size()).append(BlitzerDe.t(" Gebiete", " areas"));
        if (keyError != null) b.append(" · ").append(keyError);
        else if (mobileError != null) b.append(" · ").append(mobileError);
        else if (at == 0 && staticError != null) b.append(" · ").append(staticError);
        if (extraError != null) b.append(" · ").append(BlitzerDe.t("Kartenzusätze", "Map details")).append(" ").append(extraError);
        if (lastSuccessAt > 0) b.append(" · ").append(BlitzerDe.t("zuletzt ", "last ")).append(BlitzerDe.span(now - lastSuccessAt));
        b.append(" · ").append(requests.get()).append(BlitzerDe.t(" Anfragen, ", " requests, ")).append(failures.get())
                .append(BlitzerDe.t(" Fehler", " failures"));
        if (unknownCount > 0) b.append(" · ").append(unknownCount).append(BlitzerDe.t(" unbekannte Typen", " unknown types"));
        return b.toString();
    }

    // Aggregate reach is used locally by AppHistory. Never sample database rows for a shared log.
    /**
     * How far the farthest row of a mobile answer lies from where it was asked, against the corner of its cell: an
     * answer that reaches less than the corner leaves the cell's corners to the neighbours' answers.
     */
    private static void noteReach(double lat, double lng, List<BlitzerDe.Cam> cams) {
        try {
            double far = 0;
            for (BlitzerDe.Cam cam : cams) far = Math.max(far, BlitzerDe.metres(lat, lng, cam.lat, cam.lng));
            if (cams.size() >= 10) AppHistory.reach(far);
        } catch (Throwable ignored) {
        }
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

    private static Set<String> columns(SQLiteDatabase db, String table) {
        Set<String> out = new LinkedHashSet<>();
        Cursor cur = null;
        try {
            cur = db.rawQuery("PRAGMA table_info(" + table + ")", null);
            while (cur.moveToNext()) out.add(cur.getString(1).toLowerCase(Locale.ROOT));
        } finally {
            if (cur != null) cur.close();
        }
        return out;
    }

    /** SQLite's getDouble/getLong silently turn NULL and malformed strings into zero.
     * Reject them explicitly. Zero is itself a legitimate coordinate. */
    private static double requiredNumber(Cursor c, int i) {
        double n;
        switch (c.getType(i)) {
            case Cursor.FIELD_TYPE_FLOAT:
            case Cursor.FIELD_TYPE_INTEGER:
                n = c.getDouble(i);
                break;
            case Cursor.FIELD_TYPE_STRING:
                n = Double.parseDouble(c.getString(i).trim());
                break;
            default:
                throw new IllegalArgumentException("missing numeric column");
        }
        if (!Double.isFinite(n)) throw new IllegalArgumentException("non-finite number");
        return n;
    }

    private static long requiredInteger(Cursor c, int i, long min, long max) {
        double n = requiredNumber(c, i);
        if (n < min || n > max || n != Math.rint(n)) throw new IllegalArgumentException("invalid integer");
        return (long) n;
    }

    private static String str(Cursor c, int i) {
        try {
            return c.isNull(i) ? "" : c.getString(i);
        } catch (Throwable t) {
            return "";
        }
    }

    private static int confirmations(Cursor c, int i) {
        try {
            return c.isNull(i) ? 0 : (int) requiredInteger(c, i, 0, 1_000_000);
        } catch (RuntimeException invalid) {
            return 0;
        }
    }

    private static int intAt(Cursor c, int i) {
        try {
            return c.isNull(i) ? 0 : c.getInt(i);
        } catch (Throwable t) {
            return number(str(c, i), 0);
        }
    }

    private static int optionalIndex(List<String> optional, String name) {
        int i = optional.indexOf(name);
        return i < 0 ? -1 : 7 + i;
    }

    private static String strOptional(Cursor c, List<String> optional, String name) {
        int i = optionalIndex(optional, name);
        return i < 0 ? "" : str(c, i);
    }

    private static String curOptional(Cursor c, List<String> optional, String name) {
        int i = optionalIndex(optional, name);
        return i < 0 || c.isNull(i) ? null : str(c, i);
    }

    private static int optionalInt(Cursor c, List<String> optional, String name, int fallback) {
        int i = optionalIndex(optional, name);
        return i < 0 ? fallback : intAt(c, i);
    }

    private static String first(String... values) {
        if (values != null) for (String v : values) if (v != null && !v.trim().isEmpty()) return v.trim();
        return "";
    }

    private static long firstTime(long now, String... values) {
        if (values != null) for (String v : values) {
            long t = parseTime(v, now);
            if (t > 0) return t;
        }
        return 0;
    }

    /**
     * A timestamp from an app column in any form the app or its map uses: epoch seconds/milliseconds, "HH:mm",
     * ISO-8601 (with Z or an offset), "yyyy-MM-dd HH:mm:ss", "dd.MM.yyyy HH:mm" and date-only forms. Berlin time
     * unless the value names its zone; 0 when it is not a time.
     */
    static long parseTime(String raw, long now) {
        if (raw == null) return 0;
        String v = raw.trim();
        if (v.isEmpty() || v.startsWith("0000")) return 0;
        try {
            if (v.matches("\\d{10,13}")) {
                long n = Long.parseLong(v);
                return n < 100_000_000_000L ? n * 1000L : n;
            }
            if (v.matches("\\d{1,2}:\\d{2}")) {
                Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("Europe/Berlin"));
                cal.setTimeInMillis(now);
                cal.setLenient(false);
                String[] hm = v.split(":");
                cal.set(Calendar.HOUR_OF_DAY, Integer.parseInt(hm[0]));
                cal.set(Calendar.MINUTE, Integer.parseInt(hm[1]));
                cal.set(Calendar.SECOND, 0);
                cal.set(Calendar.MILLISECOND, 0);
                long t = cal.getTimeInMillis();
                if (t > now + 12 * 3600_000L) cal.add(Calendar.DAY_OF_MONTH, -1);
                return cal.getTimeInMillis();
            }
            String[] patterns = {"yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss",
                    "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd", "dd.MM.yyyy HH:mm:ss", "dd.MM.yyyy HH:mm", "dd.MM.yyyy"};
            for (String pattern : patterns) {
                try {
                    SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.ROOT);
                    f.setLenient(false);
                    f.setTimeZone(TimeZone.getTimeZone(pattern.contains("XXX") ? "UTC" : "Europe/Berlin"));
                    java.text.ParsePosition pos = new java.text.ParsePosition(0);
                    Date d = f.parse(v, pos);
                    if (d != null && pos.getIndex() == v.length()) return d.getTime();
                } catch (Exception ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    /** A number from an app column: decimal comma, surrounding text, nulls; [fallback] when it is not one. */
    static int number(String raw, int fallback) {
        if (raw == null) return fallback;
        String v = raw.trim().replace(',', '.');
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("-?\\d+(?:\\.\\d+)?").matcher(v);
        if (!m.find()) return fallback;
        try {
            return (int) Math.round(Double.parseDouble(m.group()));
        } catch (Throwable t) {
            return fallback;
        }
    }

    static boolean validCoord(double lat, double lng) {
        return !Double.isNaN(lat) && !Double.isInfinite(lat) && !Double.isNaN(lng) && !Double.isInfinite(lng)
                && lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180;
    }

    /** Writes the answer beside the target first; the old database stays usable until the new one is checked. */
    private static void writeTemp(byte[] body, File tmp, long max) throws IOException {
        if (body == null || body.length == 0) throw new IOException("empty answer");
        if (body.length > max) throw new IOException("answer too big");
        File parent = tmp.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("cannot create " + parent);
        try (OutputStream os = new FileOutputStream(tmp)) {
            os.write(body);
            os.flush();
        }
    }

    private static void replaceFile(File tmp, File target) throws IOException {
        if (!tmp.renameTo(target)) {
            target.delete();
            if (!tmp.renameTo(target)) {
                tmp.delete();
                throw new IOException("cannot replace " + target);
            }
        }
    }

    /** The SQLite header and a quick integrity check: a truncated or corrupt download is never used. */
    private static boolean isValidDb(File f) {
        if (!isSqlite(f)) return false;
        SQLiteDatabase db = null;
        Cursor cur = null;
        try {
            db = SQLiteDatabase.openDatabase(f.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY);
            cur = db.rawQuery("PRAGMA integrity_check", null);
            return cur.moveToFirst() && "ok".equalsIgnoreCase(cur.getString(0));
        } catch (Throwable t) {
            return false;
        } finally {
            if (cur != null) cur.close();
            if (db != null) try {
                db.close();
            } catch (Throwable ignored) {
            }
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
        unknownCount++;
        if (first) BlitzerDe.log("app: unknown type " + code);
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
