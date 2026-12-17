package io.github.tro123n.blitzer;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Checkable;
import java.util.ArrayList;

/** BitChord FloatingBottomBar proportions and selected-tab spring on Maps' existing tab strip.
 * A background, not a second touch layer. Maps owns tab order (including RTL), padding, taps and state. */
final class MapsTabs extends Drawable implements View.OnAttachStateChangeListener,
        ViewTreeObserver.OnPreDrawListener, View.OnLayoutChangeListener {
    private final View root;
    private final Drawable glass;
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArrayList<View> tabs=new ArrayList<>(5);
    private final RectF pill=new RectF();
    private final int gutter, lift, bottom, inset;
    private final int[] loc=new int[2], host=new int[2];
    private ValueAnimator spring;
    private View selected;
    private float centre, target, half, lag;
    private boolean listening;

    private MapsTabs(View root, Look.Palette p, int gutter, int lift, int bottom) {
        this.root=root; this.gutter=gutter; this.lift=lift; this.bottom=bottom;
        inset=Glass.dp(root.getContext(),4);
        glass=Glass.surface(root.getContext(),p,0,246,64);
        fill.setColor(Look.alpha(p.onSurface,.14f));
    }

    static void install(View strip, Look.Palette p, int x, int y, int bottom) {
        MapsTabs bar=new MapsTabs(strip,p,x,y,bottom);
        strip.setBackground(bar);
        strip.addOnAttachStateChangeListener(bar);
        if(strip.isAttachedToWindow()) bar.onViewAttachedToWindow(strip);
    }

    @Override public void onViewAttachedToWindow(View v) {
        if(listening) return;
        listening=true;
        v.getViewTreeObserver().addOnPreDrawListener(this);
        v.addOnLayoutChangeListener(this);
        slots(v,0);
    }

    @Override public void onViewDetachedFromWindow(View v) {
        if(v.getViewTreeObserver().isAlive()) v.getViewTreeObserver().removeOnPreDrawListener(this);
        v.removeOnLayoutChangeListener(this);
        if(spring!=null) spring.cancel();
        listening=false; tabs.clear(); selected=null;
    }

    @Override public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob) {
        tabs.clear();
        slots(v,0);
        selected=null;
    }

    private boolean slots(View v,int depth) {
        if(!(v instanceof ViewGroup) || depth>4) return false;
        ViewGroup group=(ViewGroup)v;
        int n=group.getChildCount();
        for(int i=0;i<n;i++) {
            View tab=group.getChildAt(i);
            if(tab.getVisibility()==View.VISIBLE && tab.getWidth()>0 && tab.getHeight()>0
                    && tab.isClickable() && tab.getWidth()>=Glass.dp(v.getContext(),42)) tabs.add(tab);
        }
        if(tabs.size()>=2 && tabs.size()<=6) return true;
        tabs.clear();
        for(int i=0;i<n;i++) if(slots(group.getChildAt(i),depth+1)) return true;
        return false;
    }

    @Override public boolean onPreDraw() {
        if(root.getBackground()!=this) {
            onViewDetachedFromWindow(root);
            root.removeOnAttachStateChangeListener(this);
            return true;
        }
        if(!root.isShown()) return true;
        for(int i=0;i<tabs.size();i++) {
            View tab=tabs.get(i);
            if(tab.getVisibility()!=View.VISIBLE || !(tab.isSelected() || tab.isActivated()
                    || tab instanceof Checkable && ((Checkable)tab).isChecked())) continue;
            if(tab!=selected) move(tab);
            return true;
        }
        if(selected!=null) {
            selected=null;
            if(spring!=null) spring.cancel();
            invalidateSelf();
        }
        return true;
    }

    private void move(View tab) {
        root.getLocationInWindow(host);
        tab.getLocationInWindow(loc);
        target=loc[0]-host[0]+tab.getWidth()/2f;
        half=Math.max(0,tab.getWidth()/2f-Glass.dp(root.getContext(),3));
        if(spring!=null) spring.cancel();
        lag=0;
        if(selected==null || !ValueAnimator.areAnimatorsEnabled()) {
            centre=target;
            invalidateSelf();
        } else {
            float from=centre;
            spring=ValueAnimator.ofFloat(0f,1f);
            spring.setDuration(420);
            spring.setInterpolator(CardDynamics::glassSpring);
            spring.addUpdateListener(a->{
                float phase=(float)a.getAnimatedValue();
                centre=from+(target-from)*phase;
                lag=Math.min(1,Math.abs(centre-target)/Math.max(1,2*half));
                invalidateSelf();
            });
            spring.start();
        }
        selected=tab;
    }

    @Override public void draw(Canvas canvas) {
        int w=getBounds().width(), h=getBounds().height();
        int y1=lift, y2=h-bottom-lift;
        if(w<=2*gutter || y2<=y1) return;
        glass.setBounds(gutter,y1,w-gutter,y2);
        glass.draw(canvas);
        if(selected==null || half<=0 || y2-y1<=2*inset) return;
        float width=half*(1+.11f*lag), squash=lag*(y2-y1)*.025f;
        pill.set(Math.max(gutter+inset,centre-width),y1+inset+squash,
                Math.min(w-gutter-inset,centre+width),y2-inset-squash);
        float radius=pill.height()/2f;
        if(pill.width()>0) canvas.drawRoundRect(pill,radius,radius,fill);
    }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public void setAlpha(int alpha) { glass.setAlpha(alpha); fill.setAlpha(Math.round(.14f*alpha)); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { glass.setColorFilter(filter); fill.setColorFilter(filter); invalidateSelf(); }
}
