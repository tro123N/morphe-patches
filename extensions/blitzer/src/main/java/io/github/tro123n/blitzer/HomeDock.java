package io.github.tro123n.blitzer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Checkable;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Home only. Mount the settings dock next to Maps' bottom_nav, never as its
 * background. Maps replaces that background and binds its menu asynchronously.
 * Keep the original three actions as the authority for selection and clicks.
 */
final class HomeDock extends FrameLayout implements ViewTreeObserver.OnPreDrawListener {
    private final FrameLayout host;
    private ViewGroup nav;
    private ViewGroup menu;
    private final Look.Palette palette;
    private final LinearLayout bar;
    private final Cell[] cells;
    private final Rect empty = new Rect(), clip = new Rect();
    private Rect originalClip;
    private int originalAccess, originalFocus;
    private final HomeTabs.Handoff handoff = new HomeTabs.Handoff();
    private boolean masked, retiring;
    private int selected = -1;

    private static String key(View v) {
        if (v.getId() <= 0) return "";
        try { return v.getResources().getResourceEntryName(v.getId()); }
        catch (android.content.res.Resources.NotFoundException unknown) { return ""; }
    }

    private static ViewGroup navigation(FrameLayout host) {
        for (int i=0;i<host.getChildCount();i++) {
            View v=host.getChildAt(i);
            if (v instanceof ViewGroup && "bottom_nav".equals(key(v))) return (ViewGroup)v;
        }
        return null;
    }

