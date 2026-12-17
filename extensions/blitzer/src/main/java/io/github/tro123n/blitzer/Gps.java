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
import android.os.SystemClock;

import java.util.List;

/**
 * Where the phone is, whether Maps is on the screen, and whether it is navigating.
 * Location comes straight from Android (GPS, plus the network and other apps' fixes until
 * GPS has one), only while Blitzer.de is on and Maps is open, navigating, or warning in the background.
 * Navigation's start and end come from the navigation hook (Nav); without it Maps still works, the warnings
 * just do not know a guided trip from a free drive.
 */
final class Gps {
    private Gps() {}

    /** Squares (0.25 degrees) around you that Blitzer.de keeps loaded: 1 = the square you are in and the eight around it. */
    static volatile int RING = 1;
    private static long lastGpsNs, retryAt;
    private static int retries;
    private static boolean hadGps, permittedFine;
    static final String NOTICES="blitzer_gps_notices";
    static volatile boolean notices, interrupted;
    private static final FixPolicy.Outage OUTAGE=new FixPolicy.Outage();

    static void outageSpoken() { OUTAGE.spoken(SystemClock.elapsedRealtime()); }
    static void resetNotices() { OUTAGE.clear(); }
    private static boolean announce() {
        if(!notices || !BlitzerDe.VOICE || !BlitzerService.running || BlitzerService.stopped || slow) return false;
        long moved=BlitzerWarn.movedAt();
        return navigating || QuickRide.running() || Drive.active()
                || moved>0 && SystemClock.elapsedRealtime()-moved<120_000L;
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile Location last;
    private static volatile boolean navigating;
    private static boolean listening, tracking;
    /** GPS every 10 s instead of every second: the screen-off guard after 10 minutes standing still. */
    private static volatile boolean slow;
    private static boolean listeningSlow;
    /** Whether GPS itself is asked (not only the rough sources: "approximate location" only, at first). */
    private static boolean listeningGps;
    private static volatile int resumed;
    private static volatile boolean displayOff;

    /** A guidance session keeps location and route data alive, not the last viewport. */
    static boolean visible() { return resumed>0 && !displayOff; }

    static void screen(boolean on) {
        boolean hidden=!on;
        if(displayOff==hidden) return;
        displayOff=hidden;
        NavPins.kick();
        BlitzerDe.foreground();
    }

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
        Location fix = last;
        return FixPolicy.usable(fix, SystemClock.elapsedRealtimeNanos()) ? fix : null;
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
        return resumed > 0 || (navigating && BlitzerDe.ALERT && !BlitzerService.stopped
                && BackgroundMode.current() != BackgroundMode.MAP);
    }

    /** Whether guidance is running. */
    static boolean navigatingNow() {
        return navigating;
    }

    /** From the navigation hook (Nav): about once a second while guidance runs, false when it ends. */
    static void navigating(boolean on) {
        // Do the equality check on the main queue. A start followed by an end in the same frame
        // must not lose the second event before the first one has executed.
        MAIN.post(() -> {
            if (navigating == on) return;
            navigating = on;
            if (on) SpeedLimit.settingsChanged(); // a first speedometer reading can precede guidance by a frame
            else SpeedLimit.maps(0, false);
            BlitzerDe.log(on ? "navigation started" : "navigation ended");
            Trace.event(on ? "NAVIGATION GESTARTET" : "NAVIGATION BEENDET");
            Pocket.navigationChanged();
            listen();
            BlitzerDe.foreground();
            Steer.navigation(on);
            DriveNav.navigation(on);
            if (!on) BlitzerDe.routeEnded();
            BlitzerWarn.driveChanged();
            BlitzerBanner.driveChanged();
            BlitzerLines.updateDrive();
            BlitzerBanner.dataChanged();   // the card: navigation's line and place
            NavPins.kick();
        });
    }

    // ---- location ----------------------------------------------------------------------

