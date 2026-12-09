package io.github.tro123n.blitzer;

import android.app.Activity;
import android.location.Location;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * The report the Blitzer.de app itself sends: a GET to direct.blitzer.de/iphone_put.php with the app's key, its
 * version, the type and the position. The app only looks at HTTP 200, so this does the same.
 */
final class DirectReport {
    private DirectReport() {}

    private static final String ENDPOINT = "https://direct.blitzer.de/iphone_put.php";
    private static final int ART_MOBILE = 0, ART_FIXED = 1, ART_DANGER = 2;

    /** The app's {art, type} for one of Report's KINDS, or null where the app has no report for it. */
    static int[] target(int kind) {
        switch (kind) {
            case 0: return new int[]{ART_MOBILE, 1};  // mobile speed camera
            case 1: return new int[]{ART_MOBILE, 1};  // trailer (a mobile camera)
            case 2: return new int[]{ART_FIXED, 7};   // fixed speed camera
            case 3: return new int[]{ART_MOBILE, 4};  // police check
            case 4: return new int[]{ART_DANGER, 21}; // accident
            case 5: return new int[]{ART_DANGER, 20}; // end of tailback
            case 6: return new int[]{ART_DANGER, 29}; // broken-down vehicle
            case 7: return new int[]{ART_DANGER, 23}; // obstacle
            case 8: return new int[]{ART_DANGER, 24}; // slippery road
            case 9: return new int[]{ART_DANGER, 25}; // poor visibility
            case 10: return new int[]{ART_DANGER, 22}; // roadworks
            default: return null;                      // closures have no app report type
        }
    }

    static boolean supported(int kind) {
        return target(kind) != null;
    }

    /** The exact URL the app would build; null when [kind] has no app report. */
    static String url(String session, int kind, double lat, double lng, int limit, int direction, int speed) {
        int[] t = target(kind);
        if (t == null) return null;
        return ENDPOINT
                + "?key=" + Report.encode(AppData.APP_KEY_RAW)
                + "&requesttype=0"
                + "&lat=" + number(lat)
                + "&lon=" + number(lng)
                + "&session=" + Report.encode(session == null ? "" : session)
                + "&speed=" + Math.max(0, limit)
                + "&cspeed=" + Math.max(0, speed)
                + "&ver=" + Report.encode(AppData.APP_VERSION)
                + "&art=" + t[0]
                + "&type=" + t[1]
                + "&direction=" + Math.max(0, direction);
    }

    /** Speed in km/h, as the app sends it; 0 when there is no GPS speed. */
    static int currentSpeedKmh() {
        Location l = Gps.lastLocation();
        return l == null || !l.hasSpeed() ? 0 : Math.max(0, Math.round(l.getSpeed() * 3.6f));
    }

    interface Callback {
        void done(Result result);
    }

    static final class Result {
        final boolean ok;
        final int code;
        final String error;

        private Result(boolean ok, int code, String error) {
            this.ok = ok;
            this.code = code;
            this.error = error;
        }

        static Result of(int code) {
            return new Result(code == 200, code, null);
        }

        static Result failed(Throwable t) {
            return new Result(false, -1, t.getClass().getSimpleName());
        }
    }

    /** Sends on a worker thread and calls back on the main thread. */
    static void send(Activity a, int kind, double lat, double lng, int limit, int direction, Callback cb) {
        String url = url(AppData.session(a), kind, lat, lng, limit, direction, currentSpeedKmh());
        if (url == null) {
            cb.done(Result.of(-1));
            return;
        }
        new Thread(() -> {
            Result result = get(url);
            BlitzerDe.MAIN.post(() -> cb.done(result));
        }, "blitzer-direct-report").start();
    }

    private static Result get(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("GET");
            c.setConnectTimeout(15_000);
            c.setReadTimeout(20_000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "Blitzer.de/" + AppData.APP_VERSION + " (Android)");
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Connection", "close");
            return Result.of(c.getResponseCode());
        } catch (Throwable t) {
            return Result.failed(t);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String number(double v) {
        return String.format(Locale.ROOT, "%.6f", v);
    }
}
