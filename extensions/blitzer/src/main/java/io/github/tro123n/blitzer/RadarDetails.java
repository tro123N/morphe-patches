package io.github.tro123n.blitzer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import static io.github.tro123n.blitzer.BlitzerDe.f;
import static io.github.tro123n.blitzer.BlitzerDe.t;
import static io.github.tro123n.blitzer.Glass.dp;

/** A read-only sheet. No live-camera actions, no reverse geocoding and no network calls. */
final class RadarDetails {
    private RadarDetails() {}
    static int tint(int level,boolean dark) {
        if(dark) return level==3?0xFFFF788B:level==2?0xFFFFA159:0xFFFFD570;
        return level==3?0xFFAD163B:level==2?0xFFA04406:0xFF775200;
    }

    static String level(RadarFeed.Point p) {
        if(Messradar.numbers && p.percent>0) return p.percent+" %";
        return p.level==3?t("Hoch","High"):p.level==2?t("Erhöht","Elevated"):t("Gelegentlich","Occasional");
    }

    static String days(RadarFeed.Point p) {
        if(!p.history()) return f("%d Einsatztage gesamt","%d deployment days total",p.events);
        return p.recent()==1?t("1 Einsatztag in 60 Tagen","1 deployment day in 60 days"):
                f("%d Einsatztage in 60 Tagen","%d deployment days in 60 days",p.recent());
    }