    private static final LocationListener GPS = new LocationListener() {
        @Override public void onLocationChanged(Location l) { if (listeningGps && wanted()) located(l); }
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
        @Override public void onProviderEnabled(String p) { retries = 0; retryAt = 0; relisten(); }
        @Override public void onProviderDisabled(String p) { lost(); }
    };

    /** The phone's network location, and fixes other apps (Maps itself, too) asked for: where, roughly. */
    private static final LocationListener ROUGH = new LocationListener() {
        @Override public void onLocationChanged(Location l) { if (listening && wanted()) roughly(l); }
        @Override public void onStatusChanged(String p, int s, Bundle b) {}
        @Override public void onProviderEnabled(String p) {}
        @Override public void onProviderDisabled(String p) {}
    };

    private static boolean wanted() {
        return BlitzerDe.ON && (foreground() || (BlitzerService.running && !BlitzerService.stopped && BlitzerDe.ALERT));
    }

    /** The screen-off guard: GPS slower ([on], standing a long while) or at its full pace again. */
    static void slow(boolean on) {
        if (slow == on) return;
        slow = on;
        BlitzerDe.log(on ? "location: slower (standing still)" : "location: every second again");
        MAIN.post(Gps::listen);
    }

    static boolean slowNow() {
        return slow;
    }

    /** One monitor even after a permission change or an exception in one provider. No work
     * is scheduled while Maps is inactive. A live GPS event resets the bounded retry delay. */
    private static final Runnable CHECK = () -> {
        try {
            long now = SystemClock.elapsedRealtimeNanos();
            if (hadGps && !FixPolicy.live(last, now)) lost();
            if (last != null && !FixPolicy.usable(last, now)) forget();
            if (wanted()) Nav.verify();
        } catch (RuntimeException e) {
            BlitzerDe.log("location check: " + e.getClass().getSimpleName());
        }
        listen();
    };

    private static void forget() {
        last = null;
        BlitzerDe.forgetPosition();
    }

    private static void lost() { lost(true); }

    private static void lost(boolean report) {
        if (!hadGps) return;
        hadGps = false;
        forget();
        interrupted=listeningGps && wanted();
        BlitzerWarn.lostFix();
        BlitzerService.refreshNotification(App.context());
        if(report && interrupted && announce() && OUTAGE.lost(SystemClock.elapsedRealtime())) BlitzerVoice.position(false);
    }

    private static void unlisten(LocationManager lm) {
        listening = listeningGps = false;
        if (lm == null) return;
        try { lm.removeUpdates(GPS); } catch (RuntimeException ignored) {}
        try { lm.removeUpdates(ROUGH); } catch (RuntimeException ignored) {}
    }

    private static boolean subscribe(LocationManager lm, List<String> providers, String name,
                                     long ms, float distance, LocationListener listener) {
        if (!providers.contains(name)) return false;
        try {
            lm.requestLocationUpdates(name, ms, distance, listener, Looper.getMainLooper());
            return true;
        } catch (RuntimeException e) {
            BlitzerDe.log("location " + name + ": " + e.getClass().getSimpleName());
            return false;
        }
    }

