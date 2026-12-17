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

    static String[] labels() {
        return new String[]{BlitzerDe.t("Nur bei sichtbarer Karte", "Only while Maps is visible"),
                BlitzerDe.t("Auch bei laufender Navigation", "Also during navigation"),
                BlitzerDe.t("Navigation und gesperrter Bildschirm", "Navigation and locked screen"),
                BlitzerDe.t("Auch ohne Route und in anderen Apps", "Also without a route and in other apps")};
    }

    static int current() {
        return QuickRide.requested() ? ALWAYS : of(BlitzerDe.BACKGROUND, BlitzerDe.POCKET, BlitzerDe.SERVICE);
    }

    static boolean keep(int mode, boolean visible, boolean locked, boolean navigation) {
        return mode == ALWAYS || mode == NAV && navigation || mode == LOCK && (visible || locked || navigation);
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
                || !Float.isFinite(accuracy) || accuracy <= 0f || accuracy > 80f;
    }
}
