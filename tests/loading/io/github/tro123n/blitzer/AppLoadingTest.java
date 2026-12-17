package io.github.tro123n.blitzer;

import android.os.SystemClock;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import static io.github.tro123n.blitzer.BlitzerDe.*;

/** End-to-end planner, DB cache, JSON and queue tests. No connections can reach the network. */
public final class AppLoadingTest {
    private static volatile int status = 404, unexpected, clusters;
    private static volatile long recoverAt = Long.MAX_VALUE;
    private static volatile String body = "{\"pois\":[]}";
    private static final List<String> boxes = new CopyOnWriteArrayList<>();

    private static final class Connection extends HttpURLConnection {
        Connection(URL url) { super(url); }
        public void connect() {}
        public void disconnect() {}
        public boolean usingProxy() { return false; }
        public int getResponseCode() {
            if (!url.getPath().endsWith("/markers")) {
                unexpected++;
                throw new AssertionError("Unexpected network attempt");
            }
            boxes.add(url.getQuery().split("box=")[1]);
            return SystemClock.elapsedRealtime() >= recoverAt ? 200 : status;
        }
        public String getHeaderField(String name) { return "Retry-After".equals(name) ? "123" : null; }
        public InputStream getInputStream() {
            String reply = body;
            if (clusters > 0) {
                clusters--;
                String[] box = url.getQuery().split("box=")[1].split(",");
                double y = (Double.parseDouble(box[0]) + Double.parseDouble(box[2])) / 2;
                double x = (Double.parseDouble(box[1]) + Double.parseDouble(box[3])) / 2;
                reply = "{\"pois\":[{\"type\":\"1000\",\"lat\":" + y + ",\"lng\":" + x + "}]}";
            }
            return new ByteArrayInputStream(reply.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void check(String label, boolean ok) {
        if (!ok) throw new AssertionError(label);
        System.out.println("PASS " + label);
    }

    private static void await(BooleanSupplier done) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (!done.getAsBoolean() && System.nanoTime() < end) Thread.sleep(10);
        if (!done.getAsBoolean()) throw new AssertionError("Timed out. " + diagnostics());
    }

    private static void pumpOnce() throws Exception {
        CountDownLatch pumped = new CountDownLatch(1);
        field(BlitzerDe.class, "lastPump").setLong(null, 0);
        MAIN.post(() -> {
            pump();
            pumped.countDown();
        });
        if (!pumped.await(5, TimeUnit.SECONDS)) throw new AssertionError("Main thread blocked");
    }

    @SuppressWarnings("unchecked")
    private static void populate(long age) throws Exception {
        android.content.Context ctx = new android.content.Context();
        field(App.class, "app").set(null, ctx);
        field(BlitzerDe.class, "view").set(null, new View(51.34, 6.34, 15, 0, 0, .02, .02, SystemClock.uptimeMillis() - 3000));
        // Check the query structure only. Never log the full request.
        String address = AppData.mobileUrl(ctx, 51.5, 6.7);
        if (!address.contains("?v=4&lat=51.5000000&lon=6.7000000&")
                || address.indexOf('?') != address.lastIndexOf('?') || address.contains("&v="))
            throw new AssertionError("mobile query must have a single version parameter");
        AppData.ensureCacheVersion(ctx);
        field(AppData.class, "staticDb").set(null, new android.database.sqlite.SQLiteDatabase());
        field(AppData.class, "staticAt").setLong(null, System.currentTimeMillis() - age);
        Map<Long, Object> snaps = (Map<Long, Object>) field(AppData.class, "SNAPS").get(null);
        int gen = field(AppData.class, "GENERATION").getInt(null);
        Constructor<?> ctor = Class.forName(AppData.class.getName() + "$Snap").getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        for (long y = 705; y <= 707; y++) for (long x = 930; x <= 932; x++) {
            double lat = (y + .5) * AppData.CELL - 90, lng = (x + .5) * AppData.CELL - 180;
            snaps.put(y << 32 | x, ctor.newInstance(System.currentTimeMillis() - age, Collections.emptyList(),
                    lat - .1, lng - .1, lat + .1, lng + .1, gen, true));
        }
    }

    private static Work work(double y) {
        double[] b = {y, 7, y + .02, 7.02};
        return new Work(new Job(F_ALL, 0, K_VIEW, b, 4, -1), b[0], b[1], b[2], b[3], 0);
    }

    private static void setup(long age) throws Exception {
        URL.setURLStreamHandlerFactory(protocol -> ("https".equals(protocol) || "http".equals(protocol))
                ? new URLStreamHandler() {
                    protected URLConnection openConnection(URL u) { return new Connection(u); }
                } : null);
        android.util.Log.QUIET = true;
        ON = APP = LIVE = FOLLOW = true;
        MAP = false;
        populate(age);
    }

    /** Service state and real selection code, including revocation and withdrawals in the test database. */
    @SuppressWarnings("unchecked")
    private static void tripPolicy() throws Exception {
        Field requested = field(QuickRide.class,"requested");
        BlitzerService.running = true;
        BlitzerService.stopped = false;
        requested.setBoolean(null,true);
        QuickRide.distance = 1500;
        try {
            check("manual trip keeps road prediction and warning policy active without directions",
                    !Gps.navigatingNow() && QuickRide.predicting() && Drive.working() && BackgroundMode.allowWarnings());
            Cam point = AppData.camera(33,51.34,6.34,1,"50","",1,false);
            check("custom camera reach independent of navigation", zoneMetres(point)==1500 && zoneMax()==1500);
            check("missing app report cannot generate an alert", !AppData.currentForRide(point));
            long key = ((long)Math.floor((point.lat+90)/AppData.CELL)<<32) | (long)Math.floor((point.lng+180)/AppData.CELL);
            Map<Long,Object> snaps = (Map<Long,Object>) field(AppData.class,"SNAPS").get(null);
            Constructor<?> ctor = Class.forName(AppData.class.getName()+"$Snap").getDeclaredConstructors()[0];
            ctor.setAccessible(true);
            int gen = field(AppData.class,"GENERATION").getInt(null);
            Object initial = snaps.get(key);
            long now = System.currentTimeMillis();
            snaps.put(key,ctor.newInstance(now,Collections.singletonList(point),51.2,6.2,51.4,6.4,gen,true));
            check("mobile row from current app snapshot accepted", AppData.currentForRide(point));
            snaps.put(key,ctor.newInstance(now-GREEN_MS,Collections.singletonList(point),51.2,6.2,51.4,6.4,gen,true));
            check("stale mobile row rejected on a trip", !AppData.currentForRide(point));
            snaps.put(key,ctor.newInstance(now,Collections.emptyList(),51.2,6.2,51.4,6.4,gen,true));
            check("withdrawn mobile row rejected on a trip", !AppData.currentForRide(point));
            requested.setBoolean(null,false);
            field(Gps.class, "navigating").setBoolean(null,true);
            int keepShow = SHOW, keepCard = CARD_KINDS, keepWarn = WARN_KINDS;
            try {
                SHOW = CARD_KINDS = WARN_KINDS = 1 << point.group;
                check("withdrawal also hides a point during normal navigation", !AppData.currentForRide(point)
                        && !shown(point) && !carded(point) && !warnable(point));
                snaps.put(key,ctor.newInstance(now,Collections.singletonList(point),51.2,6.2,51.4,6.4,gen,true));
                check("a new answer restores all outputs", AppData.currentForRide(point) && shown(point)
                        && carded(point) && warnable(point));
                Cam hazard = AppData.camera(34,51.34,6.34,20,"","",1,false);
                check("withdrawn mobile hazards suppressed", !AppData.currentForRide(hazard) && !shownKind(hazard));
                snaps.put(key,ctor.newInstance(now,java.util.Arrays.asList(point,hazard),51.2,6.2,51.4,6.4,gen,true));
                check("co-located hazard and speed camera are both available",
                        AppData.currentForRide(hazard) && AppData.currentForRide(point));
                Cam moved = AppData.camera(33,51.341,6.341,1,"50","",1,false);
                Cam changed = AppData.camera(33,51.34,6.34,1,"30","",1,false);
                check("an old route cannot warn at a former position or old limit", !warnable(moved) && !warnable(changed));
                snaps.put(key,ctor.newInstance(now-GREEN_MS,Collections.singletonList(point),51.2,6.2,51.4,6.4,gen,true));
                check("at five minutes old mobile data leaves navigation", !warnable(point) && !shown(point));
                snaps.put(key,ctor.newInstance(now+60_000L,Collections.singletonList(point),51.2,6.2,51.4,6.4,gen,true));
                check("no future mobile snapshot", !AppData.currentForRide(point));
                snaps.put(key,ctor.newInstance(now,Collections.singletonList(point),51.2,6.2,51.4,6.4,gen-1,true));
                check("source generation changes reject late answers", !AppData.currentForRide(point));
                Object partial=ctor.newInstance(now,Collections.singletonList(point),51.2,6.2,51.4,6.4,gen,false);
                java.lang.reflect.Method covers=partial.getClass().getDeclaredMethod("covers",double.class,double.class,double.class,double.class);
                covers.setAccessible(true);
                check("partial database cannot establish coverage", !(boolean)covers.invoke(partial,51.32,6.32,51.33,6.33));
                Cam fixed = AppData.camera(303,51.34,6.34,1,"30","",1,true);
                Cam far = AppData.camera(401,51.36,6.34,1,"30","",1,false);
                Map<Long,List<Cam>> tiles = (Map<Long,List<Cam>>)field(BlitzerDe.class,"TILES").get(null);
                long tile = tile(point.lat,point.lng);
                List<Cam> oldTile=tiles.put(tile,java.util.Arrays.asList(point,fixed,far));
                Set<Long> changedCells=new HashSet<>();
                replaceAppCameras(new double[]{51.33,6.33,51.35,6.35},Collections.emptyList(),false,changedCells);
                check("authoritative empty cell removes just the mobile rows in the answered box",
                        changedCells.contains(tile) && tiles.get(tile).size()==2
                        && tiles.get(tile).contains(fixed) && tiles.get(tile).contains(far));
                if(oldTile==null) tiles.remove(tile); else tiles.put(tile,oldTile);
            } finally {
                SHOW=keepShow; CARD_KINDS=keepCard; WARN_KINDS=keepWarn;
                field(Gps.class, "navigating").setBoolean(null,false);
                requested.setBoolean(null,true);
            }
            if (initial == null) snaps.remove(key); else snaps.put(key,initial);
            BlitzerService.stopped = true;
            check("notification Stop ends background output", !QuickRide.running() && !BackgroundMode.allowWarnings());
        } finally {
            requested.setBoolean(null,false);
            BlitzerService.running = BlitzerService.stopped = false;
            QuickRide.distance = 0;
        }
    }

    @SuppressWarnings("unchecked")
    private static void run() throws Exception {
        setup(45_000);
        // Detail fields observed on the map for the Emscherstraße trailer. No external calls.
        status=200;
        body="{\"pois\": [{\"id\": \"123\", \"lat\": 51.478909, \"lng\": 6.79136, \"type\": 7, \"vmax\": 30, \"counter\": 1, \"create_date\": \"2026-12-15 19:45:33\", \"confirm_date\": \"2026-12-15 20:33:12\", \"style\": 1, \"info\": {\"partly_fixed\": 1}, \"address\": {\"country\": \"DE\", \"state\": \"DE-NW\", \"city\": \"Duisburg\", \"street\": \"Emscherstraße\"}, \"age_minutes\": 7}]}";
        Cam trailer=AppData.camera(455,51.478909,6.79136,1,"30","Teilst. - Emscherstraße",1,false);
        Cam twin=BlitzerDe.twin(trailer);
        check("unique mapped trailer across different source IDs",twin!=null && twin.group==G_TRAILER);
        Cam filled=BlitzerDe.enrich(trailer,twin);
        check("original report and confirmation survive a conflicting age and foreign timezone",
                filled.where.equals("Emscherstraße, Duisburg") && filled.vmax==30 && filled.estimated==0 &&
                stamp(filled.reported).endsWith("19:45") && stamp(filled.confirmedAt).endsWith("20:33"));
        status=404;
        body="{\"pois\":[]}";
        boxes.clear();
        tripPolicy();
        GAP_MS = 1;
        pumpOnce();
        Field draining = field(BlitzerDe.class, "draining");
        Object queue = field(BlitzerDe.class, "QUEUE").get(null);
        // A request leaves the queue before it receives a status. In particular
        // loadingNear() excludes K_TILES, which still has to write BLOCK_RETRY.
        // Observe the worker's completion under its own lock before advancing
        // the fake server or its retry clocks.
        BooleanSupplier finished = () -> {
            synchronized (queue) {
                try {
                    return !draining.getBoolean(null) && queued() == 0 && !tilesPending() && !loadingNear();
                } catch (IllegalAccessException failure) {
                    throw new AssertionError(failure);
                }
            }
        };
        await(() -> boxes.size() >= 2 && finished.getAsBoolean());
        for (int i = 0; i < 30; i++) pumpOnce();
        check("30 scheduling events keep 404s at one near and one block attempt",
                boxes.size() == 2 && queued() == 0 && cardFreshness(false, false)[0] == FRESH_PARTLY);
        long cameras = cameraTime(false);
        check("app camera age survives partial extras, without marking route complete", cameras > 0
                && System.currentTimeMillis()-cameras>=44_000 && cardFreshness(false,false)[0]==FRESH_PARTLY);
        field(AppData.class, "staticAt").setLong(null, System.currentTimeMillis()+100_000);
        check("future or replaced fixed edition invalidates local camera freshness",cameraTime(false)==0);
        field(AppData.class, "staticAt").setLong(null, cameras);
        status = 200;
        for (String key : new String[]{"CELL_RETRY", "BLOCK_RETRY"}) {
            Map<Long, Long> waits = (Map<Long, Long>) field(BlitzerDe.class, key).get(null);
            waits.replaceAll((id, at) -> at - 61_000L);
        }
        pumpOnce();
        await(() -> boxes.size() == 4 && finished.getAsBoolean() && cardFreshness(false, false)[0] == FRESH_NOW);
        check("recover after cooldown without resetting the cached data age",
                System.currentTimeMillis() - cardFreshness(false, false)[1] >= 44_000);

        boxes.clear();
        // One root plus four quarters and four subquarters. Only eight requests fit the first slice.
        clusters = 2;
        Work dense = work(52);
        check("dense slice stays partial", !AppData.extras(dense, true).complete && boxes.size() == 8);
        check("resume at the ninth box without repeating the first eight",
                AppData.extras(dense, true).complete && boxes.size() == 9 && new HashSet<>(boxes).size() == 9);
        check("complete map answer is cached", AppData.extras(dense, true).complete && boxes.size() == 9);
        AppData.requestRefresh(System.currentTimeMillis() + 1, Collections.singletonList(work(53).job.box), Collections.emptyList());
        check("refreshing another area leaves cache intact", AppData.extras(dense, true).complete && boxes.size() == 9);
        body = "{\"pois\":null}";
        check("explicit null represents empty", AppData.extras(work(54), true).complete);
        body = "{}";
        boolean invalid = false;
        try { AppData.extras(work(55), true); } catch (java.io.IOException expected) { invalid = true; }
        check("missing pois rejected", invalid);
        body = "{\"pois\":[{\"type\":\"1000\"}]}";
        int before = boxes.size();
        check("invalid cluster does not fan out", !AppData.extras(work(56), true).complete && boxes.size() == before + 1);
        APP = false;
        Work malformed = work(56.5);
        before = boxes.size();
        java.lang.reflect.Method answer = BlitzerDe.class.getDeclaredMethod("answer", Work.class, java.util.Set.class);
        answer.setAccessible(true);
        answer.invoke(null, malformed, new HashSet<Long>());
        check("website stops at a malformed group without scheduling descendants",
                boxes.size() == before + 1 && queued() == 0 && !malformed.job.partCells.isEmpty());
        APP = true;
        status = 503;
        FALLBACK = true;
        int paused = 0;
        before = boxes.size();
        for (int i = 0; i < 2; i++) {
            try { AppData.extras(work(57), true); }
            catch (Wait wait) {
                if (wait.code == 503 && wait.waitMs > 120_000L && !fallsBackOn(wait)) paused++;
            }
            AppData.sourceChanged();
        }
        check("server pause survives source changes", paused == 2 && boxes.size() == before + 1);
        radar();
        check("only the fake marker service was used", unexpected == 0);
    }

    @SuppressWarnings("unchecked")
    private static void radar() throws Exception {
        android.content.Context ctx=new android.content.Context();
        java.io.File state=new java.io.File(ctx.getNoBackupFilesDir(),"messradar-state.gz");
        ON=APP=true;
        FALLBACK=false;
        prefs(ctx).edit().putBoolean(Messradar.SHARE,false).apply();
        Messradar.read(ctx);
        java.time.ZonedDateTime now=java.time.ZonedDateTime.now(RadarModel.ZONE);
        Cam control=AppData.camera(33,51.595,6.795,4,"","",1,false);
        Cam fixed=AppData.camera(34,51.456,6.76,1,"50","",1,true);
        for(int i=11;i>0;i--) {
            Cam camera=AppData.camera(100+i,51.45,6.75,1,"50","Teststr.",2,false);
            Messradar.observe(now.minusDays(i).toInstant().toEpochMilli(),51.5,6.7,
                    java.util.Arrays.asList(camera,control,fixed),true);
        }
        await(state::exists);
        try(java.io.FileInputStream in=new java.io.FileInputStream(state)) {
            RadarModel model=RadarModel.load(in);
            check("only mobile app cameras enter the private model",model.sites==1 && model.samples==10 && model.reports==10);
            RadarModel.Site site=model.cells.get(RadarModel.cell(51.45,6.75)).get(0);
            check("a site can become visible after restart",RadarFeed.point(model,site,RadarModel.day(System.currentTimeMillis()),
                    RadarModel.slot(System.currentTimeMillis()))!=null);
        }
        double[] centre={51.45,6.75,16};
        MAP=true;
        await(Messradar::wanted);
        check("zoom hides clutter",Messradar.nearby(new double[]{51.45,6.75,12}).isEmpty());
        check("one forecast with no live warning", Messradar.nearby(centre).size()==1 && near(51.45,6.75).isEmpty());
        Map<Long,List<Cam>> tiles=(Map<Long,List<Cam>>)field(BlitzerDe.class,"TILES").get(null);
        Cam real=AppData.camera(505,51.4503,6.75,1,"50","Teststr.",2,false);
        long key=tile(real.lat,real.lng);
        tiles.put(key,Collections.singletonList(real));
        check("unverified old pin cannot suppress the forecast",Messradar.nearby(centre).size()==1);
        Map<Long,Object> snaps = (Map<Long,Object>) field(AppData.class,"SNAPS").get(null);
        Constructor<?> ctor = Class.forName(AppData.class.getName()+"$Snap").getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        long area=((long)Math.floor((real.lat+90)/AppData.CELL)<<32) | (long)Math.floor((real.lng+180)/AppData.CELL);
        int gen=field(AppData.class,"GENERATION").getInt(null);
        snaps.put(area,ctor.newInstance(System.currentTimeMillis(),Collections.singletonList(real),51.4,6.6,51.6,6.8,gen,true));
        check("nearby live camera hides forecast",Messradar.nearby(centre).isEmpty() && Messradar.suppressed==1);
        snaps.put(area,ctor.newInstance(System.currentTimeMillis(),Collections.emptyList(),51.4,6.6,51.6,6.8,gen,true));
        check("withdrawal restores forecast before tile redraw",Messradar.nearby(centre).size()==1);
        snaps.remove(area);
        tiles.remove(key);
        check("forecast returns after live camera leaves",Messradar.nearby(centre).size()==1);
        MAP=false;
        Messradar.clear();
        await(()->!state.exists());
        check("radar reset removes learned state",!state.exists());
    }

    /** Optional wall-clock comparison. Can run against the original v2.45.0 classes too. */
    private static void measure(String scenario) throws Exception {
        setup(0);
        int seconds = 75;
        status = 200;
        switch (scenario) {
            case "ok": break;
            case "404": status = 404; break;
            case "recover": status = 404; recoverAt = SystemClock.elapsedRealtime() + 55_000; break;
            case "invalid": body = "{}"; break;
            case "dense": clusters = 1000; seconds = 5; GAP_MS = 20; break;
            case "broken": body = "{\"pois\":[{\"type\":\"1000\"}]}"; seconds = 5; GAP_MS = 20; break;
            case "429": status = 429; seconds = 5; break;
            case "503": status = 503; seconds = 5; break;
            default: throw new IllegalArgumentException(scenario);
        }
        long start = SystemClock.elapsedRealtime();
        MAIN.post(BlitzerDe::pump);
        int ticks = 0, blue = 0;
        while (SystemClock.elapsedRealtime() - start < seconds * 1000L) {
            Thread.sleep(100);
            if (++ticks % 100 == 0) MAIN.post(BlitzerDe::pump);
            if (cardFreshness(false, false)[0] == FRESH_LOADING) blue++;
        }
        check("HTTP fixture only", unexpected == 0 && !boxes.isEmpty());
        System.out.printf("%s seconds=%d calls=%d loadingSamples=%d/%d state=%d queued=%d%n",
                scenario, seconds, boxes.size(), blue, ticks, cardFreshness(false, false)[0], queued());
    }

    public static void main(String[] args) {
        try {
            if (args.length == 0) run();
            else measure(args[0]);
            System.out.println("ALL PASSED");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}
