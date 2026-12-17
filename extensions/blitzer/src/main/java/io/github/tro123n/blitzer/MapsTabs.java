package io.github.tro123n.blitzer;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Checkable;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.WeakHashMap;

/** BitChord FloatingBottomBar proportions and selected-tab spring on Maps' existing tab strip.
 * A background, not a second touch layer. Maps owns tab order (including RTL), padding, taps and state. */
final class MapsTabs extends Drawable implements View.OnAttachStateChangeListener,
        ViewTreeObserver.OnPreDrawListener, View.OnLayoutChangeListener {
    private final View root;
    private final boolean directions;
    private Drawable glass;
    private boolean night, solidPage;
    private final Paint page = new Paint();
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArrayList<View> tabs=new ArrayList<>(5);
    private final RectF pill=new RectF();
    private final int gutter, lift, bottom, inset;
    private final int[] loc=new int[2], host=new int[2];
    private ValueAnimator spring;
    private View selected;
    private float centre, target, half, lag;
    private boolean listening, rebuilding;
    private ColorStateList ink;
    private final WeakHashMap<View,Boolean> decorated = new WeakHashMap<>();
    private final ArrayList<ImageView> icons = new ArrayList<>();
    private int tabCount;
    private ViewGroup owner;

    private MapsTabs(View root, Look.Palette p, int gutter, int lift, int bottom, boolean directions) {
        this.root=root; this.gutter=gutter; this.lift=lift; this.bottom=bottom;
        this.directions=directions;
        inset=Glass.dp(root.getContext(),4);
        theme(p);
    }

    void theme(Look.Palette p) {
        if(glass!=null && p.dark==night) return;
        night=p.dark;
        page.setColor(night ? 0xFF000000 : 0xFFFFFFFF);
        ink=new ColorStateList(new int[][]{{android.R.attr.state_selected},{android.R.attr.state_activated},
                {android.R.attr.state_checked},{}},new int[]{p.onSurface,p.onSurface,p.onSurface,p.onSurfaceVariant});
        glass=Glass.surface(root.getContext(),p,0,246,64);
        fill.setColor(Look.alpha(p.onSurface,.14f));
        if(listening) rebuild();
        invalidateSelf();
    }

    static void install(View strip, Look.Palette p, int x, int y, int bottom) {
        install(strip,new MapsTabs(strip,p,x,y,bottom,false));
    }

    /** Put the capsule on the scroll content so the indicator moves with the actual tabs.
     * Preserve the host views, ETA labels, scroll container, ripples and focus order. */
    static void modes(View strip, Look.Palette p) {
        if(!(strip instanceof android.widget.HorizontalScrollView)) return;
        ViewGroup scroll=(ViewGroup)strip;
        if(scroll.getChildCount()!=1 || !(scroll.getChildAt(0) instanceof ViewGroup)) return;
        ViewGroup row=(ViewGroup)scroll.getChildAt(0);
        Drawable background=row.getBackground();
        if(background instanceof MapsTabs) {
            ((MapsTabs)background).theme(p);
            return;
        }
        if(background!=null && (!(background instanceof android.graphics.drawable.ColorDrawable) ||
                ((android.graphics.drawable.ColorDrawable)background).getColor()!=0)) return;
        int n=row.getChildCount(), slots=0;
        int min=Glass.dp(strip.getContext(),42);
        if(n<2 || n>10 || row.getHeight()<min || row.getHeight()>Glass.dp(strip.getContext(),100)) return;
        for(int i=0;i<n;i++) {
            View tab=row.getChildAt(i);
            if(tab.getVisibility()!=View.VISIBLE) continue;
            if(tab.getWidth()<min || tab.getHeight()<min ||
                    !(tab.isSelected() || tab.isClickable() || tab.isActivated() || tab instanceof Checkable)) return;
            slots++;
        }
        if(slots<2) return;
        int padding=Glass.dp(row.getContext(),4);
        install(row,new MapsTabs(row,p,0,padding,0,true));
    }

    private static void install(View strip, MapsTabs bar) {
        int l=strip.getPaddingLeft(),t=strip.getPaddingTop(),r=strip.getPaddingRight(),b=strip.getPaddingBottom();
        strip.setBackground(bar);
        strip.setPadding(l,t,r,b);
        strip.addOnAttachStateChangeListener(bar);
        if(strip.isAttachedToWindow()) bar.onViewAttachedToWindow(strip);
    }

    @Override public void onViewAttachedToWindow(View v) {
        if(listening) return;
        listening=true;
        v.getViewTreeObserver().addOnPreDrawListener(this);
        v.addOnLayoutChangeListener(this);
        rebuild();
    }

    @Override public void onViewDetachedFromWindow(View v) {
        if(v.getViewTreeObserver().isAlive()) v.getViewTreeObserver().removeOnPreDrawListener(this);
        v.removeOnLayoutChangeListener(this);
        if(spring!=null) spring.cancel();
        listening=false; tabs.clear(); icons.clear(); owner=null; selected=null;
    }

    @Override public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob) {
        rebuild();
    }

    private void rebuild() {
        if(rebuilding) return;
        rebuilding=true;
        try {
            if(spring!=null) spring.cancel();
            tabs.clear();
            icons.clear();
            owner=null;
            selected=null;
            if(!slots(root,0)) return;
            tabCount=owner.getChildCount();
            // The binder hands us a wrapper. Material puts a second rectangular surface inside it.
            // Keep the host, ripple, hit boxes and semantics. Our drawable paints the outer capsule.
            View v=owner;
            while(v!=root) {
                if(v.getBackground()!=null && !(v.getBackground() instanceof RippleDrawable)) {
                    v.setBackgroundTintList(null);
                    v.setBackground(null);
                    if(v.getElevation()>0) v.setElevation(0f);
                }
                if(!(v.getParent() instanceof View)) break;
                v=(View)v.getParent();
            }
            for(View tab:tabs) style(tab,0);
        } catch(RuntimeException ignored) {
            tabs.clear(); icons.clear(); owner=null;
        } finally { rebuilding=false; }
    }

    private boolean slots(View v,int depth) {
        if(!(v instanceof ViewGroup) || depth>5) return false;
        ViewGroup group=(ViewGroup)v;
        int n=group.getChildCount();
        int size=Glass.dp(v.getContext(),42);
        for(int i=0;i<n;i++) {
            View tab=group.getChildAt(i);
            // The CURRENT tab is selected but specifically *not clickable* in Maps 26.44.
            if(tab.getVisibility()==View.VISIBLE && tab.getWidth()>=size && tab.getHeight()>=size
                    && (tab.isClickable() || tab.isSelected() || tab.isActivated() || tab instanceof Checkable
                    || name(tab).endsWith("_tab_strip_button"))) tabs.add(tab);
        }
        if(tabs.size()>=2 && tabs.size()<=(directions?10:6)) {
            owner=group;
            return true;
        }
        tabs.clear();
        for(int i=0;i<n;i++) if(slots(group.getChildAt(i),depth+1)) return true;
        return false;
    }

    private static String name(View v) {
        if(v.getId()<=0) return "";
        try { return v.getResources().getResourceEntryName(v.getId()); }
        catch(RuntimeException ignored) { return ""; }
    }

    private void style(View v,int depth) {
        if(depth>8) return;
        String id=name(v);
        if("navigation_bar_item_active_indicator_view".equals(id)) {
            // The host drives its alpha and scale. Remove only the coloured fill to avoid a double pill.
            if(v.getBackground()!=null) v.setBackground(null);
            return;
        }
        if(v instanceof ImageView && (id.isEmpty() || id.endsWith("_item_icon_view"))) {
            ImageView image=(ImageView)v;
            // Route icons can carry a traffic colour or a branded transport mark.
            if(!directions && image.getImageTintList()!=ink) image.setImageTintList(ink);
            icons.add(image);
        } else if(v instanceof TextView) {
            if(directions) return;
            TextView label=(TextView)v;
            if(!decorated.containsKey(v) && label.getTextSize()<=Glass.dp(v.getContext(),18)) {
                label.setTypeface(Look.textMedium(v.getContext()));
                label.setLetterSpacing(0.018f);
                if(v.getResources().getConfiguration().fontScale<=1.15f) label.setTextSize(10);
                decorated.put(v,true);
            }
            if(label.getTextColors()!=ink) label.setTextColor(ink);
        } else if(v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++) style(group.getChildAt(i),depth+1);
        }
    }

    @Override public boolean onPreDraw() {
        if(root.getBackground()!=this) {
            onViewDetachedFromWindow(root);
            root.removeOnAttachStateChangeListener(this);
            return true;
        }
        if(!root.isShown()) return true;
        // New search results can replace all mode views without changing the count.
        if(owner!=null) {
            boolean changed=owner.getChildCount()!=tabCount || !owner.isAttachedToWindow();
            for(int i=0;i<tabs.size() && !changed;i++) changed=tabs.get(i).getParent()!=owner;
            if(changed) rebuild();
        }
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
        boolean animate=selected!=null && ValueAnimator.areAnimatorsEnabled();
        for(int i=0;i<icons.size();i++) {
            ImageView icon=icons.get(i);
            float scale=icon.isSelected()?(directions?1.14f:1.08f):1f;
            if(animate) icon.animate().scaleX(scale).scaleY(scale).setDuration(320)
                    .setInterpolator(CardDynamics::glassSpring).start();
            else { icon.setScaleX(scale); icon.setScaleY(scale); }
        }
        if(!animate) {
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
        // Full-screen Saved and Contribute end just above the footer. Continue their
        // canvas into the gutter, while Explore stays transparent over the map.
        String id = name(tab);
        solidPage = "saved_tab_strip_button".equals(id) || "contribute_tab_strip_button".equals(id);
        selected=tab;
    }

    @Override public void draw(Canvas canvas) {
        int w=getBounds().width(), h=getBounds().height();
        // On the 64dp compact Material strip its children already fill the height.
        // Leave the full 6dp lift for roomier strips and keep the labels inside the glass.
        int offset=Math.max(0,Math.min(lift,(h-bottom-Glass.dp(root.getContext(),directions?42:62))/2));
        int y1=offset, y2=h-bottom-offset;
        if(w<=2*gutter || y2<=y1) return;
        if (solidPage && selected!=null) canvas.drawRect(0,0,w,h,page);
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
