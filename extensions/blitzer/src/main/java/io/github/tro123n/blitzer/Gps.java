package io.github.tro123n.blitzer;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.util.List;

/**
 * Where the phone is, whether Maps is on the screen, and whether it is navigating -- what Blitzer.de and the
 * Waze alerts work from. Location comes straight from Android (GPS, plus the network and other apps' fixes until
 * GPS has one), only while Blitzer.de is on and Maps is open, navigating, or warning in the background.
 * Navigation's start and end come from the navigation hook (Nav); without it Maps still works, the warnings
 * just do not know a guided trip from a free drive.
 */
final class Gps {
    private Gps() {}

    /** Squares (0.25 degrees) around you that Blitzer.de keeps loaded: 1 = the square you are in and the eight around it. */
    static volatile int RING = 1;
    /** A GPS fix younger than this keeps the rough sources from moving where we are. */
    private static final long GPS_FRESH_NS = 60_000_000_000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile Location last;
    private static volatile boolean navigating;
    private static boolean listening, tracking;
    private static volatile long interval = BackgroundMode.FAST_MS;
    private static long listeningInterval;
    private static long lastGpsNs;
    /** Whether GPS itself is asked (not only the rough sources: "approximate location" only, at first). */
    private static boolean listeningGps;
    private static volatile int resumed;

    /** At start, at every screen of Maps and after a change in the settings: re-reads them and listens as needed. */
    static void refresh(Context c) {
        if (c == null) return;
        BlitzerDe.refresh(c);
        Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        if (!tracking && app instanceof Application) {
            tracking = true;
            ((Application) app).registerActivityLifecycleCallbacks(new Lifecycle());
        }
        MAIN.post(Gps::listen);
    }

    /** The last fix (GPS or rough), or null. */
    static Location lastLocation() {
        return last;
    }

    /** Screens of Maps on the screen now (the background service starts when the last one goes). */
    static int resumedCount() {
        return resumed;
    }

    /** Listens again (for BlitzerService: on, the location keeps coming while Maps is away). */
    static void relisten() {
        MAIN.post(Gps::listen);
    }

    /** Maps is on the screen or navigating. */
    static boolean foreground() {
        return resumed > 0 || navigating;
    }

    /** Whether guidance is running. */
    static boolean navigatingNow() {
        return navigating;
    }

    /** From the navigation hook (Nav): about once a second while guidance runs, false when it ends. */
    static void navigating(boolean on) {
        if (navigating == on) return;
        MAIN.post(() -> {
            if (navigating == on) return;
            navigating = on;
            if (on) interval = BackgroundMode.FAST_MS;
            if (on) SpeedLimit.settingsChanged(); // a first speedometer reading can precede guidance by a frame
            else SpeedLimit.maps(0, false);
            BlitzerDe.log(on ? "navigation started" : "navigation ended");
            Trace.event(on ? "NAVIGATION GESTARTET" : "NAVIGATION BEENDET");
            listen();
            BlitzerService.stateChanged();
            BlitzerDe.foreground();
            Steer.navigation(on);
            DriveNav.navigation(on);
            if (!on) BlitzerDe.routeEnded();
            BlitzerWarn.driveChanged();
            BlitzerBanner.driveChanged();
            BlitzerLines.updateDrive();
            if (!on) Pocket.navigationEnded();
            BlitzerBanner.dataChanged();   // the card: navigation's line and place
            NavPins.kick();
            try {
                WazeAlerts.navigating(on);
            } catch (Throwable t) {
                BlitzerDe.log("waze: " + t);
            }
        });
    }

    // ---- location ----------------------------------------------------------------------

