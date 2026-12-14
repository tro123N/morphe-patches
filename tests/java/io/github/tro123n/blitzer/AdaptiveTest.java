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

    public static void main(String[] args) {
        android.util.Log.QUIET = true;
        check("morph reversibility at 30 to 144 Hz and 0 to 180 km/h", reversible());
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
