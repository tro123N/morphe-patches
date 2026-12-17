package io.github.tro123n.blitzer;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What Blitzer.de draws over Maps' map itself, at the points Maps' own projection gives (the camera comes with Maps'
 * tile source, Pins.camera), so it sits where Maps would draw it:
 *
 * - the closures' red lines, between their two ⛔ -- always (Maps' own line helper is not there in every session);
 * - while navigating, the pins: Maps' navigation map stops drawing personal places -- our
 *   pins are Maps' personal places -- once zoomed out past the building outlines. Meanwhile Maps gets none of them
 *   (Pins.withPins), so no pin shows twice; without navigation Maps draws the pins as before.
 *
 * The projection runs on a thread of its own, once a frame while the map moves (Maps' camera answers under a lock of
 * its renderer, which the main thread should not wait for); the main thread only draws the last result, in the
 * overlay of the map's surface's parent: above the map, below Maps' buttons and cards.
 */
final class NavPins {
    private NavPins() {}

    /** At most this many pins are projected a frame (the nearest), and drawn. */
    private static final int MAX_PROJECTED = 700, MAX_DRAWN = 160;
    /** At most this many closures are drawn, and this many of their points projected a frame. */
    private static final int MAX_LINES = 150, MAX_LINE_POINTS = 6000;
    /**
     * Without a projected frame for this long, Maps draws the pins (and lines) again. Not sooner: handing them back and
     * forth makes Maps lay out all its places anew each time, and the pins blink out meanwhile.
     */
    private static final long STALE_MS = 6000;
    /** A brief projection glitch may skip a few frames. Hide detached symbols well
     * before handing ownership back to Maps, which would rebuild all its labels. */
    private static final long FRAME_GRACE_MS = 450;
    private static long statsAt;

    interface Projection {
        boolean screen(double lat, double lng, float[] out);
    }

    /** Published as a unit so the worker can never mix two layouts or two windows. */
    static final class Area {
        final int left, top, width, height;
        Area(int x, int y, int w, int h) { left=x; top=y; width=w; height=h; }
    }

    // A renderer lock can also block the worker, so expire the last painted
    // positions on the main looper. Only one timer per burst of visible frames.
    private static final java.util.concurrent.atomic.AtomicBoolean expiry =
            new java.util.concurrent.atomic.AtomicBoolean();
    private static void watchFrame() {
        if (expiry.compareAndSet(false,true)) BlitzerDe.MAIN.postDelayed(NavPins::expire,FRAME_GRACE_MS);
    }

    private static void expire() {
        expiry.set(false);
        Frame f=frame;
        if (f==Frame.EMPTY || f.n+f.segs+f.dots==0) return;
        long remaining=FRAME_GRACE_MS-(SystemClock.uptimeMillis()-okAt);
        if (remaining<=0 || f.area!=area || !hostShown || !Gps.visible()) invalidateHost();
        else if (expiry.compareAndSet(false,true)) BlitzerDe.MAIN.postDelayed(NavPins::expire,remaining);
    }

    private static volatile Area area;
    private static boolean current(Frame f) {
        long age=SystemClock.uptimeMillis()-okAt;
        return f!=Frame.EMPTY && f.area!=null && f.area==area && Gps.visible() && hostShown
                && age>=0 && age<FRAME_GRACE_MS;
    }

    // ---- from the patch -------------------------------------------------------------------

    private static volatile WeakReference<Object> camera = new WeakReference<>(null);
    private static volatile boolean running;

    /** From Maps' tile source (any thread, often): the map's camera. */
    static void camera(Object c) {
        if (c == null) return;
        if (camera.get() != c) camera = new WeakReference<>(c);
        if (!running && Gps.visible() && wanted()) kick();
    }

    // ---- what goes on ---------------------------------------------------------------------

    private static volatile boolean drawing, linesDrawing, replacesNative;
    private static volatile boolean recoveryLogged;
    private static volatile long okAt;
    private static volatile String state = "aus";
    private static volatile Frame frame = Frame.EMPTY;

    /** Always honour the navigation switch. On the ordinary map, the second path
     * needs both a failed native label handshake and a known camera projection. */
    static boolean wantPins() {
        return BlitzerDe.ON && BlitzerDe.MAP && (Gps.navigatingNow()
                ? BlitzerDe.NAV_PINS : camera.get()!=null && Pins.fallback());
    }

    static boolean exclusive() {
        return replacesNative && Gps.navigatingNow();
    }

    /**
     * Whether the closures' lines should be drawn over the map: only when Maps' map engine cannot draw them itself
     * (drawn over the map they lag a frame behind it and lie over its labels).
     */
    static boolean wantLines() {
        return BlitzerDe.ON && BlitzerDe.MAP && BlitzerDe.CLOSURE_LINES && (BlitzerDe.HAZARDS & BlitzerLines.closureBit()) != 0
                && BlitzerLines.hooked() && !BlitzerLines.onMapReady();
    }

    static boolean wanted() {
        return wantPins() || wantLines() || Messradar.wanted();
    }

    /** Whether the overlay is handling pin taps now. */
    static boolean drawing() {
        return drawing;
    }

    /** Whether the closures' lines are drawn over the map now (Maps' line helper then draws none). */
    static boolean linesDrawing() {
        return linesDrawing;
    }

    /** For the recording. */
    static String state() {
        return state;
    }

    /** Maps' map camera, as last seen by its tile source (PinTaps projects with it); null before. */
    static Object cameraNow() {
        return camera.get();
    }

    private static final int[] HOST_AT = new int[2];

