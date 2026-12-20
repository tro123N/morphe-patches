package io.github.tro123n.blitzer;

import static io.github.tro123n.blitzer.DownloadTest.check;

/** Forecast label selection, projection clearance and hit areas. Pure JVM geometry, no Android UI. */
public final class RadarMarkerTest {
    private static RadarFeed.Point site(int percent) {
        return new RadarFeed.Point(51.45, 6.75, -1, 15, 40, 2, percent,
                20000, 2, 9, (1L << 10) - 1, (1L << 30) - 1, true);
    }

    private static RadarMarker place(float x, float[] live, RadarMarker... previous) {
        float[] y = new float[live.length];
        java.util.Arrays.fill(y, 100);
        return RadarMarker.place(site(25), x, 100, 16, true, 1, 0, 400,
                live, y, live.length, previous, previous.length);
    }

    public static void main(String[] args) {
        RadarFeed.Point verified = site(25), unverified = site(0);
        check("colours follow increasing report chance", RadarMarker.color(1) == 0xffffd638
                && RadarMarker.color(2) == 0xffff8c20 && RadarMarker.color(3) == 0xffff4444);
        check("map overview uses dots only", RadarMarker.label(verified, 14.9, true).isEmpty());
        check("calibrated estimate at street zoom", RadarMarker.label(verified, 15, true).equals("25%"));
        check("deployment days are separate from calibrated chance",
                RadarMarker.label(verified, 16, true).equals("25% · 10/60"));
        check("days still visible when percentages are disabled",
                RadarMarker.label(verified, 16, false).equals("10/60"));
        check("never derive a percentage from day counts",
                RadarMarker.label(unverified, 16, true).equals("10/60"));
        RadarFeed.Point legacy = new RadarFeed.Point(51, 7, -1, 6, 12, 1, 0, 20000, 2, -1, 0, 0, true);
        check("legacy data does not invent a history", RadarMarker.label(legacy, 16, true).isEmpty());

        float[] none = new float[0];
        RadarMarker alone = place(160, none);
        check("no live reports needed", alone != null && alone.x == 160 && alone.right > 160);
        check("tap on caption and dot both reach the point", alone.distanceSquared(160, 100) == 0
                && alone.distanceSquared(alone.right - 2, 100) == 0);
        check("tap away from marker passes through", alone.distanceSquared(160, 140) > 18 * 18);
        RadarMarker edge = place(380, none);
        check("caption stays inside the screen without moving the location",
                edge.x == 380 && edge.left < 380 && edge.right == 380);
        RadarMarker alternate = place(160, new float[]{230});
        check("caption avoids a live pin", alternate.left < 160 && alternate.right == 160);
        check("live pin wins over a collocated forecast", place(160, new float[]{175}) == null);
        RadarMarker dot = place(160, new float[]{90, 230});
        check("only the dot fits between live pins", dot != null && dot.left == 160 && dot.right == 160);
        check("captions reserve space against later dots", place(alone.right - 10, none, alone) == null);
        check("second dot at same spot suppressed", place(160, none, dot) == null);
        check("offscreen anchor rejected", place(-20, none) == null);
        if (DownloadTest.fails > 0) System.exit(1);
        System.out.println("ALL PASSED");
    }
}