    private static final LocationListener GPS = new LocationListener() {
        @Override public void onLocationChanged(Location l) { if (listeningGps) located(l); }
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) {}
    };

    /** The phone's network location, and fixes other apps (Maps itself, too) asked for: where, roughly. */
    private static final LocationListener ROUGH = new LocationListener() {
        @Override public void onLocationChanged(Location l) {
            if (!listening || l == null) return;
            // A faster GPS fix already requested by another app can end standby early.
            if (slowNow() && listeningGps && LocationManager.GPS_PROVIDER.equals(l.getProvider())) located(l);
            else roughly(l);
        }
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) {}
    };

    private static boolean active() {
        return BlitzerDe.ON;
    }

    /** The drive mode can request full speed as soon as it starts. */
    static void slow(boolean on) {
        pace(on ? BackgroundMode.PARKED_MS : BackgroundMode.FAST_MS);
    }

    static void pace(long ms) {
        if (interval == ms) {
            // Retry a failed provider change on the next service check.
            if (listeningInterval != ms) MAIN.post(Gps::listen);
            return;
        }
        interval = ms;
        BlitzerDe.log("location: GPS interval " + ms + " ms");
        MAIN.post(Gps::listen);
    }

    static boolean slowNow() {
        return interval > BackgroundMode.FAST_MS && !foreground();
    }

    /** Main thread. Change each request in place, keeping the previous GPS subscription
     * alive until its replacement is accepted. A failed provider does not block the others. */
    static void listen() {
        Context c = App.context();
        if (c == null) return;
        boolean want = active() && (foreground() || BlitzerService.running);
        if (!want && !listening) return;
        boolean fine = want && c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (want && !fine && c.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            want = false;
            BlitzerDe.log("location: no permission yet");
        }
        long ms = slowNow() ? interval : BackgroundMode.FAST_MS;
        if (want && listening && listeningInterval == ms && listeningGps == fine) return;
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return;
        try {
            if (!want) {
                listening = listeningGps = false;
                listeningInterval = 0;
                try { lm.removeUpdates(GPS); } finally { lm.removeUpdates(ROUGH); }
                BlitzerDe.log("location: off");
                return;
            }
            List<String> providers = lm.getAllProviders();
            boolean first = !listening;
            boolean gps = fine && providers.contains(LocationManager.GPS_PROVIDER);
            boolean configured = true;
            if (gps && (!listeningGps || listeningInterval != ms)) {
                configured = request(lm, LocationManager.GPS_PROVIDER, ms, 0f, GPS);
                listeningGps |= configured;
            } else if (!gps && listeningGps) {
                lm.removeUpdates(GPS);
                listeningGps = false;
            }
            boolean idle = ms > BackgroundMode.FAST_MS;
            // Keep a cheap passive listener during standby. Active network positioning is
            // only a fallback and need not request scans every 10 s while parked.
            boolean rough = providers.contains(LocationManager.PASSIVE_PROVIDER)
                    && request(lm, LocationManager.PASSIVE_PROVIDER, idle ? 1000L : 10_000L, idle ? 15f : 100f, ROUGH);
            if (providers.contains(LocationManager.NETWORK_PROVIDER)) {
                rough |= request(lm, LocationManager.NETWORK_PROVIDER, idle ? 60_000L : 10_000L, 100f, ROUGH);
            }
            listening = listeningGps || rough;
            if (configured) listeningInterval = ms;
            if (first && listening) {
                Location known = null;
                long now = android.os.SystemClock.elapsedRealtimeNanos();
                for (String p : providers) {
                    Location k;
                    try { k = lm.getLastKnownLocation(p); } catch (Throwable ignored) { continue; }
                    if (k == null || k.getElapsedRealtimeNanos() <= 0 || k.getElapsedRealtimeNanos() > now
                            || now - k.getElapsedRealtimeNanos() > GPS_FRESH_NS) continue;
                    if (known == null || k.getElapsedRealtimeNanos() > known.getElapsedRealtimeNanos()) known = k;
                }
                if (known != null) {
                    if (listeningGps && LocationManager.GPS_PROVIDER.equals(known.getProvider())) located(known);
                    else roughly(known);
                }
                BlitzerDe.log("location: listening");
            }
        } catch (Throwable t) {
            BlitzerDe.log("location: " + t);
        }
    }

    private static boolean request(LocationManager lm, String provider, long ms, float distance, LocationListener listener) {
        try {
            lm.requestLocationUpdates(provider, ms, distance, listener, Looper.getMainLooper());
            return true;
        } catch (Throwable t) {
            BlitzerDe.log("location " + provider + ": " + t);
            return false;
        }
    }

    /** Hands a fix on as if it came from GPS (the tests, and the background service's own updates). */
    static void located(Location l) {
        if (l == null) return;
        // A passive fix and our own request may deliver the same GPS sample. A stale
        // or out-of-order batch must not trigger a warning or restart full-rate tracking.
        long fixNs = l.getElapsedRealtimeNanos();
        if (!acceptsGps(android.os.SystemClock.elapsedRealtimeNanos(), fixNs, lastGpsNs,
                l.hasAccuracy() ? l.getAccuracy() : 0f)) return;
        lastGpsNs = fixNs;
        moved(l);
        BlitzerService.fix(l);
        if (l.hasSpeed() && (!l.hasAccuracy() || l.getAccuracy() <= 30f)) {
            BlitzerBanner.Motion.sample(l.getSpeed() * 3.6f, android.os.SystemClock.elapsedRealtime());
        }
        try {
            Drive.fix(l);   // the drive mode's way ahead, on its own thread (the warnings use the last one)
            Drive.followCheck();   // the map back on you, when it no longer shows you
        } catch (Throwable t) {
            BlitzerDe.log("drive mode: " + t);
        }
        try {
            SpeedLimit.fix(l);   // OpenStreetMap's limit of the road under you
        } catch (Throwable t) {
            BlitzerDe.log("speed limit: " + t);
        }
        try {
            BlitzerDe.gps(l);
        } catch (Throwable t) {
            BlitzerDe.log("warn: " + t);
        }
    }

    static boolean acceptsGps(long nowNs, long fixNs, long previousNs, float accuracy) {
        return fixNs > previousNs && !BackgroundMode.stale(nowNs, fixNs, accuracy);
    }

    /** A fix from a rough source: used for where to download and draw while GPS has none. No warnings. */
    private static void roughly(Location l) {
        if (l == null || LocationManager.GPS_PROVIDER.equals(l.getProvider())) return;   // GPS's own come to GPS
        Location g = last;
        long now = android.os.SystemClock.elapsedRealtimeNanos(), fixNs = l.getElapsedRealtimeNanos();
        if (fixNs <= 0 || fixNs > now || now - fixNs > GPS_FRESH_NS) return;
        if (g != null) {
            long previous = g.getElapsedRealtimeNanos();
            if (fixNs <= previous || (slowNow() && fixNs - previous < GPS_FRESH_NS)) return;
            if (LocationManager.GPS_PROVIDER.equals(g.getProvider()) && now - previous < GPS_FRESH_NS) return;
        }
        moved(l);
    }

    /** [l] is where we are now: Blitzer.de downloads around it. */
    private static void moved(Location l) {
        last = l;
        BlitzerDe.located(l.getLatitude(), l.getLongitude());
    }

    /** Maps' screens coming and going: GPS only while one is on the screen; the card goes on each. */
    private static final class Lifecycle implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityResumed(Activity a) {
            resumed++;
            listen();
            BlitzerDe.activity(a, true);
            BlitzerDe.foreground();
        }

        @Override public void onActivityPaused(Activity a) {
            resumed = Math.max(0, resumed - 1);
            listen();
            BlitzerDe.activity(a, false);
            BlitzerDe.foreground();
        }

        @Override public void onActivityCreated(Activity a, Bundle b) {}
        @Override public void onActivityStarted(Activity a) {}
        @Override public void onActivityStopped(Activity a) {}
        @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
        @Override public void onActivityDestroyed(Activity a) {}
    }
}
