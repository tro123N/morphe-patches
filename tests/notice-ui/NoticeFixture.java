package io.github.tro123n.blitzer;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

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
            android.util.Log.i("NoticeFixture", ok ? "PASS" : "FAIL step " + n);
            Notices.uninstall();
            finish();
            return;
        }
        Notices.refresh();
        body.postDelayed(() -> step(n + 1), 500);
    }
}
