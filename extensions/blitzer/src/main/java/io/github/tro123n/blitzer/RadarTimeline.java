package io.github.tro123n.blitzer;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;

import static io.github.tro123n.blitzer.BlitzerDe.f;
import static io.github.tro123n.blitzer.BlitzerDe.t;

/** One interactive daily history shared by both public series and the phone's
 * private series. Only the seven displayed dates are ever rendered. */
final class RadarTimeline extends LinearLayout {
    private final Locale locale = Fr.ON ? Locale.FRANCE : BlitzerDe.GERMAN ? Locale.GERMANY : Locale.UK;
    private final NumberFormat numbers = NumberFormat.getIntegerInstance(locale);
    private final RadarPeriod period = new RadarPeriod(locale);
    private final Look.Palette p;
    private final int accent;
    private final TextView[] areas = new TextView[3];
    private final LinearLayout history, totals, quality;
    private final TextView scope, empty, range, previous, next, date, sites, windows, siteLabel, windowLabel, verdict;
    private final RadarBars bars;
    private int area, today, displayedArea = -1;
    private RadarDays data;

    RadarTimeline(Context c, Look.Palette palette) {
        super(c);
        p = palette;
        accent = p.dark ? 0xFF8BD6FF : 0xFF005F91;
        if (!BlitzerDe.pref(c, Messradar.SHARE)) area = 2;
        setOrientation(VERTICAL);
        LayoutParams outer = new LayoutParams(-1, -2);
        outer.setMargins(dp(16), dp(8), dp(16), dp(3));
        setLayoutParams(outer);
        LinearLayout card = column();
        card.setBackground(Glass.surface(c, p, 0, 255, 24));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        addView(card, -1, -2);

        AdaptiveRow choices = new AdaptiveRow(c);
        choices.setPadding(dp(3), dp(3), dp(3), dp(3));
        choices.setBackground(Glass.solid(c, p.cardHighest, 28));
        String[] names = {t("Duisburg", "Duisburg"), t("Deutschland", "Germany"), t("Gerät", "Device")};
        for (int i = 0; i < names.length; i++) {
            int target = i;
            TextView part = areas[i] = action(names[i], 14, () -> {
                if (area == target) return;
                area = target;
                refresh();
                Glass.select(areas[target]);
            });
            choices.addView(part, new LayoutParams(-2, -2, 1));
        }
        card.addView(choices, -1, -2);
        scope = text(card, 13, false, 9);
        scope.setGravity(Gravity.CENTER);
        empty = text(card, 14, false, 16);
        empty.setGravity(Gravity.CENTER);
        history = column();
        card.addView(history, -1, -2);
        text(history, 17, true, 18).setText(t("Gemeldete Standorte", "Reported sites"));

        LinearLayout dates = new LinearLayout(c);
        dates.setGravity(Gravity.CENTER_VERTICAL);
        previous = action("‹", 24, () -> page(false));
        next = action("›", 24, () -> page(true));
        previous.setContentDescription(t("Sieben Tage zurück", "Previous seven days"));
        next.setContentDescription(t("Sieben Tage vor", "Next seven days"));
        range = action("", 14, this::calendar);
        dates.addView(previous, dp(48), -2);
        dates.addView(range, new LayoutParams(0, -2, 1));
        dates.addView(next, dp(48), -2);
        history.addView(dates, -1, -2);
        bars = new RadarBars(c, p, accent, day -> {
            period.select(day);
            render();
        });
        history.addView(bars, -1, -2);
        View divider = new View(c);
        divider.setBackgroundColor(Glass.edge(p.dark));
        LayoutParams hairline = new LayoutParams(-1, Glass.stroke(c));
        hairline.topMargin = dp(15);
        history.addView(divider, hairline);
        date = text(history, 15, true, 14);

        totals = new AdaptiveRow(c);
        LinearLayout left = column(), right = column();
        totals.addView(left, new LayoutParams(-2, -2, 1));
        totals.addView(right, new LayoutParams(-2, -2, 1));
        right.setPaddingRelative(dp(8), 0, 0, 0);
        sites = text(left, 28, true, 6);
        sites.setTextColor(accent);
        siteLabel = text(left, 13, false, 0);
        windows = text(right, 28, true, 6);
        windowLabel = text(right, 13, false, 0);
        history.addView(totals, -1, -2);
        text(history, 13, false, 13).setText(t(
                "Jeder Ort mit Blitzermeldung zählt einmal am Tag. Prüft Messradar denselben Ort morgens und abends, sind das zwei Beobachtungen, auch ohne Meldung.",
                "Each site with a camera report counts once a day. Checking the same site in the morning and evening counts as two observations, even without a report."));

        quality = new LinearLayout(c);
        quality.setGravity(Gravity.CENTER_VERTICAL);
        quality.setPadding(dp(12), dp(12), dp(12), dp(12));
        quality.setBackground(ripple(p.cardHigh, 18));
        quality.setOnClickListener(v -> explain());
        quality.setFocusable(true);
        quality.addView(Glass.symbol(c, Icons.INFO, p.onSurfaceVariant, 19), dp(22), dp(22));
        LinearLayout summary = column();
        summary.setPaddingRelative(dp(10), 0, dp(8), 0);
        text(summary, 15, true, 0).setText(t("Wie genau ist Messradar?", "How accurate is Messradar?"));
        verdict = text(summary, 14, false, 2);
        quality.addView(summary, new LayoutParams(0, -2, 1));
        TextView arrow = text(quality, 20, true, 0);
        arrow.setLayoutParams(new LayoutParams(-2, -2));
        arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        arrow.setText("›");
        LayoutParams row = new LayoutParams(-1, -2);
        row.topMargin = dp(12);
        addView(quality, row);
        refresh();
    }

