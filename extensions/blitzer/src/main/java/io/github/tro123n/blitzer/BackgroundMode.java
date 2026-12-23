package io.github.tro123n.blitzer;

/** A single policy for the wizard, the settings page and the location service.
 * Old installations keep their independent choices for vibration and notification delivery. */
final class BackgroundMode {
    static final int MAP = 0, NAV = 1, LOCK = 2, ALWAYS = 3;
    private BackgroundMode() {}

    static int of(boolean notifications, boolean pocket, boolean service) {
        return service ? ALWAYS : pocket ? LOCK : notifications ? NAV : MAP;
    }

    static int selected(android.content.Context c) {
        return of(BlitzerDe.pref(c, BlitzerDe.KEY_BACKGROUND), BlitzerDe.pref(c, BlitzerDe.KEY_POCKET),
                BlitzerDe.pref(c, BlitzerDe.KEY_SERVICE));
    }

    /** The setup page, mode picker and continuous GPS switch edit the same three options. */
    static void select(android.content.Context c, int mode) {
        boolean pattern = mode == LOCK || (mode == ALWAYS && BlitzerDe.pref(c, BlitzerDe.KEY_POCKET));
        BlitzerDe.prefs(c).edit().putBoolean(BlitzerDe.KEY_BACKGROUND, mode != MAP)
                .putBoolean(BlitzerDe.KEY_POCKET, pattern).putBoolean(BlitzerDe.KEY_SERVICE, mode == ALWAYS).apply();
    }

    static String[] labels() {
        return new String[]{BlitzerDe.t("Nur bei sichtbarer Karte", "Only while Maps is visible"),
                BlitzerDe.t("Auch bei laufender Navigation", "Also during navigation"),
                BlitzerDe.t("Navigation und gesperrter Bildschirm", "Navigation and locked screen"),
                BlitzerDe.t("Auch ohne Route und in anderen Apps", "Also without a route and in other apps")};
    }

    static boolean keep(int mode, boolean visible, boolean locked, boolean navigation) {
        return mode == ALWAYS || (mode == LOCK && (visible || locked || navigation));
    }

    static boolean warn(int mode, boolean visible, boolean locked, boolean navigation, boolean service) {
        if (visible && !locked) return true;
        if (mode == MAP) return false;
        return navigation || (service && keep(mode, false, locked, false));
    }

    static boolean allowWarnings() {
        android.content.Context c = App.context();
        if (c == null) return true;
        boolean visible = Gps.resumedCount() > 0;
        int mode = QuickRide.running() ? ALWAYS : of(BlitzerDe.BACKGROUND, BlitzerDe.POCKET, BlitzerDe.SERVICE);
        return warn(mode, visible, (visible || mode == LOCK) && Pocket.screenAway(c),
                Gps.navigatingNow() && !BlitzerService.stopped, BlitzerService.running && !BlitzerService.stopped);
    }

    static boolean stale(long nowNs, long fixNs, float accuracy) {
        return fixNs <= 0 || fixNs > nowNs || nowNs - fixNs > 30_000_000_000L
                || !Float.isFinite(accuracy) || accuracy < 0 || accuracy > 80f;
    }

    static final long FAST_MS = 1000L, IDLE_MS = 3000L, PARKED_MS = 10_000L;
    static final long IDLE_AFTER_MS = 120_000L;

    /** Zero ends a parked service. A visible map or guidance always gets the full rate. */
    static long interval(boolean visible, boolean navigation, long stillMs) {
        if (visible || navigation || stillMs < IDLE_AFTER_MS) return FAST_MS;
        if (stillMs >= Pocket.PAUSE_AFTER_MS) return 0;
        return stillMs >= Pocket.SLOW_AFTER_MS ? PARKED_MS : IDLE_MS;
    }

    static boolean needCpu(boolean interactive, boolean navigation, long stillMs) {
        return !interactive && (navigation || stillMs < IDLE_AFTER_MS);
    }

    /** Only fresh GPS fixes enter this tracker. Avoid treating the speed inferred from two noisy
     * positions a second apart as motion. Keep an anchor for slow traffic and fixes without speed. */
    static final class Motion {
        private android.location.Location anchor;

        boolean moving(android.location.Location fix) {
            float accuracy = fix.hasAccuracy() ? fix.getAccuracy() : 0f;
            if (accuracy > 40f) return false;
            boolean moving = fix.hasSpeed() && Float.isFinite(fix.getSpeed()) && fix.getSpeed() >= 3f;
            if (!moving && anchor != null) {
                float margin = accuracy + (anchor.hasAccuracy() ? anchor.getAccuracy() : 0f);
                moving = anchor.distanceTo(fix) >= Math.max(35f, 1.5f * margin);
            }
            if (moving || anchor == null) anchor = fix;
            return moving;
        }
    }
}
