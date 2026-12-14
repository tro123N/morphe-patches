package io.github.tro123n.blitzer;

import android.os.SystemClock;
import java.util.ArrayDeque;

/** Sliding window for actual HTTP attempts, shared by the DB worker and the map worker.
 * Reserved slots are floors for higher priorities, not ceilings for urgent data. */
final class RequestBudget {
    enum Lane { NEAR, ROUTE, TILE, DETAIL }
    static final int LIMIT = 60;
    static final long WINDOW = 300_000L;
    private static final int[] RESERVED = {30, 15, 9, 6};

    private static final class Attempt {
        final long at;
        final Lane lane;
        Attempt(long at, Lane lane) { this.at = at; this.lane = lane; }
    }

    private final ArrayDeque<Attempt> sent = new ArrayDeque<>();
    private final int[] used = new int[Lane.values().length];

    private void prune(long now) {
        while (!sent.isEmpty() && now - sent.peekFirst().at >= WINDOW) used[sent.removeFirst().lane.ordinal()]--;
    }

    synchronized int size(long now) {
        prune(now);
        return sent.size();
    }

    /** Milliseconds until the next eligible slot. No active route frees up its reservation.
     * With no pending tiles, optional detail requests can also borrow tile slots. */
    synchronized long delay(Lane lane, long now, boolean route, boolean tiles) {
        prune(now);
        int room = LIMIT - sent.size();
        for (int i = 0; i < lane.ordinal(); i++) {
            if ((i == Lane.ROUTE.ordinal() && !route) || (i == Lane.TILE.ordinal() && !tiles)) continue;
            room -= Math.max(0, RESERVED[i] - used[i]);
        }
        if (room > 0) return 0;
        // An expiring higher-priority slot may become reserved again. Re-evaluate when it expires.
        return Math.max(1, sent.peekFirst().at + WINDOW - now);
    }

    synchronized void record(Lane lane, long now) {
        sent.addLast(new Attempt(now, lane));
        used[lane.ordinal()]++;
    }

    /** A reservation delay must not stop other jobs or trigger website fallback. */
    static final class Deferred extends java.io.IOException {
        final long ms;
        Deferred(long ms) { super("reserved for nearby requests"); this.ms = ms; }
    }

    void acquire(Lane lane, BlitzerDe.Job job) throws Exception {
        for (;;) {
            long gap;
            synchronized (this) {
                if (!BlitzerDe.canDownload() || (job != null && job.dropped)) throw new InterruptedException("paused");
                RetryPolicy.checkServer();
                long now = SystemClock.elapsedRealtime();
                long wait = delay(lane, now, BlitzerDe.routeLive(), BlitzerDe.tilesPending());
                if (wait > 0) {
                    if (sent.size() >= LIMIT) throw new BlitzerDe.Wait(wait, true);
                    throw new Deferred(wait);
                }
                gap = sent.isEmpty() ? 0 : BlitzerDe.GAP_MS - (now - sent.peekLast().at);
                if (gap <= 0) {
                    record(lane, now);
                    return;
                }
            }
            // Never sleep with the monitor held. Another worker may claim this slot first.
            Thread.sleep(gap);
        }
    }
}
