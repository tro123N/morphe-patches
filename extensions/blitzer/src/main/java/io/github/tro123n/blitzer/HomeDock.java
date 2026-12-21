package io.github.tro123n.blitzer;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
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
    private final ViewGroup nav;
    private ViewGroup menu;
    private final Look.Palette palette;
    private final LinearLayout bar;
    private final Cell[] cells;
    private final Rect empty = new Rect(), clip = new Rect();
    private final Rect originalClip;
    private final int originalAccess, originalFocus;
    private boolean masked, retiring;
    private int selected = -1;

    private static String key(View v) {
        if (v.getId() <= 0) return "";
        try { return v.getResources().getResourceEntryName(v.getId()); }
        catch (android.content.res.Resources.NotFoundException unknown) { return ""; }
    }

    /** The binder may hand out either bottom_nav or its FrameLayout parent. */
    static boolean bind(View root, Look.Palette p) {
        View nav = "bottom_nav".equals(key(root)) ? root : null;
        if (nav==null && root instanceof FrameLayout) {
            FrameLayout frame=(FrameLayout)root;
            for (int i=0;i<frame.getChildCount();i++) {
                View v=frame.getChildAt(i);
                if ("bottom_nav".equals(key(v))) { nav=v; break; }
            }
        }
        if (!(nav instanceof ViewGroup) || !(nav.getParent() instanceof FrameLayout)) return false;
        FrameLayout host=(FrameLayout)nav.getParent();
        for (int i=host.getChildCount()-1;i>=0;i--) {
            View v=host.getChildAt(i);
            if (!(v instanceof HomeDock)) continue;
            HomeDock old=(HomeDock)v;
            if (old.nav==nav && old.palette==p && (old.bound() || old.reconnect())) return true;
            old.release();
            host.removeView(old);
        }
        ViewGroup source=(ViewGroup)nav;
        for (int i=0;i<source.getChildCount();i++) {
            View child=source.getChildAt(i);
            if (!(child instanceof ViewGroup)) continue;
            ViewGroup group=(ViewGroup)child;
            if (group.getChildCount()!=3) continue;
            Cell[] cells=Cell.read(group);
            if (cells==null) continue;
            HomeDock layer=new HomeDock(host,source,group,cells,p);
            host.addView(layer,new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT));
            return true;
        }
        // Defer while Maps is constructing the menu. A subsequent layout pass
        // finds it by resource ID. Never style a partial or unfamiliar menu.
        return true;
    }

    private HomeDock(FrameLayout host,ViewGroup nav,ViewGroup menu,Cell[] cells,Look.Palette palette) {
        super(host.getContext());
        this.host=host;
        this.nav=nav;
        this.menu=menu;
        this.palette=palette;
        this.cells=cells;
        originalAccess=nav.getImportantForAccessibility();
        originalFocus=nav.getDescendantFocusability();
        originalClip=nav.getClipBounds();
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
            for (int j=0;j<cells.length;j++)
                if (group.getChildAt(j).getId()!=cells[j].nativeButton.getId()) return false;
            Cell[] fresh=Cell.read(group);
            if (fresh==null) return false;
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

    private void activate(Cell cell) {
        View v=cell.nativeButton;
        if (!masked || !bound() || !v.isShown() || !v.isEnabled() || !v.isClickable()) return;
        v.performClick();
        // Page controllers can replace every child in performClick().
        if (isAttachedToWindow() && bound()) sync();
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

    private void retryBinding() {
        if (retiring) return;
        retiring=true;
        release();
        setVisibility(INVISIBLE);
        host.post(()->{
            if (getParent()!=host) return;
            host.removeView(this);
            // The original nav may already be gone. Never put the legacy
            // drawable on an empty wrapper while waiting for its replacement.
            if (host.isAttachedToWindow()) bind(host,palette);
        });
    }

    @Override public boolean onPreDraw() {
        try {
            if (!bound() && !reconnect()) { retryBinding(); return true; }
            // A MATCH_PARENT child still contributes to a wrapping footer
            // while invisible. Collapse together with the original navigation.
            if (nav.getVisibility()==GONE) {
                release();
                setVisibility(GONE);
                return true;
            }
            if (getVisibility()==GONE) {
                setVisibility(INVISIBLE);
                return true; // measure again before covering the native row
            }
            if (!nav.isShown() || nav.getAlpha()<=0 || !menu.isShown()
                    || getWidth()<Glass.dp(getContext(),250) || getHeight()>Glass.dp(getContext(),145)
                    || bar.getHeight()==0 || getHeight()<bar.getHeight()) {
                release();
                setVisibility(INVISIBLE);
                return true;
            }
            for (Cell cell:cells) if (!cell.nativeButton.isShown()) {
                release();
                setVisibility(INVISIBLE);
                return true;
            }
            sync();
            if (selected<0) return true;
            if (!masked) {
                // Clip only the native pixels. Keep Maps' measurements, menu state,
                // icon resources, click listeners and hide/show behaviour intact.
                masked=true;
                nav.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                nav.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
                setVisibility(VISIBLE);
            }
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