    /** The binder may hand out either bottom_nav or its FrameLayout parent. */
    static boolean bind(View root, Look.Palette p) {
        boolean direct=root instanceof ViewGroup && "bottom_nav".equals(key(root));
        if (direct && !(root.getParent() instanceof FrameLayout)) return false;
        if (!direct && !(root instanceof FrameLayout)) return false;
        FrameLayout host=direct ? (FrameLayout)root.getParent() : (FrameLayout)root;
        ViewGroup nav=direct ? (ViewGroup)root : navigation(host);
        HomeDock old=null;
        for (int i=host.getChildCount()-1;i>=0;i--) {
            View v=host.getChildAt(i);
            if (v instanceof HomeDock) { old=(HomeDock)v; break; }
        }
        // During page changes the wrapper can contain only our dock for one layout pass.
        // Never install the legacy background over it or discard the live pill animation.
        if (nav==null) return old!=null;
        if (old!=null && !old.retiring && old.palette==p) {
            old.adopt(nav);
            return true; // onPreDraw reconnects once Maps has finished populating the menu
        }
        for (int i=0;i<nav.getChildCount();i++) {
            View child=nav.getChildAt(i);
            if (!(child instanceof ViewGroup)) continue;
            ViewGroup group=(ViewGroup)child;
            if (group.getChildCount()!=3) continue;
            Cell[] cells=Cell.read(group);
            if (cells==null) continue;
            if (old!=null) {
                old.release();
                host.removeView(old);
            }
            HomeDock layer=new HomeDock(host,nav,group,cells,p);
            host.addView(layer,new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT));
            return true;
        }
        // The binder can run before Maps has populated a new menu. Retry on that
        // menu's own next layout, without waiting for the app-wide styling pass.
        MapsAppearance.waitForTabs(nav);
        return true;
    }

    private HomeDock(FrameLayout host,ViewGroup nav,ViewGroup menu,Cell[] cells,Look.Palette palette) {
        super(host.getContext());
        this.host=host;
        this.nav=nav;
        this.menu=menu;
        this.palette=palette;
        this.cells=cells;
        setVisibility(INVISIBLE);
        setClipChildren(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setFocusable(false);
        setClickable(true); // the narrow rim cannot fall through to a hidden native button
        bar=Glass.bar(getContext(),palette);
        bar.setLayoutDirection(menu.getLayoutDirection());
        bar.setClickable(true);
        bar.setFocusable(false);
        bar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        selected=selection();
        for (int i=0;i<cells.length;i++) {
            Cell cell=cells[i];
            Glass.tab(bar,palette,Icons.PIN,cell.label(),i==selected,()->activate(cell));
            cell.button=(LinearLayout)bar.getChildAt(i);
            // Keep the exact 28 dp glyph slot, typography and 54 dp button of
            // Glass.tab. Replace only the drawing inside that slot.
            ViewGroup.LayoutParams lp=cell.button.getChildAt(0).getLayoutParams();
            cell.button.removeViewAt(0);
            cell.symbol=new Symbol(getContext(),cell, palette.onSurface);
            cell.button.addView(cell.symbol,0,lp);
        }
        MapsTabs.settings(bar,palette);
        int margin=HomeTabs.side(host.getWidth(),getResources().getDisplayMetrics().density);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        lp.leftMargin=lp.rightMargin=margin;
        addView(bar,lp);
    }

    private void adopt(ViewGroup next) {
        if (nav==next) return;
        release();   // the old native row owns its own clip and accessibility settings
        nav=next;
    }

    private boolean bound() {
        if (retiring || nav.getParent()!=host || menu.getParent()!=nav || menu.getChildCount()!=cells.length)
            return false;
        for (int i=0;i<cells.length;i++) {
            Cell c=cells[i];
            if (menu.getChildAt(i)!=c.nativeButton || !c.nativeButton.isAttachedToWindow()
                    || !c.icon.isAttachedToWindow() || !c.text.isAttachedToWindow()) return false;
        }
        return true;
    }

    /** Reuse the visible, measured row even when Maps replaces its entire
     * Material menu. A change of action order needs a fresh binding. */
    private boolean reconnect() {
        if (retiring || nav.getParent()!=host) return false;
        for (int i=0;i<nav.getChildCount();i++) {
            View v=nav.getChildAt(i);
            if (!(v instanceof ViewGroup)) continue;
            ViewGroup group=(ViewGroup)v;
            if (group.getChildCount()!=cells.length) continue;
            Cell[] fresh=Cell.read(group);
            if (fresh==null) continue;
            for (int j=0;j<cells.length;j++)
                if (fresh[j].nativeButton.getId()!=cells[j].nativeButton.getId()) return false;
            menu=group;
            for (int j=0;j<cells.length;j++) {
                cells[j].nativeButton=fresh[j].nativeButton;
                cells[j].icon=fresh[j].icon;
                cells[j].text=fresh[j].text;
            }
            return bound();
        }
        return false;
    }

    private int selection() {
        int checked=0,inert=0;
        for (int i=0;i<cells.length;i++) {
            View v=cells[i].nativeButton;
            if (v.isSelected() || v.isActivated() || v instanceof Checkable && ((Checkable)v).isChecked())
                checked|=1<<i;
            if (v.isEnabled() && !v.isClickable()) inert|=1<<i;
        }
        return HomeTabs.selected(checked,inert,selected);
    }

    private boolean ready() {
        if (!bound() && !reconnect()) return false;
        if (!menu.isShown()) return false;
        for (Cell c:cells) if (!c.nativeButton.isShown() || c.icon.getDrawable()==null) return false;
        return true;
    }

    private void activate(Cell cell) {
        // The last measured row may still be on screen while the actions are detached.
        // Resolve the target *after* reconnecting and never replay a stale tap.
        if (!masked || !ready()) return;
        View v=cell.nativeButton;
        if (!v.isEnabled() || !v.isClickable()) return;
        v.performClick();
        // Page controllers can replace every child in performClick().
        if (isAttachedToWindow() && ready()) sync();
    }

    private void sync() {
        selected=selection();
        for (int i=0;i<cells.length;i++) {
            Cell cell=cells[i];
            boolean active=selected==i;
            if (cell.button.isSelected()!=active) {
                cell.button.setSelected(active);
                cell.symbol.invalidate();
            }
            boolean enabled=cell.nativeButton.isEnabled();
            if (cell.button.isEnabled()!=enabled) cell.button.setEnabled(enabled);
            cell.symbol.refresh();
            CharSequence label=cell.text.getText();
            TextView shown=(TextView)cell.button.getChildAt(1);
            if (!TextUtils.isEmpty(label) && !TextUtils.equals(label,shown.getText())) {
                shown.setText(label);
                cell.button.setContentDescription(label);
            }
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnPreDrawListener(this);
    }

    @Override protected void onDetachedFromWindow() {
        if (getViewTreeObserver().isAlive()) getViewTreeObserver().removeOnPreDrawListener(this);
        handoff.reset();
        release();
        super.onDetachedFromWindow();
    }

    private void release() {
        if (!masked) return;
        masked=false;
        nav.setClipBounds(originalClip);
        nav.setImportantForAccessibility(originalAccess);
        nav.setDescendantFocusability(originalFocus);
    }

    private boolean keepDock(boolean live) {
        boolean waiting=handoff.waiting();
        boolean keep=handoff.keep(live,SystemClock.uptimeMillis());
        // A stopped page animation must not leave the native controls clipped indefinitely.
        if (!waiting && handoff.waiting()) host.postInvalidateDelayed(HomeTabs.Handoff.GRACE_MS);
        return keep;
    }

    private void retire() {
        if (retiring) return;
        retiring=true;
        release();
        setVisibility(INVISIBLE);
        host.post(()->{
            if (getParent()!=host) return;
            host.removeView(this);
            if (host.isAttachedToWindow()) bind(host,palette);
        });
    }

    /** A binder can add us during layout. Size just our own layer before the first draw,
     * including the first frame back from GONE, without cancelling a frame for the whole map. */
    private boolean fits() {
        int left=host.getPaddingLeft(),top=host.getPaddingTop();
        int w=host.getWidth()-left-host.getPaddingRight(), h=host.getHeight()-top-host.getPaddingBottom();
        if (w<Glass.dp(getContext(),250) || h<=0 || h>Glass.dp(getContext(),145)) return false;
        if (getVisibility()==GONE || getWidth()!=w || getHeight()!=h || bar.getHeight()==0) {
            if (getVisibility()==GONE) setVisibility(INVISIBLE);
            measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
            layout(left,top,left+w,top+h);
        }
        return bar.getHeight()>0 && h>=bar.getHeight();
    }

    @Override public boolean onPreDraw() {
        if (retiring || !isAttachedToWindow()) return true;
        try {
            if (nav.getParent()!=host) {
                ViewGroup next=navigation(host);
                if (next==null) {
                    release();
                    setVisibility(GONE);
                    if (!keepDock(false)) retire();
                    return true;
                }
                adopt(next);
            }
            if (nav.getVisibility()==GONE) {
                release();
                setVisibility(GONE);
                return true;
            }
            if (!nav.isShown() || nav.getAlpha()<=0) {
                // A page transition can animate the native row back in between two layout passes.
                // Keep its clip until we can present the matching frame again.
                setVisibility(INVISIBLE);
                return true;
            }
            if (!fits()) {
                release();
                setVisibility(INVISIBLE);
                return true;
            }
            // Maps can detach all three actions inside performClick(), or clear them for several frames.
            // Keep the last complete dock and native clip together. Only a genuinely unsupported menu
            // should surrender the footer to Maps.
            boolean live=ready();
            if (!keepDock(live)) {
                if (!bound()) retire();
                else {
                    release();
                    setVisibility(INVISIBLE);
                }
                return true;
            }
            if (live) sync();
            if (!masked) {
                originalAccess=nav.getImportantForAccessibility();
                originalFocus=nav.getDescendantFocusability();
                originalClip=nav.getClipBounds();
                masked=true;
                nav.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                nav.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            }
            if (getVisibility()!=VISIBLE) setVisibility(VISIBLE);
            // Some pages reset clipping or elevate the native footer. Keep it
            // measured and actionable behind this row, including after a rebind.
            if (!nav.getClipBounds(clip) || !clip.isEmpty()) nav.setClipBounds(empty);
            if (getZ()!=nav.getZ()+1f) setZ(nav.getZ()+1f);
            if (getAlpha()!=nav.getAlpha()) setAlpha(nav.getAlpha());
            if (getTranslationY()!=nav.getTranslationY()) setTranslationY(nav.getTranslationY());
            if (bar.getLayoutDirection()!=menu.getLayoutDirection()) bar.setLayoutDirection(menu.getLayoutDirection());
            int inset=nav.getPaddingBottom();
            int y=HomeTabs.top(getHeight(),bar.getHeight(),inset);
            if (bar.getTranslationY()!=y) bar.setTranslationY(y);
            int side=HomeTabs.side(getWidth(),getResources().getDisplayMetrics().density);
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)bar.getLayoutParams();
            if (lp.leftMargin!=side) {
                lp.leftMargin=lp.rightMargin=side;
                bar.setLayoutParams(lp);
            }
        } catch (RuntimeException invalidHost) {
            release();
            setVisibility(INVISIBLE);
        }
        return true;
    }

    private static final class Cell {
        View nativeButton;
        ImageView icon;
        TextView text;
        LinearLayout button;
        Symbol symbol;

        Cell(View v) { nativeButton=v; }

        String label() {
            CharSequence s=text.getText();
            if (TextUtils.isEmpty(s)) s=nativeButton.getContentDescription();
            return s==null ? "" : s.toString();
        }

        static Cell[] read(ViewGroup menu) {
            Cell[] cells=new Cell[3];
            for (int i=0;i<cells.length;i++) {
                View v=menu.getChildAt(i);
                if (!HomeTabs.button(key(v))) return null;
                for (int j=0;j<i;j++) if (cells[j].nativeButton.getId()==v.getId()) return null;
                Cell c=cells[i]=new Cell(v);
                c.inspect(v,0);
                if (c.icon==null || c.text==null || c.label().isEmpty()) return null;
            }
            return cells;
        }

        void inspect(View v,int depth) {
            if (depth>7) return;
            if (v instanceof ImageView && "navigation_bar_item_icon_view".equals(key(v))) icon=(ImageView)v;
            if (v instanceof TextView && key(v).endsWith("_label_view")
                    && (text==null || text.getVisibility()!=VISIBLE || TextUtils.isEmpty(text.getText())))
                text=(TextView)v;
            if (v instanceof ViewGroup) {
                ViewGroup group=(ViewGroup)v;
                for (int i=0;i<group.getChildCount();i++) inspect(group.getChildAt(i),depth+1);
            }
        }
    }

    /** Clone the host vector, including its selected state, without importing
     * Material's icon margins, animated indicator or extra top padding. */
    private static final class Symbol extends View {
        private final Cell cell;
        private final int color;
        private Drawable original,copy;
        private static final int[] ACTIVE={android.R.attr.state_checked,android.R.attr.state_selected,android.R.attr.state_enabled};
        private static final int[] IDLE={android.R.attr.state_enabled};

        Symbol(Context c,Cell cell,int color) {
            super(c);
            this.cell=cell;
            this.color=color;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void refresh() {
            Drawable drawable=cell.icon.getDrawable();
            if (original==drawable) return;
            original=drawable;
            Drawable.ConstantState state=drawable==null ? null : drawable.getConstantState();
            copy=state==null ? null : state.newDrawable(getResources(),getContext().getTheme()).mutate();
            if (copy!=null) copy.setTint(color);
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            boolean active=cell.button.isSelected();
            int size=Math.min(Math.min(getWidth(),getHeight()),Glass.dp(getContext(),active?28:26));
            int left=(getWidth()-size)/2,top=(getHeight()-size)/2;
            if (copy!=null) {
                copy.setState(active?ACTIVE:IDLE);
                copy.jumpToCurrentState();
                copy.setBounds(left,top,left+size,top+size);
                copy.draw(canvas);
            } else if (original!=null && cell.icon.getWidth()>0 && cell.icon.getHeight()>0) {
                int save=canvas.save();
                canvas.translate(left,top);
                canvas.scale((float)size/cell.icon.getWidth(),(float)size/cell.icon.getHeight());
                cell.icon.draw(canvas);
                canvas.restoreToCount(save);
            }
        }
    }
}
