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

    static int side(int width, float density) {
        return Math.round(density * (width < Math.round(360*density) ? 10 : 19));
    }

    static int top(int height, int bar, int inset) {
        return Math.max(0, (height - Math.max(0,inset) - bar) / 2);
    }
}
