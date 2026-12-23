package io.github.tro123n.blitzer;

import static io.github.tro123n.blitzer.BackgroundMode.*;
import static io.github.tro123n.blitzer.DownloadTest.check;

/** Test the visual decisions independently of the Android frame clock and the service independently of the OS. */
public final class AdaptiveTest {
    // Interrupt at every sampled frame. The first state of the opposite transition must
    // be identical and its last state must be the starting endpoint of the old one.
    private static boolean reversible() {
        float[] state = new float[4], reverse = new float[4];
        boolean[] flags = {true, false};
        for (int hz : new int[]{30, 60, 90, 120, 144}) {
            for (int kmh = 0; kmh <= 180; kmh++) {
                float pace = CardDynamics.pace(kmh);
                for (boolean open : flags) for (boolean urgent : flags) {
                    float base = open ? 0 : 1, prev = base;
                    long ms = CardDynamics.morphMs(open, urgent, base, base, pace);
                    int n = (int) Math.ceil(ms * hz / 1000.0);
                    for (int i = 0; i <= n; i++) {
                        CardBrain.morphFrame(state, open, urgent, i / (float) n, base, 1 - base, base, 1 - base);
                        for (float f : state) if (!Float.isFinite(f) || f < -1e-5 || f > 1.00001) return false;
                        if (Math.abs(state[2] + state[3] - 1) > 1e-5) return false;
                        if (open ? prev > state[0] + 1e-5 : prev < state[0] - 1e-5) return false;
                        prev = state[0];
                        CardBrain.morphFrame(reverse, !open, !urgent, 0, state[0], state[1], state[2], state[3]);
                        for (int c = 0; c < 4; c++) if (Math.abs(state[c] - reverse[c]) > 1e-5) return false;
                        CardBrain.morphFrame(reverse, !open, !urgent, 1, state[0], state[1], state[2], state[3]);
                        if (Math.abs(reverse[0] - base) > 1e-5 || Math.abs(reverse[2] - base) > 1e-5) return false;
                    }
                    if (Math.abs(prev - (1 - base)) > 1e-5) return false;
                }
            }
        }
        return true;
    }

    private static boolean models() {
        StreetModels m = new StreetModels();
        int n = StreetModels.SIZE;
        java.util.Set<Integer> silhouettes = new java.util.HashSet<>();
        for (int kind=0;kind<=Icons.CLOSURE;kind++) {
            if (kind==Icons.ROADWORKS || kind==Icons.CLOSURE) {
                if (StreetModels.kind(kind, "") != -1) return false;
                continue;
            }
            if (StreetModels.kind(kind, "") != kind) return false;
            for (int pitch : new int[]{36,52,72}) for (int yaw=0;yaw<360;yaw+=30) {
                int[] image = m.render(kind,yaw,pitch);
                if (yaw==0 && pitch==52) silhouettes.add(java.util.Arrays.hashCode(image));
                int occupied = 0;
                for (int i=0;i<image.length;i++) if ((image[i]>>>24)>245) {
                    if (i<n || i>=n*(n-1) || i%n==0 || i%n==n-1) return false;
                    occupied++;
                }
                if (occupied<100) return false;
            }
        }
        // Repeat after rendering other views: depth and colour must not bleed between models.
        int[] first = m.render(Icons.CAMERA_MOBILE,0,52);
        int[] back = m.render(Icons.CAMERA_MOBILE,180,52);
        return silhouettes.size()==12 && !java.util.Arrays.equals(first,back)
                && java.util.Arrays.equals(first,m.render(Icons.CAMERA_MOBILE,0,52))
                && StreetModels.kind(Icons.HAZARD,"22")==-1 && StreetModels.kind(Icons.HAZARD,"26")==-1
                && StreetModels.kind(Icons.HAZARD,"closure")==-1;
    }

    private static boolean projection() {
        for (int angle=-180;angle<=180;angle+=5) for (int pitch=0;pitch<=75;pitch+=5) {
            double co = 30*Math.cos(Math.toRadians(angle)), si = 30*Math.sin(Math.toRadians(angle));
            double k = Math.cos(Math.toRadians(pitch));
            double rotation = NavigationModels.rotation(co,-si*k,-si,-co*k);
            double result = NavigationModels.pitch(co,-si*k,-si,-co*k);
            if (!(Math.abs(result-pitch)<.00001) || !(Roads.turn(angle,rotation)<.00001)) return false;
        }
        return Double.isNaN(NavigationModels.pitch(0,0,0,0)) && NavigationModels.yaw(0,90)==270
                && NavigationModels.yaw(359,1)==0 && NavigationModels.yaw(90,90)==0;
    }

