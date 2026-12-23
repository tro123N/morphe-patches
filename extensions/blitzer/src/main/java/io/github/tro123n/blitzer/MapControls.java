package io.github.tro123n.blitzer;

import android.graphics.Rect;
import android.view.View;

import java.util.List;

/** Only Maps' own window. No accessibility service, screenshots, translations or map POIs. */
final class MapControls {
    private MapControls() {}
    static final String MAIN = "com.google.android.apps.gmm.base.layout.MainLayout";

    /** Replaced at patch time. The unfiltered Maps model includes the transient Compose compass. */
    static List<Rect> bounds(View mainLayout) { return null; }

    private static boolean reported, failed;

    static boolean read(View layout, List<Rect> obstacles, int w, int h, int target) {
        if (layout == null || !layout.isShown() || !Hooks.has("controls")) return false;
        int n = 0;
        try {
            List<Rect> controls = bounds(layout);
            if (controls == null) return false;
            for (Rect r : controls) {
                if (r == null || r.isEmpty() || r.width() > w * .85f || r.height() > h / 2
                        || !r.intersects(0, 0, w, h)) continue;
                // The model reports window pixels. Protect the entire tap area even for small glyphs.
                int dx = Math.max(0, target - r.width() + 1) / 2;
                int dy = Math.max(0, target - r.height() + 1) / 2;
                obstacles.add(new Rect(r.left - dx, r.top - dy, r.right + dx, r.bottom + dy));
                n++;
            }
            if (n > 0 && !reported) {
                reported = true;
                BlitzerDe.log("card: Maps control bounds: " + n);
            }
        } catch (Throwable ex) {
            if (!failed) {
                failed = true;
                BlitzerDe.log("card: Maps control bounds unavailable: " + ex.getClass().getSimpleName());
            }
        }
        return n > 0;
    }

    // Only IDs encountered on Maps' overlay branches. Some are transparent frames around a drawing
    // and don't receive the click themselves. Resolve by resource entry, independent of package rename.
    private static final android.util.SparseBooleanArray known = new android.util.SparseBooleanArray();

    static boolean nativeButton(View v) {
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() <= 0f) return false;
        if (v.getClass().getName().endsWith(".CompassButtonView")) return true;
        int id = v.getId();
        if (id == View.NO_ID || id == 0) return false;
        int index = known.indexOfKey(id);
        if (index >= 0) return known.valueAt(index);
        boolean yes = false;
        try {
            String name = v.getResources().getResourceEntryName(id);
            switch (name) {
                case "base_compass_button":
                case "layers_fab": case "layers_fab_button": case "layers_fab_container_view":
                case "mylocation_button": case "recenter_button": case "recenter_button_container":
                case "nav_search_fab_button": case "nav_overview_fab": case "nav_report_incident_fab_button":
                case "nav_arwn_fab_button": case "map_list_toggle_fab": case "on_map_directions_button":
                case "on_map_action_button": case "on_map_secondary_action_button_container":
                case "ar_view_action_button_container": case "on_map_refresh_action_container":
                case "weather_widget": case "prenav_route_overview_navigate_button":
                case "qu_sv_entrypoint_container": case "karto_entrypoint_container":
                case "xr_universal_entry_point_container":
                case "map_buttons_view_compass": case "map_buttons_view_compass_container":
                case "map_buttons_view_mute_container": case "map_buttons_view_report_incident_button":
                case "map_buttons_view_settings_button": case "map_buttons_view_speed_limit":
                case "map_buttons_view_map_interaction_button_card": case "map_buttons_view_zoom_in":
                case "map_buttons_view_zoom_out": case "map_buttons_view_zoom_in_touch_target":
                case "map_buttons_view_zoom_out_touch_target":
                    yes = true;
            }
        } catch (android.content.res.Resources.NotFoundException ignored) {
            // Generated view IDs have no resource entry.
        }
        if (known.size() < 384) known.put(id, yes);
        return yes;
    }
}