    /** GPS, network and passive are independent. If Android rejects a provider, the others
     * still work. Duplicate calls do not remove an active listener or keep postponing CHECK. */
    static void listen() {
        MAIN.removeCallbacks(CHECK);
        Context c = App.context();
        if (c == null) return;
        boolean want = wanted();
        boolean fine = c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean allowed = fine || c.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean slowNow = slow && resumed == 0 && !navigating;
        long now = SystemClock.elapsedRealtime();
        if (want) MAIN.postDelayed(CHECK, slowNow ? 10_000L : 5_000L);
        if (!want || !allowed) {
            if (listening) {
                unlisten((LocationManager) c.getSystemService(Context.LOCATION_SERVICE));
                BlitzerDe.log(!allowed ? "location: no permission" : "location: off");
            }
            retries = 0;
            retryAt = 0;
            lastGpsNs = 0;
            resetNotices();
            interrupted=false;
            lost();
            if (last != null) forget();
            return;
        }
        boolean change = slowNow != listeningSlow || fine != permittedFine;
        if (!change && now < retryAt) return;
        if (!change && listening && (!fine || hadGps)) return;
        try {
            LocationManager lm = (LocationManager)c.getSystemService(Context.LOCATION_SERVICE);
            if (change) retries = 0;
            retryAt = now + FixPolicy.retryMs(retries);
            retries = Math.min(3, retries + 1);
            listeningSlow = slowNow;
            permittedFine = fine;
            if (lm == null) return;
            if (!fine) lost();
            List<String> providers = lm.getAllProviders();
            if (listening && change) unlisten(lm);
            // Android replaces the same listener's previous registration for a provider.
            // Retain a working registration if renewing it fails.
            if (fine) listeningGps |= subscribe(lm, providers, LocationManager.GPS_PROVIDER,
                    slowNow ? 10_000L : 1000L, 0f, GPS);
            boolean rough = subscribe(lm, providers, LocationManager.PASSIVE_PROVIDER, 10_000L, 100f, ROUGH);
            rough |= subscribe(lm, providers, LocationManager.NETWORK_PROVIDER, 10_000L, 100f, ROUGH);
            boolean start = !listening;
            listening |= listeningGps || rough;
            if (!listening || !start) return;
            BlitzerDe.log("location: listening");
            // Prefer a usable GPS fix to a slightly newer coarse one. A cached location
            // outside the short acceptance window can warm the map but cannot warn.
            Location known = null;
            long time = SystemClock.elapsedRealtimeNanos();
            for (String provider : providers) {
                Location fix;
                try { fix = lm.getLastKnownLocation(provider); } catch (RuntimeException ignored) { continue; }
                if (!FixPolicy.usable(fix, time)) continue;
                if (listeningGps && FixPolicy.accept(fix, time, lastGpsNs)) {
                    located(fix);
                    return;
                }
                if (LocationManager.GPS_PROVIDER.equals(fix.getProvider())) continue;
                if (known == null || fix.getElapsedRealtimeNanos() > known.getElapsedRealtimeNanos()) known = fix;
            }
            if (FixPolicy.rough(known, last, time)) moved(known);
        } catch (RuntimeException e) {
            BlitzerDe.log("location: " + e.getClass().getSimpleName());
        }
    }

    /** Hands a fix on as if it came from GPS (the tests, and the background service's own updates). */
    static void located(Location l) {
        long now = SystemClock.elapsedRealtimeNanos();
        if (!FixPolicy.accept(l, now, lastGpsNs)) return;
        // If the first fix after a gap arrives before the timer, reset the old trip data
        // without announcing an outage that has already ended.
        if (hadGps && l.getElapsedRealtimeNanos() - lastGpsNs > FixPolicy.LIVE_NS) lost(false);
        lastGpsNs = l.getElapsedRealtimeNanos();
        boolean recovered = !hadGps;
        hadGps = true;
        interrupted=false;
        retries = 0;
        retryAt = SystemClock.elapsedRealtime() + FixPolicy.retryMs(0);
        // Moving again after a long stand: GPS at its full pace at once.
        if (slow && l.hasSpeed() && l.getSpeed() >= 3f) slow(false);
        moved(l);
        if (recovered) BlitzerService.refreshNotification(App.context());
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
            if(!announce()) resetNotices();
            else if(OUTAGE.restored(SystemClock.elapsedRealtime())) BlitzerVoice.position(true);
        } catch (Throwable t) {
            BlitzerDe.log("warn: " + t);
        }
    }

    /** A fix from a rough source: used for where to download and draw while GPS has none. No warnings. */
    private static void roughly(Location l) {
        if (l == null || LocationManager.GPS_PROVIDER.equals(l.getProvider())) return;   // GPS's own come to GPS
        long now = SystemClock.elapsedRealtimeNanos();
        if (hadGps && !FixPolicy.live(last, now)) lost();
        if (FixPolicy.rough(l, last, now)) moved(l);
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
            displayOff=false;
            BlitzerService.visibleAgain();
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