    /**
     * Main thread: what the pin drawn over the navigation map at window point [wx], [wy] is (its round head, where a
     * finger lands on it; the nearest on top), or null.
     */
    static Object pinAt(float wx, float wy) {
        Frame f = frame;
        ViewGroup h = host.get();
        boolean live=drawing && wantPins() && f.n>0;
        boolean radar=f.dots>0 && f.revision==Messradar.revision() && Messradar.wanted();
        if ((!live && !radar) || h==null || !h.isShown() || !current(f)) return null;
        h.getLocationInWindow(HOST_AT);
        float d = density;
        Object best = null;
        float bestD = Float.MAX_VALUE;
        // Drawn far to near: the last drawn lies on top.
        for (int i = live ? f.n - 1 : -1; i >= 0; i--) {
            float s = f.s[i];
            boolean model = f.models[i] != null && MODELS;
            float cx = HOST_AT[0] + f.x[i], cy = HOST_AT[1] + f.y[i] - (model ? 10 : 21) * d * s;
            float r = (model ? 26 : 24) * d * s;
            float dx = wx - cx, dy = wy - cy, dd = dx * dx + dy * dy;
            if (dd <= r * r && dd < bestD) {
                bestD = dd;
                best = f.what[i];
            }
        }
        if(best==null && radar) for(int i=0;i<f.dots;i++) {
            RadarMarker marker=f.radar[i];
            float dist=marker.touch(wx-HOST_AT[0],wy-HOST_AT[1],d);
            if(dist<bestD) { bestD=dist; best=marker.point; }
        }
        return best;
    }

    // ---- the thread -----------------------------------------------------------------------

    private static Handler worker;
    private static Choreographer choreographer;
    private static boolean queued, delayed;   // worker thread only

    private static synchronized void ensureThread() {
        if (worker != null) return;
        HandlerThread t = new HandlerThread("blitzer-navpins");
        t.setDaemon(true);
        t.start();
        worker = new Handler(t.getLooper());
        worker.post(() -> choreographer = Choreographer.getInstance());
    }

    /** [r] on the overlay's thread, where Maps' camera may be asked (PinTaps: which pin a finger landed on). */
    static void onWorker(Runnable r) {
        ensureThread();
        worker.post(r);
    }

    /** Something changed (navigation, a setting, Maps came to the front): look again. Any thread. */
    static void kick() {
        if (!running && !Gps.visible()) return;
        try {
            ensureThread();
            worker.post(NavPins::wake);
        } catch (Throwable t) {
            BlitzerDe.log("navpins: " + t);
        }
    }

    /**
     * For FrameRate, counted over a second: frames the map's picture changed in, the screen's frames (vsyncs), and
     * ticks that came by the clock instead of a frame (the map standing still: then the screen's rate is not known).
     */
    private static int mapFrames, vsyncs, timed;
    private static long countedSince;

    private static final Choreographer.FrameCallback FRAME = time -> {
        vsyncs++;
        tick();
    };
    private static final Runnable LATER = () -> {
        timed++;
        tick();
    };

    private static void count(long now, boolean drawn) {
        // A gap (the map off the screen, nothing drawn over it): counting starts anew.
        if (countedSince == 0 || now - countedSince > 2500) {
            countedSince = now;
            mapFrames = vsyncs = timed = 0;
        }
        if (drawn) mapFrames++;
        long span = now - countedSince;
        if (span < 1000) return;
        float map = mapFrames * 1000f / span;
        float screen = timed == 0 ? vsyncs * 1000f / span : -1;
        FrameRate.measured(map, screen);
        mapFrames = vsyncs = timed = 0;
        countedSince = now;
    }

    /** Clear the layer without waiting for a vsync when the screen switches off.
     * Returning from the background should not wait for a slow surface retry. */
    private static void wake() {
        boolean visible=Gps.visible();
        if(queued && (delayed || !visible)) {
            worker.removeCallbacks(LATER);
            if(choreographer!=null) choreographer.removeFrameCallback(FRAME);
            queued=delayed=false;
        }
        if(!visible) {
            if(running) tick();
        } else schedule();
    }

    /** Worker thread: the next frame. */
    private static void schedule() {
        if (queued) return;
        queued = true;
        running = true;
        if (choreographer != null) choreographer.postFrameCallback(FRAME);
        else worker.post(LATER);
    }

    /** Worker thread: in [ms], not at the next frame (the map stands still, or is not on the screen). */
    private static void scheduleIn(long ms) {
        if (queued) return;
        queued = true;
        running = true;
        delayed=true;
        worker.postDelayed(LATER, ms);
    }

    private static long hostAskedAt, candidatesAt, failedAt, movedAt;
    private static int failedInRow;
    private static boolean lastPins, lastModels;

