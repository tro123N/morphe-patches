package io.github.tro123n.blitzer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Where the card goes: clear of Maps' buttons, growing upwards rather than over them or into the map. */
public class PlaceTest {
    public static void main(String[] args) {
        android.util.Log.QUIET = true;

        worksBadge();
        composeColumn();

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
        DownloadTest.check("coast: 60 km/h, 6 s on", Math.abs(CardBrain.coastTo(400, 60 / 3.6f) - (400 - 60 / 3.6 * 6)) < 0.01);
        DownloadTest.check("coast: at most 120 m", CardBrain.coastTo(500, 50f) == 380);
        DownloadTest.check("coast: never below 15 m", CardBrain.coastTo(60, 30f) == 15);
        DownloadTest.check("coast: not when crawling or near", Double.isNaN(CardBrain.coastTo(400, 5f)) && Double.isNaN(CardBrain.coastTo(18, 30f))
                && Double.isNaN(CardBrain.coastTo(400, Float.NaN)));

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

    private static void composeColumn() {
        // Maps 26.44, 1080 x 2400, 420 dpi. The Layers touch target in the emulator UI dumps
        // starts at (930,330) on the map and (930,446) in route preview. Its enclosing View is
        // the size of the whole map and exposes none of those buttons to getChildAt().
        for (int header : new int[]{307, 423}) {
            List<int[]> seen = new ArrayList<>();
            seen.add(new int[]{911, 1093, 1038, 1220}); // the lower cluster is on a different axis
            seen.add(new int[]{923, 1293, 1049, 1419}); // close in the sheet
            BlitzerBanner.addLayers(seen, 1080, header, 1262, 2.625f);
            List<int[]> kept = new ArrayList<>();
            int[] col = BlitzerBanner.column(seen, kept, 32, 16, 42);
            int y = header == 307 ? 330 : 446;
            DownloadTest.check("Layers, measured from header " + header, col != null && kept.size() == 1
                    && col[0] == 126 && col[1] == 993 && col[2] == 168 && Math.abs(kept.get(0)[1] - y) <= 1);
            int[] place = BlitzerBanner.slot(kept, col[0], col[1], col[2], 772, header + 21, 1241, 720,
                    new ArrayList<>(), 21);
            DownloadTest.check("folded at Layers' x, exactly one step below it", place != null
                    && place[0] == 930 && place[2] == 1056 && Math.abs(place[1] - y - 168) <= 1);
            DownloadTest.check("a raised sheet leaves no room for that button",
                    BlitzerBanner.slot(kept, col[0], col[1], col[2], 772, header + 21, place[3] - 1, 720,
                            new ArrayList<>(), 21) == null);
        }
        List<int[]> nativeSeen = new ArrayList<>();
        nativeSeen.add(new int[]{322, 108, 368, 154});
        BlitzerBanner.addLayers(nativeSeen, 384, 100, 520, 1f);
        DownloadTest.check("a real control is never doubled", nativeSeen.size() == 1 && nativeSeen.get(0)[0] == 322);
        List<int[]> landscape = new ArrayList<>();
        // The safe right edge of a landscape window is inset from its physical right edge.
        BlitzerBanner.addLayers(landscape, 760, 54, 350, 1f);
        DownloadTest.check("landscape: measure from the safe edge", landscape.size() == 1
                && landscape.get(0)[2] == 751 && landscape.get(0)[1] == 63);
        List<int[]> none = new ArrayList<>();
        BlitzerBanner.addLayers(none, 360, 0, 540, 1f);
        BlitzerBanner.addLayers(none, 360, 80, 110, 1f);
        DownloadTest.check("no anchor for a missing header or a covered map", none.isEmpty());
    }

    private static void worksBadge() {
        for (int kind : new int[]{102, 106}) {
            int glyph = CardBrain.glyphOf(new BlitzerDe.Cam(123, 51.45, 6.7, kind == 102 ? "22" : "26", 0, 0, true, "", kind));
            DownloadTest.check("works: one row while navigating " + kind, CardBrain.worksBadge(true, glyph, false, false));
            DownloadTest.check("works: normal map, open actions and reporting keep the whole card",
                    !CardBrain.worksBadge(false, glyph, false, false) && !CardBrain.worksBadge(true, glyph, true, false)
                            && !CardBrain.worksBadge(true, glyph, false, true));
        }
        for (int glyph : new int[]{Icons.CAMERA_MOBILE, Icons.TRAILER, Icons.POLICE, Icons.CLOSURE, Icons.CRASH, Icons.SECTION}) {
            DownloadTest.check("other warnings stay full size " + glyph, !CardBrain.worksBadge(true, glyph, false, false));
        }
        // Portrait from the report: green banner and lanes end at 512, sound button starts at 1164,
        // route near x=460. The old 528 by 684 card reached both the route and the sound button.
        float density = 2.25f;
        int width = CardBrain.worksWidth(940, density, 1f), height = Math.round(48 * density);
        List<int[]> buttons = spans(1164, 1293, 1337, 1460, 1502, 1629, 1671, 1794);
        int top = CardBrain.worksTop(519, width, height, 512, 1848, 2048, density, buttons);
        DownloadTest.check("badge stays right of the route, under lanes and above sound",
                906 - width > 510 && top == 530 && top + height <= 1164 - 18);
        DownloadTest.check("badge covers less than one tenth of the previous area", width * height * 10 < 528 * 684);
        DownloadTest.check("right side occupied at home: move up with the full height",
                CardBrain.worksTop(1164, width, height, 512, 1848, 2048, density, buttons) == 1164 - 18 - height);
        DownloadTest.check("no jump into the route when a sheet leaves one pixel too little",
                CardBrain.worksTop(519, width, height, 512, 530 + height + 17, 2048, density, buttons) == CardBrain.NOWHERE);
        DownloadTest.check("sheet lowered: badge fits again",
                CardBrain.worksTop(519, width, height, 512, 530 + height + 18, 2048, density, buttons) == 530);
        DownloadTest.check("split screen: no unreadable badge",
                CardBrain.worksTop(100, CardBrain.worksWidth(240, 1f, 1f), 48, 100, 0, 400, 1f, buttons) == CardBrain.NOWHERE);
        DownloadTest.check("large setting still keeps the middle free",
                CardBrain.worksWidth(320, 1f, 1.5f) <= 122 && CardBrain.worksWidth(800, 1f, 1.5f) == 132);
    }

    private static List<int[]> spans(int... v) {
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i + 1 < v.length; i += 2) out.add(new int[]{v[i], v[i + 1]});
        return out;
    }
}
