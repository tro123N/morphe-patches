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
