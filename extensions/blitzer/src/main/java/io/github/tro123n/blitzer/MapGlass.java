package io.github.tro123n.blitzer;

import android.content.SharedPreferences;
import android.graphics.*;
import android.os.*;
import android.view.*;
import java.util.concurrent.Executors;
import java.util.concurrent.Executor;

/** Only the narrow patch of Maps' own surface under the tabs. Never copy a window,
 * another app, a text field or a dialog. No readback in the animation callback. */
final class MapGlass {
    static final String LIQUID="liquid", PROGRESSIVE="progressive", FAST="fast";
    private static final Executor WORK=Executors.newSingleThreadExecutor();
    private final View root;
    private final TopFade.Filter top;
    private BitChordLens lens;
    private boolean lensFailed;
    private final int amount,maxHeight;
    private final SharedPreferences prefs;
    private final Paint image=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint edge=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip=new Path();
    private final RectF rect=new RectF();
    private final int[] a=new int[2],b=new int[2];
    private final Handler ui=new Handler(Looper.getMainLooper());
    private Bitmap frame;
    private SurfaceView surface;
    private boolean pending,fast;
    private int tint=102;
    int tint() { return tint; }
    private int[] data,temp;
    private int generation;
    private long next,checkPowerAt;
    private boolean saving;
    private final Runnable tick;

    MapGlass(View root) { this(root,false); }

    MapGlass(View root,boolean header) {
        this.root=root;
        top=header?new TopFade.Filter():null;
        amount=Glass.dp(root.getContext(),24);
        maxHeight=Glass.dp(root.getContext(),header ? 160 : 145);
        prefs=root.getContext().getSharedPreferences("maps_glass",0);
        tick=root::invalidate;
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(Glass.stroke(root.getContext()));
    }

    boolean enabled() { return Build.VERSION.SDK_INT>=31 && prefs.getBoolean(LIQUID,true); }
    // Never modify the user's switch. Query power only while visible and
    // throttle the system-service call outside the spring's frame loop.
    boolean fast() {
        if(prefs.getBoolean(FAST,false)) return true;
        long now=SystemClock.uptimeMillis();
        if(now>=checkPowerAt) {
            checkPowerAt=now+3000;
            try {
                PowerManager pm=root.getContext().getSystemService(PowerManager.class);
                saving=pm!=null && pm.isPowerSaveMode();
            } catch(RuntimeException ignored) { saving=false; }
        }
        return saving;
    }

