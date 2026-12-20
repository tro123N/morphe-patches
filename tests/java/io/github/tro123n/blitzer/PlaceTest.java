package io.github.tro123n.blitzer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Where the card goes: clear of Maps' buttons, growing upwards rather than over them or into the map. */
public class PlaceTest {
    public static void main(String[] args) {
        android.util.Log.QUIET = true;

        edges();
        DownloadTest.check("area shortcut is only available while browsing a clear map",
                BlitzerBanner.areaSearchAllowed(false,false,false,false)
                && !BlitzerBanner.areaSearchAllowed(false,true,false,false)
                && !BlitzerBanner.areaSearchAllowed(false,false,true,false)
                && !BlitzerBanner.areaSearchAllowed(false,false,false,true)
                && !BlitzerBanner.areaSearchAllowed(true,false,false,false));
        // The navigation screen from the report: green banner down to 395, Maps' column of six round buttons on the
        // right from 1060 down, the card at 35 % (850) -- with the dot's explanation open it is 510 px high.
        List<int[]> column = spans(1060, 1205, 1265, 1420, 1475, 1625, 1685, 1835, 1890, 2045, 2100, 2255);
        int gap = 22, minTop = 395 + gap, maxBottom = 2300;
        int t = CardBrain.clearTop(850, 510, minTop, maxBottom, column, gap);
        DownloadTest.check("grown card goes up under the banner, its bottom above the first button: " + t, t == 1060 - gap - 510);
        DownloadTest.check("short card stays where it is", CardBrain.clearTop(850, 150, minTop, maxBottom, column, gap) == 850);
        // Shrinking again: its top comes back down with its bottom where it was, until it is at its place.
        int prev = Integer.MIN_VALUE;
        boolean down = true;
        for (int h = 510; h >= 150; h -= 30) {
            int top = CardBrain.clearTop(850, h, minTop, maxBottom, column, gap);
            down &= top >= prev && (top == 850 || top + h == 1060 - gap);
            prev = top;
        }
        DownloadTest.check("shrinking: bottom stays above the button, top back down to its place", down && prev == 850);
        DownloadTest.check("no room under the banner: nowhere (it goes aside then)",
                CardBrain.clearTop(850, 510, 800, maxBottom, column, gap) == CardBrain.NOWHERE);
        DownloadTest.check("placed between buttons by hand: up into the free room above them",
                CardBrain.clearTop(1300, 150, minTop, maxBottom, column, gap) == 1060 - gap - 150);
        // "Dann:" hanging below the banner in the card's stretch (395..525): the card stays under it too; all of it does
        // not fit above the compass then -- what it always shows (330 px) does, under "Dann:".
        List<int[]> withThen = new ArrayList<>(column);
        withThen.add(new int[]{395, 525});
        DownloadTest.check("under \"Dann:\" too: all of it does not fit",
                CardBrain.clearTop(450, 510, minTop, maxBottom, withThen, gap) == CardBrain.NOWHERE);
        DownloadTest.check("under \"Dann:\": what it always shows goes just below it",
                CardBrain.clearTop(450, 330, minTop, maxBottom, withThen, gap) == 525 + gap);
        DownloadTest.check("as near up as down: up",
                CardBrain.clearTop(950, 100, 0, 2000, spans(950, 1050), 0) == 850);
        DownloadTest.check("nearer down than up: down",
                CardBrain.clearTop(1040, 100, 0, 2000, spans(950, 1050), 0) == 1050);
        DownloadTest.check("overlapping things count as one",
                CardBrain.clearTop(150, 100, 50, 1000, spans(100, 300, 200, 400), 0) == 400);
        DownloadTest.check("a thing inside another does not open a gap",
                CardBrain.clearTop(150, 50, 50, 1000, spans(80, 400, 200, 300), 0) == 400);
        DownloadTest.check("below the band's top: down to it", CardBrain.clearTop(100, 100, 300, 1000, spans(), 0) == 300);
        DownloadTest.check("band too low for the card", CardBrain.clearTop(100, 500, 300, 700, spans(), 0) == CardBrain.NOWHERE);
        DownloadTest.check("nothing to keep clear of", CardBrain.clearTop(500, 200, 0, 2000, null, 10) == 500);
        DownloadTest.check("broken spans ignored", CardBrain.clearTop(500, 200, 0, 2000, Arrays.asList(null, new int[]{5}, new int[]{900, 800}), 10) == 500);
        DownloadTest.check("no height", CardBrain.clearTop(500, 0, 0, 2000, spans(), 10) == CardBrain.NOWHERE);
        DownloadTest.check("past the bottom: up to fit", CardBrain.clearTop(1900, 200, 0, 2000, spans(), 0) == 1800);

        // A card saved at the right edge (let go there, or the preset's 1): as far in as Maps' buttons, in their column.
        DownloadTest.check("at the edge: 1 and just short of it", BlitzerBanner.atEdge(1f) && BlitzerBanner.atEdge(0.99f));
        DownloadTest.check("not at the edge: put further in, or never moved", !BlitzerBanner.atEdge(0.9f) && !BlitzerBanner.atEdge(-1f));

        // No fixes (a tunnel): the metres coast on at the last speed -- not when crawling, not far, not below 15 m.
        DownloadTest.check("coast: monotonic time only, no infinite speed or distance",
                CardBrain.coastTo(240, 20f, 1250) == 215 && CardBrain.coastTo(240, 20f, 0) == 240
                && Double.isNaN(CardBrain.coastTo(240, 20f, -1)) && Double.isNaN(CardBrain.coastTo(240, 20f, 6001))
                && Double.isNaN(CardBrain.coastTo(240, Float.POSITIVE_INFINITY, 1000))
                && Double.isNaN(CardBrain.coastTo(Double.POSITIVE_INFINITY, 20f, 1000)));
        DownloadTest.check("coast: 60 km/h, 6 s on", Math.abs(CardBrain.coastTo(400, 60 / 3.6f, 6000) - (400 - 60 / 3.6 * 6)) < 0.01);
        DownloadTest.check("coast: at most 120 m", CardBrain.coastTo(500, 50f, 6000) == 380);
        DownloadTest.check("coast: never below 15 m", CardBrain.coastTo(60, 30f, 6000) == 15);
        DownloadTest.check("coast: not when crawling or near", Double.isNaN(CardBrain.coastTo(400, 5f, 6000)) && Double.isNaN(CardBrain.coastTo(18, 30f, 6000))
                && Double.isNaN(CardBrain.coastTo(400, Float.NaN, 6000)));

        // The dot's ring for a wait: how much is over, held to 0..1.
        DownloadTest.check("wait: half over", Math.abs(CardBrain.waitOver(15_000, 30_000) - 0.5f) < 1e-6f);
        DownloadTest.check("wait: held to 0..1", CardBrain.waitOver(-5, 1000) == 0f && CardBrain.waitOver(5000, 1000) == 1f
                && CardBrain.waitOver(10, 0) == 1f);

        // The spring the symbol comes in with: from 0 to 1, a little past 1 on the way with tension, never without.
        float most = 0f, mostFlat = 0f;
        for (int i = 0; i <= 100; i++) {
            most = Math.max(most, CardBrain.springOut(i / 100f, 2.2f));
            mostFlat = Math.max(mostFlat, CardBrain.springOut(i / 100f, 0f));
        }
        DownloadTest.check("spring: 0 at the start, 1 at the end", CardBrain.springOut(0f, 2.2f) == 0f && CardBrain.springOut(1f, 2.2f) == 1f);
        DownloadTest.check("spring: past 1 on the way (" + most + ")", most > 1.05f && most < 1.3f);
        DownloadTest.check("spring without tension: never past 1", mostFlat <= 1f);
        DownloadTest.check("spring: out of range held", CardBrain.springOut(-3f, 2f) == 0f && CardBrain.springOut(7f, 2f) == 1f
                && CardBrain.springOut(Float.NaN, 2f) == 1f);

        // A message's skeleton: its numbers aside -- "Frei für 5 km" and "Frei für 4 km" say the same, a warning another.
        DownloadTest.check("skeleton: numbers aside", CardBrain.skeleton("Frei für 12,5 km").equals("Frei für # km")
                && CardBrain.skeleton("Frei für 5 km").equals(CardBrain.skeleton("Frei für 40 km"))
                && !CardBrain.skeleton("Frei für 5 km").equals(CardBrain.skeleton("Blitzer in 400 m"))
                && CardBrain.skeleton(null).isEmpty() && CardBrain.skeleton("1.200 m").equals("# m"));

        if (DownloadTest.fails > 0) {
            System.out.println(DownloadTest.fails + " FAILED");
            System.exit(1);
        }
        System.out.println("PlaceTest passed");
    }

