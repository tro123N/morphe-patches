package io.github.tro123n.blitzer;

/** The planner and the network thread share the live grid. Publish a new, complete
 * snapshot on every transition so readers cannot observe half-updated flags. */
final class FreshnessTracker {
    private FreshnessTracker() {}

    /** Drop about a quarter at a time. Do not lose newer entries, even on ties or concurrent updates. */
    static void trim(java.util.Map<Long, Long> times, int limit) {
        if (times.size() <= limit) return;
        long[] ordered = new long[times.size()];
        int n = 0;
        for (long time : times.values()) {
            if (n == ordered.length) break;
            ordered[n++] = time;
        }
        if (n <= limit) return;
        int target = n - 3 * limit / 4;
        java.util.Arrays.sort(ordered, 0, n);
        long cutoff = ordered[target - 1];
        for (java.util.Map.Entry<Long, Long> e : times.entrySet()) {
            if (e.getValue() < cutoff && times.remove(e.getKey(), e.getValue())) target--;
        }
        if (target <= 0) return;
        for (java.util.Map.Entry<Long, Long> e : times.entrySet()) {
            if (e.getValue() == cutoff && times.remove(e.getKey(), e.getValue()) && --target == 0) break;
        }
    }

    private static long[] copy(long[] old) {
        return old == null ? new long[5] : old.clone();
    }

    static long[] answered(long[] old, boolean all, long at) {
        long[] cell = copy(old);
        cell[1] = at;
        cell[3] = 0;
        if (all) {
            cell[0] = at;
            cell[2] = 0;
        }
        return cell;
    }

    static long[] pending(long[] old, boolean all, long until) {
        if (old == null && until == 0) return null;
        long[] cell = copy(old);
        cell[all ? 2 : 3] = until;
        return cell;
    }

    static long[] expired(long[] old, long at) {
        long[] cell = copy(old);
        cell[2] = cell[3] = 0;
        cell[4] = at;
        return cell;
    }
}