    /** Worker thread, once a frame while the map moves (ten times a second while it stands, once off the screen). */
    private static void tick() {
        queued=delayed=false;
        long now = SystemClock.uptimeMillis();
        boolean want = false, pins = false, lines = false, moved = false;
        try {
            pins = wantPins();
            lines = wantLines();
            boolean radar = Messradar.wanted();
            want = Gps.visible() && (pins || lines || radar) && (failedAt==0 || now - failedAt > 10_000);
            if (want) {
                if (hostAskedAt==0 || now - hostAskedAt > 1000) {
                    hostAskedAt = now;
                    BlitzerDe.MAIN.post(NavPins::ensureHost);
                }
                boolean renderModels=pins && MODELS && Gps.navigatingNow();
                if (hostShown && (pins!=lastPins || renderModels!=lastModels || radarRevision!=Messradar.revision()
                        || now - candidatesAt > 1000 || candidates.isEmpty() && closures.isEmpty() && !radar && now - candidatesAt > 250)) {
                    candidatesAt = now;
                    lastPins=pins;
                    lastModels=renderModels;
                    candidates = pins ? candidates(renderModels) : Collections.emptyList();
                    closures = lines ? closures() : Collections.emptyList();
                    try {
                        radarRevision=Messradar.revision();
                        forecasts = radar ? Messradar.nearby(centre()) : Collections.emptyList();
                        nativeLabels = !pins && !forecasts.isEmpty() ? BlitzerDe.pinnedCams() : Collections.emptyList();
                    } catch (RuntimeException unavailable) {
                        forecasts = Collections.emptyList();
                        nativeLabels = Collections.emptyList();
                    }
                    moved = true;   // new things to draw
                }
                if (hostShown) {
                    int r = project(pins, lines, moved || frame==Frame.EMPTY);
                    if (r >= 0) okAt = SystemClock.uptimeMillis();
                    if (r > 0 && !moved) movedAt = now;
                    count(now, r > 0 && !moved);
                }
            } else {
                state = !BlitzerDe.ON ? "aus" : !Gps.navigatingNow() ? "aus (keine Navigation, keine Linien)" : "aus (Einstellung)";
            }
            failedInRow = 0;
        } catch (Throwable t) {
            // One frame Maps' camera could not be asked (it changes zoom or tilt, its map is set up anew): the pins
            // drawn last stay, and the next frame asks again. Only failing again and again for a while (40 frames in
            // a row) is it given a rest of 10 s -- the pins then go back to Maps.
            if (++failedInRow >= 40) {
                failedAt = now;
                failedInRow = 0;
            }
            state = "Fehler: " + t;
            if (failedInRow <= 1) BlitzerDe.log("navpins: " + t);
        }
        if ((!want || !hostShown || now - okAt >= FRAME_GRACE_MS) && frame != Frame.EMPTY) {
            frame = Frame.EMPTY;
            Messradar.visible = 0;
            invalidateHost();
        }
        if(!want) {
            lastPins=lastModels=hostShown=false;
            hostAskedAt=okAt=candidatesAt=0;
            candidates=Collections.emptyList();
            closures=Collections.emptyList();
            forecasts=Collections.emptyList();
            nativeLabels=Collections.emptyList();
            radarRevision=-1;
        }
        boolean ok = want && hostShown && okAt>0 && now - okAt < STALE_MS;
        boolean draw = ok && pins, drawLines = ok && lines;
        boolean exclusive=draw && Gps.navigatingNow();
        if (draw!=drawing || replacesNative!=exclusive) {
            boolean refresh=replacesNative!=exclusive;
            replacesNative=exclusive;
            drawing=draw;
            if (!draw) models.clear();
            String message=exclusive?"navpins: pins over the navigation map":
                    draw?"navpins: recovering missing map labels":"navpins: pins back to Maps";
            if (Trace.on()) Trace.event(message);
            BlitzerDe.log(message);
            if(refresh) Pins.refresh();
            invalidateHost();
        }
        if (drawLines != linesDrawing) {
            linesDrawing = drawLines;
            if (Trace.on()) Trace.event(drawLines ? "navpins: draws the closures' lines" : "navpins: closures' lines stopped");
            BlitzerLines.update();
        }
        if (!want) {
            running = false;
            return;
        }
        if (!hostShown) scheduleIn(1000);   // Maps not on the screen (navigating in the background): once a second
        else if (exclusive || now - movedAt < 1500) schedule();
        else scheduleIn(100);
    }

    // ---- what is drawn --------------------------------------------------------------------

    /** A pin to draw: where, its symbol, its ring colour, how much it matters (cameras first). */
    private static final class Cand {
        final double lat, lng;
        final String text;
        final int color, rank;
        /** As in the card: its symbol (Icons; -1: none, the classic pin then), its disc's colour, its limit (0: none). */
        final int glyph, disc, limit;
        /** On your route ahead but for the other carriageway (as the card leaves it out): drawn faint. */
        boolean away;
        int model = -1;
        double course = Double.NaN;
        /** What it is: a Blitzer.de camera or hazard (a tap shows its details). */
        final Object what;
        /** A camera or police of any kind (Blitzer.de's): drawn larger (CAMERA_SCALE). */
        final boolean camera;

        Cand(double lat, double lng, String text, int color, int rank, Object what, int glyph, int disc, int limit) {
            this.lat = lat; this.lng = lng; this.text = text; this.color = color; this.rank = rank; this.what = what;
            this.glyph = glyph; this.disc = disc; this.limit = limit;
            camera = what instanceof BlitzerDe.Cam && !((BlitzerDe.Cam) what).hazard();
        }
    }

    /**
     * How the pins look while navigating: 0 as in the card (its symbol on a disc in its kind's colour, the limit as a
     * small road sign beside it -- the card and the map alike), 1 as before (a ring in a colour, the limit or emoji in it).
     */
    static volatile int LOOK;
    static volatile boolean MODELS = true;
    private static final NavigationModels models = new NavigationModels();
    /** Whether the card looks dark now (BlitzerBanner): the discs in the card's shades for it. */
    static volatile boolean dark;

    private static int radarRevision;
    private static List<RadarFeed.Point> forecasts = Collections.emptyList();
    private static List<BlitzerDe.Cam> nativeLabels = Collections.emptyList();
    private static volatile List<Cand> candidates = Collections.emptyList();
    /** The closures' stretches near the view: lat, lng, lat, lng ... each. */
    private static volatile List<double[]> closures = Collections.emptyList();
    private static final Map<Long, double[]> DECODED = new HashMap<>();   // worker thread only

    /** The map's cameras and hazards, nearest to the camera first. */
    private static List<Cand> candidates(boolean renderModels) {
        List<Cand> out = new ArrayList<>();
        try {
            boolean dk = dark;
            // The route ahead, for what the card leaves out as being for the other carriageway: faint on the map too.
            BlitzerDe.Route r = BlitzerDe.routeLive() ? BlitzerDe.route() : null;
            double from = r == null ? 0 : Math.max(0, BlitzerWarn.progressOn(r));
            boolean sides = r != null && Direction.active();
            for (BlitzerDe.Cam c : BlitzerDe.mapCams()) {
                int glyph = CardBrain.glyphOf(c);
                int disc = Look.categoryColor(CardBrain.category(glyph), dk);
                int limit = !c.hazard() && c.vmax > 0 ? c.vmax : 0;
                int rank = c.hazard() ? 1 : glyph == Icons.CAMERA_MOBILE ? 4 : 3;
                Cand k = new Cand(c.lat, c.lng, BlitzerDe.pinSymbol(c), BlitzerDe.pinColor(c), rank, c, glyph, disc, limit);
                if (renderModels) {
                    k.model = StreetModels.kind(glyph, c.code);
                    Double along = r == null || k.model < 0 ? null : r.along.get(c.id);
                    if (along != null) k.course = BlitzerWarn.bearingAt(r, along);
                }
                if (sides && !c.hazard()) {
                    Double along = r.along.get(c.id);
                    if (along != null && along >= from && along - from < 8000
                            && Direction.otherSide(c, BlitzerWarn.bearingAt(r, along))) k.away = true;
                }
                out.add(k);
            }
        } catch (Throwable t) {
            // The lists changed while read: the last ones stay a second longer.
            return candidates;
        }
        double[] at = centre();
        if (at != null) {
            final double lat = at[0], lng = at[1], k = Math.cos(Math.toRadians(lat));
            Collections.sort(out, (x, y) -> Double.compare(sq(x, lat, lng, k), sq(y, lat, lng, k)));
        }
        // Match nearby points once per candidate refresh, never per animation frame. Use only loaded roads.
        if (renderModels && !out.isEmpty()) {
            Roads.Graph g = Roads.graph();
            double travel = NavigationModels.travel();
            for (int i = 0; i < Math.min(96, out.size()); i++) {
                Cand c = out.get(i);
                if (c.model >= 0) c.course = NavigationModels.course((BlitzerDe.Cam) c.what, g, c.course, travel);
            }
        }
        return out;
    }

