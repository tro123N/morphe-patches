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

    private static volatile int radarStatus = 200, radarRequests, legacyRequests, apiRequests, apiStatus=404;
    private static volatile byte[] radarResponse, apiResponse;

    private static final class Connection extends HttpURLConnection {
        Connection(URL url) { super(url); }
        public void connect() {}
        public void disconnect() {}
        public boolean usingProxy() { return false; }
        public int getResponseCode() throws java.io.IOException {
            if ("raw.githubusercontent.com".equals(url.getHost()) && !getUseCaches() && url.getQuery()==null) {
                if (url.toString().equals(Messradar.DAYS)) return 404;
                if (url.getPath().equals("/tro123N/morphe-patches/messradar-data/forecast-v3.mr.gz")
                        && !getInstanceFollowRedirects() && "identity".equals(getRequestProperty("Accept-Encoding"))) {
                    radarRequests++;
                    if(radarStatus<0) throw new java.io.IOException("offline");
                    return radarStatus;
                }
                if (url.getPath().equals("/tro123N/morphe-patches/messradar-data/forecast-v2.mr.gz")) {
                    legacyRequests++;
                    return 200;
                }
            }
            if(url.toString().equals("https://api.github.com/repos/tro123N/morphe-patches/contents/forecast-v3.mr.gz?ref=messradar-data")
                    && "application/vnd.github.raw+json".equals(getRequestProperty("Accept"))
                    && "identity".equals(getRequestProperty("Accept-Encoding"))
                    && !getUseCaches() && !getInstanceFollowRedirects() && getRequestProperty("Authorization")==null) {
                apiRequests++;
                if(apiStatus<0) throw new java.io.IOException("offline");
                return apiStatus;
            }
            if (!url.getPath().endsWith("/markers")) {
                unexpected++;
                throw new AssertionError("Unexpected network attempt");
            }
            boxes.add(url.getQuery().split("box=")[1]);
            return SystemClock.elapsedRealtime() >= recoverAt ? 200 : status;
        }
        public String getHeaderField(String name) { return "Retry-After".equals(name) ? "123" : null; }
        public InputStream getInputStream() {
            if ("raw.githubusercontent.com".equals(url.getHost())) return new ByteArrayInputStream(radarResponse);
            if ("api.github.com".equals(url.getHost())) return new ByteArrayInputStream(apiResponse);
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
                    lat - .1, lng - .1, lat + .1, lng + .1, gen));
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
            snaps.put(key,ctor.newInstance(now,Collections.singletonList(point),51.2,6.2,51.4,6.4,gen));
            check("mobile row from current app snapshot accepted", AppData.currentForRide(point));
            snaps.put(key,ctor.newInstance(now-GREEN_MS,Collections.singletonList(point),51.2,6.2,51.4,6.4,gen));
            check("stale mobile row rejected on a trip", !AppData.currentForRide(point));
            snaps.put(key,ctor.newInstance(now,Collections.emptyList(),51.2,6.2,51.4,6.4,gen));
            check("withdrawn mobile row rejected on a trip", !AppData.currentForRide(point));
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
        await(() -> boxes.size() >= 2 && queued() == 0 && !loadingNear());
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
        await(() -> boxes.size() == 4 && queued() == 0 && !loadingNear() && cardFreshness(false, false)[0] == FRESH_NOW);
        check("recover after cooldown without resetting the cached data age",
                System.currentTimeMillis() - cardFreshness(false, false)[1] >= 44_000);
        await(() -> {
            try { return !draining.getBoolean(null); } catch (Exception e) { throw new AssertionError(e); }
        });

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
        check("only the fake marker and forecast services were used", unexpected == 0);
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
        Map<Long,Object> snaps=(Map<Long,Object>)field(AppData.class,"SNAPS").get(null);
        long cell=(long)Math.floor((real.lat+90)/AppData.CELL)<<32 | (long)Math.floor((real.lng+180)/AppData.CELL);
        int gen=field(AppData.class,"GENERATION").getInt(null);
        Constructor<?> ctor=Class.forName(AppData.class.getName()+"$Snap").getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        snaps.put(cell,ctor.newInstance(System.currentTimeMillis(),Collections.singletonList(real),51.4,6.6,51.6,6.8,gen));
        check("nearby live camera hides forecast",Messradar.nearby(centre).isEmpty() && Messradar.suppressed==1);
        snaps.put(cell,ctor.newInstance(System.currentTimeMillis(),Collections.emptyList(),51.4,6.6,51.6,6.8,gen));
        check("forecast returns on withdrawal even with an old pin in cache",Messradar.nearby(centre).size()==1);
        tiles.remove(key);
        snaps.remove(cell);
        MAP=false;
        Messradar.clear();
        await(()->!state.exists());
        check("radar reset removes learned state",!state.exists());
        forecastUpdates(ctx,centre);
    }

    private static byte[] forecast(long at, double lat, boolean range) throws Exception {
        RadarModel model=new RadarModel(100);
        java.time.ZonedDateTime end=java.time.Instant.ofEpochMilli(at).atZone(RadarModel.ZONE);
        for(int i=12;lat!=0 && i>0;i--) {
            model.ingest(end.minusDays(i).toInstant().toEpochMilli(),51.5,6.7,
                    Collections.singletonList(new RadarModel.Hit(lat,6.75,i,1,-1,true)),true);
        }
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        if(range) RadarFeed.exportRange(model,at,at,out);
        else RadarFeed.exportEvidence(model,at,at,out);
        return out.toByteArray();
    }

    private static void forecastUpdates(android.content.Context ctx, double[] centre) throws Exception {
        java.util.concurrent.atomic.AtomicBoolean busy=(java.util.concurrent.atomic.AtomicBoolean)
                field(Messradar.class,"fetching").get(null);
        MAP=true;
        check("manual update respects opt-out",!Messradar.request(true));
        prefs(ctx).edit().putBoolean(Messradar.SHARE,true).apply();
        Messradar.read(ctx);
        long at=System.currentTimeMillis()-1000;
        long yesterday=java.time.Instant.ofEpochMilli(at).atZone(RadarModel.ZONE).minusDays(1).toInstant().toEpochMilli();
        radarStatus=404;
        radarResponse=forecast(yesterday,51.45,false);
        check("legacy update starts",Messradar.request(true));
        await(()->!busy.get());
        check("expired legacy HTTP 200 reports a pending edition with date",legacyRequests==1 && apiRequests==1 &&
                Messradar.source().contains("Nächste Prognose steht aus") && Messradar.source().contains("(Berlin)") &&
                Messradar.nearby(centre).isEmpty() && !Messradar.request(false));
        apiStatus=200;
        apiResponse=forecast(yesterday,51.45,true);
        radarStatus=200;
        radarResponse=forecast(yesterday-2*RadarModel.DAY,51.45,true);
        check("retry stale raw file",Messradar.request(true));
        await(()->!busy.get());
        check("one API retry supplies yesterday's second forecast day",apiRequests==2 && legacyRequests==1 &&
                Messradar.nearby(centre).size()==1 && Messradar.nearby(centre).get(0).day==RadarModel.day(at) &&
                Messradar.source().contains("Geprüft"));
        prefs(ctx).edit().putBoolean(Messradar.SHARE,false).apply();
        Messradar.read(ctx);
        check("revoking shared data hides the downloaded forecast",Messradar.nearby(centre).isEmpty());
        prefs(ctx).edit().putBoolean(Messradar.SHARE,true).apply();
        Messradar.read(ctx);
        await(Messradar::wanted);
        check("offline restart restores the correct day from disk",radarRequests==2 && apiRequests==2 &&
                Messradar.nearby(centre).get(0).day==RadarModel.day(at));
        radarStatus=apiStatus=-1;
        check("network failure starts",Messradar.request(true));
        await(()->!busy.get());
        check("both hosts offline preserves valid cache",apiRequests==3 && Messradar.nearby(centre).size()==1 &&
                Messradar.source().contains("Keine Verbindung"));
        radarStatus=200;
        radarResponse=forecast(at-1,0,true);
        check("download during learning starts",Messradar.request(true));
        await(()->!busy.get());
        check("valid learning edition with no dots is a successful check",Messradar.source().contains("Geprüft") &&
                Messradar.source().contains("0 Punkte") && !Messradar.source().contains("Keine Verbindung") &&
                Messradar.nearby(centre).isEmpty());
        byte[] initial=forecast(at,51.45,true);
        radarResponse=initial;
        int before=radarRequests;
        check("shared download starts",Messradar.request(true));
        await(()->!busy.get());
        List<RadarFeed.Point> loaded=Messradar.nearby(centre);
        check("installation gets shared dots and history",loaded.size()==1 && loaded.get(0).shared &&
                loaded.get(0).recent()==12 && loaded.get(0).observed()==12 && radarRequests==before+1);
        check("automatic updates wait an hour",!Messradar.request(false));
        prefs(ctx).edit().putBoolean(Messradar.MAP,false).putBoolean(Messradar.NAV,true).apply();
        Messradar.read(ctx);
        check("map can hide forecasts",Messradar.nearby(centre).isEmpty());
        field(Gps.class,"navigating").setBoolean(null,true);
        check("navigation independently shows an unreported site",Messradar.nearby(centre).size()==1);
        radarResponse=forecast(at+1,51.451,true);
        check("manual refresh bypasses hourly timer",Messradar.request(true));
        await(()->!busy.get());
        RadarFeed.Point latest=Messradar.nearby(centre).get(0);
        check("new coordinates replace old tap target",latest.lat==51.451 && !Messradar.displayed(loaded.get(0)));
        for(byte[] bytes:new byte[][]{ initial, new byte[]{1,2,3} }) {
            radarResponse=bytes;
            check("repeat request runs",Messradar.request(true));
            await(()->!busy.get());
            check("older or broken data cannot overwrite current dots",Messradar.displayed(latest) &&
                    Messradar.source().contains(bytes==initial?"Ältere Prognose":"Prognosedatei ungültig"));
        }
        radarStatus=502;
        check("server error request starts",Messradar.request(true));
        await(()->!busy.get());
        check("HTTP error is visible without a retry",apiRequests==3 && Messradar.source().contains("HTTP 502"));
        radarStatus=200;
        radarResponse=forecast(at+2,51.452,true);
        java.io.File tmp=new java.io.File(ctx.getNoBackupFilesDir(),"messradar-fetch.gz");
        check("simulate an unwritable temporary file",tmp.mkdir() && Messradar.request(true));
        await(()->!busy.get());
        check("storage failure preserves current forecast",Messradar.source().contains("Speicherfehler") &&
                Messradar.displayed(latest));
        radarStatus=429;
        check("rate-limited request starts",Messradar.request(true));
        await(()->!busy.get());
        check("manual retry honours server pause and retains data",!Messradar.request(true) &&
                Messradar.displayed(latest) && radarRequests==before+7 && apiRequests==3 &&
                Messradar.source().contains("Serverlimit"));
        // Simulate reaching the sample age limit while a shared pin and a local pin are on screen.
        RadarFeed.Point local=new RadarFeed.Point(51.45,6.75,-1,12,11,2,0,latest.day,latest.slot,11,1,1,false);
        java.lang.reflect.Method publish=Messradar.class.getDeclaredMethod("publish",int.class,long.class,List.class);
        publish.setAccessible(true);
        publish.invoke(null,field(Messradar.class,"epoch").getInt(null),System.currentTimeMillis(),
                new java.util.ArrayList<>(Collections.singletonList(local)));
        int revision=Messradar.revision();
        check("both forecasts visible before sample expiry",Messradar.displayed(local) && Messradar.displayed(latest));
        field(Messradar.class,"sharedUntil").setLong(null,System.currentTimeMillis());
        check("mid-slot timeout invalidates held shared taps but keeps local points",
                Messradar.revision()!=revision && Messradar.displayed(local) && !Messradar.displayed(latest));
        field(Gps.class,"navigating").setBoolean(null,false);
        MAP=false;
        Messradar.clear();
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
