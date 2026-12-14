package io.github.tro123n.blitzer;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.os.SystemClock;
import android.widget.Toast;

/** One explicitly started trip. Never persist a running session or change the user's automatic service policy. */
final class QuickRide {
    private QuickRide() {}
    static final String BUTTON = "blitzer_trip_button", SOUND = "blitzer_trip_sound",
            BUZZ = "blitzer_trip_buzz", RANGE = "blitzer_trip_range",
            X = "blitzer_trip_x", Y = "blitzer_trip_y";
    static final int[] METRES = {0, 200, 300, 500, 800, 1000, 1500, 2000, 3000};
    static volatile boolean button = true, sound = true, buzz = true;
    static volatile int distance;
    private static volatile boolean requested;
    private static long token;

    static void read(Context c) {
        button = BlitzerDe.pref(c, BUTTON);
        sound = BlitzerDe.pref(c, SOUND);
        buzz = BlitzerDe.pref(c, BUZZ);
        distance = METRES[BlitzerDe.choice(c, RANGE, METRES.length, 0)];
    }

    static String[] labels() {
        String[] result = new String[METRES.length];
        result[0] = BlitzerDe.t("Wie bei der Navigation", "Same as navigation");
        for (int i = 1; i < result.length; i++) result[i] = METRES[i] + " m";
        return result;
    }

    static boolean requested() { return requested; }
    static boolean running() { return requested && BlitzerService.running && !BlitzerService.stopped; }
    static boolean predicting() { return running() && !Gps.navigatingNow(); }
    static boolean chime() { return running() ? sound : BlitzerDe.CHIME; }
    static boolean vibrate() { return running() ? buzz : BlitzerDe.VIBRATE; }

    static String buttonText() {
        return !requested ? BlitzerDe.t("Blitzer starten", "Start alerts")
                : running() ? BlitzerDe.t("Blitzer stoppen", "Stop alerts") : BlitzerDe.t("Startet …", "Starting …");
    }

    static void toggle(Activity a) {
        if (requested) {
            BlitzerService.stopped = true;
            end();
            BlitzerService.stop(a);
            BlitzerVoice.cancel();
            BlitzerVoice.quiet();
            return;
        }
        if (!BlitzerDe.ON || !BlitzerDe.ALERT ||
                a.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(a, BlitzerDe.t("Warnungen und genauen Standort aktivieren.", "Enable warnings and precise location."), Toast.LENGTH_LONG).show();
            BlitzerSettings.open(a, BlitzerSettings.PAGE_BACKGROUND);
            return;
        }
        if (BlitzerDe.MUTED_UNTIL > System.currentTimeMillis() || BlitzerWarn.countryMuted()) {
            Toast.makeText(a, BlitzerDe.t("Warnungen stumm", "Warnings muted"), Toast.LENGTH_LONG).show();
        }
        requested = true;
        long attempt = ++token;
        BlitzerService.stopped = false;
        BlitzerService.start(a, false);
        if (running()) started();
        else BlitzerBanner.driveChanged();
        BlitzerDe.MAIN.postDelayed(() -> {
            if (attempt != token || !requested || running()) return;
            end();
            Context c = App.context();
            if (c != null) Toast.makeText(c, BlitzerDe.t("Dienst nicht gestartet. Standort und Installation prüfen.",
                    "Service did not start. Check location and installation."), Toast.LENGTH_LONG).show();
        }, 6000L);
    }

    static void started() {
        if (!running()) return;
        Location l = Gps.lastLocation();
        if (l != null && !BackgroundMode.stale(SystemClock.elapsedRealtimeNanos(), l.getElapsedRealtimeNanos(),
                l.hasAccuracy() ? l.getAccuracy() : Float.NaN)) Drive.fix(l);
        BlitzerDe.pump();
        BlitzerBanner.driveChanged();
        Context c = App.context();
        if (c != null) BlitzerService.refreshNotification(c);
    }

    static void end() {
        if (!requested) return;
        requested = false;
        token++;
        Drive.endPrediction();
        BlitzerBanner.driveChanged();
    }
}
