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
        android.graphics.RuntimeShader shader=new android.graphics.RuntimeShader(TabLens.Effect.PROGRAM);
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
        controller.pause().stop().destroy();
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
