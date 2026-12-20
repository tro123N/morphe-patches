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
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.HapticFeedbackConstants;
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
    private final TabSpring spring=new TabSpring();
    private final MapGlass backdrop;
    private final boolean dock;
    private final GlassPill motion=new GlassPill();
    private final TabLens lens;
    private final float density;
    private boolean liquid, fast, refracting;
    private int opacity=255;
    private float step;
    private View selected, downTab, nearest;
    private float downX,downY,origin;
    private boolean dragging, vertical;
    private final View.OnTouchListener gesture=this::touch;
    private final Runnable reconcile=()->{ if(downTab==null && selected!=null) aim(mid(selected)); };

    private float centre, target, half, lag;
    private boolean listening, rebuilding;
    private ColorStateList ink;
    private final WeakHashMap<View,Boolean> decorated = new WeakHashMap<>();
    private final ArrayList<ImageView> icons = new ArrayList<>();
    private int tabCount;
    private ViewGroup owner;

    private MapsTabs(View root, Look.Palette p, int gutter, int lift, int bottom, boolean directions, boolean dock) {
        this.dock=dock;
        this.root=root; this.gutter=gutter; this.lift=lift; this.bottom=bottom;
        this.directions=directions;
        backdrop=new MapGlass(root);
        lens=new TabLens(root);
        density=root.getResources().getDisplayMetrics().density;
        liquid=backdrop.enabled();
        fast=liquid && backdrop.fast();
        inset=Glass.dp(root.getContext(),4);
        theme(p);
    }

    void theme(Look.Palette p) {
        if(glass!=null && p.dark==night) return;
        night=p.dark;
        page.setColor(night ? 0xFF000000 : 0xFFFFFFFF);
        int active=liquid?(night?0xffffffff:0xff000000):p.onSurface;
        ink=new ColorStateList(new int[][]{{android.R.attr.state_selected},{android.R.attr.state_activated},
                {android.R.attr.state_checked},{}},new int[]{active,active,active,liquid?active:p.onSurfaceVariant});
        glass=Glass.surface(root.getContext(),p,0,246,64);
        fill.setColor(liquid && !directions && !dock?0xffffffff:p.onSurface);
        if(listening) rebuild();
        invalidateSelf();
    }

    static void install(View strip, Look.Palette p, int x, int y, int bottom) {
        install(strip,new MapsTabs(strip,p,x,y,bottom,false,false));
    }

    /** The settings use the same finger tracking and lift, with a solid
     * background and no map sampling while the user edits preferences. */
    static void settings(View dock,Look.Palette p) {
        install(dock,new MapsTabs(dock,p,0,0,0,false,true));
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
        if(background!=null && !DirectionsCard.plain(background)) return;
        int n=row.getChildCount(), slots=0;
        int min=Glass.dp(strip.getContext(),42);
        if(n<2 || n>10 || row.getHeight()<min || row.getHeight()>Glass.dp(strip.getContext(),100)) return;
        for(int i=0;i<n;i++) {
            View tab=row.getChildAt(i);
            if(tab.getVisibility()!=View.VISIBLE || tab.getWidth()==0) continue;
            if(tab.getWidth()<min || tab.getHeight()<min ||
                    !(tab.isSelected() || tab.isClickable() || tab.isActivated() || tab instanceof Checkable)) return;
            slots++;
        }
        if(slots<2) return;
        int padding=Glass.dp(row.getContext(),4);
        install(row,new MapsTabs(row,p,0,padding,0,true,false));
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
        spring.stop();
        clearGestures();
        backdrop.clear();
        listening=false; tabs.clear(); icons.clear(); owner=null; selected=null;
    }

    @Override public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob) {
        rebuild();
    }

    private void rebuild() {
        if(rebuilding) return;
        rebuilding=true;
        try {
            clearGestures();
            tabs.clear();
            icons.clear();
            owner=null;
            if(!slots(root,0)) { selected=null; spring.stop(); return; }
            if(selected!=null && !tabs.contains(selected)) {
                // Maps sometimes rebuilds the strip during a click. Keep the last
                // physical position so the new selected tab can finish its travel.
                if(!spring.running) selected=null;
            }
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
            for(View tab:tabs) {
                style(tab,0);
                if(!directions) tab.setOnTouchListener(gesture);
            }
            if(selected!=null && tabs.contains(selected)) {
                geometry(selected);
                if(!spring.running) snap(mid(selected));
                else aim(mid(selected));
                decorateSelection(selected,false);
            }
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
                label.setLetterSpacing(0.05f);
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
        if(!root.isShown()) {
            backdrop.clear();
            if(spring.running) snap(target);
            return true;
        }
        if(backdrop.enabled()!=liquid || liquid && backdrop.fast()!=fast) {
            liquid=backdrop.enabled();fast=liquid && backdrop.fast();
            backdrop.clear();
            snap(target);
            glass=null;
            theme(Look.of(night));
        }
        if(owner==null && root.getWidth()>0) rebuild();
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
            if(!directions && !dock) backdrop.update(solidPage,night,gutter,bottom);
            return true;
        }
        backdrop.clear();
        if(selected!=null) {
            selected=null;
            spring.stop();
            invalidateSelf();
        }
        return true;
    }

    private float mid(View tab) {
        root.getLocationInWindow(host);
        tab.getLocationInWindow(loc);
        float x=loc[0]-host[0]+tab.getWidth()/2f;
        if(directions) return x;
        float edge=gutter+inset+half;
        return Math.max(edge,Math.min(root.getWidth()-edge,x));
    }

    private void geometry(View tab) {
        step=Math.max(1,tab.getWidth());
        if(directions) half=Math.max(0,step/2-inset);
        else {
            // GlassNavBar uses an equal share of the row inside the 4 dp rim.
            // FloatingBottomBar inserts 6 dp gaps. Native click bounds stay intact.
            float gap=liquid?0:6*density;
            float row=Math.min(root.getWidth()-2*(gutter+inset),owner.getWidth()-2f*inset);
            step=Math.max(1,(row+gap)/Math.max(1,tabs.size()));
            half=Math.max(0,(step-gap)/2);
        }
    }

    private void clearGestures() {
        root.removeCallbacks(reconcile);
        if(!directions) for(View v:tabs) v.setOnTouchListener(null);
        downTab=nearest=null;
        dragging=false;
    }

    // Follow screen coordinates, so a change of tab layout cannot alter the gesture delta.
    private boolean touch(View tab,MotionEvent event) {
        if(selected==null || root.getBackground()!=this) return false;
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN) {
            root.removeCallbacks(reconcile);
            downTab=tab;
            nearest=selected;
            downX=event.getRawX();downY=event.getRawY();
            origin=mid(selected);
            dragging=vertical=false;
            return !tab.isClickable();
        }
        if(tab!=downTab) return false;
        float dx=event.getRawX()-downX, dy=event.getRawY()-downY;
        boolean cancel=action==MotionEvent.ACTION_CANCEL || event.getPointerCount()!=1;
        // Motion samples may be batched. The last MOVE can be on a different
        // tab from UP or missing altogether during a quick swipe.
        if(!cancel && (action==MotionEvent.ACTION_MOVE || action==MotionEvent.ACTION_UP) && !vertical) {
            if(!dragging) {
                int slop=ViewConfiguration.get(root.getContext()).getScaledTouchSlop();
                if(Math.abs(dy)>slop && Math.abs(dy)>Math.abs(dx)) vertical=true;
                else if(Math.abs(dx)>slop) {
                    dragging=true;
                    tab.getParent().requestDisallowInterceptTouchEvent(true);
                    MotionEvent stop=MotionEvent.obtain(event);
                    stop.setAction(MotionEvent.ACTION_CANCEL);
                    tab.onTouchEvent(stop);
                    stop.recycle();
                }
            }
            if(dragging) {
                float pos=origin+dx, lo=Float.MAX_VALUE, hi=-Float.MAX_VALUE, best=Float.MAX_VALUE;
                View next=selected;
                for(View v:tabs) {
                    float x=mid(v);
                    lo=Math.min(lo,x);hi=Math.max(hi,x);
                    if(Math.abs(x-pos)<best) { best=Math.abs(x-pos);next=v; }
                }
                if(next!=nearest) tab.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                nearest=next;
                if(action==MotionEvent.ACTION_MOVE) aim(Math.max(lo,Math.min(hi,pos)));
            }
        }
        if(cancel || action==MotionEvent.ACTION_UP) {
            if(!cancel && !vertical && !dragging && tab!=selected && tab.isClickable() && tab.isPressed())
                tab.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            boolean took=dragging;
            View dest=cancel||vertical?selected:took?nearest:tab;
            downTab=null;
            dragging=false;
            aim(mid(dest));
            root.postDelayed(reconcile,230);
            if(took && dest!=selected && dest.isEnabled() && dest.isClickable()) dest.performClick();
            return took;
        }
        return dragging;
    }

    // Exact damped oscillator for a piecewise constant target. Retarget without
    // discarding velocity, even on a 120 Hz screen or a mid-flight reversal.
    private final class TabSpring implements android.view.Choreographer.FrameCallback {
        boolean running;
        long last;
        float velocity;
        void stop() {
            lens.clear();
            refracting=false;
            if(running) android.view.Choreographer.getInstance().removeFrameCallback(this);
            running=false; last=0; velocity=0; lag=0;
        }
        void start() {
            if(running) return;
            running=true;
            last=System.nanoTime();
            android.view.Choreographer.getInstance().postFrameCallback(this);
        }
        @Override public void doFrame(long now) {
            if(!running) return;
            double t=Math.max(0,(now-last)*1e-9);
            last=now;
            if(!root.isShown() || !root.isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) {
                snap(target);
                return;
            }
            if(liquid) {
                boolean more=motion.advance(t,step,density);
                centre=motion.position();
                if(more) {
                    place(root.getWidth(),root.getHeight());
                    refracting=lens.update(pill,motion,fast);
                    android.view.Choreographer.getInstance().postFrameCallback(this);
                } else stop();
                invalidateSelf();
                return;
            }
            double damp=.72*Math.sqrt(320), w=Math.sqrt(320-damp*damp);
            double c=Math.cos(w*t), sn=Math.sin(w*t)/w, e=Math.exp(-damp*t);
            float x=centre-target;
            centre=target+(float)(e*(x*c+(velocity+damp*x)*sn));
            velocity=(float)(e*(velocity*c-(320*x+damp*velocity)*sn));
            lag=Math.min(1,Math.abs(centre-target)/Math.max(1,step));
            if(!ValueAnimator.areAnimatorsEnabled() || Math.abs(centre-target)<.4f && Math.abs(velocity)<8) {
                centre=target;
                stop();
            } else android.view.Choreographer.getInstance().postFrameCallback(this);
            invalidateSelf();
        }
    }

    private void snap(float x) {
        spring.stop();
        centre=target=x;
        motion.reset(x);
        invalidateSelf();
    }

    private void aim(float x) {
        target=x;
        if(!ValueAnimator.areAnimatorsEnabled() || selected==null) {
            snap(x);
        } else if(centre!=target || spring.running || dragging) {
            if(liquid) {
                if(dragging) motion.dragTo(x);
                else motion.animateTo(x);
            }
            spring.start();
        }
    }

    private void decorateSelection(View tab,boolean animate) {
        if(!directions) for(View item:tabs) {
            float alpha=liquid && item!=tab?.65f:1f;
            if(animate) item.animate().alpha(alpha).setDuration(200).start();
            else item.setAlpha(alpha);
        }
        for(ImageView icon:icons) {
            View parent=icon;
            while(parent!=tab && parent.getParent() instanceof View && parent!=owner)
                parent=(View)parent.getParent();
            float size=directions?1:Glass.dp(root.getContext(),28)/(float)Math.max(1,icon.getWidth());
            size=Math.max(.85f,Math.min(1.25f,size));
            float scale=size*(parent==tab?(directions?1.14f:1.08f):1f);
            if(animate) icon.animate().scaleX(scale).scaleY(scale).setDuration(360)
                    .setInterpolator(CardDynamics::glassSpring).start();
            else { icon.setScaleX(scale); icon.setScaleY(scale); }
        }
    }

    private void move(View tab) {
        geometry(tab);
        decorateSelection(tab,selected!=null && ValueAnimator.areAnimatorsEnabled());
        if(!dragging) aim(mid(tab));
        // Full-screen Saved and Contribute end just above the footer. Continue their
        // canvas into the gutter, while Explore stays transparent over the map.
        String id = name(tab);
        solidPage = "saved_tab_strip_button".equals(id) || "contribute_tab_strip_button".equals(id);
        selected=tab;
    }

    private int offset(int h) {
        return Math.max(0,Math.min(lift,(h-bottom-Glass.dp(root.getContext(),directions?42:62))/2));
    }

    private void place(int w,int h) {
        int pad=offset(h)+inset;
        float height=Math.max(1,h-bottom-2*pad);
        float width=2*half;
        if(liquid) {
            float rise=2*inset+9*density;
            width*= (1+rise*motion.liftX()/height)*(1+motion.deviation());
            height=(height+rise*motion.liftY())*(1-motion.deviation());
        } else {
            width*=1+.16f*lag;
            height*=1-.08f*lag;
        }
        float cx=Math.max(width/2,Math.min(w-width/2,centre));
        float cy=(h-bottom)/2f;
        pill.set(cx-width/2,cy-height/2,cx+width/2,cy+height/2);
    }

    @Override public void draw(Canvas canvas) {
        int w=getBounds().width(), h=getBounds().height();
        int y1=offset(h), y2=h-bottom-y1;
        if(w<=2*gutter || y2<=y1) return;
        if(solidPage && selected!=null) canvas.drawRect(0,0,w,h,page);
        glass.setBounds(gutter,y1,w-gutter,y2);
        boolean live=!dock && !directions && !solidPage && backdrop.draw(canvas,gutter,y1,w-gutter,y2);
        glass.setAlpha(live?Math.round(backdrop.tint()*opacity/255f):opacity);
        glass.draw(canvas);
        if(selected==null || half<=0 || y2-y1<=2*inset) return;
        place(w,h);
        float amount=liquid && !night && !directions && !dock?.5f:.14f;
        if(refracting) amount*=1-motion.material();
        fill.setAlpha(Math.round(amount*opacity));
        float radius=pill.height()/2f;
        if(pill.width()>0) canvas.drawRoundRect(pill,radius,radius,fill);
    }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public void setAlpha(int alpha) { opacity=alpha; invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { glass.setColorFilter(filter); fill.setColorFilter(filter); invalidateSelf(); }
}
