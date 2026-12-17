package io.github.tro123n.blitzer;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.LinearLayout;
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
        MapsTabs.install(row,Look.LIGHT,0,0,0);
        MapsTabs tabs=(MapsTabs)row.getBackground();
        tabs.onPreDraw();
        assertEquals(Look.LIGHT.onSurface,tab1.getCurrentTextColor());
        tabs.theme(Look.DARK);
        tabs.onPreDraw();
        assertEquals(Look.DARK.onSurface,tab1.getCurrentTextColor());
        assertTrue(tab1.isSelected());
        assertTrue(tab2.isClickable());
        assertSame(row,tab2.getParent());
        assertSame(tabs,row.getBackground());
        a.finish();
    }
}
