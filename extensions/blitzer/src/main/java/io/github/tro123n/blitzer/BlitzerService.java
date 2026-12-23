package io.github.tro123n.blitzer;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

/**
 * A single visible location service for screen-off and independent warnings.
 * Started from a visible activity, never on boot. A user stop wins over a queued start.
 */
public final class BlitzerService extends Service {
    private static final String STOP = "io.github.tro123n.blitzer.STOP";
    private static final String MUTE = "io.github.tro123n.blitzer.MUTE_15";
    private static final String UNMUTE = "io.github.tro123n.blitzer.UNMUTE";
    static volatile boolean stopped;
    private static boolean starting;
    private static volatile java.lang.ref.WeakReference<BlitzerService> self = new java.lang.ref.WeakReference<>(null);
    private static final int NOTIFY_ID = 0x5B18, NOTIFY_PAUSED = 0x5B19;
    static volatile boolean running;
    /** Running as the screen-off guard (else as the background warnings). */
    static volatile boolean guard;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock awake;
    private final BackgroundMode.Motion motion = new BackgroundMode.Motion();
    private long movedAt, checkedAt;
    private BroadcastReceiver screen;

    private final Runnable idle = new Runnable() {
        @Override public void run() {
            handler.removeCallbacks(this);
            if (!running) return;
            try {
                tick();
            } catch (Throwable t) {
                BlitzerDe.log("background: " + t);
            }
            if (running) handler.postDelayed(this, QuickRide.running() && !Gps.slowNow() ? 15_000L : 60_000L);
        }
    };

    /** Once a minute: still moving? The notification's line; GPS slower, or a pause, after long standing. */
    private void tick() {
        checkedAt = SystemClock.elapsedRealtime();
        long still = checkedAt - movedAt;
        if (!BlitzerDe.ON || !BlitzerDe.ALERT || stopped ||
                checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            stopSelf();
            return;
        }
        long interval = BackgroundMode.interval(Gps.resumedCount() > 0, Gps.navigatingNow(), still);
        if (interval == 0) {
            notifyPaused();
            stopSelf();
            return;
        }
        Gps.pace(interval);
        PowerManager pm = getSystemService(PowerManager.class);
        keepAwake(BackgroundMode.needCpu(pm != null && pm.isInteractive(), Gps.navigatingNow(), still));
        show();
    }

    /** Re-evaluate the service on a mode change instead of waiting a minute for the timer. */
    static void stateChanged() {
        BlitzerService s = self.get();
        if (s == null || !running || stopped) return;
        s.handler.removeCallbacks(s.idle);
        s.handler.post(s.idle);
    }

    /** A location delivery also runs after deep sleep, when Handler uptime has barely advanced.
     * Resume on the first reliable movement and service the elapsed-time deadlines while parked. */
    static void fix(android.location.Location l) {
        BlitzerService s = self.get();
        if (s == null || !running || stopped) return;
        long now = SystemClock.elapsedRealtime();
        boolean moving = s.motion.moving(l);
        if (moving) s.movedAt = now;
        // Both listeners deliver on the main thread. Acquire the short wake lock before
        // returning the location callback to Android when the phone starts moving again.
        boolean threshold = !Gps.foreground() && BackgroundMode.interval(false, false, now - s.movedAt)
                != BackgroundMode.interval(false, false, s.checkedAt - s.movedAt);
        if ((moving && Gps.slowNow()) || threshold || now - s.checkedAt >= 60_000L) s.idle.run();
    }

    /** From the lifecycle and the settings: running as the guard ([guard]) or as the background warnings. */
    static void start(Context c, boolean guard) {
        if (stopped || starting || !BlitzerDe.ON || !BlitzerDe.ALERT || Gps.resumedCount() == 0) return;
        if (running) {
            BlitzerService.guard = guard;
            Gps.slow(false);
            return;
        }
        // Without location access the location service cannot go to the foreground -- and a service started for the
        // foreground that never gets there takes Maps down with it. Not started at all then.
        if (c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            BlitzerDe.log("background: not started, no location access");
            return;
        }
        try {
            starting = true;
            if (c.startForegroundService(new Intent(c, BlitzerService.class)) == null) starting = false;
        } catch (Throwable t) {
            starting = false;
            BlitzerDe.log("background: not started, " + t);
        }
    }