    private static void edges() {
        List<int[]> blocks=new ArrayList<>();
        EdgePlacement room = new EdgePlacement(32,120,1048,2020,16,true,blocks);
        EdgePlacement.Position full = room.choose(428,750,620,510,false,true);
        DownloadTest.check("full card avoids the central route corridor", full!=null && full.x==428
                && full.y+510<=120+Math.round(.35f*1900));
        blocks.add(new int[]{883,120,1050,250});
        blocks.add(new int[]{883,720,1050,900});
        EdgePlacement.Position expanded=room.expanded(32,620,340,true);
        DownloadTest.check("expanding after a left fallback takes the first right gap below the HUD",
                expanded!=null && expanded.x==428 && expanded.y==266);
        DownloadTest.check("menu occupies the upper gap to the button, then scrolls",
                room.rightSpace(428,620,310,true)==438);
        DownloadTest.check("route corridor caps menu height when buttons are elsewhere",
                room.rightSpace(815,233,200,true)==438 && room.rightSpace(428,620,480,true)==0);
        blocks.clear();
        blocks.add(new int[]{894,90,1080,2170});
        EdgePlacement.Position side=room.choose(808,588,240,770,false,true);
        DownloadTest.check("a solid button column switches to the opposite edge",side!=null && side.x==32 && side.y==588);
        blocks.add(new int[]{0,900,175,1450});
        side=room.choose(808,588,240,770,false,true);
        DownloadTest.check("entire height counts even below 120 dp",side==null);
        EdgePlacement.Position least=room.leastOverlap(808,588,240,770);
        DownloadTest.check("impossible fit keeps a priority alert at the safer edge",least.x==32
                && least.y>=120 && least.y+770<=2020);
        EdgePlacement.Position small=room.choose(928,588,120,120,false,true);
        DownloadTest.check("small button can use remaining space",small!=null && small.x==32 && small.y==588);
        EdgePlacement.Position safe=room.choose(237,317,100,100,true,true);
        DownloadTest.check("manual coordinates survive when safe",safe!=null && safe.x==237 && safe.y==317);
        EdgePlacement.Position moved=room.choose(490,1110,100,100,true,true);
        DownloadTest.check("blocked manual position never moves to the middle",moved!=null && moved.x==32);
        DownloadTest.check("a split screen smaller than the card has no valid full placement",
                room.choose(0,0,1200,100,false,false)==null && room.choose(0,0,100,2000,false,false)==null);
        DownloadTest.check("left/right and nearest vertical fit match pixel search across 5,000 layouts",oracle());
    }