    private static void powerPolicy() {
        long minute = 60_000L;
        check("standby enters exactly at two and ten minutes",
                interval(false, false, 2 * minute - 1) == 1000
                        && interval(false, false, 2 * minute) == 3000
                        && interval(false, false, 10 * minute - 1) == 3000
                        && interval(false, false, 10 * minute) == 10_000);
        check("only an unattended 3-hour stand pauses tracking",
                interval(false, false, 180 * minute - 1) == 10_000
                        && interval(false, false, 180 * minute) == 0
                        && interval(true, false, 180 * minute) == 1000
                        && interval(false, true, 180 * minute) == 1000);
        check("screen on or parked releases CPU, locked navigation keeps it",
                !needCpu(true, false, 0) && !needCpu(true, true, 0)
                        && needCpu(false, false, 2 * minute - 1) && !needCpu(false, false, 2 * minute)
                        && needCpu(false, true, 180 * minute));
        Motion motion = new Motion();
        android.location.Location parked = new android.location.Location(51.0, 7.0);
        parked.speed = 0;
        android.location.Location drift = new android.location.Location(51.00016, 7.0);
        drift.speed = 0;
        check("stationary GPS scatter does not keep the CPU awake", !motion.moving(parked) && !motion.moving(drift));
        android.location.Location noisy = new android.location.Location(51.0004, 7.0);
        noisy.accuracy = 60;
        noisy.speed = 20;
        check("an imprecise speed spike cannot wake full rate", !motion.moving(noisy));
        android.location.Location crawl = new android.location.Location(51.00034, 7.0) {
            @Override public boolean hasSpeed() { return false; }
        };
        check("slow traffic without speed advances the anchor only once", motion.moving(crawl) && !motion.moving(crawl));
        android.location.Location start = new android.location.Location(51.00034, 7.0);
        start.speed = 3;
        check("the first moving fix resumes GPS and the CPU while locked",
                motion.moving(start) && interval(false, false, 0) == 1000 && needCpu(false, false, 0));
        long now = 90_000_000_000L;
        check("passive GPS cannot replay old or duplicate positions",
                Gps.acceptsGps(now, now, now - 1, 10f) && !Gps.acceptsGps(now, now, now, 10f)
                        && !Gps.acceptsGps(now, now - 1, now, 10f)
                        && !Gps.acceptsGps(now, now - 31_000_000_000L, 0, 10f)
                        && !Gps.acceptsGps(now, now + 1, 0, 10f)
                        && !Gps.acceptsGps(now, now, 0, -1f));
    }

