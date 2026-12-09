package io.github.tro123n.blitzer;

import android.content.Context;

import org.json.JSONArray;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * When the app's mobile rows came and were last confirmed, as far as this phone saw it. The app's database carries no
 * times, but an area is asked again every two minutes: a row that is new in an answer whose previous answer (at most
 * GAP before) covered its spot was reported in between -- its report time is the middle of the two, shown with
 * "ca.". The same for a rise in its confirmations. A row that was there when an area was first asked only gets
 * "seen since" -- it may be much older, so that is never taken for its report time. Kept on the phone for a day.
 */
final class AppHistory {
    private AppHistory() {}

    /** Two answers further apart than this say too little about when a row came between them (half of it at most). */
    static final long GAP = 6 * 60_000L;
    /** Rows not seen for this long are forgotten. */
    static final long KEEP = 24 * 3600_000L;
    private static final int MAX = 4000;
    private static final long SAVE_EVERY = 60_000L;
    /** Only spots well inside what the previous answer reached count as covered by it (the edge may come and go). */
    private static final double COVERED = 0.9;

    private static final class Entry {
        /** Estimated report time and last confirmation (0: not known), since when seen, the confirmations then. */
        long reported, confirmedAt, seen, last;
        int count;
    }

    private static final Map<Long, Entry> BY_ID = new HashMap<>();
    private static boolean loaded, dirty;
    private static long savedAt;
    /** The server's reach as seen in answers with many rows (AppData): the coverage of an empty previous answer. */
    private static double knownReach;

    /** From AppData: how far an answer reaches, where it is known. */
    static synchronized void reach(double metres) {
        if (metres > knownReach) knownReach = metres;
    }

    /**
     * A fresh answer for one area, asked at [lat],[lng]: [now] at [at], after [before] (null: none known) at [beforeAt].
     * Hazards are left out: the map's own rows with their times replace them.
     */
    static synchronized void observe(List<BlitzerDe.Cam> before, long beforeAt, List<BlitzerDe.Cam> now, long at,
                                     double lat, double lng) {
        if (now == null) return;
        load();
        boolean follows = before != null && at > beforeAt && at - beforeAt <= GAP;
        Map<Long, Integer> counts = new HashMap<>();
        Set<Long> ids = new HashSet<>();
        double reach = 0;
        if (before != null) {
            for (BlitzerDe.Cam c : before) {
                ids.add(c.id);
                counts.put(c.id, c.confirmations);
                reach = Math.max(reach, BlitzerDe.metres(lat, lng, c.lat, c.lng));
            }
        }
        // An empty answer is complete (nothing was cut off): what it covered is the server's reach.
        double covered = (before != null && before.isEmpty() ? knownReach : reach) * COVERED;
        long middle = beforeAt + (at - beforeAt) / 2;
        for (BlitzerDe.Cam cam : now) {
            if (cam.hazard() || BlitzerDe.fixed(cam)) continue;
            Entry e = BY_ID.get(cam.id);
            if (e == null) {
                e = new Entry();
                boolean inside = BlitzerDe.metres(lat, lng, cam.lat, cam.lng) <= covered;
                if (follows && inside && !ids.contains(cam.id)) {
                    e.reported = middle;
                    e.seen = middle;
                } else {
                    e.seen = before != null && ids.contains(cam.id) ? beforeAt : at;
                }
                e.count = cam.confirmations;
                BY_ID.put(cam.id, e);
            } else {
                Integer was = counts.get(cam.id);
                if (follows && was != null && cam.confirmations > was) e.confirmedAt = middle;
                e.count = cam.confirmations;
            }
            e.last = at;
            dirty = true;
        }
        if (BY_ID.size() > MAX) prune(at);
        save(at);
    }

