package io.github.tro123n.blitzer;

/** Physical measurements are in pixels. The settings bar has a 54 dp cell
 * between two 4 dp rims. Preserve that centre even with system insets. */
final class HomeTabs {
    private HomeTabs() {}

    static boolean button(String id) {
        return "explore_tab_strip_button".equals(id) || "saved_tab_strip_button".equals(id)
                || "contribute_tab_strip_button".equals(id);
    }

    /** During a rebind Maps may briefly check two items or none. Never treat
     * an arbitrary disabled tab as the selected page. */
    static int selected(int checked, int activeOnly, int previous) {
        if (Integer.bitCount(checked)==1) return Integer.numberOfTrailingZeros(checked);
        if (Integer.bitCount(activeOnly)==1 && (checked==0 || (checked & activeOnly)!=0))
            return Integer.numberOfTrailingZeros(activeOnly);
        return previous;
    }

    /** A short native menu rebuild may span several frames and an entire deferred style pass.
     * Only hold a dock we have already shown. Repeated partial layouts cannot extend the deadline. */
    static final class Handoff {
        static final long GRACE_MS = 350;
        private boolean presented;
        private long deadline;

        boolean keep(boolean ready, long now) {
            if (ready) {
                presented=true;
                deadline=0;
                return true;
            }
            if (!presented) return false;
            if (deadline==0) deadline=now+GRACE_MS;
            if (now<deadline) return true;
            reset();
            return false;
        }

        boolean waiting() { return deadline!=0; }

        void reset() {
            presented=false;
            deadline=0;
        }
    }

    static int side(int width, float density) {
        return Math.round(density * (width < Math.round(360*density) ? 10 : 19));
    }

    static int top(int height, int bar, int inset) {
        return Math.max(0, (height - Math.max(0,inset) - bar) / 2);
    }
}