    private static String date(int day) {
        return LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("dd.MM.yyyy",Locale.ROOT));
    }

    static LinearLayout content(Context c,Look.Palette pal,RadarFeed.Point p,Runnable dismiss) {
        int pad=dp(c,20), ink=pal.onSurface, sub=pal.onSurfaceVariant, accent=tint(p.level,pal.dark);
        LinearLayout body=column(c);
        body.setPadding(pad,dp(c,2),pad,pad);
        String slot=String.format(Locale.ROOT,"%02d–%02d",p.slot*4,p.slot*4+4);
        label(body, "MESSRADAR   ·   "+slot+t(" Uhr (Berlin)"," (Berlin)"),13,true,accent,0);
        label(body,level(p)+"  ·  "+t("Meldechance","Report likelihood"),26,true,ink,4);
        label(body,t("Historische Schätzung. Eine aktuelle Kontrolle ist hierdurch nicht bestätigt.",
                "Historical estimate. This does not confirm a current camera."),14,false,sub,5);

        if(p.history()) {
            LinearLayout card=column(c);
            card.setBackground(Glass.surface(c,pal,0,244,20));
            card.setPadding(dp(c,15),dp(c,13),dp(c,15),dp(c,14));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
            lp.setMargins(0,dp(c,16),0,dp(c,6));
            body.addView(card,lp);
            label(card,days(p),17,true,ink,0);
            label(card,date(p.day-60)+" – "+date(p.day-1),13,false,sub,3);
            card.addView(new Calendar(c,p,pal),new LinearLayout.LayoutParams(-1,dp(c,88)));
            label(card,t("Farbe steht für einen neuen Einsatz. Grau zeigt Tage mit Stichprobe. Leere Felder sind Datenlücken.",
                    "Colour marks a new deployment, grey a sampled day. Empty squares indicate missing data."),12,false,sub,0);
            label(card,f("An %d Tagen beobachtet","Sampled on %d days",p.observed()),14,true,ink,11);
            if(p.lastDeployment()>=0) {
                label(card,f("Letzter neuer Einsatz am %s","Last new deployment on %s",date(p.lastDeployment())),14,true,accent,3);
            }
            label(body,f("Im Zeitfenster %d Meldungen bei %d Stichproben",
                    "%d reports in %d samples in this time window",p.slotHits,p.windows),16,true,ink,10);
        } else {
            label(body,f("%d Stichproben im Zeitfenster","%d samples in this time window",p.windows),16,true,ink,14);
        }
        label(body,f("%d Einsatztage in der gesamten Historie · bis zu 730 Tage",
                "%d deployment days in the full history · up to 730 days",p.events),14,false,sub,4);
        RadarModel.Verification v=Messradar.verification(p);
        if(v!=null && Messradar.numbers) {
            int i=p.percent/5;
            label(body,f("Von %d vergleichbaren Schätzungen an %d Tagen trafen %d auf eine Meldung.",
                    "Of %d comparable estimates over %d days, %d were followed by a report.",
                    v.checked[i],v.dates[i],v.found[i]),14,false,sub,8);
        }
        if(p.percent==0 && Messradar.numbers) label(body,t(
                "Für eine Prozentangabe fehlen noch Stichproben oder eine ausreichend genaue Prüfung.",
                "A percentage requires more samples or better calibration."),14,false,sub,8);
        label(body,t("Zeit und Wochentag fließen in die Schätzung ein. Ein lange stehender Anhänger zählt nur einmal als neuer Einsatz.",
                "The estimate uses time and weekday. A trailer left in place counts as one new deployment."),14,false,sub,8);
        String source=p.shared?t("Gemeinsame Datei","Shared file"):t("Auf diesem Gerät","On this device");
        label(body,source+"  ·  "+date(p.day)+(p.heading<0?"":f("  ·  Fahrtrichtung %d°","  ·  Travel direction %d°",p.heading)),13,false,sub,10);
        label(body,String.format(Locale.ROOT,"%.5f, %.5f",p.lat,p.lon),13,false,sub,3);
        TextView close=label(body,t("Schließen","Close"),16,true,pal.onPrimary,0);
        close.setGravity(Gravity.CENTER);
        close.setBackground(Glass.solid(c,pal.primary,28));
        close.setMinHeight(dp(c,48));
        LinearLayout.LayoutParams box=new LinearLayout.LayoutParams(-1,-2);
        box.topMargin=dp(c,16);
        close.setLayoutParams(box);
        close.setOnClickListener(button->dismiss.run());
        return body;
    }

    private static LinearLayout column(Context c) {
        LinearLayout column=new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private static TextView label(LinearLayout parent,String text,int sp,boolean bold,int color,int margin) {
        Context c=parent.getContext();
        TextView label=new TextView(c);
        label.setText(text);label.setTextColor(color);
        Glass.typography(label,sp,bold);
        label.setPadding(0,dp(c,margin),0,0);
        parent.addView(label,new LinearLayout.LayoutParams(-1,-2));
        return label;
    }

    /** Oldest to newest, row by row. Ring means no observation, never a negative. */
    private static final class Calendar extends View {
        private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RadarFeed.Point point;
        private final Look.Palette palette;
        Calendar(Context c,RadarFeed.Point p,Look.Palette pal) {
            super(c); point=p; palette=pal;
            StringBuilder description=new StringBuilder(t("Einsatztage","Deployment days"));
            for(int i=59;i>=0;i--) if((p.deployments&(1L<<i))!=0) description.append(", ").append(date(p.day-1-i));
            setContentDescription(description.toString());
        }

        @Override protected void onDraw(Canvas canvas) {
            float col=getWidth()/15f,row=getHeight()/5f;
            float radius=.36f*Math.min(col,row);
            fill.setStrokeWidth(Math.max(1,Glass.stroke(getContext())));
            for(int i=0;i<60;i++) {
                float cx=col*(i%15+.5f),cy=row*(i/15+1);
                long bit=1L<<(59-i);
                boolean event=(point.deployments&bit)!=0, seen=(point.coverage&bit)!=0;
                fill.setStyle(event||seen?Paint.Style.FILL:Paint.Style.STROKE);
                fill.setColor(event?tint(point.level,palette.dark):seen?palette.outline:palette.outlineVariant);
                canvas.drawRoundRect(cx-radius,cy-radius,cx+radius,cy+radius,radius*.55f,radius*.55f,fill);
            }
        }
    }
}
