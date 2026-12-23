package io.github.tro123n.blitzer;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Real Android widgets with Maps 26.44 resource entry names. No network permissions or live route required. */
public final class NoticeFixture extends Activity {
    private int accepted, unsafe;
    private LinearLayout body;
    private TextView toll, restricted, mixed, unchanged, recycled, original, status;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        setContentView(body);
        toll = label(body, R.id.trip_card_toll_notice, "Mautstraßen");
        restricted = label(body, R.id.trip_card_low_traffic_zone_notice, "Zone mit Verkehrsbeschränkung");
        mixed = label(body, R.id.trip_card_full_width_notice, "Toll road and restricted access");
        recycled = label(body, R.id.trip_card_full_width_notice, "Péages restants");
        unchanged = label(body, R.id.avoid_tolls, "Mautstraßen vermeiden");
        original = label(body, R.id.trip_card_generic_restricted_zone_notice, "Hidden by host");
        original.setVisibility(View.GONE);
        status = label(body, R.id.status_panel_navigation_icon_tolls, "");
        status.setContentDescription("Später fallen noch Mautgebühren an");
        prompt(false);
        prompt(true);
        BlitzerDe.ON = true;
        Notices.hidden = Notices.TOLLS;
        Notices.install(this);
        body.postDelayed(() -> step(1), 700);
    }

    private static TextView label(LinearLayout owner, int id, String text) {
        TextView v = new TextView(owner.getContext());
        v.setId(id);
        v.setText(text);
        owner.addView(v);
        return v;
    }

    private void prompt(boolean complex) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setId(R.id.navigation_prompt);
        body.addView(row);
        label(row, View.NO_ID, "Diese Route enthält Mautstraßen");
        Button ok = new Button(this);
        ok.setText("Weiter");
        ok.setOnClickListener(v -> {
            if (complex) unsafe++;
            else { accepted++; row.setVisibility(View.GONE); }
        });
        row.addView(ok);
        if (complex) {
            Button cancel = new Button(this);
            cancel.setText("Abbrechen");
            row.addView(cancel);
        }
    }

    private void step(int n) {
        boolean ok = unchanged.isShown() && !original.isShown() && accepted == 1 && unsafe == 0;
        if (n == 1) {
            ok &= !toll.isShown() && restricted.isShown() && mixed.isShown() && !recycled.isShown() && !status.isShown();
            recycled.setText("Ankunft 18 Uhr");
            Notices.hidden = Notices.RESTRICTIONS;
        } else if (n == 2) {
            ok &= toll.isShown() && !restricted.isShown() && mixed.isShown() && recycled.isShown() && status.isShown();
            Notices.hidden = Notices.TOLLS | Notices.RESTRICTIONS;
        } else if (n == 3) {
            ok &= !toll.isShown() && !restricted.isShown() && !mixed.isShown() && recycled.isShown();
            Notices.hidden = 0;
        } else {
            ok &= toll.isShown() && restricted.isShown() && mixed.isShown() && status.isShown();
        }
        if (!ok || n == 4) {
            Notices.uninstall();
            String result = ok ? "PASS notices and map controls" : "FAIL step " + n;
            if (ok) {
                try { controls(); }
                catch (AssertionError e) { result = "FAIL " + e.getMessage(); }
            }
            android.util.Log.i("NoticeFixture", result);
            finish();
            return;
        }
        Notices.refresh();
        body.postDelayed(() -> step(n + 1), 500);
    }

    /** Unpainted, non-clickable native views with real Android layout and visibility changes. */
    private void controls() {
        FrameLayout map = new FrameLayout(this);
        setContentView(map);
        int[] ids = {R.id.map_buttons_view_mute_container, R.id.base_compass_button,
                R.id.nav_report_incident_fab_button, R.id.recenter_button, R.id.map_buttons_view_zoom_in_touch_target};
        for (int id : ids) {
            View v = new View(this);
            v.setId(id);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(40, 40, android.view.Gravity.TOP | android.view.Gravity.RIGHT);
            lp.rightMargin = 16;
            lp.topMargin = 20 + 56 * map.getChildCount();
            map.addView(v, lp);
        }
        View compass = map.findViewById(R.id.base_compass_button);
        for (int width : new int[]{360, 720}) {
            int height = width == 360 ? 720 : 300;
            map.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            map.layout(0, 0, width, height);
            compass.setVisibility(View.INVISIBLE);
            checkPosition(map, 72, 4, true);
            compass.setVisibility(View.VISIBLE);
            checkPosition(map, 72, 5, false);
            if (height == 720) checkPosition(map, 400, 5, true); // Manual position below the column.
            compass.setVisibility(View.INVISIBLE);
            checkPosition(map, 72, 4, true);
        }
    }

    private static void checkPosition(FrameLayout map, int y, int count, boolean keep) {
        List<int[]> obstacles = new ArrayList<>();
        for (int i = 0; i < map.getChildCount(); i++) {
            View v = map.getChildAt(i);
            if (MapControls.nativeButton(v))
                obstacles.add(new int[]{v.getLeft(), v.getTop(), v.getRight(), v.getBottom()});
        }
        int w = map.getWidth(), h = map.getHeight(), x = w - 60;
        if (obstacles.size() != count) throw new AssertionError("visible controls " + obstacles.size() + "/" + count);
        int[] p = ControlPlacement.find(x, y, 48, 48, 8, 8, w - 8, h - 8, 8, obstacles);
        if (p == null || p[0] < 8 || p[1] < 8 || p[2] > w - 8 || p[3] > h - 8
                || p[2] - p[0] != 48 || p[3] - p[1] != 48) throw new AssertionError("invalid bounds " + w);
        if (keep && (p[0] != x || p[1] != y)) throw new AssertionError("free position moved " + w);
        for (int[] b : obstacles) {
            if (p[0] < b[2] + 8 && p[2] > b[0] - 8 && p[1] < b[3] + 8 && p[3] > b[1] - 8)
                throw new AssertionError("control overlap or missing gap " + w);
        }
    }
}