    /** The closures near the view, as their stretches (decoded once each). */
    private static List<double[]> closures() {
        List<double[]> out = new ArrayList<>();
        try {
            if (DECODED.size() > 600) DECODED.clear();
            for (BlitzerDe.Cam c : BlitzerDe.closuresNear(MAX_LINES)) {
                double[] p = DECODED.get(c.id);
                if (p == null) {
                    p = BlitzerDe.decodePolyline(c.line);
                    DECODED.put(c.id, p);
                }
                if (p.length >= 4) out.add(p);
            }
        } catch (Throwable t) {
            return closures;
        }
        return out;
    }

    private static double sq(Cand c, double lat, double lng, double k) {
        double dy = c.lat - lat, dx = (c.lng - lng) * k;
        return dx * dx + dy * dy;
    }

    /** Where the map looks (its camera), else where you are. */
    private static double[] centre() {
        BlitzerDe.View v = BlitzerDe.viewNow();
        if (v != null) return new double[]{v.lat, v.lng, v.zoom};
        double[] g = BlitzerDe.gpsPosition();
        return g == null ? null : new double[]{g[0], g[1], 15};
    }

    private static final int[] SIZES = new int[2];
    private static final float[] POINT = new float[2];
    private static final float[] LAST = new float[6];
    private static double anchorLat = Double.NaN, anchorLng;
    private static float[] px = new float[MAX_PROJECTED], py = new float[MAX_PROJECTED];
    private static int[] pi = new int[MAX_PROJECTED];

    /**
     * Worker thread: the pins and lines projected with Maps' camera now. -1 when there is no camera or surface yet,
     * 0 when the map stood still (nothing drawn anew), 1 when drawn anew.
     */
    private static int project(boolean pins, boolean lines, boolean changed) {
        Object cam = camera.get();
        if (cam == null) {
            state = "wartet auf Maps' Kamera";
            return -1;
        }
        Object proj = Pins.projection(cam);
        if (proj == null) {
            state = "keine Projektion (Patch?)";
            return -1;
        }
        Area bounds=area;
        if (bounds==null || bounds.width <= 0 || bounds.height <= 0) {
            state = "wartet auf die Kartenfläche";
            return -1;
        }
        SIZES[0] = SIZES[1] = 0;
        Pins.sizes(proj, SIZES);
        return projectFrame(pins, lines, changed, bounds, SIZES[0], SIZES[1],
                (lat,lng,out) -> Pins.screen(proj, lat, lng, out));
    }

