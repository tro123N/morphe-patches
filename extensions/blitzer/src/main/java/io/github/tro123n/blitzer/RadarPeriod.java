package io.github.tro123n.blitzer;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Seven Berlin dates, including gaps. A manual selection stays on its calendar date
 * while snapshots arrive. The initial selection follows the newest observation. */
final class RadarPeriod {
    private final Locale locale;
    private RadarDays data;
    private int today, selected;
    private boolean follow = true;

    RadarPeriod(Locale locale) { this.locale = locale; }

    void update(RadarDays snapshot, int berlinDay, boolean areaChanged) {
        data = snapshot;
        today = berlinDay;
        if (areaChanged || !present() || selected < firstAvailable() || selected > today) follow = true;
        if (follow) selected = present() ? Math.min(today, data.latestDay) : today;
    }

    boolean present() { return data != null && data.count > 0; }
    int firstAvailable() { return present() ? data.earliestDay : today; }
    int selected() { return selected; }
    int last() { return today - (today - selected) / 7 * 7; }
    int first() { return last() - 6; }
    int lastComplete() { return Math.min(last(), today - 1); }
    boolean earlier() { return firstAvailable() < first(); }
    boolean later() { return last() < today; }

    void select(int day) {
        if (day > today || day < firstAvailable() || !present()) return;
        selected = day;
        follow = day == today && data.day(day) != null;
    }

    void move(boolean forward) {
        if (forward ? !later() : !earlier()) return;
        int end = last() + (forward ? 7 : -7);
        // Prefer a day with observations, but leave wholly missing weeks visible as gaps.
        int day = end;
        while (day > end - 6 && data.day(day) == null) day--;
        select(data.day(day) == null ? end : day);
    }

    int peak() {
        int peak = 0;
        for (int day = first(); day <= last(); day++) {
            RadarDays.Day item = data.day(day);
            if (item != null) peak = Math.max(peak, item.sites);
        }
        return peak;
    }

    String date(int day, String pattern) {
        return LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern(pattern, locale));
    }

    String range(int end) {
        LocalDate a = LocalDate.ofEpochDay(end - 6), b = a.plusDays(6);
        boolean de = locale.getLanguage().equals("de");
        String shortForm = de ? "d. MMM" : "d MMM";
        String start = a.getYear() != b.getYear() ? shortForm + " yyyy"
                : a.getMonth() != b.getMonth() ? shortForm : de ? "d." : "d";
        return date(end - 6, start) + " – " + date(end, shortForm + " yyyy");
    }
}