    private int dp(int value) { return Glass.dp(getContext(), value); }

    private LinearLayout column() {
        LinearLayout v = new LinearLayout(getContext());
        v.setOrientation(VERTICAL);
        return v;
    }

    private TextView text(LinearLayout parent, int sp, boolean strong, int top) {
        TextView v = new TextView(getContext());
        Glass.typography(v, sp, strong);
        v.setTextColor(strong ? p.onSurface : p.onSurfaceVariant);
        v.setPadding(0, dp(top), 0, 0);
        parent.addView(v, -1, -2);
        return v;
    }

    private RippleDrawable ripple(int fill, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(Look.alpha(p.onSurface, .12f)),
                fill == 0 ? null : Glass.solid(getContext(), fill, radius),
                Glass.solid(getContext(), 0xFFFFFFFF, radius));
    }

    private TextView action(String label, int size, Runnable run) {
        TextView v = new TextView(getContext()) {
            @Override public CharSequence getAccessibilityClassName() { return Button.class.getName(); }
        };
        Glass.typography(v, size, true);
        v.setTextColor(p.onSurfaceVariant);
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(dp(44));
        v.setPadding(dp(5), dp(3), dp(5), dp(3));
        v.setBackground(ripple(0, 24));
        v.setText(label);
        v.setFocusable(true);
        v.setOnClickListener(view -> run.run());
        return v;
    }

    /** Do no chart layout or text formatting on unchanged settings ticks. */
    void refresh() {
        RadarDays snapshot = Messradar.daily(area);
        int day = RadarModel.day(System.currentTimeMillis());
        boolean change = displayedArea != area;
        if (snapshot == null) {
            String message = !BlitzerDe.ON || !BlitzerDe.pref(getContext(), Messradar.ENABLE)
                    ? t("Messradar aus", "Messradar off")
                    : area != 2 && !BlitzerDe.pref(getContext(), Messradar.SHARE)
                    ? t("Der Download der gemeinsamen Prognose ist aus.", "Shared forecast downloads are off.")
                    : t("Noch keine Tagesdaten", "No daily data yet");
            if (!message.contentEquals(empty.getText())) empty.setText(message);
        }
        if (!change && snapshot == data && today == day) return;
        data = snapshot;
        today = day;
        displayedArea = area;
        period.update(data, today, change);
        if (change) for (int i = 0; i < areas.length; i++) {
            boolean active = i == area;
            areas[i].setSelected(active);
            areas[i].setTextColor(active ? p.onPrimary : p.onSurfaceVariant);
            areas[i].setBackground(ripple(active ? p.primary : 0, 24));
        }
        String place = area == 0 ? t("20 km um Duisburg", "Within 20 km of Duisburg")
                : area == 1 ? t("Erfasste Gebiete", "Covered areas") : t("Auf diesem Gerät", "On this device");
        boolean show = period.present();
        history.setVisibility(show ? VISIBLE : GONE);
        quality.setVisibility(show ? VISIBLE : GONE);
        empty.setVisibility(show ? GONE : VISIBLE);
        if (!show) {
            scope.setText(place);
            if (data != null) empty.setText(t("Noch keine Tagesdaten", "No daily data yet"));
            return;
        }
        scope.setText(place + " · " + (data.count == 1 ? t("1 Tag mit Daten", "1 day with data")
                : f("%d Tage mit Daten", "%d days with data", data.count)));
        render();
    }

    private void page(boolean forward) {
        period.move(forward);
        render();
    }

    private void calendar() {
        if (!period.present()) return;
        LocalDate chosen = LocalDate.ofEpochDay(period.selected());
        DatePickerDialog picker = new DatePickerDialog(getContext(), (view, year, month, day) -> {
            if (!period.present()) return;
            period.select((int)LocalDate.of(year, month + 1, day).toEpochDay());
            render();
        }, chosen.getYear(), chosen.getMonthValue() - 1, chosen.getDayOfMonth());
        // Android's picker accepts device-local dates. Never reinterpret a Berlin
        // midnight timestamp as a date in the phone's default time zone.
        ZoneId zone = ZoneId.systemDefault();
        picker.getDatePicker().setMinDate(LocalDate.ofEpochDay(period.firstAvailable()).atStartOfDay(zone).toInstant().toEpochMilli());
        picker.getDatePicker().setMaxDate(LocalDate.ofEpochDay(today).atStartOfDay(zone).toInstant().toEpochMilli());
        picker.show();
    }

    private String dayLabel(int day) {
        String pattern = locale.equals(Locale.GERMANY) ? "d. MMMM" : "d MMMM";
        return day == today ? f("Heute, %s · bisher", "Today, %s · so far", period.date(day, pattern))
                : period.date(day, "EEEE, " + pattern);
    }

    private String siteName(int n) {
        return n == 1 ? t("Standort mit Meldung", "Reported site") : t("Standorte mit Meldung", "Reported sites");
    }

    private String observationName(int n) {
        return n == 1 ? t("Beobachtung", "Observation") : t("Beobachtungen", "Observations");
    }

    private void render() {
        if (!period.present()) return;
        boolean paging = period.earlier() || period.later();
        previous.setVisibility(paging ? VISIBLE : GONE);
        next.setVisibility(paging ? VISIBLE : GONE);
        previous.setEnabled(period.earlier());
        next.setEnabled(period.later());
        previous.setAlpha(previous.isEnabled() ? 1f : .28f);
        next.setAlpha(next.isEnabled() ? 1f : .28f);
        String interval = period.range(period.last());
        range.setText(interval);
        range.setTextColor(paging ? accent : p.onSurfaceVariant);
        range.setContentDescription(paging ? t("Datum wählen", "Choose date") + " · " + interval : interval);
        range.setEnabled(paging);
        range.setFocusable(paging);
        int peak = period.peak();
        String gap = t("Keine Daten für diesen Tag", "No data for this day");
        for (int i = 0; i < 7; i++) {
            int day = period.first() + i;
            RadarDays.Day item = data.day(day);
            String name = period.date(day, "EEE").replace(".", "");
            String value = item == null ? "–" : numbers.format(item.sites);
            String spoken = item == null ? gap : value + " " + siteName(item.sites) + ", "
                    + numbers.format(item.windows) + " " + observationName(item.windows);
            bars.bind(i, day, name, value, dayLabel(day) + ", " + spoken,
                    item == null ? 0 : item.sites, peak, day >= period.firstAvailable(), day == period.selected());
        }
        RadarDays.Day selected = data.day(period.selected());
        date.setText(dayLabel(period.selected()) + (selected == null ? "\n" + gap : ""));
        totals.setVisibility(selected == null ? GONE : VISIBLE);
        if (selected != null) {
            sites.setText(numbers.format(selected.sites));
            windows.setText(numbers.format(selected.windows));
            siteLabel.setText(siteName(selected.sites));
            windowLabel.setText(observationName(selected.windows));
        }
        int end = period.lastComplete();
        RadarDays.Week week = data.week(end);
        verdict.setText(week.ready() ? period.range(end) + "\n" + result(week)
                : t("Für einen Vergleich muss Messradar mindestens 100 Prognosen in sieben Tagen prüfen.", "Messradar needs to check at least 100 forecasts in seven days to make a comparison."));
    }

    private String result(RadarDays.Week week) {
        // Avoid declaring a winner when the displayed errors are identical.
        long difference = Math.round(week.brier * 10000) - Math.round(week.base * 10000);
        if (difference == 0) return t("Beide Schätzungen waren etwa gleich genau.", "Both estimates were about equally accurate.");
        return difference < 0 ? t("Messradar war genauer als die einfache Standortquote.", "Messradar was more accurate than the site's average.")
                : t("Die einfache Standortquote war genauer als Messradar.", "The site's average was more accurate than Messradar.");
    }

    private String scores(int end, RadarDays.Week week) {
        String header = period.range(end) + "\n" + (week.checks == 1
                ? t("1 geprüfte Prognose", "1 forecast checked")
                : f("%s geprüfte Prognosen", "%s forecasts checked", numbers.format(week.checks)));
        if (!week.ready()) return header;
        return header + "\n" + result(week) + "\n" + f("Messradar %s · Standortquote %s", "Messradar %s · Site average %s",
                String.format(locale, "%.4f", week.brier), String.format(locale, "%.4f", week.base));
    }

    private void explain() {
        if (!period.present()) return;
        int end = period.lastComplete();
        RadarDays.Week current = data.week(end), prior = data.week(end - 7);
        String message = t("Messradar vergleicht seine Prognosen mit späteren Meldungen. Die einfache Standortquote berücksichtigt weder Uhrzeit noch Wochentag.",
                "Messradar checks forecasts against later reports. The site average ignores time of day and day of the week.")
                + "\n\n" + f("Für den Vergleich braucht es mindestens %d geprüfte Prognosen in sieben abgeschlossenen Tagen.",
                        "The comparison requires at least %d checked forecasts in seven completed days.", RadarDays.Week.MIN_CHECKS)
                + "\n\n" + scores(end, current);
        if (prior.checks > 0) message += "\n\n" + scores(end - 7, prior);
        if (current.ready() || prior.ready()) message += "\n\n" + t("Der kleinere Brier-Wert zeigt die genauere Schätzung.",
                "The lower Brier score indicates the more accurate estimate.");
        new AlertDialog.Builder(getContext()).setTitle(t("Wie genau ist Messradar?", "How accurate is Messradar?"))
                .setMessage(message).setPositiveButton(android.R.string.ok, null).show();
    }

    /** Preserve readable text on compact or high-scale devices. */
    private static final class AdaptiveRow extends LinearLayout {
        AdaptiveRow(Context c) { super(c); setBaselineAligned(false); }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
            int need = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View item = getChildAt(i);
                if (item instanceof TextView) {
                    TextView text = (TextView)item;
                    need += (int)Math.ceil(text.getPaint().measureText(text.getText().toString()))
                            + text.getPaddingLeft() + text.getPaddingRight() + Glass.dp(getContext(), 4);
                } else {
                    LinearLayout metric = (LinearLayout)item;
                    for (int j = 0; j < metric.getChildCount(); j++) {
                        TextView v = (TextView)metric.getChildAt(j);
                        String value = v.getText().toString();
                        for (String part : j == 0 ? new String[]{value} : value.split(" ")) {
                            float widthNeeded = v.getPaint().measureText(part) + Glass.dp(getContext(), 8);
                            need = Math.max(need, 2 * (int)Math.ceil(widthNeeded));
                        }
                    }
                }
            }
            boolean stack = width < need || getResources().getConfiguration().fontScale > 1.4f;
            setOrientation(stack ? VERTICAL : HORIZONTAL);
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                LayoutParams lp = (LayoutParams)child.getLayoutParams();
                lp.width = stack ? -1 : child instanceof TextView ? -2 : 0;
                lp.weight = stack ? 0 : 1;
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }
}