    /** [cam] with this phone's times where its own are missing; [cam] itself when there is nothing to add. */
    static synchronized BlitzerDe.Cam apply(BlitzerDe.Cam cam) {
        if (cam == null || cam.hazard() || BlitzerDe.fixed(cam)) return cam;
        load();
        Entry e = BY_ID.get(cam.id);
        if (e == null) return cam;
        long reported = cam.reported, confirmedAt = cam.confirmedAt;
        int estimated = cam.estimated;
        if (reported <= 0 && e.reported > 0) {
            reported = e.reported;
            estimated |= BlitzerDe.EST_REPORTED;
        }
        if (confirmedAt <= 0 && e.confirmedAt > 0 && e.confirmedAt > reported + 60_000L) {
            confirmedAt = e.confirmedAt;
            estimated |= BlitzerDe.EST_CONFIRMED;
        }
        long seen = cam.seen > 0 ? Math.min(cam.seen, e.seen) : e.seen;
        if (reported == cam.reported && confirmedAt == cam.confirmedAt && seen == cam.seen) return cam;
        BlitzerDe.Cam out = new BlitzerDe.Cam(cam);
        out.reported = reported;
        out.confirmedAt = confirmedAt;
        out.estimated = estimated;
        out.seen = seen;
        return out;
    }

    /** For the shared log (English). */
    static synchronized String stats() {
        int reported = 0, confirmed = 0;
        for (Entry e : BY_ID.values()) {
            if (e.reported > 0) reported++;
            if (e.confirmedAt > 0) confirmed++;
        }
        return "app history: " + BY_ID.size() + " rows, " + reported + " with an estimated report time, " + confirmed
                + " with an estimated confirmation";
    }

    /** For the tests: forget everything (not on the phone's storage). */
    static synchronized void clearForTest() {
        BY_ID.clear();
        loaded = true;
        dirty = false;
        knownReach = 0;
    }

    private static void prune(long now) {
        for (Iterator<Entry> it = BY_ID.values().iterator(); it.hasNext(); ) {
            if (now - it.next().last > KEEP) it.remove();
        }
        while (BY_ID.size() > MAX) {
            long oldestId = 0, oldest = Long.MAX_VALUE;
            for (Map.Entry<Long, Entry> e : BY_ID.entrySet()) {
                if (e.getValue().last < oldest) {
                    oldest = e.getValue().last;
                    oldestId = e.getKey();
                }
            }
            BY_ID.remove(oldestId);
        }
    }

    private static File file(Context c) {
        return new File(c.getFilesDir(), "blitzer_app_history.json");
    }

    /** Once: what was kept from before (without a context, as in the tests: nothing). */
    private static void load() {
        if (loaded) return;
        Context c = App.context();
        if (c == null) return;
        loaded = true;
        File f = file(c);
        if (!f.isFile() || f.length() > (4 << 20)) return;
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int n = 0;
            for (int r; n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0; ) n += r;
            JSONArray a = new JSONArray(new String(buf, 0, n, StandardCharsets.UTF_8));
            long now = System.currentTimeMillis();
            for (int i = 0; i < a.length(); i++) {
                JSONArray x = a.optJSONArray(i);
                if (x == null || x.length() < 6) continue;
                Entry e = new Entry();
                e.reported = x.optLong(1, 0);
                e.seen = x.optLong(2, 0);
                e.confirmedAt = x.optLong(3, 0);
                e.count = x.optInt(4, 0);
                e.last = x.optLong(5, 0);
                if (now - e.last <= KEEP && e.last <= now + 60_000L) BY_ID.put(x.optLong(0), e);
            }
        } catch (Throwable t) {
            BlitzerDe.log("app history: not read: " + t);
        }
    }

    /** At most once a minute, aside first: killed half way, the old file stays whole. */
    private static void save(long now) {
        if (!dirty || now - savedAt < SAVE_EVERY) return;
        Context c = App.context();
        if (c == null) return;
        savedAt = now;
        dirty = false;
        try {
            JSONArray a = new JSONArray();
            for (Map.Entry<Long, Entry> en : BY_ID.entrySet()) {
                Entry e = en.getValue();
                a.put(new JSONArray().put(en.getKey()).put(e.reported).put(e.seen).put(e.confirmedAt).put(e.count).put(e.last));
            }
            File target = file(c), tmp = new File(c.getFilesDir(), "blitzer_app_history.json.tmp");
            try (OutputStream out = new FileOutputStream(tmp)) {
                out.write(a.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(target)) {
                target.delete();
                if (!tmp.renameTo(target)) tmp.delete();
            }
        } catch (Throwable t) {
            BlitzerDe.log("app history: not saved: " + t);
        }
    }
}