    static void stop(Context c) {
        if (!running && !starting) return;
        starting = false;
        try {
            c.stopService(new Intent(c, BlitzerService.class));
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        self = new java.lang.ref.WeakReference<>(this);
        // The screen going off while Maps is being left: the guard stays (the phone went into a pocket).
        screen = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                    Pocket.screenOff();
                    if (running && !stopped) keepAwake(BackgroundMode.needCpu(false, Gps.navigatingNow(),
                            SystemClock.elapsedRealtime() - movedAt));
                } else {
                    keepAwake(false);
                    if (Intent.ACTION_USER_PRESENT.equals(i.getAction()) && Gps.resumedCount() == 0) Pocket.mapsLeft();
                }
            }
        };
        try {
            IntentFilter events = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            events.addAction(Intent.ACTION_SCREEN_ON);
            events.addAction(Intent.ACTION_USER_PRESENT);
            registerReceiver(screen, events);
        } catch (Throwable t) {
            screen = null;
            BlitzerDe.log("guard: no screen receiver, " + t);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        starting = false;
        String action = intent == null ? null : intent.getAction();
        if (MUTE.equals(action) || UNMUTE.equals(action)) {
            if (running) BlitzerWarn.muteAll(this, MUTE.equals(action) ? 15 : 0);
            else stopSelf();
            return START_NOT_STICKY;
        }
        if (STOP.equals(action)) {
            stopped = true;
            QuickRide.end();
            BlitzerVoice.cancel();
            BlitzerVoice.quiet();
            BlitzerDe.log("background: stopped from its notification");
            // "Beenden" means it: the drive mode, which brought the background warnings back at each leaving of Maps, ends too.
            try {
                if (Drive.on()) Drive.stop(null, "notification");
            } catch (Throwable ignored) {
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        if (stopped || !BlitzerDe.ON || !BlitzerDe.ALERT || (!BlitzerDe.SERVICE && !BlitzerDe.POCKET && !QuickRide.requested()) || intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        guard = !QuickRide.requested() && !BlitzerDe.SERVICE && BlitzerDe.POCKET;
        if (!running) movedAt = checkedAt = SystemClock.elapsedRealtime();
        try {
            BlitzerVoice.channels(this);
            // The type is Android 10's; before it the two-argument call (the other one does not exist there: the
            // service would stop at once and Android end Maps for not having started it in the foreground).
            if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(NOTIFY_ID, notification(false), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            else startForeground(NOTIFY_ID, notification(false));
        } catch (Throwable t) {
            BlitzerDe.log("background: " + t);
            stopSelf();
            return START_NOT_STICKY;
        }
        boolean was = running;
        running = true;
        BlitzerDe.log(guard ? "guard: on" : "background: on");
        if (!was) Gps.relisten();
        QuickRide.started();
        Gps.slow(false);
        PowerManager pm = getSystemService(PowerManager.class);
        keepAwake(BackgroundMode.needCpu(pm != null && pm.isInteractive(), Gps.navigatingNow(),
                SystemClock.elapsedRealtime() - movedAt));
        BlitzerDe.foreground();
        if (Gps.resumedCount() == 0) Pocket.mapsLeft();
        handler.removeCallbacks(idle);
        handler.postDelayed(idle, QuickRide.running() ? 5000L : 60_000L);
        return START_NOT_STICKY;
    }

    // An explicit, labelled rehearsal uses a different ID so it cannot replace a live warning.
    private static final int TEST_ID = 0x5B1A;
    private static final Runnable TEST = () -> {
        BlitzerService s = self.get();
        if (s == null || !running || stopped || !BlitzerDe.ALERT || !BackgroundMode.allowWarnings()
                || BlitzerDe.MUTED_UNTIL > System.currentTimeMillis() || BlitzerWarn.countryMuted()) return;
        try {
            String title = BlitzerDe.t("Probewarnung", "Test warning");
            NotificationManager nm = s.getSystemService(NotificationManager.class);
            if (nm != null && BlitzerDe.BACKGROUND) {
                nm.notify(TEST_ID, new Notification.Builder(s, BlitzerVoice.CHANNEL_WARN)
                        .setSmallIcon(android.R.drawable.ic_dialog_info)
                        .setContentTitle(title).setContentText(Pocket.statusLine())
                        .setCategory(Notification.CATEGORY_NAVIGATION).setVisibility(Notification.VISIBILITY_PRIVATE)
                        .setContentIntent(BlitzerVoice.openMaps(s)).setAutoCancel(true).setTimeoutAfter(30_000L).build());
            }
            if (BlitzerWarn.warningActive()) return; // A live warning takes audio and haptic priority.
            if (QuickRide.chime()) Chime.camera();
            if (BlitzerDe.VOICE) BlitzerVoice.sayAfter(title, QuickRide.chime() ? Chime.CAMERA_MS : 0);
            boolean pattern = (QuickRide.running() ? QuickRide.buzz : Pocket.on() && (BlitzerDe.POCKET_WHEN != 0 || Pocket.screenAway(s)))
                    && Pocket.vibrate(s, BlitzerDe.POCKET_PATTERN, false);
            if (!pattern && QuickRide.vibrate()) BlitzerVoice.vibrate(false);
        } catch (Throwable t) {
            BlitzerDe.log("background test: " + t.getClass().getSimpleName());
        }
    };

    static void test(Context c) {
        BlitzerService s = self.get();
        String message;
        if (!running || s == null || stopped || !BlitzerDe.ALERT) message = status();
        else if (BlitzerDe.MUTED_UNTIL > System.currentTimeMillis() || BlitzerWarn.countryMuted())
            message = BlitzerDe.t("Warnungen stumm", "Warnings muted");
        else {
            s.handler.removeCallbacks(TEST);
            s.handler.postDelayed(TEST, 10_000L);
            message = BlitzerDe.t("Jetzt sperren. Probewarnung in 10 Sekunden.", "Lock now. Test warning in 10 seconds.");
        }
        android.widget.Toast.makeText(c, message, android.widget.Toast.LENGTH_LONG).show();
    }

    private String previousStatus;

    private Notification notification(boolean onlyChanged) {
        boolean muted = BlitzerDe.MUTED_UNTIL > System.currentTimeMillis();
        String title = QuickRide.requested() || BlitzerDe.SERVICE ? BlitzerDe.t("Blitzer.me im Hintergrund", "Blitzer.me in the background")
                : guard ? BlitzerDe.t("Blitzer.de bei Bildschirmsperre", "Blitzer.de when locked")
                : BlitzerDe.t("Blitzer.de im Fahrmodus", "Blitzer.de in drive mode");
        String line = BlitzerWarn.countryMuted() ? BlitzerDe.t("Warnungen in diesem Land aus", "Warnings off in this country")
                : Pocket.statusLine();
        String source = BlitzerDe.sourceLabel();
        if (muted && !line.contains("🔇")) line += " · 🔇";
        String status = title + "\n" + line + "\n" + source + "\n" + muted;
        if (onlyChanged && status.equals(previousStatus)) return null;
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, BlitzerService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent toggle = PendingIntent.getService(this, 2,
                new Intent(this, BlitzerService.class).setAction(muted ? UNMUTE : MUTE),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(this, BlitzerVoice.CHANNEL_BACKGROUND)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(BlitzerVoice.openMaps(this))
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .addAction(new Notification.Action.Builder(null, muted ? BlitzerDe.t("Ton wieder an", "Unmute")
                        : BlitzerDe.t("15 Min. stumm", "Mute 15 min"), toggle).build())
                .addAction(new Notification.Action.Builder(null, BlitzerDe.t("Beenden", "Stop"), stop).build());
        b.setContentTitle(title)
                .setContentText(line)
                .setStyle(new Notification.BigTextStyle().bigText(line + "\n" + source));
        Notification n = b.build();
        previousStatus = status;
        return n;
    }

    /** Running: its notification written again now (muted or not, say). Main thread. */
    static void refreshNotification(Context c) {
        BlitzerService s = self.get();
        if (s != null && running) s.show();
    }

    static String status() {
        if (!BlitzerDe.ALERT) return BlitzerDe.t("Warnungen deaktiviert", "Warnings disabled");
        if (stopped) return BlitzerDe.t("Manuell beendet", "Stopped manually");
        if (!running) return starting ? BlitzerDe.t("Startet …", "Starting …") : BlitzerDe.t("Dienst inaktiv", "Service inactive");
        return Pocket.statusLine() + "\n" + BlitzerDe.sourceLabel();
    }

    /** The notification again (its status line). */
    private void show() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            Notification update = notification(true);
            if (update != null) nm.notify(NOTIFY_ID, update);
        } catch (Throwable ignored) {
            previousStatus = null;
        }
    }

    /** After 3 hours standing still: a note how to go on. */
    private void notifyPaused() {
        try {
            Notification n = new Notification.Builder(this, BlitzerVoice.CHANNEL_BACKGROUND)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle(BlitzerDe.t("Blitzer-Wächter pausiert", "Camera guard paused"))
                    .setContentText(BlitzerDe.t("3 Stunden Stillstand – Maps öffnen, dann geht es weiter", "3 hours standing still -- open Maps to go on"))
                    .setContentIntent(BlitzerVoice.openMaps(this))
                    .setAutoCancel(true)
                    .build();
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIFY_PAUSED, n);
        } catch (Throwable ignored) {
        }
    }

    /** The phone kept awake while the guard is on and you move (timers and downloads go on with the screen off). */
    private void keepAwake(boolean on) {
        try {
            if (on) {
                if (awake == null) {
                    PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                    if (pm == null) return;
                    awake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Blitzer:guard");
                    awake.setReferenceCounted(false);
                }
                // One status interval plus 30 seconds for a delayed callback.
                awake.acquire(90_000L);
            } else if (awake != null && awake.isHeld()) {
                awake.release();
            }
        } catch (Throwable t) {
            BlitzerDe.log("guard: awake " + t);
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Maps swiped away: the guard ends with it, and the drive mode (you closed Maps: you are done).
        BlitzerDe.log("background: Maps closed, stopping");
        try {
            if (Drive.on()) Drive.stop(null, "Maps closed");
        } catch (Throwable ignored) {
        }
        stopSelf();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        starting = false;
        running = false;
        QuickRide.end();
        guard = false;
        self.clear();
        handler.removeCallbacks(TEST);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            try { nm.cancel(TEST_ID); } catch (RuntimeException ignored) {}
        }
        BlitzerVoice.cancel();
        BlitzerDe.foreground();
        handler.removeCallbacks(idle);
        keepAwake(false);
        Gps.slow(false);
        if (screen != null) {
            try {
                unregisterReceiver(screen);
            } catch (Throwable ignored) {
            }
            screen = null;
        }
        Gps.relisten();
        BlitzerDe.log("background: off");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