    public static void main(String[] args) {
        powerPolicy();
        CardDynamics.DetailPeek peek = new CardDynamics.DetailPeek();
        check("four seconds per report, independent of GPS ticks", peek.remaining(42, 100) == 4000
                && peek.remaining(42, 4099) == 1 && peek.remaining(42, 4100) == 0
                && peek.remaining(42, 7000) == 0 && peek.remaining(43, 7000) == 4000);
        peek.reset();
        check("a new trip can reintroduce the same camera", peek.remaining(43, 12000) == 4000);
        check("all 12 model types: visible and unclipped in 432 poses, exclusions, deterministic depth buffer", models());
        check("screen projection follows rotation and pitch, including north crossing", projection());
        check("fold survives distance changes and reopens on new warning or new preview",
                CardDynamics.stayFolded(false,0,0,true,17,17)
                && CardDynamics.stayFolded(true,21,21,false,0,0)
                && !CardDynamics.stayFolded(false,0,0,true,18,17)
                && !CardDynamics.stayFolded(true,17,Long.MIN_VALUE,true,17,17)
                && !CardDynamics.stayFolded(true,18,17,false,0,0));
        android.util.Log.QUIET = true;
        check("morph reversibility at 30 to 144 Hz and 0 to 180 km/h", reversible());
        check("fast fold, short but visible", CardDynamics.morphMs(false,false,1,1,0) == 235
                && CardDynamics.morphMs(true,true,0,0,0) == 240);
        check("224 pixel images survive high display density", StreetModels.SIZE == 224);
        check("reject stale, missing and future mobile or fixed timestamps",
                !AppData.withinAge(0,2000,3000) && !AppData.withinAge(2001,2000,3000)
                && AppData.withinAge(1100,2000,1000) && !AppData.withinAge(1000,2000,1000));
        check("short trip distances independent of normal settings", QuickRide.METRES[0]==0
                && QuickRide.METRES[3]==500 && QuickRide.METRES[8]==3000 && !QuickRide.running());
        int previous = Notices.hidden;
        Notices.hidden = Notices.TOLLS;
        check("tolls without a route prefix and in the navigation status", Notices.selected("Mautstraßen")
                && Notices.selected("Später fallen noch Mautgebühren an") && Notices.selected("Tolls remaining")
                && Notices.selected("Péages restants") && !Notices.selected("Zone mit Verkehrsbeschränkung"));
        check("avoid-tolls option, consent, route choice and mixed alerts remain visible",
                !Notices.selected("Mautstraßen vermeiden") && !Notices.selected("Diese Route hat Mautgebühren und eingeschränkte Zufahrt")
                && !Notices.selected("Ausgewählte Route: über A4, mit Mautgebühren")
                && !Notices.selected("Mautgebühren jetzt bezahlen?"));
        Notices.hidden = Notices.RESTRICTIONS;
        check("access restrictions work independently in all three languages",
                Notices.selected("Route führt durch Zone mit Verkehrsbeschränkung")
                && Notices.selected("Limited Traffic Zone on route")
                && Notices.selected("Zone à trafic limité sur l'itinéraire")
                && Notices.selected("Zufahrtsbeschränkungen") && !Notices.selected("Mautstraßen"));
        check("stable native resource names work across builds",
                Notices.role("trip_card_toll_notice") == Notices.TOLLS
                && Notices.role("status_panel_navigation_icon_tolls") == Notices.TOLLS
                && Notices.role("trip_card_low_traffic_zone_notice") == Notices.RESTRICTIONS
                && Notices.role("trip_card_generic_restricted_zone_notice") == Notices.RESTRICTIONS
                && Notices.role("trip_card_unknown_restricted_zone_notice") == Notices.RESTRICTIONS
                && Notices.role("avoid_tolls") == 0 && Notices.role("trip_card_trip_summary") == 0);
        Notices.hidden = Notices.ALL & ~Notices.RESTRICTIONS;
        check("other does not swallow a visible restriction", !Notices.selected("Diese Route enthält Zufahrtsbeschränkungen"));
        Notices.hidden = Notices.TOLLS | Notices.RESTRICTIONS;
        check("both kinds enabled", Notices.selected("Mautstraße mit eingeschränkter Zufahrt"));
        Notices.hidden = Notices.CLOSED;
        check("closed destination / arrival / English / French", Notices.selected("Der Laden hat geschlossen")
                && Notices.selected("Das Ziel ist bei deiner\nAnkunft möglicherweise geschlossen.")
                && Notices.selected("Your destination may be closed when you arrive.")
                && Notices.selected("Ce lieu sera fermé à votre arrivée."));
        check("do not dismiss road closures or normal opening hours", !Notices.selected("Diese Straße ist geschlossen")
                && !Notices.selected("Geschlossen · Öffnet um 09:00") && !Notices.selected("Road closed")
                && !Notices.selected("Diese Route enthält Mautstraßen"));
        check("inline arrival only", Notices.arrivalWarning("bei deiner ankunft geschlossen")
                && !Notices.arrivalWarning("ist geschlossen"));
        Notices.hidden = Notices.HOURS | Notices.PARKING;
        check("separate settings for hours and parking", Notices.selected("Das Geschäft schließt bald")
                && Notices.selected("Parking may be difficult") && !Notices.selected("Das Ziel ist geschlossen"));
        Notices.hidden = Notices.ALL;
        check("all notice categories selectable", Notices.labels().length==14 && Notices.selected("Diese Route enthält Tunnel")
                && Notices.selected("Route führt über eine Fähre und eine Mautstraße")
                && !Notices.selected("Zugriff auf den Standort erlauben?"));
        Notices.hidden = 0;
        Notices.setPhrases("Meine eigene Meldung");
        check("custom notice normalizes whitespace without matching unrelated text", Notices.selected("MEINE  eigene\nMeldung")
                && !Notices.selected("Das Ziel ist geschlossen"));
        Notices.setPhrases("");
        Notices.hidden = previous;
        check("migrate all eight preference combinations",
                of(false, false, false) == MAP && of(true, false, false) == NAV
                && of(false, true, false) == LOCK && of(true, true, false) == LOCK
                && of(false, false, true) == ALWAYS && of(true, false, true) == ALWAYS
                && of(false, true, true) == ALWAYS && of(true, true, true) == ALWAYS);
        for (int mode = MAP; mode <= ALWAYS; mode++) {
            check("visible " + mode, warn(mode, true, false, false, false));
            check("navigation and home " + mode, warn(mode, false, false, true, false) == (mode != MAP));
            check("power button before pause " + mode, warn(mode, true, true, false, true) == (mode >= LOCK));
            check("locked " + mode, warn(mode, false, true, false, true) == (mode >= LOCK));
            check("another app " + mode, warn(mode, false, false, false, true) == (mode == ALWAYS));
            check("no service " + mode, !warn(mode, false, true, false, false));
            check("service while visible " + mode, keep(mode, true, false, false) == (mode >= LOCK));
            check("service on lock " + mode, keep(mode, false, true, false) == (mode >= LOCK));
            check("service in another app " + mode, keep(mode, false, false, false) == (mode == ALWAYS));
        }
        long now = 90_000_000_000L;
        check("GPS validity", !stale(now, now - 30_000_000_000L, 80f)
                && stale(now, now - 30_000_000_001L, 20f) && stale(now, 0, 0) && stale(now, now + 1, 0)
                && stale(now, now, 81f) && stale(now, now, Float.NaN));
        CardDynamics.Speed speed = new CardDynamics.Speed();
        speed.sample(35, 1000);
        speed.sample(195, 1100);
        speed.sample(Float.NaN, 1300);
        speed.sample(80, 999);
        check("spike and out-of-order ignored", speed.paceAt(1300) == 0);
        speed.sample(130, 6000);
        check("highway and signal loss", speed.paceAt(6000) == 1 && speed.paceAt(11000) > 0
                && speed.paceAt(11000) < 1 && speed.paceAt(14000) == 0);
        speed.sample(75, 16000);
        check("restart after tunnel", speed.paceAt(16000) == CardDynamics.pace(75));
        boolean monotonic = true;
        long last = Long.MAX_VALUE;
        for (int i = 0; i <= 160; i++) {
            long duration = CardDynamics.duration(500, CardDynamics.pace(i));
            monotonic &= duration <= last && duration >= 310;
            last = duration;
        }
        check("duration varies smoothly", monotonic && last == 310);
        check("reverse in flight", CardDynamics.morphMs(false, false, .1f, 0, 0) < CardDynamics.morphMs(false, false, 1, 1, 0));
        check("warn earlier", CardDynamics.morphMs(true, true, 0, 0, 0) < CardDynamics.morphMs(true, false, 0, 0, 0)
                && CardDynamics.reveal(.4f, true) > .25f && CardDynamics.reveal(.4f, false) == 0);
        check("continuous across diagonal", Math.abs(CardDynamics.stretch(3, 3.001f) - CardDynamics.stretch(3, 2.999f)) < .001f);
        check("drag axes", CardDynamics.stretch(12, 0) > 1.07f && CardDynamics.stretch(0, 12) < .95f
                && CardDynamics.stretch(0, 0) == 1f && CardDynamics.stretch(Float.NaN, 0) == 1f);
        long[] ok = {BlitzerDe.FRESH_NOW, 0};
        check("no green check for partial, missing or fallback data", CardDynamics.reliable(ok, now, false)
                && !CardDynamics.reliable(ok, now, true)
                && !CardDynamics.reliable(new long[]{BlitzerDe.FRESH_PARTLY, 0}, now, false)
                && !CardDynamics.reliable(new long[]{BlitzerDe.FRESH_OFFLINE, 0}, now, false));
        check("partial route not clear", !CardDynamics.covered(2000, true) && CardDynamics.covered(2000, false)
                && !CardDynamics.covered(999, false) && CardDynamics.covered(Double.POSITIVE_INFINITY, true));
        CardDynamics.Attention a = new CardDynamics.Attention();
        check("one explanation per incident", a.hold(BlitzerDe.FRESH_OFFLINE, 0)
                && !a.hold(BlitzerDe.FRESH_LIMIT, 4500) && !a.hold(BlitzerDe.FRESH_NOW, 5000)
                && !a.hold(BlitzerDe.FRESH_OFFLINE, 5100) && !a.hold(BlitzerDe.FRESH_NOW, 6000)
                && !a.hold(BlitzerDe.FRESH_NOW, 21000) && a.hold(BlitzerDe.FRESH_PARTLY, 22000));
        if (DownloadTest.fails > 0) System.exit(1);
        System.out.println("ALL PASSED");
    }
}
