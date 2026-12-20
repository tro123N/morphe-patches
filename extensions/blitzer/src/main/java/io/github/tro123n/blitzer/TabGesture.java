package io.github.tro123n.blitzer;

/**
 * One pointer, in window coordinates. Freeze the physical bounds on DOWN so a label
 * growing, an RTL row or a change to the selected tab cannot shift the next boundary.
 * Index order is the host's, never assumed to run left to right.
 */
final class TabGesture {
    static final int NATIVE = -1, CANCEL = -2, DRAG = -3;
    private static final int CAPACITY = 6;
    private final float[] left = new float[CAPACITY], right = new float[CAPACITY];
    private int count, start, hover;
    private float downX, downY, top, bottom, slop, hysteresis, minX, maxX;
    private boolean dragging, active;

    void bounds(int i, float a, float b) {
        left[i] = a;
        right[i] = b;
    }

    private float middle(int i) { return (left[i] + right[i]) * .5f; }
    int hover() { return hover; }
    boolean dragging() { return dragging; }
    boolean active() { return active; }
    void abort() { active = dragging = false; }

    int begin(int n, float x, float y, float t, float b, float threshold, float density) {
        abort();
        if (n < 2 || n > CAPACITY || y < t || y >= b) return CANCEL;
        count = n;
        start = -1;
        minX = Float.MAX_VALUE;
        maxX = -Float.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            if (!(right[i] > left[i])) return CANCEL;
            minX = Math.min(minX, left[i]);
            maxX = Math.max(maxX, right[i]);
            if (x >= left[i] && x < right[i]) start = i;
        }
        if (start < 0) return CANCEL;
        downX = x;
        downY = y;
        slop = Math.max(1, threshold);
        hysteresis = Math.min(5 * density, .6f * slop);
        top = t - Math.max(slop, 12 * density);
        bottom = b + Math.max(slop, 12 * density);
        active = true;
        return hover = start;
    }

    /** Return the nearest real hit box. In a gap, use the closer edge. */
    private int at(float x) {
        int best = hover;
        float distance = Float.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            if (x >= left[i] && x < right[i]) return i;
            float d = Math.min(Math.abs(left[i] - x), Math.abs(right[i] - x));
            if (d < distance) { distance = d; best = i; }
        }
        return best;
    }

    /** Ordinary taps pass through to the host. A drag emits at most one destination,
     * always from UP itself, even when Android coalesces the final MOVE. */
    int sample(float x, float y, boolean up) {
        if (!active) return CANCEL;
        float dx = Math.abs(x - downX), dy = Math.abs(y - downY);
        if (y < top || y > bottom || x < minX - 2*slop || x > maxX + 2*slop ||
                !dragging && dy > slop && dy >= dx) {
            abort();
            return CANCEL;
        }
        if (!dragging && dx > slop) dragging = true;
        if (!dragging) {
            if (up) abort();
            return NATIVE;
        }
        int next = at(x);
        if (up) {
            abort();
            return hover = next;
        }
        if (next != hover) {
            boolean forward = middle(next) > middle(hover);
            float border = forward ? (right[hover] + left[next]) / 2 : (left[hover] + right[next]) / 2;
            if (forward ? x >= border + hysteresis : x <= border - hysteresis) hover = next;
        }
        return DRAG;
    }
}
