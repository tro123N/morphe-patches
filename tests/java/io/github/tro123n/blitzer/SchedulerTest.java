package io.github.tro123n.blitzer;

import android.os.SystemClock;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import static io.github.tro123n.blitzer.BlitzerDe.*;
import static io.github.tro123n.blitzer.DownloadTest.check;
import io.github.tro123n.blitzer.RequestBudget.Lane;

/** Deterministic sliding window, queue, freshness, privacy and lifecycle regressions. */
public class SchedulerTest {
    private static void budget() throws Exception {
        RequestBudget b = new RequestBudget();
        for (int i = 0; i < 6; i++) b.record(Lane.DETAIL, i);
        check("6 optional attempts with competing demand", b.delay(Lane.DETAIL, 6, true, true) > 0);
        check("borrow idle tile capacity", b.delay(Lane.DETAIL, 6, true, false) == 0);
        for (int i = 6; i < 15; i++) b.record(Lane.TILE, i);
        check("route and nearby stay reserved", b.delay(Lane.TILE, 15, true, true) > 0);
        check("can borrow when no route exists", b.delay(Lane.TILE, 15, false, true) == 0);
        for (int i = 15; i < 30; i++) b.record(Lane.ROUTE, i);
        check("only nearby has room", b.delay(Lane.ROUTE, 30, true, true) > 0 && b.delay(Lane.NEAR, 30, true, true) == 0);
        for (int i = 30; i < 60; i++) b.record(Lane.NEAR, i);
        check("hard limit on all lanes", b.delay(Lane.NEAR, 60, false, false) == RequestBudget.WINDOW - 60);
        check("exact window boundary releases one slot", b.size(RequestBudget.WINDOW) == 59);
        check("window fully expires", b.size(RequestBudget.WINDOW + 59) == 0);

        GAP_MS = 0;
        RequestBudget shared = new RequestBudget();
        AtomicInteger granted = new AtomicInteger(), blocked = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        Thread[] workers = new Thread[4];
        for (int i = 0; i < workers.length; i++) {
            workers[i] = new Thread(() -> {
                try {
                    start.await();
                    for (int j = 0; j < 30; j++) {
                        try {
                            shared.acquire(Lane.NEAR, null);
                            granted.incrementAndGet();
                        } catch (Wait w) {
                            if (w.ours) blocked.incrementAndGet();
                        }
                    }
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
            workers[i].start();
        }
        start.countDown();
        for (Thread w : workers) w.join();
        check("concurrent workers share a single 60-attempt window", granted.get() == 60 && blocked.get() == 60);
    }

    private static Work job(int kind, int priority) {
        return new Work(new Job(F_ALL, priority, kind, new double[]{1, 2, 3, 4}, 4, -1), 1, 2, 3, 4, 0);
    }

    private static void queue() throws Exception {
        DownloadQueue q = new DownloadQueue();
        Work a = job(K_AHEAD, 2), b = job(K_TILES, 4), c = job(K_TILES, 4), near = job(K_VIEW, 0);
        a.job.resumeAfter = SystemClock.elapsedRealtime() + 60_000;
        q.add(a);
        q.add(c);
        q.add(b);
        check("delayed head lets eligible FIFO jobs through", q.ready(false) == b && q.ready(true) == b);
        q.add(near);
        check("nearby goes first", q.ready(true) == near && q.ready(true) == c);
        check("no worker spin on held jobs", q.ready(true) == null && q.size() == 1);
        a.job.resumeAfter = 0;
        check("held job resumes", q.ready(true) == a && q.isEmpty());
        DownloadTest.set("background", true);
        check("inactive Maps pauses background loads", !canDownload());
        BlitzerService.running = true;
        check("background warning service keeps its data", canDownload());
        BlitzerService.running = false;
        DownloadTest.set("background", false);
    }

    private static void freshness() {
        long[] waiting = FreshnessTracker.pending(null, true, 500);
        long[] live = FreshnessTracker.answered(waiting, false, 300);
        long[] complete = FreshnessTracker.answered(live, true, 400);
        long[] manual = FreshnessTracker.expired(complete, 450);
        check("cell snapshots are not modified by later jobs", waiting[1] == 0 && live[2] == 500 && complete[2] == 0
                && complete[4] == 0 && manual[4] == 450);
        Map<Long, Long> times = new java.util.concurrent.ConcurrentHashMap<>();
        for (long i = 1; i <= 8; i++) times.put(i, i / 2);
        FreshnessTracker.trim(times, 4);
        check("grid pruning keeps the newest cells", times.size() == 3 && times.containsKey(8L) && !times.containsKey(1L));
        Map<Integer, Integer> cache = AreaCache.lru(2);
        cache.put(1, 1);
        cache.put(2, 2);
        cache.get(1);
        cache.put(3, 3);
        check("bounded cache evicts one old entry", cache.size() == 2 && cache.containsKey(1) && !cache.containsKey(2));
        Route r = lineRoute(new double[]{51.45, 6.77, 51.49, 6.77});
        check("complete tiles cannot mask a live gap", RouteCoverage.checked(r, 200, key -> true, (y, x) -> true) == 0);
        check("complete route", Double.isInfinite(RouteCoverage.checked(r, 200, key -> true, (y, x) -> false)));
    }

    public static void main(String[] args) throws Exception {
        android.util.Log.QUIET = true;
        DownloadTest.set("ON", true);
        APP = true;
        budget();
        queue();
        freshness();
        check("Retry-After seconds", RetryPolicy.delay("360", 429, 0) == 360_000L);
        check("Retry-After HTTP date", RetryPolicy.delay("Thu, 01 Jan 1970 00:02:36 GMT", 503, 0) == 156_000L);
        check("invalid HTTP date", RetryPolicy.delay("unknown", 429, 0) == 120_000L);
        check("large Retry-After cannot overflow", RetryPolicy.delay(Long.toString(Long.MAX_VALUE), 503, 0) == 86_400_000L);
        String sensitive = "street test 51.456789,6.712345 https://example.invalid/a?value=sample";
        log(sensitive);
        log("HTTP 503, waiting 123 s");
        String text = logText();
        check("shared log retains pauses but excludes arbitrary data", text.contains("HTTP 503") && !text.contains("51.456") && !text.contains("sample"));
        check("raw trace messages are excluded", LoadDiagnostics.event(sensitive) == null
                && "warning".equals(LoadDiagnostics.event("warning: " + sensitive)));
        check("error messages cannot leak URLs", "HTTP 404".equals(LoadDiagnostics.reason(new java.io.IOException("HTTP 404 " + sensitive))));
        check("no network", DownloadTest.URLS.isEmpty());
        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }
}
