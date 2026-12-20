package io.github.tro123n.blitzer;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Everything Blitzer.de gives about one camera or hazard, in a sheet at the bottom of the screen: what and where, the
 * limit, when it was reported and last confirmed (and how often), the description, a jam's delay and length, a
 * closure's days -- and, when switched on, the report's comments and a box to write one. Confirming stays in
 * Blitzer.de's own app.
 */
final class Details {
    private Details() {}

    static void show(Activity a, BlitzerDe.Cam cam) {
        // The website's details where the look ahead or an earlier sheet fetched them since the data came.
        showSheet(a, cam == null ? null : BlitzerDe.withTwin(cam));
    }

    private static GradientDrawable backdrop(Activity a, int tint) {
        GradientDrawable bg = Glass.surface(a, pal, tint, 252, 30);
        float r = dp(a, 30);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return bg;
    }

    private static LinearLayout panel(Activity a, Dialog d, int accent) {
        // The sheet: its grabber stays at the top, what is below scrolls (Sheet: three quarters up, more when pulled).
        LinearLayout panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(0, dp(a, 8), 0, 0);
        panel.setBackground(backdrop(a, accent));
        panel.addView(grabber(a, d));
        return panel;
    }

    private static LinearLayout content(Activity a) {
        LinearLayout sheet = new LinearLayout(a);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(a, 22), dp(a, 2), dp(a, 22), dp(a, 22));
        return sheet;
    }

    private static void showPanel(Activity a, Dialog d, LinearLayout panel, LinearLayout sheet) {
        ScrollView scroll = new ScrollView(a);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.addView(sheet);
        panel.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Sheet.show(d, panel, scroll);
    }

    /** Forecasts have no live report, confirmation actions or comments to request. */
    static void forecast(Activity a, RadarFeed.Point p) {
        if (a == null || a.isFinishing()) return;
        try {
            pal = palette(a);
            Dialog d = new Dialog(a);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            int tint = RadarMarker.color(p.level);
            LinearLayout panel = panel(a, d, tint);
            LinearLayout sheet = content(a);
            TextView title = text(a, 15, true, pal.primary);
            GradientDrawable dot = Glass.solid(a, tint, 6);
            dot.setStroke(Glass.stroke(a), Glass.edge(pal.dark));
            dot.setBounds(0, 0, dp(a, 11), dp(a, 11));
            title.setCompoundDrawablesRelative(dot, null, null, null);
            title.setCompoundDrawablePadding(dp(a, 8));
            title.setText("Messradar · " + BlitzerDe.f("%02d–%02d Uhr (Berlin)", "%02d–%02d (Berlin)",
                    4 * p.slot, 4 * (p.slot + 1)));
            sheet.addView(title);

            String level = p.level == 3 ? BlitzerDe.t("Hoch", "High")
                    : p.level == 2 ? BlitzerDe.t("Erhöht", "Elevated") : BlitzerDe.t("Gelegentlich", "Occasional");
            String chance = Messradar.numbers && p.percent > 0 ? p.percent + " %" : level;
            TextView summary = text(a, 22, true, pal.onSurface);
            summary.setText(BlitzerDe.t("Meldechance", "Report chance") + " · " + chance);
            summary.setPadding(0, dp(a, 6), 0, dp(a, 6));
            sheet.addView(summary);
            TextView note = text(a, 14, false, pal.onSurfaceVariant);
            note.setText(BlitzerDe.t("Historische Schätzung. Eine aktuelle Kontrolle ist damit nicht bestätigt.",
                    "Historical estimate. This does not confirm a current camera."));
            note.setPadding(0, 0, 0, dp(a, 18));
            sheet.addView(note);

            // Deployment days can include reports outside a full observation. Keep totals separate.
            LinearLayout history = new LinearLayout(a);
            history.setOrientation(LinearLayout.VERTICAL);
            history.setBackground(Glass.solid(a, pal.cardHigh, 20));
            history.setPadding(dp(a, 16), dp(a, 14), dp(a, 16), dp(a, 2));
            if (p.history()) {
                history.addView(fact(a, new String[]{BlitzerDe.t("Einsatztage · letzte 60 Tage",
                        "Deployment days · last 60 days"), String.valueOf(p.recent())}));
                history.addView(fact(a, new String[]{BlitzerDe.t("Tage mit Beobachtung · letzte 60 Tage",
                        "Days observed · last 60 days"), String.valueOf(p.observed())}));
                if (p.lastDeployment() >= 0) {
                    String date = java.time.LocalDate.ofEpochDay(p.lastDeployment()).format(
                            java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy", java.util.Locale.ROOT));
                    history.addView(fact(a, new String[]{BlitzerDe.t("Letzter erkannter Einsatz", "Last detected deployment"), date}));
                }
                history.addView(fact(a, new String[]{BlitzerDe.t("Meldungen in vergleichbaren Zeitfenstern",
                        "Reports in comparable time windows"), p.slotHits + " / " + p.windows}));
            }
            history.addView(fact(a, new String[]{BlitzerDe.t("Einsatztage · letzte 730 Tage", "Deployment days · last 730 days"),
                    String.valueOf(p.events)}));
            sheet.addView(history);
            TextView source = text(a, 13, false, pal.onSurfaceVariant);
            source.setText(p.shared ? BlitzerDe.t("Gemeinsame Datei", "Shared file")
                    : BlitzerDe.t("Auf diesem Gerät", "On this device"));
            source.setPaddingRelative(dp(a, 4), dp(a, 10), 0, dp(a, 14));
            sheet.addView(source);
            TextView close = button(a, BlitzerDe.t("Schließen", "Close"), pal.cardHighest, false);
            close.setOnClickListener(v -> closeSheetOf(d));
            sheet.addView(close, new LinearLayout.LayoutParams(-1, -2));
            showPanel(a, d, panel, sheet);
        } catch (Throwable t) {
            BlitzerDe.log("messradar details: " + t);
        }
    }

    private static void showSheet(Activity a, BlitzerDe.Cam cam) {
        if (a == null || cam == null || a.isFinishing()) return;
        try {
            pal = palette(a);
            Trace.event("details: " + cam.code + " " + cam.id);
            Dialog d = new Dialog(a);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout panel = panel(a, d, accent(cam));
            LinearLayout sheet = content(a);

            // What it is, where, the facts and the description: built again in place when the map's details come.
            LinearLayout top = new LinearLayout(a);
            top.setOrientation(LinearLayout.VERTICAL);
            fillTop(a, top, cam);
            sheet.addView(top);

            if (BlitzerDe.pref(a, BlitzerDe.KEY_COMMENTS)) addComments(a, sheet, d, cam);

            TextView src = text(a, 12, false, pal.onSurfaceVariant);
            src.setText(BlitzerDe.pref(a, BlitzerDe.KEY_COMMENTS)
                    ? BlitzerDe.t("Quelle: blitzer.de · Kommentare von der Blitzer.de-Karte",
                    "Source: blitzer.de · comments from the Blitzer.de map")
                    : BlitzerDe.t("Quelle: blitzer.de · Kommentare in den Einstellungen einschaltbar",
                    "Source: blitzer.de · comments can be switched on in the settings"));
            src.setPadding(0, dp(a, 14), 0, dp(a, 12));
            sheet.addView(src);

            LinearLayout buttons = new LinearLayout(a);
            boolean hasApp = BlitzerBanner.blitzerApp(a) != null;
            TextView app = button(a, hasApp ? BlitzerDe.t("In der Blitzer.de-App", "In the Blitzer.de app")
                    : BlitzerDe.t("Blitzer.de-Karte", "Blitzer.de map"), accent(cam), true);
            app.setOnClickListener(v -> {
                d.dismiss();
                BlitzerBanner.openAt(a, cam.lat, cam.lng);
            });
            TextView close = button(a, BlitzerDe.t("Schließen", "Close"), pal.cardHighest, false);
            close.setOnClickListener(v -> closeSheetOf(d));
            // Long translations and larger font scales get the full row. Keep the two actions in reading order.
            int width = dp(a, a.getResources().getConfiguration().screenWidthDp) - dp(a, 54);
            float longest = Math.max(app.getPaint().measureText(app.getText().toString()),
                    close.getPaint().measureText(close.getText().toString()));
            boolean stack = width < 2 * (longest + dp(a, 24));
            buttons.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams first = new LinearLayout.LayoutParams(stack ? -1 : 0, -2, stack ? 0f : 1f);
            if (stack) first.bottomMargin = dp(a, 8);
            else first.setMarginEnd(dp(a, 10));
            buttons.addView(app, first);
            buttons.addView(close, new LinearLayout.LayoutParams(stack ? -1 : 0, -2, stack ? 0f : 1f));
            sheet.addView(buttons);

            showPanel(a, d, panel, sheet);
            // The app's databases have no report or confirmation times. The app's map does; fetch them for this
            // point and fill them in where the sheet shows them (cached: the first time only) -- the sheet stays open.
            if (BlitzerDe.needsDetails(cam)) {
                BlitzerDe.details(cam, filled -> {
                    if (filled == cam || !d.isShowing() || a.isFinishing()) return;   // no point on the map for it
                    try {
                        top.removeAllViews();
                        fillTop(a, top, filled);
                    } catch (Throwable t) {
                        BlitzerDe.log("details: " + t);
                    }
                });
            }
        } catch (Throwable t) {
            BlitzerDe.log("details: " + t);
        }
    }

    /** [cam]'s kind with its symbol, its place, the facts two to a row, and Blitzer.de's words on it, into [top]. */
    private static void fillTop(Activity a, LinearLayout top, BlitzerDe.Cam cam) {
        TextView kind = text(a, 13, true, accent(cam));
        kind.setText(Glyph.decorate(BlitzerDe.emojiOf(cam) + "  " + BlitzerDe.nameOf(cam).toUpperCase(java.util.Locale.GERMANY), false, pal.dark));
        top.addView(kind);
        String where = cam.where.isEmpty() ? BlitzerDe.t("Ort unbekannt", "Place unknown") : cam.where;
        TextView place = text(a, 22, true, pal.onSurface);
        place.setText(where);
        place.setPadding(0, dp(a, 4), 0, dp(a, 14));
        top.addView(place);

        LinearLayout grid = new LinearLayout(a);
        grid.setOrientation(LinearLayout.VERTICAL);
        java.util.List<String[]> facts = new java.util.ArrayList<>();
        if (cam.vmax > 0 && !cam.hazard()) facts.add(new String[]{BlitzerDe.t("Tempo", "Limit"), cam.vmax + " km/h"});
        if (BlitzerDe.fixed(cam)) facts.add(new String[]{BlitzerDe.t("Art", "Kind"), BlitzerDe.t("fest installiert", "fixed")});
        if (cam.reported > 0 && (cam.estimated & BlitzerDe.EST_REPORTED)==0) {
            facts.add(new String[]{BlitzerDe.t("Gemeldet", "Reported"),
                    BlitzerDe.approx(cam, BlitzerDe.EST_REPORTED) + BlitzerDe.stamp(cam.reported) + BlitzerDe.t(" Uhr", "")});
        } else if (!BlitzerDe.fixed(cam)) {
            facts.add(new String[]{BlitzerDe.t("Gemeldet","Reported"),BlitzerDe.t("unbekannt","unknown")});
        }
        if (cam.confirmedAt > 0 && (cam.estimated & BlitzerDe.EST_CONFIRMED)==0 && !BlitzerDe.fixed(cam)) {
            facts.add(new String[]{BlitzerDe.t("Zuletzt bestätigt", "Last confirmed"),
                    BlitzerDe.approx(cam, BlitzerDe.EST_CONFIRMED) + BlitzerDe.stamp(cam.confirmedAt) + BlitzerDe.t(" Uhr", "")});
        } else if (!BlitzerDe.fixed(cam)) {
            facts.add(new String[]{BlitzerDe.t("Bestätigt", "Confirmed"), cam.confirmed ? BlitzerDe.t("ja", "yes") : BlitzerDe.t("noch nicht", "not yet")});
        }
        if (cam.confirmations > 0) facts.add(new String[]{BlitzerDe.t("Bestätigungen", "Confirmations"), String.valueOf(cam.confirmations)});
        String sure = cam.estimated==0 ? BlitzerDe.trustLabel(cam) : "";
        // The app's row with no time at all: how sure it is cannot be said (rather than a reassuring guess).
        if (sure.isEmpty() && BlitzerDe.fromApp(cam) && !BlitzerDe.fixed(cam) && !cam.hazard()) sure = BlitzerDe.t("unbekannt", "unknown");
        if (!sure.isEmpty()) facts.add(new String[]{BlitzerDe.t("Verlässlichkeit", "Reliability"), sure});
        String way = cam.hazard() ? "" : BlitzerText.local(BlitzerText.direction(cam.desc + " " + cam.note));
        if (!way.isEmpty()) facts.add(new String[]{BlitzerDe.t("Misst", "Measures"), way});
        if (cam.delay >= 60) facts.add(new String[]{BlitzerDe.t("Zeitverlust", "Delay"), BlitzerText.delay(cam.delay, BlitzerDe.GERMAN)});
        if (cam.km > 0) facts.add(new String[]{BlitzerDe.t("Länge", "Length"), BlitzerDe.distance(cam.km * 1000)});
        if ("closure".equals(cam.code) && cam.from > 0) facts.add(new String[]{BlitzerDe.t("Gesperrt seit", "Closed since"), BlitzerDe.calendarDate("d.M.yyyy", cam.from)});
        if ("closure".equals(cam.code) && cam.until > 0) facts.add(new String[]{BlitzerDe.t("Bis", "Until"), BlitzerDe.calendarDate("d.M.yyyy", cam.until)});
        for (int i = 0; i < facts.size(); i += 2) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(fact(a, facts.get(i)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (i + 1 < facts.size()) row.addView(fact(a, facts.get(i + 1)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            else row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
            grid.addView(row);
        }
        top.addView(grid);

        // What Blitzer.de says about it.
        String about = (cam.desc + (cam.note.isEmpty() || cam.note.equals(cam.desc) ? "" : (cam.desc.isEmpty() ? "" : "\n") + cam.note)).trim();
        if (!about.isEmpty()) {
            TextView h = text(a, 15, true, pal.onSurface);
            h.setText(BlitzerDe.t("Beschreibung", "Description"));
            h.setPadding(0, dp(a, 14), 0, dp(a, 6));
            top.addView(h);
            TextView body = text(a, 15, false, pal.onSurface);
            body.setText(about);
            GradientDrawable bubble = new GradientDrawable();
            bubble.setColor(pal.cardHigh);
            bubble.setCornerRadius(dp(a, 16));
            body.setBackground(bubble);
            body.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
            top.addView(body);
        }
    }

    /** The sheet of [d] down and away (as a drag would); the dialog closed at once when it is no Sheet. */
    private static void closeSheetOf(Dialog d) {
        try {
            View content = d.findViewById(android.R.id.content);
            View sheet = content instanceof ViewGroup && ((ViewGroup) content).getChildCount() > 0 ? ((ViewGroup) content).getChildAt(0) : null;
            if (sheet instanceof Sheet) {
                ((Sheet) sheet).close();
                return;
            }
        } catch (Throwable ignored) {
        }
        d.dismiss();
    }

    /**
     * The route's cameras and hazards ([route]: {cam, metres ahead}, nearest first) in the same dark sheet: each one's
     * symbol, what it is, how far and since when; a tap opens its details.
     */
    static void routeList(Activity a, java.util.List<Object[]> route) {
        list(a, BlitzerDe.t("Auf der Route", "On the route"), route, true);
    }

    /**
     * A list of cameras and hazards ([items]: {cam, metres}, nearest first) under [title], in the same dark sheet:
     * each one's symbol, what it is, how far ([ahead]: along the route, else from you) and since when; a tap opens its
     * details.
     */
    static void list(Activity a, String title, java.util.List<Object[]> route, boolean ahead) {
        if (a == null || route == null || route.isEmpty() || a.isFinishing()) return;
        try {
            pal = palette(a);
            Trace.event("list: " + title + ", " + route.size());
            Dialog d = new Dialog(a);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout sheet = new LinearLayout(a);
            sheet.setOrientation(LinearLayout.VERTICAL);
            sheet.setPadding(dp(a, 18), dp(a, 18), dp(a, 18), dp(a, 18));
            sheet.setBackground(backdrop(a, 0));
            sheet.addView(grabber(a, d));
            TextView head = text(a, 20, true, pal.onSurface);
            head.setText(title + " (" + route.size() + ")");
            head.setPadding(dp(a, 4), 0, 0, dp(a, 10));
            sheet.addView(head);

            LinearLayout rows = new LinearLayout(a);
            rows.setOrientation(LinearLayout.VERTICAL);
            for (Object[] o : route) {
                BlitzerDe.Cam cam = (BlitzerDe.Cam) o[0];
                double metres = (Double) o[1];
                LinearLayout row = new LinearLayout(a);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(a, 4), dp(a, 10), dp(a, 4), dp(a, 10));
                TypedValue ripple = new TypedValue();
                if (a.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true) && ripple.resourceId != 0) {
                    row.setBackgroundResource(ripple.resourceId);
                }
                TextView icon = text(a, 22, false, pal.onSurface);
                icon.setText(Glyph.decorate(BlitzerDe.emojiOf(cam), true, pal.dark));   // Maps' symbol on its kind's disc, as in the card
                LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(a, 40), ViewGroup.LayoutParams.WRAP_CONTENT);
                row.addView(icon, il);
                LinearLayout texts = new LinearLayout(a);
                texts.setOrientation(LinearLayout.VERTICAL);
                TextView what = text(a, 15, true, pal.onSurface);
                what.setText(BlitzerDe.title(cam));
                what.setMaxLines(2);
                texts.addView(what);
                String when = BlitzerDe.shortTime(cam);
                TextView more = text(a, 13, false, pal.onSurfaceVariant);
                String sure = cam.estimated==0 ? BlitzerDe.trustLabel(cam) : "";
                more.setText(BlitzerDe.distance(metres) + (ahead ? BlitzerDe.t(" voraus", " ahead") : BlitzerDe.t(" entfernt", " away"))
                        + (when.isEmpty() ? "" : " · " + when) + (sure.isEmpty() ? "" : " · " + sure)
                        + (cam.where.isEmpty() ? "" : " · " + cam.where));
                more.setMaxLines(2);
                texts.addView(more);
                row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView go = text(a, 18, false, accent(cam));
                go.setText("›");
                go.setPadding(dp(a, 8), 0, 0, 0);
                row.addView(go);
                row.setOnClickListener(v -> {
                    d.dismiss();
                    show(a, cam);
                });
                rows.addView(row);
                View rule = new View(a);
                rule.setBackgroundColor(pal.outlineVariant);
                rows.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 1))));
            }
            ScrollView list = new ScrollView(a);
            list.addView(rows);
            int most = Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.55f);
            rows.measure(View.MeasureSpec.makeMeasureSpec(a.getResources().getDisplayMetrics().widthPixels - dp(a, 36), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            sheet.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.min(most, rows.getMeasuredHeight())));

            TextView close = button(a, BlitzerDe.t("Schließen", "Close"), pal.cardHighest, false);
            close.setOnClickListener(v -> closeSheetOf(d));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.topMargin = dp(a, 14);
            sheet.addView(close, cl);
            sheetWindow(d, sheet);
        } catch (Throwable t) {
            BlitzerDe.log("list: " + t);
        }
    }

    /** One of Waze's alerts, tapped on the map: what Waze says about it, in the same sheet, blue. */
    static void showWaze(Activity a, WazeAlerts.Alert w) {
        if (a == null || w == null || a.isFinishing()) return;
        try {
            pal = palette(a);
            Trace.event("details: waze " + w.kind + " " + w.id);
            Dialog d = new Dialog(a);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout sheet = new LinearLayout(a);
            sheet.setOrientation(LinearLayout.VERTICAL);
            sheet.setPadding(dp(a, 22), dp(a, 18), dp(a, 22), dp(a, 22));
            sheet.setBackground(backdrop(a, pal.primary));
            sheet.addView(grabber(a, d));
            TextView kind = text(a, 13, true, pal.primary);
            kind.setText(WazeAlerts.emoji(w) + "  WAZE");
            sheet.addView(kind);
            String title = WazeAlerts.name(w);
            TextView place = text(a, 22, true, pal.onSurface);
            place.setText(title);
            place.setPadding(0, dp(a, 4), 0, dp(a, 10));
            sheet.addView(place);
            // What Waze itself says (its own words, in English).
            String own = w.title == null ? "" : w.title.trim(), desc = w.description == null ? "" : w.description.trim();
            String about = (own.equals(title) ? "" : own) + (desc.isEmpty() || desc.equals(own) ? "" : (own.isEmpty() || own.equals(title) ? "" : "\n") + desc);
            if (!about.trim().isEmpty()) {
                TextView body = text(a, 15, false, pal.onSurface);
                body.setText(about);
                GradientDrawable bubble = new GradientDrawable();
                bubble.setColor(pal.cardHigh);
                bubble.setCornerRadius(dp(a, 16));
                body.setBackground(bubble);
                body.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
                sheet.addView(body);
            }
            TextView src = text(a, 12, false, pal.onSurfaceVariant);
            src.setText(BlitzerDe.t("Quelle: Waze (über die Waze-App auf diesem Handy)", "Source: Waze (through the Waze app on this phone)"));
            src.setPadding(0, dp(a, 14), 0, dp(a, 12));
            sheet.addView(src);
            TextView close = button(a, BlitzerDe.t("Schließen", "Close"), pal.cardHighest, false);
            close.setOnClickListener(v -> closeSheetOf(d));
            sheet.addView(close, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            sheetWindow(d, sheet);
        } catch (Throwable t) {
            BlitzerDe.log("waze details: " + t);
        }
    }

    /** The comments under a report, and a box to write one -- only when the user switched them on. */
    private static void addComments(Activity a, LinearLayout sheet, Dialog d, BlitzerDe.Cam cam) {
        // "Kommentare 15": the heading and, once loaded, how many there are (as Blitzer.de's app shows it).
        LinearLayout heading = new LinearLayout(a);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setBaselineAligned(true);
        heading.setPadding(0, dp(a, 14), 0, dp(a, 6));
        TextView head = text(a, 15, true, pal.onSurface);
        head.setText(BlitzerDe.t("Kommentare", "Comments"));
        heading.addView(head);
        TextView count = text(a, 13, false, pal.onSurfaceVariant);
        count.setPadding(dp(a, 8), 0, 0, 0);
        heading.addView(count);
        sheet.addView(heading);

        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        sheet.addView(list);

        TextView status = text(a, 13, false, pal.onSurfaceVariant);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(a, 8), 0, dp(a, 10));
        status.setText(BlitzerDe.t("Kommentare werden geladen …", "Loading comments …"));
        sheet.addView(status);

        TextView write = text(a, 14, true, pal.onSurface);
        write.setText(BlitzerDe.t("Kommentar schreiben", "Write a comment"));
        write.setPadding(dp(a, 12), dp(a, 10), dp(a, 12), dp(a, 4));
        sheet.addView(write);

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        EditText input = new EditText(a);
        input.setHint(BlitzerDe.t("Was siehst du vor Ort?", "What do you see there?"));
        input.setTextColor(pal.onSurface);
        input.setHintTextColor(pal.onSurfaceVariant);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        input.setTypeface(Look.text(a));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(3);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(500)});
        input.setPadding(dp(a, 12), dp(a, 8), dp(a, 12), dp(a, 8));
        GradientDrawable field = new GradientDrawable();
        field.setColor(pal.cardHigh);
        field.setCornerRadius(dp(a, 18));
        input.setBackground(field);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        il.rightMargin = dp(a, 8);
        row.addView(input, il);

        TextView send = button(a, "➤", accent(cam), true);
        send.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        send.setEnabled(false);
        send.setAlpha(0.45f);
        send.setOnClickListener(v -> sendComment(a, cam, input, send, status, list, count));
        row.addView(send, new LinearLayout.LayoutParams(dp(a, 48), dp(a, 48)));
        sheet.addView(row);

        TextView note = text(a, 11, false, pal.onSurfaceVariant);
        note.setText(BlitzerDe.t("Öffentlich bei Blitzer.de · max. 500 Zeichen",
                "Public on Blitzer.de · max. 500 characters"));
        note.setPadding(0, dp(a, 4), 0, dp(a, 10));
        sheet.addView(note);

        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                boolean ready = s != null && s.toString().trim().length() > 0;
                send.setEnabled(ready);
                send.setAlpha(ready ? 1f : 0.45f);
            }
        });

        Comments.load(cam, (comments, total, error) -> {
            if (a.isFinishing() || !d.isShowing()) return;
            list.removeAllViews();
            if (error != null) {
                status.setText(error);
                return;
            }
            if (comments.isEmpty()) {
                status.setText(BlitzerDe.t("Was siehst du vor Ort? Schreib den ersten Kommentar.",
                        "What do you see there? Write the first comment."));
                return;
            }
            status.setText("");
            count.setText(String.valueOf(total));
            for (Comments.Comment c : comments) addComment(a, list, c, cam, false);
        });
    }

    private static void sendComment(Activity a, BlitzerDe.Cam cam, EditText input, TextView send,
                                    TextView status, LinearLayout list, TextView count) {
        String text = input.getText().toString().trim();
        if (text.isEmpty() || !send.isEnabled()) return;
        send.setEnabled(false);
        send.setAlpha(0.45f);
        status.setText(BlitzerDe.t("Wird gesendet …", "Sending …"));
        Comments.post(cam, text, (comment, error) -> {
            if (a.isFinishing()) return;
            if (error != null) {
                status.setText(error);
                send.setEnabled(input.getText().toString().trim().length() > 0);
                send.setAlpha(send.isEnabled() ? 1f : 0.45f);
                return;
            }
            input.setText("");
            if (list.getChildCount() == 0) status.setText("");
            addComment(a, list, comment, cam, true);   // the newest: at the top, as the list is ordered
            try {
                String n = count.getText().toString();
                count.setText(String.valueOf((n.isEmpty() ? 0 : Integer.parseInt(n)) + 1));
            } catch (NumberFormatException ignored) {
            }
            status.setText(BlitzerDe.t("Kommentar verschickt.", "Comment sent."));
            send.setEnabled(false);
            send.setAlpha(0.45f);
        });
    }

    /**
     * One comment as Blitzer.de's app shows it: a month's label where the month changes ("November 2026", centred), the
     * text in a bubble, and at its bottom right the day and time with the year ("26.01.2026, 07:25") and "Melden".
     * [atTop]: the newest, put first (under its month's label, which comes first as well).
     */
    private static void addComment(Activity a, LinearLayout list, Comments.Comment c, BlitzerDe.Cam cam, boolean atTop) {
        String month = Comments.month(c.created);
        int at = list.getChildCount();
        if (atTop) {
            View first = list.getChildCount() > 0 ? list.getChildAt(0) : null;
            boolean same = first instanceof TextView && month.equals(String.valueOf(first.getTag()));
            at = same ? 1 : 0;
            if (!same && !month.isEmpty()) list.addView(monthLabel(a, month), at++);
        } else if (!month.isEmpty() && !month.equals(lastMonthIn(list))) {
            list.addView(monthLabel(a, month));
            at = list.getChildCount();
        }
        LinearLayout bubble = new LinearLayout(a);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setPadding(dp(a, 12), dp(a, 8), dp(a, 12), dp(a, 8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(pal.cardHigh);
        bg.setCornerRadius(dp(a, 14));
        bubble.setBackground(bg);
        TextView body = text(a, 14, false, pal.onSurface);
        body.setText(c.text);
        bubble.addView(body);
        LinearLayout foot = new LinearLayout(a);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        foot.setPadding(0, dp(a, 4), 0, 0);
        TextView meta = text(a, 11, false, pal.onSurfaceVariant);
        meta.setText(Comments.when(c.created));
        foot.addView(meta);
        TextView report = text(a, 11, false, pal.onSurfaceVariant);
        report.setText(BlitzerDe.t("Melden", "Report"));
        report.setPadding(dp(a, 12), dp(a, 2), 0, dp(a, 2));
        report.setClickable(true);
        // Blitzer.de takes reports of comments in its own app (or on its map): opened at this place.
        report.setOnClickListener(v -> {
            try {
                android.widget.Toast.makeText(a, BlitzerDe.t("Zum Melden in Blitzer.de geöffnet", "Opened in Blitzer.de to report"),
                        android.widget.Toast.LENGTH_SHORT).show();
                BlitzerBanner.openAt(a, cam.lat, cam.lng);
            } catch (Throwable t) {
                BlitzerDe.log("comment report: " + t);
            }
        });
        foot.addView(report);
        bubble.addView(foot, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.bottomMargin = dp(a, 6);
        list.addView(bubble, Math.min(at, list.getChildCount()), bl);
    }

    /** The month label last put into [list] ("" for none). */
    private static String lastMonthIn(LinearLayout list) {
        for (int i = list.getChildCount() - 1; i >= 0; i--) {
            Object tag = list.getChildAt(i).getTag();
            if (tag instanceof String) return (String) tag;
        }
        return "";
    }

    /** "November 2026" in a small rounded label, centred between the comments. */
    private static View monthLabel(Activity a, String month) {
        TextView label = text(a, 12, true, pal.onSurfaceVariant);
        label.setText(month);
        label.setTag(month);
        label.setPadding(dp(a, 12), dp(a, 3), dp(a, 12), dp(a, 3));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(pal.cardHigh);
        pill.setCornerRadius(dp(a, 12));
        label.setBackground(pill);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.gravity = Gravity.CENTER_HORIZONTAL;
        l.topMargin = dp(a, 8);
        l.bottomMargin = dp(a, 8);
        label.setLayoutParams(l);
        return label;
    }

    /**
     * The grabber at a sheet's top: the sign that it can be pulled. The pulling itself is Sheet's -- here, and anywhere
     * on the sheet while its content is scrolled to the top.
     */
    private static View grabber(Activity a, Dialog d) {
        LinearLayout strip = new LinearLayout(a);
        strip.setGravity(Gravity.CENTER);
        strip.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 28)));
        View bar = new View(a);
        GradientDrawable g = new GradientDrawable();
        g.setColor(pal.outlineVariant);
        g.setCornerRadius(dp(a, 2));
        bar.setBackground(g);
        strip.addView(bar, new LinearLayout.LayoutParams(dp(a, 36), dp(a, 4)));
        strip.setContentDescription(BlitzerDe.t("Ziehen zum Schließen", "Drag to close"));
        return strip;
    }

    /** Whether a drag of [dragged] px on a [height] px sheet, with [velocity] px/s, closes it. */
    static boolean closeSheet(float dragged, float height, float velocity) {
        return dragged > Math.max(1, height) * 0.60f || velocity > 1000f;
    }

    /** [d] shows [sheet] from the bottom of the screen as a Sheet (its list, if any, scrolls inside). */
    private static void sheetWindow(Dialog d, View sheet) {
        Sheet.show(d, sheet, scrollIn(sheet));
    }

    /** The first ScrollView in [v] (itself included); null: none. */
    private static View scrollIn(View v) {
        if (v instanceof ScrollView) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View found = scrollIn(g.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    /** The sheet's colour: red for closures, amber for other hazards, orange for mobile, blue for fixed. */
    /** The colour of [cam]'s kind, as the card draws it (red what comes and goes, amber fixed, blue hazards ...). */
    private static int accent(BlitzerDe.Cam cam) {
        if(cam.group==BlitzerDe.G_TRAILER) return pal.dark?0xffc073ef:0xff8826b5;
        int c = CardBrain.category(CardBrain.glyphOf(cam));
        return Look.categoryColor(c == Look.CAT_NONE ? Look.CAT_BLUE : c, pal.dark);
    }

    /** The sheets' colours: Maps' own, light or dark as Maps is now. */
    private static Look.Palette pal = Look.DARK;

    private static Look.Palette palette(Activity a) {
        // As Maps looks now: dark in its dark mode, and during navigation the sheet stays dark as the card does.
        return Look.of(dark(BlitzerBanner.mapsDark(a), Gps.navigatingNow()));
    }

    /** Whether the detail sheet is dark: Maps' own dark mode, or any navigation (the card's dark navigation look). */
    static boolean dark(boolean mapsDark, boolean navigating) {
        return mapsDark || navigating;
    }

    private static View fact(Activity a, String[] f) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPaddingRelative(0, 0, dp(a, 8), dp(a, 12));
        TextView label = text(a, 13, false, pal.onSurfaceVariant);
        label.setText(f[0]);
        TextView value = text(a, 18, true, pal.onSurface);
        value.setFontFeatureSettings("tnum");
        value.setText(f[1]);
        col.addView(label);
        col.addView(value);
        return col;
    }

    private static TextView button(Activity a, String label, int color, boolean strong) {
        int ink = strong ? Look.on(color) : pal.onSurface;
        TextView b = text(a, 15, true, ink);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(a, 48));
        b.setPadding(dp(a, 8), dp(a, 6), dp(a, 8), dp(a, 6));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(Look.alpha(ink, 0.14f)),
                Glass.solid(a, color, 24), null));
        b.setClickable(true);
        return b;
    }

    private static TextView text(Activity a, float sp, boolean bold, int color) {
        TextView t = new TextView(a);
        Glass.typography(t, sp, bold);
        t.setTextColor(color);
        return t;
    }

    private static int dp(Activity a, int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, a.getResources().getDisplayMetrics()));
    }
}