    /** Worker only. Points are measured in projection pixels and scaled to this exact surface. */
    static int projectFrame(boolean pins, boolean lines, boolean changed, Area bounds,
                            float a, float b, Projection proj) {
        int sw=bounds.width, sh=bounds.height;
        changed |= bounds != frame.area;

        if (a <= 0 || b <= 0 || !Float.isFinite(a) || !Float.isFinite(b) || sw <= 0 || sh <= 0) {
            state = "Projektion ohne Größe";
            return -1;
        }
        // Which of the two is the width: the pair with the surface's shape.
        double shape = (double) sw / sh;
        float pw, ph;
        if (Math.abs(a / b - shape) <= Math.abs(b / a - shape)) { pw = a; ph = b; } else { pw = b; ph = a; }
        float sx = sw / pw, sy = sh / ph, left = bounds.left, top = bounds.top;
        float d = density, margin = 40 * d;

        double[] at = centre();
        double lat0 = 0, lng0 = 0, k = 1, zoom = 15;
        if (at != null) {
            lat0 = at[0]; lng0 = at[1]; k = Math.cos(Math.toRadians(lat0)); zoom = at[2];
        }
        // Did the map move? Two fixed points' places against the last frame's (the view's own centre stays in the
        // middle of the screen, so a point of the world is taken, kept until it is far off the screen).
        if (at != null) {
            if (Double.isNaN(anchorLat)) { anchorLat = lat0; anchorLng = lng0; changed = true; }
            boolean okA = proj.screen(anchorLat, anchorLng, POINT);
            float ax = POINT[0], ay = POINT[1];
            boolean okB = okA && proj.screen(anchorLat + 0.01, anchorLng + 0.01, POINT);
            float bx = POINT[0], by = POINT[1];
            if (!okA || !okB || Math.abs(ax - pw / 2) > 3 * pw || Math.abs(ay - ph / 2) > 3 * ph) {
                anchorLat = lat0;
                anchorLng = lng0;
                changed = true;
            }
            ax *= sx; bx *= sx; ay *= sy; by *= sy;
            boolean same = !changed && near(ax, LAST[0]) && near(ay, LAST[1]) && near(bx, LAST[2]) && near(by, LAST[3])
                    && LAST[4] == sw && LAST[5] == sh;
            LAST[0] = ax; LAST[1] = ay; LAST[2] = bx; LAST[3] = by; LAST[4] = sw; LAST[5] = sh;
            if (same && !models.pending) return 0;
        }

        double metresPerDp = 156543.03 * Math.max(0.2, k) / Math.pow(2, Math.max(2, zoom));

        // The closures' lines: their points, a few dp apart at this zoom, joined where both ends are on the screen side.
        float[] segs = new float[0];
        int nsegs = 0;
        List<double[]> stretches = lines ? closures : Collections.emptyList();
        if (!stretches.isEmpty()) {
            double step = metresPerDp * 3 / 111_320.0;   // in degrees of latitude
            double step2 = step * step;
            float[] buf = new float[256];
            int points = 0;
            for (double[] p : stretches) {
                if (points > MAX_LINE_POINTS) break;
                boolean have = false;
                float lx = 0, ly = 0;
                double klat = Math.cos(Math.toRadians(p[0]));
                double plat = Double.NaN, plng = Double.NaN;
                for (int i = 0; i + 1 < p.length; i += 2) {
                    boolean last = i + 3 >= p.length;
                    if (!last && !Double.isNaN(plat)) {
                        double dy = p[i] - plat, dx = (p[i + 1] - plng) * klat;
                        if (dx * dx + dy * dy < step2) continue;
                    }
                    plat = p[i]; plng = p[i + 1];
                    points++;
                    if (!proj.screen(p[i], p[i + 1], POINT)) {
                        have = false;
                        continue;
                    }
                    float x = left + POINT[0] * sx, y = top + POINT[1] * sy;
                    if (!Float.isFinite(x) || !Float.isFinite(y)) {
                        have = false;
                        continue;
                    }
                    if (have && !offSameSide(lx, ly, x, y, left - margin, top - margin, left + sw + margin, top + sh + margin)) {
                        if (nsegs * 4 + 4 > buf.length) buf = java.util.Arrays.copyOf(buf, buf.length * 2);
                        buf[nsegs * 4] = lx; buf[nsegs * 4 + 1] = ly; buf[nsegs * 4 + 2] = x; buf[nsegs * 4 + 3] = y;
                        nsegs++;
                    }
                    lx = x; ly = y;
                    have = true;
                }
            }
            segs = buf;
        }

        // The pins: only what could be on the screen, within a distance that grows as the map zooms out.
        List<Cand> list = pins ? candidates : Collections.emptyList();
        int n = 0;
        if (!list.isEmpty()) {
            double radius = at == null ? 1e9 : Math.max(3000, metresPerDp * 5000) / 111_320.0;
            double r2 = radius * radius;
            for (int i = 0, size = list.size(); i < size && n < MAX_PROJECTED; i++) {
                Cand c = list.get(i);
                // The list was sorted at its previous centre. A pan may bring
                // the tail into view before the next candidate refresh.
                if (at != null && sq(c, lat0, lng0, k) > r2) continue;
                if (!proj.screen(c.lat, c.lng, POINT)) continue;
                float x = left + POINT[0] * sx, y = top + POINT[1] * sy;
                if (!Float.isFinite(x) || !Float.isFinite(y) || x < left - margin || x > left + sw + margin || y < top - margin || y > top + sh + margin) continue;
                px[n] = x; py[n] = y; pi[n] = i; n++;
            }
        }
        // Native labels also need clearance. Reserve their anchors without
        // ever painting a second copy, only while a forecast is in range.
        int reserved=n;
        if (!pins && zoom>=13 && !forecasts.isEmpty() && !nativeLabels.isEmpty()) {
            double radius=Math.max(3000,metresPerDp*5000)/111_320.0;
            for (BlitzerDe.Cam c:nativeLabels) {
                if (reserved>=MAX_PROJECTED) break;
                double dy=c.lat-lat0,dx=(c.lng-lng0)*k;
                if (at!=null && dx*dx+dy*dy>radius*radius) continue;
                if (!proj.screen(c.lat,c.lng,POINT)) continue;
                float x=left+POINT[0]*sx, y=top+POINT[1]*sy;
                if (!(x>=left-margin && x<=left+sw+margin && y>=top-margin && y<=top+sh+margin)) continue;
                px[reserved]=x;
                py[reserved++]=y;
            }
        }
        if (n > 0 && lastModels) models.begin(proj, at, sx, sy);
        else models.clear();
        if (bounds != area) return -1;
        publish(list, n, reserved, d, segs, nsegs, proj, bounds, sx, sy, zoom);
        long now=SystemClock.uptimeMillis();
        if (!changed && now - statsAt < 1000) return 1;
        statsAt=now;
        state = String.format(Locale.ROOT, "%s%s (Projektion %.0fx%.0f, Fläche %dx%d)",
                pins ? "Pins " + frame.n + " von " + list.size() + ", 3D " + models.count : "ohne Pins",
                lines ? ", Linien " + stretches.size() + " (" + nsegs + " Abschnitte)" : ", Linien aus", pw, ph, sw, sh);
        return 1;
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < 0.25f;
    }

    /** Whether a segment lies wholly beside the box (left of it, right, above or below): it cannot be seen. */
    private static boolean offSameSide(float x0, float y0, float x1, float y1, float l, float t, float r, float b) {
        return (x0 < l && x1 < l) || (x0 > r && x1 > r) || (y0 < t && y1 < t) || (y0 > b && y1 > b);
    }