    private static SurfaceView find(View v, SurfaceView best) {
        if(!v.isShown()) return best;
        if(v instanceof SurfaceView && (best==null || v.getWidth()*v.getHeight()>best.getWidth()*best.getHeight()))
            return (SurfaceView)v;
        if(v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++) best=find(group.getChildAt(i),best);
        }
        return best;
    }

    void clear() {
        if(next==0 && frame==null && surface==null) return;
        generation++;
        root.removeCallbacks(tick);
        surface=null;frame=null;lens=null;next=0;
        root.invalidate();
    }

    void update(boolean solid,boolean dark,int gutter,int bottom) {
        // A reused search container can become a full-height suggestions page.
        // Stop sampling as soon as it ceases to be a narrow strip.
        if(solid || !enabled() || root.getHeight()>maxHeight || !root.hasWindowFocus()
                || (top!=null && !prefs.getBoolean(PROGRESSIVE,true))
                || !root.isAttachedToWindow() || !root.isShown()) {
            clear();return;
        }
        long now=SystemClock.uptimeMillis();
        if(pending || now<next) return;
        next=now+1200;
        if(surface==null || !surface.isShown()) surface=find(root.getRootView(),null);
        if(surface==null || surface.getHeight()<root.getRootView().getHeight()/2 || !surface.getHolder().getSurface().isValid()) { drop();return; }
        root.getLocationInWindow(a);
        surface.getLocationInWindow(b);
        int x=a[0]+gutter-b[0],y=a[1]-b[1];
        int w=root.getWidth()-2*gutter,h=root.getHeight()-bottom;
        if(w<2 || h<2 || x<0 || y<0 || x+w>surface.getWidth() || y+h>surface.getHeight()) {drop();return;}
        fast=fast();
        boolean progressive=prefs.getBoolean(PROGRESSIVE,true);
        boolean legacyLens=top==null && !fast && Build.VERSION.SDK_INT>=33 && (lensFailed || !root.isHardwareAccelerated());
        float scale=Math.min(fast?.25f:.33f,480f/w);
        int width=Math.max(2,Math.round(w*scale)),height=Math.max(2,Math.round(h*scale));
        int radius=Math.max(1,Math.round(Glass.dp(root.getContext(),top!=null?TopFade.MAX_DP:fast?16:8)*scale));
        int token=generation;
        try {
            Bitmap copy=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
            pending=true;
            PixelCopy.request(surface,new Rect(x,y,x+w,y+h),copy,result->{
                if(token!=generation || result!=PixelCopy.SUCCESS) {
                    pending=false;
                    if(token==generation) drop();
                    return;
                }
                WORK.execute(()->{
                    if(data==null || data.length!=width*height) {
                        data=new int[width*height];
                        temp=new int[data.length];
                    }
                    copy.getPixels(data,0,width,0,0,width,height);
                    int strength=102;
                    if(top!=null) top.apply(data,width,height,radius,temp);
                    else {
                        vibrancy(data);
                        filter(data,width,height,radius,progressive,legacyLens,temp);
                        strength=contrastTint(data,dark);
                    }
                    int veil=strength;
                    copy.setPixels(data,0,width,0,0,width,height);
                    ui.post(()->{
                        pending=false;
                        if(token!=generation || !root.isAttachedToWindow() || !root.hasWindowFocus()) return;
                        // A rotation, sheet transition or a new map surface can
                        // finish before this worker. Never stretch its old image.
                        if(surface==null || !surface.isShown() || !root.isShown()
                                || w!=root.getWidth()-2*gutter || h!=root.getHeight()-bottom) {
                            clear();
                            return;
                        }
                        frame=copy;
                        tint=veil;
                        edge.setColor(dark?0x52ffffff:0x96ffffff);
                        next=SystemClock.uptimeMillis()+(fast?450:125);
                        root.invalidate();
                        root.removeCallbacks(tick);
                        root.postDelayed(tick,fast?451:126);
                    });
                });
            },ui);
        } catch(RuntimeException ignored) { pending=false;drop(); }
    }

    private void drop() {
        if(frame!=null) {frame=null;root.invalidate();}
        surface=null;
        lens=null;
    }

    // BitChord LiquidGlass.kt uses saturation = 1 + 0.5 * VIBRANCY.
    static void vibrancy(int[] pixels) {
        for(int i=0;i<pixels.length;i++) {
            int c=pixels[i],r=Color.red(c),g=Color.green(c),b=Color.blue(c);
            int l=(54*r+183*g+19*b+128)>>8;
            pixels[i]=Color.rgb(saturate(r,l),saturate(g,l),saturate(b,l));
        }
    }
    private static int saturate(int channel,int luma) {
        return Math.max(0,Math.min(255,channel+(channel-luma)/2));
    }

    // BitChord normally tints the material at 40%. A Maps surface may
    // still be showing the opposite theme or a blank day tile at night.
    // Increase the veil only when a bright/dark patch behind a glyph
    // would wash it out. Use the already blurred pixels on the worker.
    static int contrastTint(int[] pixels,boolean dark) {
        int worst=0;
        for(int i=0;i<pixels.length;i+=3) {
            int p=pixels[i];
            int luma=(54*Color.red(p)+183*Color.green(p)+19*Color.blue(p))>>8;
            worst=Math.max(worst,dark ? luma : 255-luma);
        }
        // Keep the composited material near the theme even on white
        // streets or a black tile. Avoid extra work for coherent themes.
        if(worst<=74) return 102;
        return Math.max(102,Math.min(220,Math.round(255f*(worst-54)/(worst-24))));
    }

    // Separable running sums. A stronger frost toward the bottom edge keeps labels readable.
    static void filter(int[] pixels,int w,int h,int radius,boolean progressive,boolean lens) {
        filter(pixels,w,h,radius,progressive,lens,new int[pixels.length]);
    }

    private static void filter(int[] pixels,int w,int h,int radius,boolean progressive,boolean lens,int[] temp) {
        for(int pass=0;pass<2;pass++) {
            int[] src=pass==0?pixels:temp, dst=pass==0?temp:pixels;
            int n=pass==0?w:h,step=pass==0?1:w;
            for(int line=0;line<(pass==0?h:w);line++) {
                int start=pass==0?line*w:line;
                int r=progressive && pass==0?Math.max(1,radius*(line+1)/h):radius;
                int red=0,green=0,blue=0;
                for(int i=-r;i<n+r;i++) {
                    int c=src[start+Math.max(0,Math.min(n-1,i))*step];
                    red+=Color.red(c);green+=Color.green(c);blue+=Color.blue(c);
                    if(i>=r) {
                        int k=2*r+1;
                        dst[start+(i-r)*step]=Color.rgb(red/k,green/k,blue/k);
                        c=src[start+Math.max(0,i-2*r)*step];
                        red-=Color.red(c);green-=Color.green(c);blue-=Color.blue(c);
                    }
                }
            }
        }
        if(!lens) return;
        System.arraycopy(pixels,0,temp,0,pixels.length);
        float rad=Math.min(w,h)*.5f;
        for(int y=0;y<h;y++) for(int x=0;x<w;x++) {
            float dy=y+.5f-h*.5f, dx=x+.5f-Math.max(rad,Math.min(w-rad,x+.5f));
            float norm=Math.min(1,(dx*dx+dy*dy)/(rad*rad));
            float bend=.42f*norm*norm;
            int px=Math.round(x-dx*bend),py=Math.round(y-dy*bend);
            pixels[y*w+x]=temp[py*w+px];
        }
    }

    boolean draw(Canvas canvas,int l,int t,int r,int b) {
        if(frame==null) return false;
        rect.set(l,t,r,b);
        if(top!=null) {
            canvas.drawBitmap(frame,null,rect,image);
            return true;
        }
        float radius=(b-t)/2f;
        clip.rewind();
        clip.addRoundRect(rect,radius,radius,Path.Direction.CW);
        int save=canvas.save();
        canvas.clipPath(clip);
        boolean rendered=false;
        if(!fast && !lensFailed && Build.VERSION.SDK_INT>=33 && canvas.isHardwareAccelerated()) {
            try {
                if(lens==null) lens=new BitChordLens();
                lens.draw(canvas,frame,rect,amount);
                rendered=true;
            } catch(RuntimeException | LinkageError unsupported) {
                lensFailed=true;
                lens=null;
            }
        }
        if(!rendered) canvas.drawBitmap(frame,null,rect,image);
        canvas.drawPath(clip,edge);
        canvas.restoreToCount(save);
        return true;
    }
}
