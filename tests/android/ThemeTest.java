package io.github.tro123n.blitzer;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import static org.junit.Assert.*;

/** Maps can keep an already styled view when the user changes its own theme setting. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,qualifiers="de-rDE-w412dp-h892dp-xxhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class ThemeTest {
    @Test public void searchTracksThemePreservesControlsAndForeignBackground() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        SharedPreferences prefs=a.getSharedPreferences("settings_preference",0);
        LinearLayout search=new LinearLayout(a);
        search.setPadding(19,3,14,1);
        TextView voice=new TextView(a);
        int[] clicks={0};
        voice.setOnClickListener(v->clicks[0]++);
        search.addView(voice);
        search.layout(0,0,1080,152);
        String key="mod_search_omnibox_layout";
        for (boolean night:new boolean[]{false,true,false}) {
            prefs.edit().putString("dark_mode",night?"ON":"OFF").commit();
            MapsAppearance.decorate(search,key);
            GradientDrawable glass=(GradientDrawable)search.getBackground();
            assertNotNull(glass);
            assertEquals(night, Color.red(glass.getColors()[1])<128);
            MapsAppearance.decorate(search,key);
            assertSame(glass,search.getBackground());
            assertEquals(19,search.getPaddingLeft());
            assertEquals(14,search.getPaddingRight());
            voice.performClick();
        }
        assertEquals(3,clicks[0]);
        Drawable active=new ColorDrawable(0xFF1279AA);
        search.setBackground(active);
        MapsAppearance.decorate(search,key);
        assertSame(active,search.getBackground());
        prefs.edit().clear().commit();
        a.finish();
    }

    @Test public void statusContrastLeavesControlsAlone() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        LinearLayout search=new LinearLayout(a);
        // The real search container starts at the top of an edge-to-edge window.
        ((android.view.ViewGroup)a.getWindow().getDecorView()).addView(search);
        search.layout(0,0,1236,350);
        MapsAppearance.StatusShade shade=new MapsAppearance.StatusShade();
        Drawable original=search.getBackground();
        for(boolean dark:new boolean[]{false,true,false}) {
            shade.update(search,dark);
            assertSame(original,search.getBackground());
            assertEquals(1236,shade.bounds().right);
            assertTrue(shade.bounds().bottom>0 && shade.bounds().bottom<200);
            assertEquals(0,search.getChildCount());
        }
        search.layout(0,180,1236,530);
        shade.update(search,true);
        assertTrue("a toolbar below the system area is untouched",shade.bounds().isEmpty());
        shade.clear();
        assertTrue(shade.bounds().isEmpty());
        a.finish();
    }

    @Test public void directionsTabsRemainNativeAndDontRetintTravelTimes() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        HorizontalScrollView scroll=new HorizontalScrollView(a);
        LinearLayout row=new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        scroll.addView(row);
        a.setContentView(scroll);
        TextView[] modes=new TextView[4];
        int[] clicks={0};
        for(int i=0;i<4;i++) {
            TextView label=new TextView(a);
            label.setTextSize(15);
            label.setTextColor(0xFF942814);
            label.setOnClickListener(v->clicks[0]++);
            modes[i]=label;
            row.addView(label,240,156);
        }
        modes[0].setSelected(true);
        modes[0].setClickable(false);
        row.measure(View.MeasureSpec.makeMeasureSpec(960,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(156,View.MeasureSpec.EXACTLY));
        row.layout(0,0,960,156);
        float size=modes[0].getTextSize();
        row.setBackgroundColor(0xFFFFFFFF);
        MapsTabs.modes(scroll,Look.LIGHT);
        MapsTabs tabs=(MapsTabs)row.getBackground();
        assertNotNull(tabs);
        tabs.onPreDraw();
        modes[1].performClick();
        modes[0].setSelected(false);
        modes[1].setSelected(true);
        scroll.scrollTo(120,0);
        tabs.onPreDraw();
        MapsTabs.modes(scroll,Look.DARK);
        assertSame(tabs,row.getBackground());
        assertEquals(1,clicks[0]);
        for(TextView label:modes) {
            assertEquals(size,label.getTextSize(),.01);
            assertEquals(0xFF942814,label.getCurrentTextColor());
            assertSame(row,label.getParent());
        }
        Drawable replacement=new ColorDrawable(0xFF107F34);
        row.setBackground(replacement);
        tabs.onPreDraw();
        MapsTabs.modes(scroll,Look.LIGHT);
        assertSame(replacement,row.getBackground());
        a.finish();
    }

    @Test public void directionsHeaderFollowsDestinationInkButDoesNotOwnIt() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        LinearLayout header=new LinearLayout(a);
        FrameLayout card=new FrameLayout(a);
        LinearLayout pair=new LinearLayout(a), stops=new LinearLayout(a), buttons=new LinearLayout(a);
        FrameLayout controls=new FrameLayout(a);
        header.addView(card);
        card.addView(pair);
        pair.addView(stops);
        pair.addView(controls);
        controls.addView(buttons);
        buttons.addView(new ImageView(a));
        buttons.addView(new ImageView(a));
        TextView[] labels=new TextView[2];
        for(int i=0;i<2;i++) {
            if(i==1) stops.addView(new View(a));
            LinearLayout stop=new LinearLayout(a);
            stop.setClickable(true);
            stop.addView(new FrameLayout(a));
            labels[i]=new TextView(a);
            stop.addView(labels[i]);
            stops.addView(stop);
        }
        pair.setPadding(9,8,7,6);
        header.layout(0,0,1236,483);
        stops.layout(0,0,950,288);
        controls.layout(950,0,1094,288);
        labels[0].setTextColor(0xFF0077DB);
        labels[1].setTextColor(0xFF212121);
        assertTrue(DirectionsCard.style(header));
        GradientDrawable light=(GradientDrawable)pair.getBackground();
        assertTrue(Color.red(light.getColors()[1])>220);
        assertTrue(DirectionsCard.style(header));
        assertSame(light,pair.getBackground());
        labels[1].setTextColor(0xFFEFEFEF);
        assertTrue(DirectionsCard.style(header));
        assertTrue(Color.red(((GradientDrawable)pair.getBackground()).getColors()[1])<40);
        assertEquals(9,pair.getPaddingLeft());
        assertEquals(0xFF0077DB,labels[0].getCurrentTextColor());
        assertEquals(0xFFEFEFEF,labels[1].getCurrentTextColor());
        // The full-screen route picker keeps a back button and a second branch
        // for its mode selector. Its swap column contains only one visible button.
        View hidden=new View(a);
        hidden.setVisibility(View.GONE);
        stops.addView(hidden,0);
        header.addView(new HorizontalScrollView(a));
        FrameLayout back=new FrameLayout(a);
        back.setClickable(true);
        pair.addView(back,0);
        buttons.getChildAt(0).setVisibility(View.GONE);
        labels[1].setTextColor(0xFFA2A2AA);
        pair.setBackgroundColor(Color.BLACK);
        assertTrue(DirectionsCard.style(header));
        assertTrue(Color.red(((GradientDrawable)pair.getBackground()).getColors()[1])<40);
        assertTrue(back.isClickable());
        Drawable custom=new ColorDrawable(0xFF234567);
        pair.setBackground(custom);
        assertFalse(DirectionsCard.style(header));
        assertSame(custom,pair.getBackground());
        assertFalse(DirectionsCard.style(new View(a)));
        a.finish();
    }

    @Test public void tabsKeepTheirHostAndSelectedState() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        LinearLayout row=new LinearLayout(a);
        a.setContentView(row);
        TextView tab1=new TextView(a);
        TextView tab2=new TextView(a);
        tab1.setSelected(true);
        tab2.setClickable(true);
        row.addView(tab1,492,180);
        row.addView(tab2,492,180);
        row.measure(View.MeasureSpec.makeMeasureSpec(984,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(180,View.MeasureSpec.EXACTLY));
        row.layout(0,0,984,180);
        var prefs=a.getSharedPreferences("maps_glass",0);
        prefs.edit().putBoolean(MapGlass.LIQUID,false).apply();
        MapsTabs.install(row,Look.LIGHT,0,0,0);
        MapsTabs tabs=(MapsTabs)row.getBackground();
        tabs.onPreDraw();
        assertEquals(Look.LIGHT.onSurface,tab1.getCurrentTextColor());
        prefs.edit().putBoolean(MapGlass.LIQUID,true).apply();
        tabs.onPreDraw();
        assertEquals(Color.BLACK,tab1.getCurrentTextColor());
        assertEquals(.65f,tab2.getAlpha(),.001f);
        tabs.theme(Look.DARK);
        tabs.onPreDraw();
        assertEquals(Color.WHITE,tab1.getCurrentTextColor());
        assertTrue(tab1.isSelected());
        assertTrue(tab2.isClickable());
        assertSame(row,tab2.getParent());
        assertSame(tabs,row.getBackground());
        a.finish();
    }
}