    /** Worker thread: the projected pins thinned out where they crowd (cameras first, the nearest first), drawn far to near. */
    private static void publish(List<Cand> list, int n, int reserved, float d, float[] segs, int nsegs,
                                Projection proj, Area bounds, float sx, float sy, double zoom) {
        int left=bounds.left, top=bounds.top, sw=bounds.width, sh=bounds.height;
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        final List<Cand> l = list;
        java.util.Arrays.sort(order, (x, y) -> {
            Cand a = l.get(pi[x]), b = l.get(pi[y]);
            int r = Integer.compare(b.away ? 0 : b.rank, a.away ? 0 : a.rank);
            return r != 0 ? r : Float.compare(py[y], py[x]);
        });
        float[] fx = new float[Math.min(n, MAX_DRAWN)], fy = new float[fx.length], fs = new float[fx.length];
        String[] text = new String[fx.length];
        int[] color = new int[fx.length], glyph = new int[fx.length], disc = new int[fx.length], limit = new int[fx.length];
        boolean[] away = new boolean[fx.length];
        Object[] what = new Object[fx.length];
        Bitmap[] images = new Bitmap[fx.length];
        int m = 0;
        float base = BADGE_DP * d;
        for (int o = 0; o < n && m < fx.length; o++) {
            int i = order[o];
            float x = px[i], y = py[i];
            // Far up the tilted map (near the horizon) a little smaller.
            float depth = sh > 0 ? Math.max(0f, Math.min(1f, (y - top) / sh)) : 1f;
            Cand c = l.get(pi[i]);
            float s = Gps.navigatingNow() ? (0.62f + 0.38f * depth) * (c.camera ? CAMERA_SCALE : 1f) : .90f;
            float gap = base * s * (MODELS && c.model >= 0 ? 1.22f : .85f);
            boolean free = true;
            for (int j = 0; j < m; j++) {
                float dx = fx[j] - x, dy = fy[j] - y;
                float g = Math.max(gap, base * fs[j] * (images[j] != null ? 1.22f : .85f));
                if (dx * dx + dy * dy < g * g) { free = false; break; }
            }
            if (!free) continue;
            if (MODELS && c.model >= 0) images[m] = models.view(c.model, c.course);
            fx[m] = x; fy[m] = y; fs[m] = s; text[m] = c.text; color[m] = c.color; what[m] = c.what;
            glyph[m] = c.glyph; disc[m] = c.disc; limit[m] = c.limit; away[m] = c.away; m++;
        }
        // Far (small y) first, so the near ones lie on top.
        Integer[] draw = new Integer[m];
        for (int i = 0; i < m; i++) draw[i] = i;
        final float[] yy = fy;
        java.util.Arrays.sort(draw, (x, y) -> Float.compare(yy[x], yy[y]));
        Frame f = new Frame(m, segs, nsegs, bounds);
        for (int i = 0; i < m; i++) {
            int j = draw[i];
            f.models[i] = images[j];
            f.x[i] = fx[j]; f.y[i] = fy[j]; f.s[i] = fs[j]; f.text[i] = text[j]; f.color[i] = color[j]; f.what[i] = what[j];
            f.glyph[i] = glyph[j]; f.disc[i] = disc[j]; f.limit[i] = limit[j]; f.away[i] = away[j];
        }
        models.finish();
        // Forecasts use the current projection, below actual pins and outside their collision boxes.
        if (zoom >= 13 && radarRevision==Messradar.revision() && Messradar.wanted() && !forecasts.isEmpty()) {
            f.radar=new RadarMarker[18];
            f.revision=radarRevision;
            for (RadarFeed.Point point : forecasts) {
                if (f.dots >= f.radar.length) break;
                if (!proj.screen(point.lat, point.lon, POINT)) continue;
                float x = left + POINT[0]*sx, y = top + POINT[1]*sy;
                if (!(x > left+11*d && x < left+sw-11*d && y > top+12*d && y < top+sh-12*d)) continue;
                String label=RadarMarker.label(point,zoom,Messradar.numbers);
                float width=RadarMarker.width(label,d);
                // Face inwards by default, then try the other side, then just the clock.
                float towards=x<left+sw/2f?width:-width;
                attempts: for(int k=width==0?2:0;k<3;k++) {
                    float offset=k==0?towards:k==1?-towards:0;
                    float a=x+Math.min(0,offset), b=x+Math.max(0,offset);
                    if(a<left+11*d || b>left+sw-11*d) continue;
                    for (int i=0; i<reserved; i++) {
                        if(px[i]>a-48*d && px[i]<b+48*d && Math.abs(y-py[i])<76*d) continue attempts;
                    }
                    for(int i=0;i<f.dots;i++) {
                        RadarMarker other=f.radar[i];
                        if(other.right()>a-26*d && other.left()<b+26*d && Math.abs(y-other.y)<26*d) continue attempts;
                    }
                    f.radar[f.dots++]=new RadarMarker(point,x,y,k==2?"":label,offset);
                    break;
                }
            }
        }
        Messradar.visible=f.dots;
        okAt = SystemClock.uptimeMillis();
        frame = f;
        if (f.n+f.segs+f.dots>0) watchFrame();
        invalidateHost();
    }

    private static final class Frame {
        static final Frame EMPTY = new Frame(0, new float[0], 0, null);
        final Area area;
        final int n, segs;
        int dots;
        int revision;
        RadarMarker[] radar;
        final float[] x, y, s, seg;
        final String[] text;
        final int[] color, glyph, disc, limit;
        final boolean[] away;
        final Object[] what;
        final Bitmap[] models;

        Frame(int n, float[] seg, int segs, Area area) {
            this.area = area;
            this.n = n;
            x = new float[n]; y = new float[n]; s = new float[n];
            text = new String[n];
            color = new int[n];
            glyph = new int[n];
            disc = new int[n];
            limit = new int[n];
            away = new boolean[n];
            what = new Object[n];
            models = new Bitmap[n];
            this.seg = seg;
            this.segs = segs;
        }
    }

    // ---- the map's surface (main thread) --------------------------------------------------

    private static volatile WeakReference<ViewGroup> host = new WeakReference<>(null);
    private static WeakReference<View> surface = new WeakReference<>(null);
    private static WeakReference<View> observedSurface = new WeakReference<>(null);
    private static volatile boolean hostShown;
    private static volatile float density = 2.75f;
    private static final Layer LAYER = new Layer();

    private static final View.OnLayoutChangeListener SURFACE_LAYOUT =
            (v,l,t,r,b,ol,ot,or,ob) -> {
                if (surface.get()!=v || !Gps.visible() || !wanted()) return;
                ViewGroup parent=host.get();
                if (parent!=null && v.getParent()==parent) align(v,parent,false);
            };

    /** Main thread only. A replacement surface with identical size still has a
     * new projection and must never inherit the old surface's tap targets. */
    private static void align(View s, ViewGroup parent, boolean replaced) {
        LAYER.setBounds(0,0,parent.getWidth(),parent.getHeight());
        int x=Math.round(s.getX())-parent.getScrollX(), y=Math.round(s.getY())-parent.getScrollY();
        int w=s.getWidth(), h=s.getHeight();
        Area old=area;
        if(!replaced && old!=null && old.left==x && old.top==y && old.width==w && old.height==h) return;
        area=new Area(x,y,w,h);
        parent.postInvalidateOnAnimation();
        if (hostShown) kick();
    }

