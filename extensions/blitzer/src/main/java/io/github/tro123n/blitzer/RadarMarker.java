package io.github.tro123n.blitzer;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;

/** A hollow clock anchored at the projected location. The label may flip side, never the anchor. */
final class RadarMarker {
    final RadarFeed.Point point;
    final float x,y;
    final String label;
    final float offset;
    RadarMarker(RadarFeed.Point point,float x,float y,String label,float offset) {
        this.point=point;this.x=x;this.y=y;this.label=label;this.offset=offset;
    }
    static String label(RadarFeed.Point point,double zoom,boolean numbers) {
        if(zoom<15) return "";
        String percent=numbers && point.percent>0 ? point.percent+"%" : "";
        if(!point.history() || point.recent()==0) return percent;
        String days=point.recent()+"/60";
        return percent.isEmpty()?days:zoom>=16?percent+" · "+days:percent;
    }
    static float width(String label,float d) {
        return label.isEmpty()?0 : (label.length()>6?92:label.length()>3?51:39)*d;
    }
    float left() { return x+Math.min(0,offset); }
    float right() { return x+Math.max(0,offset); }
    float touch(float tx,float ty,float d) {
        float dx=Math.max(0,Math.max(left()-tx,tx-right())), dy=ty-y;
        return dx*dx+dy*dy<=18*18*d*d ? dx*dx+dy*dy : Float.MAX_VALUE;
    }
    void draw(Canvas canvas, Paint p,float d) {
        int accent=RadarDetails.tint(point.level,true);
        p.setColor(0xF2101013);
        if(offset!=0) {
            canvas.drawRoundRect(left()-10*d,y-11*d,right()+10*d,y+11*d,11*d,11*d,p);
            p.setColor(0xfffafafa);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(11*d);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            float centre=x+offset*.5f+Math.signum(offset)*6*d;
            canvas.drawText(label,centre,y+4*d,p);
        } else {
            canvas.drawCircle(x,y,8*d,p);
        }
        p.setColor(accent);
        canvas.drawCircle(x,y,6*d,p);
        p.setColor(0xff16161a);
        canvas.drawCircle(x,y,4.35f*d,p);
        p.setColor(accent);
        p.setStrokeWidth(1.25f*d);
        p.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawLine(x,y-2.7f*d,x,y,p);
        canvas.drawLine(x,y,x+2.25f*d,y+d,p);
    }
}
