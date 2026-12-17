package io.github.tro123n.blitzer;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.List;

/**
 * Called from Maps' navigation camera controller (the patch's navigation hook): navCam about once a second while
 * guidance runs, navEnded as it is torn down.
 *
 * Maps tears that controller down not only when guidance ends: moving the map by hand during guidance ("Zentrieren"
 * shows), zooming out to the whole route or a new route on the way do too -- the card then took the drive for over,
 * counted what was in view and lost the route. So an end is believed only when Maps' own navigation service (it runs
 * in the foreground for as long as guidance does) has stopped too; while it still runs, guidance goes on as before.
 * Where the service cannot be seen (another Android, another Maps), an end is an end, as before.
 */
public final class Nav {
    private Nav() {}

    private static volatile long lastAt;
    /** When the controller was torn down (uptime), 0 while it runs; and whether the service was seen during this guidance. */
    private static volatile long endedAt;
    private static volatile boolean serviceSeen;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Verify a silent camera against Maps' own service. Screen-off guidance can take hours. */
    private static long missingSince;
    static void verify() {
        long now = SystemClock.uptimeMillis();
        if (endedAt != 0) return; // CHECK owns retries while the controller is detached.
        if (!serviceSeen || lastAt == 0 || now - lastAt < 30_000L || serviceRuns()) {
            missingSince = 0;
        } else if (missingSince == 0) missingSince = now;
        else if (now - missingSince >= 10_000L && now - lastAt >= 30_000L) end();
    }

    public static void navCam(Object controller) {
        Hooks.used(Hooks.NAVIGATION);
        if (controller == null) return;
        long now = SystemClock.uptimeMillis();
        boolean starting = lastAt == 0;
        lastAt = now;
        if (endedAt != 0) {
            endedAt = 0;
            MAIN.removeCallbacks(CHECK);
            BlitzerDe.log("navigation: the camera is back, guidance went on all along");
        }
        try {
            Gps.navigating(true);
        } catch (Throwable t) {
            android.util.Log.w(App.TAG, "navigation", t);
        }
        // Can Maps' navigation service be seen here (only then is it asked at an end)? Looked at once a guidance runs,
        // and again every 15 s until it is seen (it may come up a moment after the camera).
        if (starting) seenCheckedAt = now;
        if (!serviceSeen && (starting || now - seenCheckedAt > 15_000)) {
            seenCheckedAt = now;
            MAIN.postDelayed(() -> {
                if (lastAt != 0 && !serviceSeen) serviceSeen = serviceRuns();
            }, starting ? 1500 : 0);
        }
    }

    /** When it was last looked whether the service can be seen (uptime). */
    private static volatile long seenCheckedAt;

    public static void navEnded() {
        lastAt = 0L;
        endedAt = SystemClock.uptimeMillis();
        MAIN.removeCallbacks(CHECK);
        MAIN.postDelayed(CHECK, serviceSeen ? 700 : 1200);
    }

    /**
     * Once the controller is away, use Maps' own NavigationService even for long screen-off trips.
     * With no evidence of a service, respect the hook after its short grace period.
     */
    private static final Runnable CHECK = new Runnable() {
        @Override public void run() {
            long at = endedAt;
            if (at == 0) return;
            boolean runs = serviceRuns();
            if (at != endedAt) return;
            if (!runs) {
                // A restart of the navigation service during a reroute can leave a short gap.
                if (serviceSeen && missingSince == 0) missingSince = SystemClock.uptimeMillis();
                if (!serviceSeen || SystemClock.uptimeMillis() - missingSince >= 3000L) {
                    end();
                    return;
                }
            } else {
                serviceSeen = true;
                missingSince = 0;
            }
            MAIN.postDelayed(this, runs ? 4000 : 1500);
        }
    };

    static void closed() {
        end();
    }

    private static void end() {
        endedAt = lastAt = missingSince = 0;
        serviceSeen = false;
        MAIN.removeCallbacks(CHECK);
        try {
            Gps.navigating(false);
        } catch (Throwable t) {
            android.util.Log.w(App.TAG, "navigation", t);
        }
    }

    /** When the hook last said guidance runs (0: never, or the camera is away). */
    static long lastAt() {
        return lastAt;
    }

    /**
     * Whether Maps' navigation service runs in the foreground (its notification is up for as long as guidance runs,
     * and goes as it ends). Android lists an app's own services to it -- and this runs inside Maps.
     */
    @SuppressWarnings("deprecation")
    static boolean serviceRuns() {
        try {
            Context c = App.context();
            if (c == null) return false;
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return false;
            List<ActivityManager.RunningServiceInfo> all = am.getRunningServices(200);
            if (all == null) return false;
            for (ActivityManager.RunningServiceInfo s : all) {
                if (s.service == null || !c.getPackageName().equals(s.service.getPackageName())) continue;
                String name = s.service.getClassName();
                if (name.endsWith(".NavigationService") && name.contains("navcore") && s.foreground) return true;
            }
        } catch (Throwable t) {
            BlitzerDe.log("navigation service: " + t);
        }
        return false;
    }
}
