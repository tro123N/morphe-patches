package io.github.tro123n.blitzer;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Optional integration with the bundled Maps customization and saved-place patches. */
public final class MapsHost {
    private MapsHost() {}

    private static java.lang.reflect.Field theirPinsField;
    private static boolean theirPinsLooked;

    /**
     * bearinmind's own pins in Maps' place list now (its SavedOnMap keeps them in a set), or null without it. On a
     * route Maps' own places go and the pins stay: theirs stay too, as theirs would without Blitzer.de.
     */
    static java.util.Set<?> theirPins() {
        try {
            if (!theirPinsLooked) {
                theirPinsLooked = true;
                java.lang.reflect.Field f = Class.forName("org.ungoogled.ui.SavedOnMap").getDeclaredField("ours");
                f.setAccessible(true);
                theirPinsField = f;
            }
            return theirPinsField == null ? null : (java.util.Set<?>) theirPinsField.get(null);
        } catch (Throwable t) {
            return null;
        }
    }

    /** From the patch: bearinmind's Customization screen, at its top -- Blitzer.de's settings, card on or off. */
    public static void mainPage(Activity a, LinearLayout body) {
        try {
            boolean dark = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
            LinearLayout open = row(a, dark, "📷 Blitzer.de", BlitzerDe.t(
                    "Blitzer, Polizei, Gefahren, Warnungen, Kästchen, Fahrmodus, Höchstleistung – alle Einstellungen",
                    "Cameras, police, hazards, warnings, card, drive mode, top performance -- all settings"));
            open.setOnClickListener(v -> BlitzerSettings.open(a, null));
            body.addView(open);
        } catch (Throwable t) {
            BlitzerDe.log("customization page: " + t);
        }
    }

    private static LinearLayout row(Context c, boolean dark, String label, String sub) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(c, 20), dp(c, 10), dp(c, 20), dp(c, 10));
        r.setMinimumHeight(dp(c, 60));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = new TextView(c);
        tv.setText(Glyph.decorate(label, false, dark));
        tv.setTextColor(Look.of(dark).onSurface);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        col.addView(tv);
        TextView s = new TextView(c);
        s.setText(sub);
        s.setTextColor(Look.of(dark).onSurfaceVariant);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        col.addView(s);
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        r.setClickable(true);
        r.setFocusable(true);
        TypedValue ripple = new TypedValue();
        if (c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            r.setBackgroundResource(ripple.resourceId);
        }
        return r;
    }

    private static int dp(Context c, int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }
}
