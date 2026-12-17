package io.github.tro123n.blitzer;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static io.github.tro123n.blitzer.BlitzerDe.*;
import static io.github.tro123n.blitzer.DownloadTest.check;
import static io.github.tro123n.blitzer.DownloadTest.get;
import static io.github.tro123n.blitzer.DownloadTest.set;

/** Scheduler and status regressions. All tests run without a network or background downloader. */
public class LoadingTest {
    private static final double[] BOX = {51.4375, 6.7500, 51.46875, 6.78125};

    private static Object invoke(String name, Object... args) throws Exception {
        for (Method m : BlitzerDe.class.getDeclaredMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == args.length) {
                m.setAccessible(true);
                return m.invoke(null, args);
            }
        }
        throw new AssertionError(name);
    }

    private static void reset() throws Exception {
        invoke("dropAll");
        for (String key : new String[]{"CELLS", "ALL_WANTED", "TILE_WANTED", "PART_LIVE", "PART_ALL", "WHOLE_LIVE",
                "WHOLE_ALL", "INCOMPLETE", "FETCHED", "CELL_RETRY", "BLOCK_RETRY"}) ((Map<?, ?>) get(key)).clear();
        set("draining", true); // no network worker
        set("lastSuccess", 0L);
        set("retryAt", 0L);
        set("lastError", null);
        set("lastPump", 0L);
        set("view", new View(51.453125, 6.765625, 15, 0, 0, 0.02, 0.02, android.os.SystemClock.uptimeMillis()));
        ON = APP = FOLLOW = LIVE = true;
        TTL = 120_000L;
    }

    private static Job plan() throws Exception {
        List<Job> jobs = new ArrayList<>();
        invoke("boxJob", jobs, K_VIEW, 0, BOX, LIVE_MS, false, 4);
        return jobs.isEmpty() ? null : jobs.get(0);
    }

    private static void publish(Job job, boolean complete) {
        job.complete = job.hazardsComplete = complete;
        store(job, Collections.singletonList(job.box), Collections.emptyList(), Collections.emptyList(), new HashSet<>(), true);
    }

    private static void partial(int minutes, boolean manual, boolean live) throws Exception {
        reset();
        TTL = minutes * 60_000L;
        LIVE = live;
        if (manual) invoke("expire", BOX);
        int planned = 0;
        for (int i = 0; i < 30; i++) {
            Job job = plan();
            if (job == null) continue;
            planned++;
            publish(job, false);
            invoke("finish", job, true);
        }
        check("one partial job, then quiet: " + minutes + " min, manual=" + manual + ", live=" + live,
                planned == 1 && freshness()[0] == FRESH_PARTLY);
        @SuppressWarnings("unchecked") Map<Long, Long> deadlines = (Map<Long, Long>) get("CELL_RETRY");
        long now = android.os.SystemClock.elapsedRealtime();
        check("retry is due after one minute, independent of the full refresh interval",
                deadlines.size() == 4 && deadlines.values().stream().allMatch(at -> at > now + 58_000 && at <= now + 60_000));
        deadlines.replaceAll((key, at) -> at - 61_000L);
        Job next = plan();
        check("complete recovery after the retry", next != null && next.family == F_ALL);
        if (next != null) {
            publish(next, true);
            invoke("finish", next, true);
            check("whole again", freshness()[0] == FRESH_NOW);
        }
    }

    public static void main(String[] args) throws Exception {
        android.util.Log.QUIET = true;
        for (int minutes : INTERVAL_MINUTES) {
            for (boolean manual : new boolean[]{true, false}) partial(minutes, manual, true);
        }
        partial(15, true, false);
        reset();
        set("gpsLat",52.5201d);
        set("gpsLng",13.401d);
        List<Job> trip=new ArrayList<>();
        planLive(trip,currentView(),true,false);
        check("trip plans vehicle cells before a panned viewport",trip.size()==2
                && trip.get(0).kind==K_GPS && trip.get(1).kind==K_VIEW
                && trip.get(0).prio<trip.get(1).prio);
        check("panning during guidance cannot consume reserved GPS slots",
                AppData.lane(trip.get(0))==RequestBudget.Lane.NEAR &&
                AppData.lane(trip.get(1))==RequestBudget.Lane.ROUTE);
        check("a panned view cannot attest to a car position without GPS",
                cardFreshness(false,true)[0]==FRESH_GPS && !green(cardFreshness(false,true),System.currentTimeMillis()));
        reset();
        trip.clear();
        planLive(trip,null,true,false);
        check("with display off only the car is requested",trip.size()==1 && trip.get(0).kind==K_GPS);
        reset();
        trip.clear();
        planLive(trip,currentView(),false,false);
        check("ordinary browsing keeps viewport priority",trip.size()==2 && trip.get(0).kind==K_VIEW
                && AppData.lane(trip.get(0))==RequestBudget.Lane.NEAR);
        set("gpsLat",Double.NaN);
        set("gpsLng",Double.NaN);
        reset();
        set("view", null);
        check("no target: no blue point, no successful refresh", cardFreshness(false, false)[0] == FRESH_WAITING
                && queued() == 0 && !refreshedSince(System.currentTimeMillis()));
        reset();
        Job j = plan();
        invoke("enqueue", Collections.singletonList(j));
        publish(j, false);
        check("preview keeps reservation and uses the fine grid", plan() == null && ((Map<?, ?>) get("INCOMPLETE")).size() == 4);
        invoke("markPending", j.box, j.family, 0L);
        check("no duplicate on a long wait after reservation expiry", plan() == null);
        ON = false;
        check("no worker spin while disabled", !((Boolean) invoke("workWaiting")));
        reset();
        long t = tile(51.45, 6.77);
        long block = (Long) invoke("block", t);
        Job background = new Job(F_ALL, 4, K_TILES, new double[]{51.0, 6.5, 51.5, 7.0}, 5, block);
        publish(background, false);
        invoke("finish", background, true);
        Route route = lineRoute(new double[]{51.45, 6.77, 51.46, 6.78});
        check("incomplete tile never clears a route", routeChecked(route, 0) == 0);
        List<Job> add = new ArrayList<>();
        invoke("tileJob", add, t, 4);
        check("partial tile backs off without blocking the near area", add.isEmpty() && plan() != null);
        reset();
        APP = false;
        Job grouped = new Job(F_ALL, 4, K_TILES, background.box, 5, block);
        store(grouped, Collections.emptyList(), Collections.singletonList(BOX), Collections.emptyList(), new HashSet<>(), true);
        invoke("finish", grouped, true);
        check("website block with unresolved groups cannot clear a route",
                routeChecked(route, 0) == 0 && ((Map<?, ?>) get("BLOCK_RETRY")).containsKey(block));
        reset();
        refreshNow();
        long stamp = refreshAt;
        j = new Job(F_ALL, 0, K_VIEW, BOX, 4, -1);
        publish(j, true);
        invoke("finish", j, true);
        set("view", new View(53, 10, 15, 0, 0, 0.02, 0.02, android.os.SystemClock.uptimeMillis()));
        check("refresh keeps its original target across a pan", refreshedSince(stamp));
        reset();
        long until = System.currentTimeMillis() + 100_000;
        set("retryAt", until);
        set("lastError", "HTTP 503");
        retryNow();
        check("503 is not a 429, and tapping does not cancel Retry-After", new Wait(60_000, 503).code == 503
                && (Long) get("retryAt") == until && freshness()[0] == FRESH_OFFLINE);
        check("no HTTP", DownloadTest.URLS.isEmpty());
        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }
}
