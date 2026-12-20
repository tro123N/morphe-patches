package io.github.tro123n.blitzer;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;

/**
 * BitChord TopFadeBlur.kt at 7fea3d11, adapted to a Maps header. Use the
 * actual transparent search container, including its padding underneath.
 * Its children and the status bar remain above this drawable. No input layer.
 */
final class TopFade extends Drawable {
    static final int MAX_DP=24;
    private static final float FOOT_START=.6f;
    private static final int STOPS=8;
    private static final float[] FOOT=new float[STOPS+1];
    static {
        for(int i=0;i<=STOPS;i++) FOOT[i]=1-ease(i/(float)STOPS);
    }

    private final View host;
    private final MapGlass strip;
    private final boolean night;

    private TopFade(View host,boolean night) {
        this.host=host;
        this.night=night;
        strip=new MapGlass(host,true);
    }

    static void install(View v,boolean dark) {
        if(Build.VERSION.SDK_INT<31 || v.getWidth()<Glass.dp(v.getContext(),220)
                || v.getHeight()<Glass.dp(v.getContext(),64)
                || v.getHeight()>Glass.dp(v.getContext(),160)) return;
        Drawable bg=v.getBackground();
        if(bg instanceof TopFade) {
            TopFade old=(TopFade)bg;
            if(old.night==dark) return;
            old.strip.clear();
        } else if(bg!=null && (!(bg instanceof ColorDrawable) || ((ColorDrawable)bg).getAlpha()!=0)) return;
        int l=v.getPaddingLeft(),t=v.getPaddingTop(),r=v.getPaddingRight(),b=v.getPaddingBottom();
        v.setBackground(new TopFade(v,dark));
        v.setPadding(l,t,r,b);
    }

    @Override public void draw(Canvas canvas) {
        strip.update(host.hasFocus(),night,0,0);
        Rect r=getBounds();
        strip.draw(canvas,r.left,r.top,r.right,r.bottom);
    }
    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    // Compose EaseInOut is the cubic Bezier (.42, 0, .58, 1).
    static float ease(float x) {
        if(x<=0 || x>=1) return Math.max(0,Math.min(1,x));
        float lo=0,hi=1,t=.5f;
        for(int i=0;i<13;i++) {
            t=(lo+hi)*.5f;
            float u=1-t;
            float at=3*u*u*t*.42f+3*u*t*t*.58f+t*t*t;
            if(at==x) break;
            if(at<x) lo=t; else hi=t;
        }
        return t*t*(3-2*t);
    }

    static int alpha(float y) {
        if(y<=FOOT_START) return 255;
        if(y>=1) return 0;
        float f=STOPS*(y-FOOT_START)/(1-FOOT_START);
        int i=Math.min(STOPS-1,(int)f);
        return Math.round(255*(FOOT[i]+(f-i)*(FOOT[i+1]-FOOT[i])));
    }

    // A changing blur radius in both axes. Prefix sums keep the work linear
    // even on dense displays. Storage belongs to the background worker.
    static final class Filter {
        private int[] radii,opacity,red,green,blue;
        private int previous;
        void apply(int[] pixels,int w,int h,int max,int[] temp) {
            int length=Math.max(w,h)+1;
            if(red==null || red.length<length) {
                red=new int[length]; green=new int[length]; blue=new int[length];
            }
            if(radii==null || radii.length!=h || previous!=max) {
                radii=new int[h]; opacity=new int[h]; previous=max;
                for(int i=0;i<h;i++) {
                    float y=i/(float)Math.max(1,h-1);
                    radii[i]=Math.round(max*(1-ease(y)));
                    opacity[i]=alpha(y)<<24;
                }
            }
            for(int pass=0;pass<2;pass++) {
                int[] src=pass==0?pixels:temp, dst=pass==0?temp:pixels;
                int len=pass==0?w:h, step=pass==0?1:w;
                for(int line=0;line<(pass==0?h:w);line++) {
                    int start=pass==0?line*w:line;
                    for(int i=0;i<len;i++) {
                        int c=src[start+i*step];
                        red[i+1]=red[i]+((c>>>16)&255);
                        green[i+1]=green[i]+((c>>>8)&255);
                        blue[i+1]=blue[i]+(c&255);
                    }
                    for(int i=0;i<len;i++) {
                        int r=radii[pass==0?line:i];
                        int a=Math.max(0,i-r), b=Math.min(len,i+r+1), n=b-a;
                        dst[start+i*step]=(pass==0?0xff000000:opacity[i]) |
                                (((red[b]-red[a])/n)<<16) | (((green[b]-green[a])/n)<<8) | ((blue[b]-blue[a])/n);
                    }
                }
            }
        }
    }
}
