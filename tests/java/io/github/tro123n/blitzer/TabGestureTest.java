package io.github.tro123n.blitzer;

/** Window coordinates and frame times only. No Android views, clock or touch injection. */
public final class TabGestureTest {
    private static void check(String label, boolean ok) {
        if (!ok) throw new AssertionError(label);
        System.out.println("PASS " + label);
    }

    // Deliberately unequal native widths. The first boundary is 100, between centres 60 and 175.
    private static TabGesture row(boolean rtl) {
        TabGesture g = new TabGesture();
        g.bounds(rtl ? 2 : 0, 20, 100);
        g.bounds(1, 100, 250);
        g.bounds(rtl ? 0 : 2, 250, 340);
        return g;
    }

    private static int down(TabGesture g, float x) {
        return g.begin(3, x, 730, 700, 760, 10, 1);
    }

    private static void gestures() {
        TabGesture g = row(false);
        check("down in the gutter or below the bar is ignored",
                down(g, 19) == TabGesture.CANCEL && g.begin(3, 80, 760, 700, 760, 10, 1) == TabGesture.CANCEL);
        check("tap remains native even when jitter reaches a neighbour within slop",
                down(g, 98) == 0 && g.sample(101, 731, false) == TabGesture.NATIVE &&
                g.sample(108, 732, true) == TabGesture.NATIVE && !g.active());
        check("drag from a non-selected right button stays under the finger",
                down(g, 305) == 2 && g.sample(286, 730, false) == TabGesture.DRAG &&
                g.hover() == 2 && g.sample(278, 730, true) == 2);
        check("direct down to up swipe uses release coordinates", down(g, 305) == 2 && g.sample(70, 729, true) == 0);
        check("a release is emitted only once", !g.active() && !g.dragging() && g.sample(70, 729, true) == TabGesture.CANCEL);
        check("actual hit box wins over nearest centre", down(g, 60) == 0 && g.sample(108, 730, true) == 1);
        check("skipped last move does not commit last hover", down(g, 60) == 0 &&
                g.sample(153, 731, false) == TabGesture.DRAG && g.hover() == 1 && g.sample(300, 730, true) == 2);

        down(g, 60);
        check("hover waits for a deliberate crossing", g.sample(103, 730, false) == TabGesture.DRAG && g.hover() == 0);
        g.sample(110, 730, false);
        g.sample(98, 730, false);
        check("edge jitter does not switch the preview back", g.hover() == 1);
        check("release inside the hysteresis band still selects the physical button", g.sample(98, 730, true) == 0);
        down(g, 60);
        g.sample(310, 730, false);
        check("reversing a swipe can return to the original button", g.hover() == 2 &&
                g.sample(85, 730, false) == TabGesture.DRAG && g.hover() == 0 && g.sample(71, 730, true) == 0);

        check("vertical motion ends tracking without selection", down(g, 175) == 1 &&
                g.sample(179, 749, false) == TabGesture.CANCEL && g.sample(310, 737, true) == TabGesture.CANCEL);
        down(g, 60);
        g.sample(155, 730, false);
        check("leaving the row during drag cancels the destination", g.dragging() &&
                g.sample(260, 685, true) == TabGesture.CANCEL && !g.active());
        down(g, 175);
        g.sample(310, 730, false);
        g.abort();
        check("cancel discards a pending swipe and the next tap is native", !g.dragging() &&
                g.sample(300, 730, true) == TabGesture.CANCEL && down(g, 60) == 0 && g.hover() == 0 &&
                g.sample(61, 730, true) == TabGesture.NATIVE);

        TabGesture rtl = row(true);
        check("right-to-left layout follows physical buttons in both directions", down(rtl, 65) == 2 &&
                rtl.sample(110, 730, false) == TabGesture.DRAG && rtl.hover() == 1 &&
                rtl.sample(300, 730, true) == 0 && down(rtl, 300) == 0 && rtl.sample(63, 730, true) == 2);
        g.bounds(1, 120, 250);
        check("a gap cannot start a gesture, but a release there uses the nearer edge",
                down(g, 110) == TabGesture.CANCEL && down(g, 60) == 0 && g.sample(116, 730, true) == 1 &&
                down(g, 175) == 1 && g.sample(105, 730, true) == 0);
    }

    private static boolean flat(GlassPill p, float target) {
        return p.position() == target && p.liftX() == 0 && p.liftY() == 0 && p.material() == 0 &&
                p.presence() == 0 && p.rim() == 0 && p.deviation() == 0;
    }

