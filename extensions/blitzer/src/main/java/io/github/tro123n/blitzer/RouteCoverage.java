package io.github.tro123n.blitzer;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongPredicate;

/** Use the same sampling distance as the route freshness indicator. Stop at a missing
 * live category even if a broad tile previously covered this part of the trip. */
final class RouteCoverage {
    private RouteCoverage() {}

    interface Missing {
        boolean at(double lat, double lng);
    }

    static double checked(BlitzerDe.Route r, double from, LongPredicate fresh, Missing incomplete) {
        if (r == null) return 0;
        double[] line = r.line, cum = r.cum;
        int n = Math.min(line.length / 2, cum.length);
        double start = Math.max(0, from);
        int i = 0;
        while (i + 1 < n && cum[i + 1] < start) i++;
        Map<Long, Boolean> known = new HashMap<>();
        for (; i + 1 < n; i++) {
            double a = cum[i], b = cum[i + 1];
            int steps = Math.max(1, (int) Math.ceil((b - a) / 400));
            for (int k = 0; k <= steps; k++) {
                double along = a + (b - a) * k / steps;
                if (along < start && k > 0) continue;
                along = Math.max(start, along);
                double f = b <= a ? 0 : Math.min(1, (along - a) / (b - a));
                double lat = line[2 * i] + (line[2 * i + 2] - line[2 * i]) * f, lng = line[2 * i + 1] + (line[2 * i + 3] - line[2 * i + 1]) * f;
                long t = BlitzerDe.tile(lat, lng);
                Boolean ok = known.get(t);
                if (ok == null) {
                    ok = fresh.test(t);
                    known.put(t, ok);
                }
                if (!ok || incomplete.at(lat, lng)) return Math.max(0, along - start);
            }
        }
        return Double.POSITIVE_INFINITY;
    }
}
