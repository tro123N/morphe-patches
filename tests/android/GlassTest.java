package io.github.tro123n.blitzer;

import android.app.Activity;
import android.graphics.Color;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import java.util.Arrays;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,qualifiers="de-rDE-w412dp-h892dp-xxhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class GlassTest {
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test public void lensCompilesWithAndroidRuntimeShader() {
        BitChordLens lens=new BitChordLens();
        lens.configure(300,128,60,10,24,26,false);
        android.graphics.RuntimeShader shader=lens.shader;
        assertNotNull(android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"content"));
    }

    @Test public void glassTravelMatchesBitChordAndEventuallySettles() {
        // BitChord 7fea3d11, GlassPillMotion.tick at 100 ms, two steps of 120 dp.
        int[] rates={60,90,120,240};
        float[] pos={1.0737526f,1.0710863f,1.0737526f,1.0737526f};
        float[] deform={-.038643826f,-.04317877f,-.0453008f,-.048317567f};
        for(int i=0;i<rates.length;i++) {
            GlassPill model=new GlassPill();
            model.reset(0);
            model.animateTo(720);
            double frame=1d/rates[i];
            for(int j=0;j<rates[i]/10;j++) assertTrue(model.advance(frame,360,3));
            assertEquals(pos[i],model.position()/360,.00001f);
            assertEquals(deform[i],model.deviation(),.00001f);
            assertEquals(.86466473f,model.presence(),.00001f);
            assertTrue(model.liftX()>model.liftY());
            float last=model.position();
            model.animateTo(0);
            assertEquals(last,model.position(),0f);
            model.dragTo(180);
            assertTrue(model.advance(frame,360,3));
            assertTrue(model.position()<last && model.position()>180);
            model.animateTo(360);
            int steps=0;
            while(model.advance(frame,360,3)) assertTrue(++steps<2*rates[i]);
            assertEquals(360,model.position(),0f);
            assertEquals(0,model.presence(),0f);
            assertEquals(0,model.deviation(),0f);
        }
        // BitChord 7fea3d11: reverse after the first frame on a 79.5 dp tab.
        // The last frame is #65, even though residual acceleration remains.
        GlassPill reverse=new GlassPill();
        reverse.reset(0);
        reverse.animateTo(238.5f);
        assertTrue(reverse.advance(1d/60,238.5f,3));
        reverse.animateTo(0);
        for(int frame=2;frame<65;frame++) assertTrue(reverse.advance(1d/60,238.5f,3));
        assertFalse(reverse.advance(1d/60,238.5f,3));
        assertEquals(0,reverse.position(),0f);
        assertEquals(0,reverse.deviation(),0f);
    }

    private static void send(View tab,int action,float x,float y) {
        MotionEvent e=MotionEvent.obtain(0,20,action,x,y,0);
        tab.dispatchTouchEvent(e);
        e.recycle();
    }

    @Test public void dragUsesCurrentAnchorAndNativeClickOnce() {
        var controller=Robolectric.buildActivity(Activity.class).setup();
        Activity a=controller.get();
        LinearLayout row=new LinearLayout(a);
        a.setContentView(row);
        int[] clicks=new int[3];
        for(int i=0;i<3;i++) {
            View tab=new View(a);
            int index=i;
            tab.setOnClickListener(v->{
                clicks[index]++;
                for(int j=0;j<3;j++) row.getChildAt(j).setSelected(j==index);
            });
            row.addView(tab,320,180);
        }
        View first=row.getChildAt(0),last=row.getChildAt(2);
        first.setSelected(true);
        first.setClickable(false);
        row.measure(View.MeasureSpec.makeMeasureSpec(960,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(180,View.MeasureSpec.EXACTLY));
        row.layout(0,0,960,180);
        MapsTabs.install(row,Look.DARK,0,0,0);
        MapsTabs bar=(MapsTabs)row.getBackground();
        bar.onPreDraw();
        send(first,0,80,60);send(first,2,810,60);send(first,1,810,60);
        assertArrayEquals(new int[]{0,0,1},clicks);
        bar.onPreDraw();
        first.setClickable(true);
        send(last,0,210,60);send(last,2,-140,60);send(last,1,-140,60);
        assertArrayEquals(new int[]{0,1,1},clicks);
        bar.onPreDraw();
        send(first,0,80,60);send(first,2,410,60);send(first,3,410,60);
        assertArrayEquals(new int[]{0,1,1},clicks);
        assertTrue(row.getChildAt(1).isSelected());

        // Reproduce a sparse swipe with the last MOVE short of the midpoint.
        // UP must commit the tab under the finger.
        View saved=row.getChildAt(1);
        saved.setClickable(false);
        send(saved,0,160,60);send(saved,2,97,60);send(saved,1,-160,60);
        assertArrayEquals(new int[]{1,1,1},clicks);
        assertTrue(first.isSelected());
        bar.onPreDraw();
        saved.setClickable(true);
        first.setClickable(false);
        // No MOVE before release. A vertical gesture or a last-minute reversal
        // back to the starting tab must never open another page.
        send(first,0,80,60);send(first,1,410,470);
        send(first,0,80,60);send(first,2,410,60);send(first,1,83,60);
        assertArrayEquals(new int[]{1,1,1},clicks);
        send(first,0,80,60);send(first,1,410,60);
        assertArrayEquals(new int[]{1,2,1},clicks);
        assertTrue(saved.isSelected());
        controller.pause().stop().destroy();
    }

    @Test public void batterySaverDoesNotChangeTheStoredChoice() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        var pm=org.robolectric.Shadows.shadowOf(a.getSystemService(android.os.PowerManager.class));
        var prefs=a.getSharedPreferences("maps_glass",0);
        prefs.edit().putBoolean(MapGlass.FAST,false).apply();
        var glass=new MapGlass(new View(a));
        pm.setIsPowerSaveMode(true);
        assertTrue(glass.fast());
        assertFalse(prefs.getBoolean(MapGlass.FAST,true));
        pm.setIsPowerSaveMode(false);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(4));
        assertFalse(glass.fast());
        prefs.edit().putBoolean(MapGlass.FAST,true).apply();
        assertTrue(glass.fast());
        a.finish();
    }

    @Test public void settingsTabsCarryTheirSelectionAndReturnWithoutStacking() throws Exception {
        var app=org.robolectric.RuntimeEnvironment.getApplication();
        ServiceTest.put(App.class,"started",true);
        ServiceTest.put(App.class,"app",app);
        BlitzerDe.ON=true;
        String[] pages={BlitzerSettings.PAGE_BLITZER,"messradar","blitzer_background_mode","blitzer_source"};
        android.content.Intent intent=new android.content.Intent(app,BlitzerSettings.class);
        for(int i=0;i<pages.length;i++) {
            intent.setClass(app,BlitzerSettings.class);
            var controller=Robolectric.buildActivity(BlitzerSettings.class,intent).setup();
            Activity a=controller.get();
            View root=a.getWindow().getDecorView();
            root.measure(View.MeasureSpec.makeMeasureSpec(1236,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(2450,View.MeasureSpec.EXACTLY));
            root.layout(0,0,1236,2450);
            LinearLayout row=findTabs(root);
            assertNotNull("dock on "+pages[i],row);
            MapsTabs tabs=(MapsTabs)row.getBackground();
            tabs.onPreDraw();
            assertTrue(row.getChildAt(i).isSelected());
            assertEquals(4,row.getChildCount());
            View from=row.getChildAt(i),to=row.getChildAt((i+1)%4);
            if(i==0) {
                send(from,0,40,50);
                send(from,2,40+to.getLeft()-from.getLeft(),50);
                send(from,1,40+to.getLeft()-from.getLeft(),50);
            } else to.performClick();
            assertEquals(i!=0,a.isFinishing());
            intent=org.robolectric.Shadows.shadowOf(a).getNextStartedActivity();
            if(i==3) assertNull(intent);
            else {
                assertNotNull(intent);
                assertEquals(pages[i+1],intent.getStringExtra(BlitzerSettings.EXTRA_PAGE));
            }
            controller.pause().stop().destroy();
        }
    }

    private static LinearLayout findTabs(View view) {
        if(view instanceof LinearLayout && view.getBackground() instanceof MapsTabs) return (LinearLayout)view;
        if(view instanceof android.view.ViewGroup) {
            var g=(android.view.ViewGroup)view;
            for(int i=0;i<g.getChildCount();i++) {
                LinearLayout result=findTabs(g.getChildAt(i));
                if(result!=null) return result;
            }
        }
        return null;
    }

    @Test public void progressiveHeaderFrostLeavesSearchAndControlsIntact() {
        assertEquals(255,TopFade.alpha(.6f));
        assertEquals(128,TopFade.alpha(.8f),1);
        assertEquals(0,TopFade.alpha(1));
        int last=255;
        for(int i=0;i<=100;i++) {
            int a=TopFade.alpha(i*.01f);
            assertTrue(a>=0 && a<=last);
            last=a;
        }
        int w=180,h=80;
        int[] grid=new int[w*h];
        for(int i=0;i<grid.length;i++) grid[i]=i%12<6?Color.WHITE:Color.BLACK;
        TopFade.Filter filter=new TopFade.Filter();
        filter.apply(grid,w,h,12,new int[grid.length]);
        assertTrue(Color.red(grid[26])>85 && Color.red(grid[26])<170);
        assertEquals(255,Color.red(grid[(h-1)*w+26]));
        assertEquals(0,Color.alpha(grid[(h-1)*w+26]));
        int[] rgb={0xff888888,0xff996633};
        MapGlass.vibrancy(rgb);
        assertEquals(0xff888888,rgb[0]);
        assertTrue(Color.red(rgb[1])>153 && Color.blue(rgb[1])<51);
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        LinearLayout header=new LinearLayout(a);
        a.setContentView(header);
        header.setPadding(41,127,41,20);
        android.widget.EditText search=new android.widget.EditText(a);
        header.addView(search);
        header.layout(0,0,1236,347);
        MapsAppearance.decorate(header,"search_omnibox_container");
        assertTrue(header.getBackground() instanceof TopFade);
        assertSame(search,header.getChildAt(0));
        assertEquals(127,header.getPaddingTop());
        header.setBackgroundColor(Color.GREEN);
        MapsAppearance.decorate(header,"search_omnibox_container");
        assertFalse(header.getBackground() instanceof TopFade);
        a.finish();
    }

    @Test public void retainContrastOnOppositeThemeTiles() {
        assertEquals(102,MapGlass.contrastTint(new int[]{0xff212223},true));
        assertEquals(102,MapGlass.contrastTint(new int[]{0xffeeeae1},false));
        assertTrue(MapGlass.contrastTint(new int[]{0xffeeeae1},true)>210);
        assertTrue(MapGlass.contrastTint(new int[]{Color.BLACK},false)>210);
        assertTrue(MapGlass.contrastTint(new int[]{0xff888888},true)
                <MapGlass.contrastTint(new int[]{Color.WHITE},true));
    }

    @Test public void newTabStripHasCapsuleBeforeItsFirstFrame() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        LinearLayout row=new LinearLayout(a);
        a.setContentView(row);
        for(int i=0;i<3;i++) {
            View tab=new View(a);
            tab.setClickable(i!=0);tab.setSelected(i==0);
            row.addView(tab,320,180);
        }
        MapsAppearance.homeTabs(row);
        row.measure(View.MeasureSpec.makeMeasureSpec(960,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(180,View.MeasureSpec.EXACTLY));
        row.layout(0,0,960,180);
        assertTrue(row.getBackground() instanceof MapsTabs);
        Object installed=row.getBackground();
        MapsAppearance.homeTabs(row);
        assertSame(installed,row.getBackground());
        a.finish();
    }

    @Test public void frostGradientAndRefractionAreDistinct() {
        int[] data=new int[120*60];
        Arrays.fill(data,Color.BLACK);
        for(int i=0;i<data.length;i++) if(i%12<6)data[i]=Color.WHITE;
        int[] frosted=data.clone(),gradient=data.clone();
        MapGlass.filter(frosted,120,60,5,false,false);
        MapGlass.filter(gradient,120,60,5,true,false);
        assertTrue(Color.red(gradient[26])>Color.red(gradient[59*120+26]));
        assertFalse(Arrays.equals(data,frosted));
        MapGlass.filter(data,120,60,5,false,true);
        assertFalse(Arrays.equals(data,frosted));
        int[] uniform=new int[93];
        Arrays.fill(uniform,Color.BLUE);
        MapGlass.filter(uniform,31,3,18,true,true);
        for(int pixel:uniform) assertEquals(Color.BLUE,pixel);
    }
}
