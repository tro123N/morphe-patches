package io.github.tro123n.blitzer;

import static io.github.tro123n.blitzer.DownloadTest.check;

/** Forecast label selection, projection clearance and marker hit areas. Pure JVM geometry, no Android UI. */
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

    private static void livePins() {
        for (float d : new float[]{1f, 2.75f, 4f}) {
            float overview = PinHit.nativeRadius(10, 0, d);
            float street = PinHit.nativeRadius(17, 0, d);
            check("native marker's core stays tappable in overview " + d,
                    overview >= 6*d && overview < 10*d && overview < street);
            check("nearby road and old 55 dp catch-all stay out " + d, street < 14*d && overview < 55*d);
            check("unknown zoom uses the smaller target " + d, PinHit.nativeRadius(Float.NaN, 0, d) == overview);
            check("respect minimum visibility zoom " + d,
                    PinHit.nativeRadius(11.9f, 12, d) == 0 && PinHit.nativeRadius(12, 12, d) > 0);
        }
        check("scaled 2D and 3D pin bounds map to the visible pixels",
                PinHit.pixel(100, 100, 180, 224) == 0 && PinHit.pixel(140, 100, 180, 224) == 112
                        && PinHit.pixel(179.99f, 100, 180, 224) == 223 && PinHit.pixel(140, 100, 180, 112) == 56);
        check("outside the bitmap never snaps to its edge",
                PinHit.pixel(99, 100, 180, 224) == -1 && PinHit.pixel(180, 100, 180, 224) == -1);
        check("clear corners and drop shadows give the tap to Maps",
                !PinHit.ink(0x00112233) && !PinHit.ink(0x70122135) && PinHit.ink(0xff000000));
        check("3D speed sign is tappable independently of the model, with no rectangular corners",
                PinHit.sign(131, 117, 100, 100, 100) && !PinHit.sign(146, 102, 100, 100, 100));
    }

    public static void main(String[] args) {
        livePins();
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
        check("tap on caption and dot both reach the point", alone.contains(160, 100, 1)
                && alone.contains(alone.right - 2, 100, 1));
        check("outside the caption and its rounded ends taps pass through",
                !alone.contains(160, 111, 1) && !alone.contains(alone.right + 7, 109, 1)
                        && alone.contains(alone.right + 7, 100, 1) && !alone.contains(160, 140, 1));
        RadarMarker edge = place(380, none);
        check("caption stays inside the screen without moving the location",
                edge.x == 380 && edge.left < 380 && edge.right == 380);
        RadarMarker alternate = place(160, new float[]{230});
        check("caption avoids a live pin", alternate.left < 160 && alternate.right == 160);
        check("live pin wins over a collocated forecast", place(160, new float[]{175}) == null);
        RadarMarker dot = place(160, new float[]{90, 230});
        check("only the dot fits between live pins", dot != null && dot.left == 160 && dot.right == 160);
        check("dot has no hidden 18 dp tap radius", dot.contains(166, 100, 1) && !dot.contains(167, 100, 1)
                && !dot.contains(165, 105, 1) && dot.contains(172, 100, 2) && !dot.contains(174, 100, 2));
        check("captions reserve space against later dots", place(alone.right - 10, none, alone) == null);
        check("second dot at same spot suppressed", place(160, none, dot) == null);
        check("offscreen anchor rejected", place(-20, none) == null);
        if (DownloadTest.fails > 0) System.exit(1);
        System.out.println("ALL PASSED");
    }
}