    /** Main thread: the map's surface found (the largest SurfaceView or TextureView), the layer in its parent's overlay. */
    private static void ensureHost() {
        try {
            Activity a = BlitzerBanner.mapsNow();
            if (a == null || !Gps.visible() || !wanted()) {
                hostShown = false;
                return;
            }
            density = a.getResources().getDisplayMetrics().density;
            View s = surface.get(), previous=observedSurface.get();
            if (s == null || !s.isAttachedToWindow() || !s.isShown() || s.getRootView() != a.getWindow().getDecorView()) {
                s = largestSurface(a.getWindow().getDecorView(), null);
                surface = new WeakReference<>(s);
            }
            if (s != previous) {
                observedSurface = new WeakReference<>(s);
                if (previous != null) previous.removeOnLayoutChangeListener(SURFACE_LAYOUT);
                if (s != null) s.addOnLayoutChangeListener(SURFACE_LAYOUT);
            }
            if (s == null || !(s.getParent() instanceof ViewGroup)) {
                hostShown = false;
                state = "keine Kartenfläche gefunden";
                return;
            }
            ViewGroup parent = (ViewGroup) s.getParent();
            ViewGroup old = host.get();
            if (old != parent) {
                if (old != null) old.getOverlay().remove(LAYER);
                parent.getOverlay().add(LAYER);
                host = new WeakReference<>(parent);
                if (Trace.on()) Trace.event("navpins: drawn over " + s.getClass().getName() + " " + s.getWidth() + "x" + s.getHeight()
                        + " in " + parent.getClass().getName());
            }
            align(s,parent,s!=previous || old!=parent);
            boolean before=hostShown;
            hostShown = parent.isShown() && parent.getWindowVisibility() == View.VISIBLE;
            if(hostShown && !before) kick();
        } catch (Throwable t) {
            hostShown = false;
            BlitzerDe.log("navpins host: " + t);
        }
    }

    /** Main thread: the map's surface in [a] (the largest SurfaceView or TextureView), or null when none is shown. */
    static View mapSurface(Activity a) {
        View s = surface.get();
        if (s == null || !s.isAttachedToWindow() || !s.isShown() || s.getRootView() != a.getWindow().getDecorView()) {
            s = largestSurface(a.getWindow().getDecorView(), null);
            if (s != null) surface = new WeakReference<>(s);
        }
        return s;
    }