    private static boolean frame(GlassPill p, int hz) {
        boolean moving = p.advance(1.0 / hz, 240, 2);
        if (!Float.isFinite(p.position()) || !Float.isFinite(p.liftX()) || !Float.isFinite(p.liftY()) ||
                !(Math.abs(p.deviation()) <= .121f) || !(p.rim() >= 0 && p.rim() <= 1.001f)) {
            throw new AssertionError("Invalid glass geometry at " + hz + " Hz");
        }
        return moving;
    }

    private static boolean settles(GlassPill p, int hz, float x) {
        for (int i = 0; i < 2 * hz; i++) if (!frame(p, hz)) return flat(p, x);
        return false;
    }

    private static void motion(int hz) {
        GlassPill p = new GlassPill();
        p.reset(120);
        p.animateTo(600);
        for (int i = 0; i < hz / 10; i++) frame(p, hz);
        float during = p.position();
        check(hz + " Hz travel is underway after 100 ms", during > 300 && during < 500 && p.rim() > 0);
        p.animateTo(120);
        check(hz + " Hz reversal preserves position and settles flat", p.position() == during && settles(p, hz, 120));
        p.dragTo(590);
        for (int i = 0; i < hz / 2; i++) frame(p, hz);
        check(hz + " Hz held glass follows the finger", Math.abs(p.position() - 590) < 1 && p.presence() > .95f);
        p.dragTo(355);
        for (int i = 0; i < hz / 10; i++) frame(p, hz);
        p.animateTo(360);
        check(hz + " Hz release lands on the chosen centre and clears the lens", settles(p, hz, 360));
        p.dragTo(580);
        for(int i=0; i<hz*2 && !p.still(); i++) frame(p,hz);
        check(hz+" Hz stationary hold can sleep",p.held() && p.still());
        p.animateTo(580);
        check(hz+" Hz release at the same coordinate drops the lifted state",!p.held() && settles(p,hz,580));
        p.dragTo(580);
        frame(p, hz);
        p.reset(360);
        check(hz + " Hz cancellation leaves no held state", flat(p, 360) && !frame(p, hz));
    }

    private static void home() {
        check("bind only the three home actions", HomeTabs.button("explore_tab_strip_button")
                && HomeTabs.button("saved_tab_strip_button") && HomeTabs.button("contribute_tab_strip_button")
                && !HomeTabs.button("other_tab_strip_button") && !HomeTabs.button("bottom_nav"));
        HomeTabs.Handoff dock = new HomeTabs.Handoff();
        check("no placeholder over an unfamiliar or incomplete first menu", !dock.keep(false,0) && !dock.waiting());
        check("Explore is ready to present", dock.keep(true,10) && !dock.waiting());
        check("Contribute: native actions disappear for a frame, then rebind after a deferred layout",
                dock.keep(false,25) && dock.waiting() && dock.keep(false,205) && dock.keep(true,221) && !dock.waiting());
        check("a second switch has its own grace period",
                dock.keep(false,280) && dock.keep(false,280+HomeTabs.Handoff.GRACE_MS-1));
        check("partial layouts cannot keep unsupported navigation hidden indefinitely",
                !dock.keep(false,280+HomeTabs.Handoff.GRACE_MS) && !dock.waiting() && !dock.keep(false,900));
        check("recovery accepts the next complete menu", dock.keep(true,910) && dock.keep(false,925));
        dock.reset();
        check("leaving the window drops the last row", !dock.keep(false,930));
        int active=HomeTabs.selected(1,1,-1);
        check("home starts on Explore", active==0);
        active=HomeTabs.selected(0,0,active);
        check("cleared and double selection during rebind preserve the last valid tab",
                active==0 && HomeTabs.selected(5,0,active)==0);
        active=HomeTabs.selected(5,4,active);
        check("Contribute wins once it is the only active, non-clickable action", active==2);
        check("bound page stays on Contribute when the menu is rebuilt", HomeTabs.selected(0,0,active)==2
                && HomeTabs.selected(4,0,active)==2 && HomeTabs.selected(0,4,-1)==2);
        check("back to Saved or Explore follows Maps, no guessed selection",
                HomeTabs.selected(2,4,active)==1 && HomeTabs.selected(1,0,active)==0
                && HomeTabs.selected(0,0,-1)==-1 && HomeTabs.selected(0,7,-1)==-1);
        check("centre the full settings row inside a 169 px footer and exclude the system inset",
                HomeTabs.top(169,164,0)==2 && HomeTabs.top(232,164,63)==2
                && HomeTabs.top(169,164,80)==0 && HomeTabs.top(62,62,0)==0);
        check("match the compact and regular settings margins",
                HomeTabs.side(719,2)==20 && HomeTabs.side(720,2)==38 && HomeTabs.side(1080,2.625f)==50);
    }

    public static void main(String[] args) {
        home();
        gestures();
        for (int hz : new int[]{30, 60, 90, 120, 240}) motion(hz);
        System.out.println("ALL PASSED");
    }
}
