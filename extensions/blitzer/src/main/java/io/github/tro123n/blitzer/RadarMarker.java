package io.github.tro123n.blitzer;

import android.graphics.Canvas;
import android.graphics.Paint;

/** A projected historical point. Only its optional caption can move to avoid a live pin. */
final class RadarMarker {
    private static final float DOT = 6.5f, PAD = 8, RADIUS = 10;
    final RadarFeed.Point point;
    final float x, y, left, right;
    private final String label;

    private RadarMarker(RadarFeed.Point point, float x, float y, float extent, String label) {
        this.point = point;
        this.x = x;
        this.y = y;
        left = x + Math.min(0, extent);
        right = x + Math.max(0, extent);
        this.label = label;
    }

    static int color(int level) {
        return level == 3 ? 0xffff4444 : level == 2 ? 0xffff8c20 : 0xffffd638;
    }

    static String label(RadarFeed.Point p, double zoom, boolean numbers) {
        if (zoom < 15) return "";
        String rate = numbers && p.percent > 0 ? p.percent + "%" : "";
        if (!p.history() || p.recent() == 0 || zoom < 16 && !rate.isEmpty()) return rate;
        String days = p.recent() + "/60";
        return rate.isEmpty() ? days : rate + " · " + days;
    }

    /** Try either side, then fall back to just the dot. All coordinates in the overlay's frame. */
    static RadarMarker place(RadarFeed.Point p, float x, float y, double zoom, boolean numbers, float d,
                             float start, float end, float[] px, float[] py, int pins,
                             RadarMarker[] markers, int count) {
        String label = label(p, zoom, numbers);
        float width = (label.length() > 5 ? 82 : label.length() > 3 ? 45 : 34) * d;
        // Keep the caption on the same side while the driver passes the screen centre.
        attempts: for (int i = label.isEmpty() ? 2 : 0; i < 3; i++) {
            float extent = i == 0 ? width : i == 1 ? -width : 0;
            float a = x + Math.min(0, extent), b = x + Math.max(0, extent);
            if (a < start + 9*d || b > end - 9*d) continue;
            for (int j = 0; j < pins; j++) {
                if (px[j] > a - 48*d && px[j] < b + 48*d && Math.abs(y - py[j]) < 76*d) continue attempts;
            }
            for (int j = 0; j < count; j++) {
                RadarMarker m = markers[j];
                if (m.right > a - 22*d && m.left < b + 22*d && Math.abs(y - m.y) < 22*d) continue attempts;
            }
            return new RadarMarker(p, x, y, extent, i == 2 ? "" : label);
        }
        return null;
    }

    /** Match the visible dot or capsule, including the rounded ends, at the same density as draw(). */
    boolean contains(float tx, float ty, float d) {
        float radius = (label.isEmpty() ? DOT : RADIUS) * d;
        float inset = label.isEmpty() ? 0 : (RADIUS - PAD) * d;
        float dx = Math.max(0, Math.max(left + inset - tx, tx - (right - inset))), dy = ty - y;
        return dx*dx + dy*dy <= radius*radius;
    }

    void draw(Canvas canvas, Paint ink, float d) {
        ink.setColor(0xf01b2029);
        if (label.isEmpty()) {
            canvas.drawCircle(x, y, DOT*d, ink);
        } else {
            canvas.drawRoundRect(left - PAD*d, y - RADIUS*d, right + PAD*d, y + RADIUS*d, RADIUS*d, RADIUS*d, ink);
            ink.setColor(0xffffffff);
            float middle = (left + right) / 2 + (left == x ? 5*d : -5*d);
            canvas.drawText(label, middle, y + 4*d, ink);
        }
        ink.setColor(color(point.level));
        canvas.drawCircle(x, y, 5*d, ink);
    }
}