    private static View largestSurface(View v, View best) {
        if ((v instanceof SurfaceView || v instanceof TextureView) && v.isShown() && v.getWidth() > 0 && v.getHeight() > 0) {
            if (best == null || (long) v.getWidth() * v.getHeight() > (long) best.getWidth() * best.getHeight()) best = v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) best = largestSurface(g.getChildAt(i), best);
        }
        return best;
    }

    private static void invalidateHost() {
        ViewGroup h = host.get();
        if (h != null) h.postInvalidateOnAnimation();
    }

    // ---- drawing (main thread) ------------------------------------------------------------

    /** A pin's size: its round head, in dp. */
    private static final float BADGE_DP = 28;
    /** Cameras' and police's pins while navigating: this much larger (the setting; hazards and closures stay). */
    static volatile float CAMERA_SCALE = 1.5f;
    static final float[] CAMERA_SCALES = {1f, 1.5f, 1.9f};

    private static final class Layer extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF dst = new RectF();
        private final Map<String, Badge> badges = new HashMap<>();

        private final Paint sign = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint forecast = new Paint(Paint.ANTI_ALIAS_FLAG);

        Layer() {
            sign.setTextAlign(Paint.Align.CENTER);
            sign.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeCap(Paint.Cap.ROUND);
            edge.setColor(0xFF7F1D1D);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setColor(BlitzerLines.COLOUR);
        }

        @Override
        public void draw(Canvas canvas) {
            Frame f = frame;
            if (!current(f)) return;
            if (f.segs > 0 && linesDrawing && wantLines()) {
                // The closed stretch: red with a dark edge, under the pins.
                edge.setStrokeWidth(7.5f * density);
                line.setStrokeWidth(5f * density);
                canvas.drawLines(f.seg, 0, f.segs * 4, edge);
                canvas.drawLines(f.seg, 0, f.segs * 4, line);
            }
            if(f.dots>0 && f.revision==Messradar.revision() && Messradar.wanted()) {
                for(int i=0;i<f.dots;i++) f.radar[i].draw(canvas,forecast,density);
            }
            if (f.n == 0 || !drawing || !wantPins()) return;
            if(!recoveryLogged && !Gps.navigatingNow()) {
                recoveryLogged=true;
                BlitzerDe.log("navpins: fallback drew "+f.n+" projected pins");
            }
            boolean card = LOOK == 0;
            for (int i = 0; i < f.n; i++) {
                if (MODELS && f.models[i] != null) {
                    float side = 52 * density * f.s[i], x = f.x[i], y = f.y[i] - side * StreetModels.FOOT;
                    int alpha = f.away[i] ? 110 : 255;
                    dst.set(x - side/2, y, x + side/2, y + side);
                    paint.setAlpha(alpha);
                    canvas.drawBitmap(f.models[i], null, dst, paint);
                    if (f.limit[i] > 0) {
                        float r = .166f * side;
                        x += .308f * side;
                        y += r;
                        sign.setColor((alpha << 24) | 0xd63032);
                        canvas.drawCircle(x,y,r,sign);
                        sign.setColor((alpha << 24) | 0xffffff);
                        canvas.drawCircle(x,y,.81f*r,sign);
                        sign.setColor((alpha << 24) | 0x141b23);
                        sign.setTextSize((f.limit[i] >= 100 ? .85f : 1.1f)*r);
                        canvas.drawText(String.valueOf(f.limit[i]), x, y-(sign.ascent()+sign.descent())/2, sign);
                    }
                    continue;
                }
                Badge b = card && f.glyph[i] >= 0 ? cardBadge(f.glyph[i], f.disc[i], f.limit[i]) : badge(f.text[i], f.color[i]);
                if (b == null) continue;
                float s = f.s[i];
                float w = b.bitmap.getWidth() * s, h = b.bitmap.getHeight() * s;
                float tip = b.tip * s;
                dst.set(f.x[i] - w / 2, f.y[i] - tip, f.x[i] + w / 2, f.y[i] - tip + h);
                paint.setAlpha(f.away[i] ? 110 : 255);
                canvas.drawBitmap(b.bitmap, null, dst, paint);
            }
        }

        private Badge badge(String text, int color) {
            String key = text + "|" + color;
            Badge b = badges.get(key);
            if (b == null) {
                if (badges.size() > 96) badges.clear();
                b = Badge.make(text == null ? "" : text, color, density);
                badges.put(key, b);
            }
            return b;
        }

        /** The card's look: [glyph] on a disc of [disc], with [limit] (above 0) as a small road sign beside it. */
        private Badge cardBadge(int glyph, int disc, int limit) {
            String key = "c" + glyph + "|" + disc + "|" + limit;
            Badge b = badges.get(key);
            if (b == null) {
                if (badges.size() > 96) badges.clear();
                b = Badge.card(glyph, disc, limit, density);
                badges.put(key, b);
            }
            return b;
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** One pin's picture: a white round head with a coloured ring and the symbol, a short point below. */
    private static final class Badge {
        final Bitmap bitmap;
        /** From the picture's top to the point's tip, in pixels: the tip sits on the place. */
        final float tip;

        private Badge(Bitmap bitmap, float tip) {
            this.bitmap = bitmap;
            this.tip = tip;
        }

        static Badge make(String text, int color, float d) {
            float size = BADGE_DP * d, ring = 2.5f * d, point = 7 * d, pad = 3 * d;
            int w = Math.round(size + 2 * pad), h = Math.round(size + point + 2 * pad);
            Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            float cx = w / 2f, cy = pad + size / 2f, r = size / 2f;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            // The point, under the head.
            Path tail = new Path();
            tail.moveTo(cx - 5.5f * d, cy + r - 4 * d);
            tail.lineTo(cx + 5.5f * d, cy + r - 4 * d);
            tail.lineTo(cx, cy + r + point);
            tail.close();
            p.setColor(color);
            p.setShadowLayer(2 * d, 0, 0.8f * d, 0x66000000);
            c.drawPath(tail, p);
            c.drawCircle(cx, cy, r, p);
            p.clearShadowLayer();
            p.setColor(0xFFFFFFFF);
            c.drawCircle(cx, cy, r - ring, p);
            // The symbol (a speed limit's number, an emoji), as large as fits.
            Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
            t.setTextAlign(Paint.Align.CENTER);
            boolean digits = !text.isEmpty() && Character.isDigit(text.charAt(text.length() - 1));
            t.setColor(digits ? 0xFF202124 : 0xFF000000);
            if (digits) t.setTypeface(Typeface.DEFAULT_BOLD);
            float ts = (digits ? 12.5f : 15f) * d, room = 2 * (r - ring) - 4 * d;
            t.setTextSize(ts);
            while (ts > 6 * d && t.measureText(text) > room) {
                ts -= 0.5f * d;
                t.setTextSize(ts);
            }
            Paint.FontMetrics fm = t.getFontMetrics();
            c.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2, t);
            return new Badge(bm, cy + r + point);
        }

        /**
         * As the card draws it: the symbol on a disc in its kind's colour, edged white, with a short point below (its tip
         * on the place, the head where the classic one's is); the limit as a round road sign at its upper right.
         */
        static Badge card(int glyph, int disc, int limit, float d) {
            float size = BADGE_DP * d, rim = 2.2f * d, point = 7 * d, pad = 3 * d;
            float r = size / 2f, sign = limit > 0 ? size * 0.7f : 0f;
            // The sign's middle: up and to the right of the head's, overlapping its edge.
            float sx = r * 0.86f, sy = -r * 0.62f;
            float half = Math.max(r, limit > 0 ? sx + sign / 2f : 0f) + pad;
            float top = Math.max(r, limit > 0 ? -sy + sign / 2f : 0f) + pad;
            int w = Math.round(2 * half), h = Math.round(top + r + point + pad);
            Bitmap bm = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            float cx = w / 2f, cy = top;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            // The white edge and the point, with a soft shadow, then the disc and the symbol on it.
            Path tail = new Path();
            tail.moveTo(cx - 5.5f * d, cy + r - 4 * d);
            tail.lineTo(cx + 5.5f * d, cy + r - 4 * d);
            tail.lineTo(cx, cy + r + point);
            tail.close();
            p.setColor(0xFFFFFFFF);
            p.setShadowLayer(2.2f * d, 0, 0.9f * d, 0x66000000);
            c.drawPath(tail, p);
            c.drawCircle(cx, cy, r, p);
            p.clearShadowLayer();
            Glyph.chip(c, glyph, cx, cy, 2 * (r - rim), disc);
            if (limit > 0) {
                float x = cx + sx, y = cy + sy, sr = sign / 2f;
                p.setColor(0xFFFFFFFF);
                p.setShadowLayer(1.6f * d, 0, 0.6f * d, 0x55000000);
                c.drawCircle(x, y, sr, p);
                p.clearShadowLayer();
                float ring = sign * 0.12f;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(ring);
                p.setColor(0xFFD93025);
                c.drawCircle(x, y, sr - ring / 2f, p);
                p.setStyle(Paint.Style.FILL);
                Paint t = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
                t.setTextAlign(Paint.Align.CENTER);
                t.setTypeface(Typeface.DEFAULT_BOLD);
                t.setColor(0xFF1F1F1F);
                String n = String.valueOf(limit);
                float ts = sign * (n.length() >= 3 ? 0.36f : 0.46f);
                t.setTextSize(ts);
                Paint.FontMetrics fm = t.getFontMetrics();
                c.drawText(n, x, y - (fm.ascent + fm.descent) / 2, t);
            }
            return new Badge(bm, cy + r + point);
        }
    }
}