    private static boolean oracle() {
        java.util.Random random=new java.util.Random(0xB17C0DEL);
        for (int run=0; run<5000; run++) {
            int width=60+random.nextInt(300), height=64+random.nextInt(300);
            List<int[]> blocks=new ArrayList<>();
            for (int i=random.nextInt(12); i>0; i--) {
                int x=random.nextInt(width)-8,y=random.nextInt(height)-8;
                blocks.add(new int[]{x,y,x+1+random.nextInt(78),y+1+random.nextInt(100)});
            }
            EdgePlacement room=new EdgePlacement(5,9,width-5,height-7,random.nextInt(7),run%2==0,blocks);
            int w=12+random.nextInt(width-21), h=9+random.nextInt(height-20);
            int x=(run%3==0)?5:width-5-w, y=random.nextInt(height+40)-20;
            EdgePlacement.Position solution=room.choose(x,y,w,h,false,true);
            int best=Integer.MAX_VALUE, wantX=-1,wantY=-1;
            for (int edge : new int[]{x,width-w-x}) {
                for (int t=9; t+h<=height-7; t++) {
                    if (Math.abs(t-y)<best && room.free(edge,t,w,h,true)) {
                        wantX=edge; wantY=t; best=Math.abs(t-y);
                    }
                }
                if (wantX>=0) break;
            }
            if ((solution==null)!=(wantX<0) || (solution!=null && (solution.x!=wantX || solution.y!=wantY))) return false;
        }
        return true;
    }

    private static List<int[]> spans(int... v) {
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i + 1 < v.length; i += 2) out.add(new int[]{v[i], v[i + 1]});
        return out;
    }
}
