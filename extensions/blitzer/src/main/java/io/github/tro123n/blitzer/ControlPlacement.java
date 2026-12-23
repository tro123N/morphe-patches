package io.github.tro123n.blitzer;

import java.util.ArrayList;
import java.util.List;

/** Window pixels. Keep a free user position exactly. Slide vertically before leaving its column.
 * A closest free column must start at the requested x or along one of the obstacle edges.
 * Scan their vertical intervals in top order, once per candidate. Never return an occupied home.
 */
final class ControlPlacement {
    private ControlPlacement() {}

    static int[] find(int left, int top, int width, int height, int minLeft, int minTop,
                      int maxRight, int maxBottom, int gap, List<int[]> obstacles) {
        if (width <= 0 || height <= 0 || maxRight - minLeft < width || maxBottom - minTop < height) return null;
        int homeX = Math.max(minLeft, Math.min(left, maxRight - width));
        int homeY = Math.max(minTop, Math.min(top, maxBottom - height));
        List<int[]> ordered = new ArrayList<>(obstacles.size());
        boolean clear = true;
        for (int[] r : obstacles) {
            if (r[2] <= r[0] || r[3] <= r[1]) continue;
            if (r[0] < homeX + width + gap && r[2] > homeX - gap &&
                    r[1] < homeY + height + gap && r[3] > homeY - gap) clear = false;
            ordered.add(r);
        }
        if (clear) return new int[]{homeX, homeY, homeX + width, homeY + height};
        ordered.sort((a, b) -> Integer.compare(a[1], b[1]));
        int[] best = null;
        long cost = Long.MAX_VALUE;
        for (int i = -1; i < 2 * ordered.size(); i++) {
            int x = i < 0 ? homeX : (i % 2 == 0 ? ordered.get(i / 2)[0] - gap - width : ordered.get(i / 2)[2] + gap);
            if (x < minLeft || x + width > maxRight) continue;
            long dx = x - homeX;
            if (dx * dx >= cost) continue;
            int y = minTop;
            for (int j = 0; j <= ordered.size() && y + height <= maxBottom; j++) {
                int[] r = j < ordered.size() ? ordered.get(j) : null;
                if (r != null && (r[0] >= x + width + gap || r[2] <= x - gap)) continue;
                int end = r == null ? maxBottom : Math.min(maxBottom, r[1] - gap);
                if (end - y >= height) {
                    int candidate = Math.max(y, Math.min(homeY, end - height));
                    long dy = candidate - homeY;
                    if (dx * dx + dy * dy < cost) {
                        cost = dx * dx + dy * dy;
                        best = new int[]{x, candidate, x + width, candidate + height};
                    }
                }
                if (r != null) y = Math.max(y, r[3] + gap);
            }
            if (i < 0 && best != null) break;
        }
        return best;
    }
}
