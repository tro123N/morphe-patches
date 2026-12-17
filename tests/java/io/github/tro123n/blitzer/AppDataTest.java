package io.github.tro123n.blitzer;

/** The app's type codes and rows, without a phone, a database or the network. */
public class AppDataTest {
    public static void main(String[] args) {
        android.util.Log.QUIET = true;
        PinRecovery recovery=new PinRecovery();
        DownloadTest.check("no duplicate timer while the native map starts",
                recovery.offered(40,true,0,100) && !recovery.offered(20,true,0,500)
                        && !recovery.needed(4099,0,15,12) && recovery.needed(4100,0,15,12));
        DownloadTest.check("respect zoom and stop as soon as the first native label appears",
                !recovery.needed(4200,0,9,0) && !recovery.needed(4200,0,13,14)
                        && !recovery.needed(4200,1,16,14));
        DownloadTest.check("an empty area or a missing zoom hook cannot start recovery",
                !recovery.offered(0,true,0,5000) && !recovery.offered(100,false,0,5000)
                        && !recovery.needed(10_000,0,18,0));
        long response = 1_755_024_000_000L;
        DownloadTest.check("HTTP Age and malformed timestamps", AppData.responseTime(response," 67 ")==response-67_000L
                && AppData.responseTime(response,null)==response && AppData.responseTime(response,"")==response
                && AppData.responseTime(response,"-2")==0 && AppData.responseTime(response,"9999999999999999999999999")==0
                && AppData.responseTime(response,"+1")==0 && AppData.responseTime(response,"incorrect")==0);
        for (int type : new int[]{-2, -1, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 20, 21, 22, 23, 24, 25, 26, 99}) {
            DownloadTest.check("app type " + type + " known", AppData.codeOf(type, false) != null && AppData.codeOf(type, true) != null);
        }
        DownloadTest.check("unknown app type skipped", AppData.codeOf(0, false) == null && AppData.codeOf(17, false) == null);

        BlitzerDe.Cam mobile = AppData.camera(1234, 51.5, 6.7, 1, "50", "Weg", 3, false);
        DownloadTest.check("mobile speed camera", mobile != null && "1".equals(mobile.code) && mobile.group == BlitzerDe.G_MOBILE
                && mobile.vmax == 50 && "Weg".equals(mobile.where) && mobile.confirmations == 3 && !BlitzerDe.fixed(mobile));
        DownloadTest.check("mobile id source bit", (mobile.id & BlitzerDe.FLAG) != 0 && (mobile.id & (1L << 42)) != 0);

        BlitzerDe.MapItem pinned = new BlitzerDe.MapItem(mobile,"style",new Object(),BlitzerDe.pinVersion(mobile));
        BlitzerDe.Cam same = new BlitzerDe.Cam(mobile);
        BlitzerDe.Cam moved = AppData.camera(1234,51.501,6.7,1,"50","Weg",3,false);
        BlitzerDe.Cam corrected = AppData.camera(1234,51.5,6.7,1,"30","Weg",3,false);
        DownloadTest.check("an unchanged app pin can be reused", pinned.matches(same,"style",BlitzerDe.pinVersion(same)));
        DownloadTest.check("a corrected location or speed invalidates the redraw signature",
                BlitzerDe.pinVersion(mobile)!=BlitzerDe.pinVersion(moved)
                && BlitzerDe.pinVersion(mobile)!=BlitzerDe.pinVersion(corrected)
                && !pinned.matches(moved,"style",BlitzerDe.pinVersion(moved)));
        mobile.confirmations++;
        DownloadTest.check("an in-place change also invalidates a pin",
                !pinned.matches(mobile,"style",BlitzerDe.pinVersion(mobile)));
        mobile.confirmations--;

        BlitzerDe.Cam mobileRed = AppData.camera(9, 51.5, 6.7, 2, "", "", 0, false);
        DownloadTest.check("mobile red light", mobileRed != null && "2".equals(mobileRed.code) && mobileRed.group == BlitzerDe.G_RED);

        BlitzerDe.Cam mobileWeight = AppData.camera(9, 51.5, 6.7, 3, "", "", 0, false);
        DownloadTest.check("mobile weight check", mobileWeight != null && "3".equals(mobileWeight.code) && mobileWeight.group == BlitzerDe.G_MOBILE);

        BlitzerDe.Cam mobilePolice = AppData.camera(9, 51.5, 6.7, 4, "", "", 0, false);
        DownloadTest.check("mobile traffic check", mobilePolice != null && "4".equals(mobilePolice.code) && mobilePolice.group == BlitzerDe.G_POLICE);

        BlitzerDe.Cam mobileAlcohol = AppData.camera(9, 51.5, 6.7, 5, "", "", 0, false);
        DownloadTest.check("mobile alcohol check", mobileAlcohol != null && "5".equals(mobileAlcohol.code) && mobileAlcohol.group == BlitzerDe.G_POLICE);

        BlitzerDe.Cam mobileDistance = AppData.camera(9, 51.5, 6.7, 6, "", "", 0, false);
        DownloadTest.check("mobile distance check", mobileDistance != null && "6".equals(mobileDistance.code) && mobileDistance.group == BlitzerDe.G_MOBILE);

        BlitzerDe.Cam fixed = AppData.camera(1234, 51.5, 6.7, 7, "30", "Weg", 0, true);
        DownloadTest.check("fixed speed camera", fixed != null && "107".equals(fixed.code) && fixed.group == BlitzerDe.G_FIXED
                && fixed.vmax == 30 && BlitzerDe.fixed(fixed));
        DownloadTest.check("fixed id source bit", (fixed.id & BlitzerDe.FLAG) != 0 && (fixed.id & (1L << 41)) != 0);

        BlitzerDe.Cam fixedAccess = AppData.camera(9, 51.5, 6.7, 3, "", "", 0, true);
        DownloadTest.check("fixed access camera", fixedAccess != null && "103".equals(fixedAccess.code) && fixedAccess.group == BlitzerDe.G_FIXED);

        BlitzerDe.Cam fixedEntry = AppData.camera(9, 51.5, 6.7, 5, "", "", 0, true);
        DownloadTest.check("fixed entry camera", fixedEntry != null && "105".equals(fixedEntry.code) && fixedEntry.group == BlitzerDe.G_FIXED);

        BlitzerDe.Cam fixedWeight = AppData.camera(9, 51.5, 6.7, 8, "", "", 0, true);
        DownloadTest.check("fixed weight camera", fixedWeight != null && "108".equals(fixedWeight.code) && fixedWeight.group == BlitzerDe.G_FIXED);

        BlitzerDe.Cam hazard = AppData.camera(9, 51.5, 6.7, 22, "", "A40", 1, false);
        DownloadTest.check("app roadworks", hazard != null && "22".equals(hazard.code) && hazard.hazard()
                && hazard.group == 100 + 2);

        BlitzerDe.Cam fixedDummy = AppData.camera(9, 51.5, 6.7, 2, "", "", 0, true);
        DownloadTest.check("fixed dummy", fixedDummy != null && "102".equals(fixedDummy.code) && BlitzerDe.fixed(fixedDummy));

        BlitzerDe.Cam children = AppData.camera(9, 51.5, 6.7, -1, "", "", 0, false);
        DownloadTest.check("app children", children != null && "23".equals(children.code) && children.hazard());

        BlitzerDe.Cam section = AppData.camera(9, 51.5, 6.7, 12, "80", "", 0, true);
        DownloadTest.check("app section start", section != null && "112".equals(section.code) && section.group == BlitzerDe.G_SECTION
                && section.vmax == 80);
        BlitzerDe.Cam mobileSection = AppData.camera(9, 51.5, 6.7, 12, "80", "", 0, false);
        DownloadTest.check("app mobile section start", mobileSection != null && "112".equals(mobileSection.code)
                && mobileSection.group == BlitzerDe.G_SECTION && mobileSection.vmax == 80);
        DownloadTest.check("app mobile freshness is two minutes", AppData.MOBILE_TTL == 2 * 60_000L);
        long stampNow = System.currentTimeMillis();
        DownloadTest.check("no silent clock roll-over or date prefix",
                AppData.parseTime("25:10",stampNow)==0 && AppData.parseTime("23:61",stampNow)==0
                && AppData.parseTime("2026-02-31 13:15",stampNow)==0
                && AppData.parseTime("2026-12-09 unexpected",stampNow)==0);
        DownloadTest.check("ISO offset uses the explicit timezone",
                AppData.parseTime("2026-12-09T12:43:02+01:00",stampNow)
                        ==AppData.parseTime("2026-12-09T11:43:02Z",stampNow));
        DownloadTest.check("app timestamps: ISO with zone", AppData.parseTime("2026-12-09T11:43:02Z", stampNow) > 0);
        DownloadTest.check("app timestamps: clock time", AppData.parseTime("11:43", stampNow) > 0);
        DownloadTest.check("app timestamps: epoch milliseconds", AppData.parseTime("1765276982000", stampNow) > 0);
        DownloadTest.check("app timestamps: garbage is zero", AppData.parseTime("keine Zeit", stampNow) == 0);
        DownloadTest.check("app rows: invalid coordinates skipped", AppData.camera(9, 100, 6.7, 1, "50", "", 0, false) == null
                && AppData.camera(9, 51.5, 200, 1, "50", "", 0, false) == null);
        DownloadTest.check("app rows: absurd speed ignored", AppData.camera(9, 51.5, 6.7, 1, "999", "", 0, false).vmax == 0);
        for (int type : new int[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 20, 21, 22, 23, 24, 25, 26, 99}) {
            BlitzerDe.Cam cam = AppData.camera(9, 51.5, 6.7, type, "50", "", 0, false);
            DownloadTest.check("app mobile type " + type + " becomes a camera", cam != null
                    && BlitzerDe.groupFor(cam.code, BlitzerDe.F_ALL) >= 0);
        }

        try {
            org.json.JSONArray pois = new org.json.JSONArray("[{\"id\":\"1\",\"lat\":52.0,\"lng\":8.0,"
                    + "\"type\":\"closure\",\"polyline\":\"abc\",\"closure\":{\"since\":\"2026-01-01\"}}]");
            java.util.List<BlitzerDe.Cam> got = new java.util.ArrayList<>();
            BlitzerDe.parse(pois, BlitzerDe.F_ALL, got);
            DownloadTest.check("app map closure line", got.size() == 1 && "closure".equals(got.get(0).code)
                    && "abc".equals(got.get(0).line) && got.get(0).hazard());

            got.clear();
            BlitzerDe.parse(new org.json.JSONArray("[{\"id\":\"-1\",\"lat\":52,\"lng\":8,\"type\":\"1\"},"
                    + "{\"lat\":52,\"lng\":9,\"type\":\"1\"}]"), BlitzerDe.F_ALL, got);
            DownloadTest.check("website IDs never claim mobile or fixed app rows", got.size() == 2
                    && !BlitzerDe.fromApp(got.get(0)) && !BlitzerDe.fromApp(got.get(1)) && got.get(0).id != got.get(1).id);
            got.clear();
            BlitzerDe.parse(new org.json.JSONArray("[{\"id\":\"7\",\"lat\":52,\"lng\":8,\"type\":\"101\","
                    + "\"info\":{\"traffic_heading\":\"315\"}},{\"id\":9,\"lat\":52,\"lng\":9,\"type\":\"1\","
                    + "\"heading\":90,\"direction\":270}]"),BlitzerDe.F_ALL,got);
            DownloadTest.check("explicit traffic headings only", got.size()==2
                    && got.get(0).trafficHeading==315 && got.get(1).trafficHeading==-1);
            got.clear();
            org.json.JSONArray hazards = new org.json.JSONArray("["
                    + "{\"id\":\"159471871\",\"lat\":51.44979,\"lng\":6.778794,\"type\":20,"
                    + "\"counter\":3,\"create_date\":\"2026-12-09 11:43:02\",\"confirm_date\":\"2026-12-09 12:07:02\","
                    + "\"info\":{\"length\":3.9,\"delay\":360},\"address\":{\"street\":\"A59\",\"city\":\"Duisburg\"}},"
                    + "{\"id\":\"23\",\"lat\":51.45,\"lng\":6.78,\"type\":23,"
                    + "\"info\":{\"desc\":\"Pannenfahrzeug\"},\"address\":{\"street\":\"A59\"}}]");
            got.clear();
            BlitzerDe.parse(hazards, BlitzerDe.F_ALL, got);
            DownloadTest.check("app map jam: delay in the pin", got.size() == 2 && got.get(0).delay == 360
                    && "Stau · +6 Min.".equals(BlitzerDe.title(got.get(0))));
            DownloadTest.check("app map jam: length and report times", got.get(0).km == 3.9 && got.get(0).reported > 0
                    && got.get(0).confirmedAt > 0 && got.get(0).confirmations == 3);
            DownloadTest.check("app map jam: length in the pin details", BlitzerDe.details(got.get(0)).contains("3,9 km"));
            DownloadTest.check("app map hazard: precise name", "Pannenfahrzeug".equals(BlitzerDe.nameOf(got.get(1))));

            @SuppressWarnings("unchecked")
            java.util.Map<Long, java.util.List<BlitzerDe.Cam>> htiles =
                    (java.util.Map<Long, java.util.List<BlitzerDe.Cam>>) DownloadTest.get("HTILES");
            long key = BlitzerDe.tile(51.45, 6.78);
            BlitzerDe.Cam appJam = new BlitzerDe.Cam(BlitzerDe.FLAG | (1L << 42) | 7, 51.45, 6.78, "20",
                    0, 0, true, "A59", 100);
            htiles.put(key, java.util.Collections.singletonList(appJam));
            long now = System.currentTimeMillis();
            BlitzerDe.Cam webJam = new BlitzerDe.Cam(BlitzerDe.FLAG | 8, 51.45, 6.78, "20",
                    0, now - 60_000L, true, "A59, Duisburg", 100);
            webJam.confirmedAt = now;
            webJam.confirmations = 3;
            webJam.delay = 360;
            webJam.km = 3.9;
            BlitzerDe.replaceHazards(new double[]{51.44, 6.77, 51.46, 6.79},
                    java.util.Collections.singletonList(webJam), new java.util.HashSet<>());
            java.util.List<BlitzerDe.Cam> after = htiles.get(key);
            DownloadTest.check("app hazards: map row replaces the database row",
                    after != null && after.size() == 1 && after.get(0).id == webJam.id
                            && after.get(0).delay == 360 && "A59, Duisburg".equals(after.get(0).where));

            BlitzerDe.Cam appRoad = new BlitzerDe.Cam(BlitzerDe.FLAG | (1L << 42) | 11,
                    51.447526, 6.77702, "22", 0, 0, true, "Ruhrdeich", 102);
            BlitzerDe.Cam appOnly = new BlitzerDe.Cam(BlitzerDe.FLAG | (1L << 42) | 12,
                    51.50, 6.70, "20", 0, 0, true, "A40", 100);
            BlitzerDe.Cam webRoad = new BlitzerDe.Cam(BlitzerDe.FLAG | 13,
                    51.447526, 6.77702, "26", 0, now, true, "Ruhrdeich", 106);
            webRoad.desc = "Dauerbaustelle";
            BlitzerDe.Cam webClosure = new BlitzerDe.Cam(BlitzerDe.FLAG | 14,
                    51.44, 6.76, "closure", 0, 0, true, "", 108);
            java.util.List<BlitzerDe.Cam> merged = AppData.mergeHazards(
                    java.util.Arrays.asList(appRoad, appOnly),
                    java.util.Arrays.asList(webRoad, webClosure));
            DownloadTest.check("app hazards: map enriches, app-only rows stay", merged.size() == 3
                    && merged.get(0).id == webRoad.id && merged.get(0).code.equals("26")
                    && merged.get(1).id == appOnly.id && merged.get(2).id == webClosure.id);

            htiles.put(key, java.util.Collections.singletonList(webJam));
            BlitzerDe.Job partial = new BlitzerDe.Job(BlitzerDe.F_ALL, 0, BlitzerDe.K_VIEW,
                    new double[]{51.44, 6.77, 51.46, 6.79}, 1, -1);
            partial.hazardsComplete = false;
            partial.complete = false;
            BlitzerDe.store(partial, java.util.Collections.singletonList(
                    new double[]{51.44, 6.77, 51.46, 6.79}), java.util.Collections.emptyList(),
                    java.util.Collections.singletonList(appOnly), new java.util.HashSet<>(), false);
            after = htiles.get(key);
            DownloadTest.check("incomplete app answer keeps stored hazards", after != null && after.size() == 1
                    && after.get(0).id == webJam.id);

            BlitzerDe.Cam oldClosure = new BlitzerDe.Cam(BlitzerDe.FLAG | 15,
                    51.45, 6.78, "closure", 0, 0, true, "", 108);
            BlitzerDe.Cam newClosure = new BlitzerDe.Cam(BlitzerDe.FLAG | 16,
                    51.451, 6.781, "closure", 0, 0, true, "", 108);
            htiles.put(key, java.util.Arrays.asList(webJam, oldClosure));
            BlitzerDe.Job large = new BlitzerDe.Job(BlitzerDe.F_ALL, 0, BlitzerDe.K_TILES,
                    new double[]{51.44, 6.77, 51.46, 6.79}, 1, -1);
            large.hazardsClosureOnly = true;
            large.hazardsComplete = true;
            large.complete = true;
            BlitzerDe.store(large, java.util.Collections.singletonList(
                    new double[]{51.44, 6.77, 51.46, 6.79}), java.util.Collections.emptyList(),
                    java.util.Collections.singletonList(newClosure), new java.util.HashSet<>(), false);
            after = htiles.get(key);
            DownloadTest.check("large app box replaces closures, keeps other hazards", after != null && after.size() == 2
                    && after.get(0).id == webJam.id && after.get(1).id == newClosure.id);
        } catch (Exception e) {
            DownloadTest.check("app map details: " + e, false);
        }

        try {
            twinsAndTimes();
        } catch (Exception e) {
            DownloadTest.check("app twins and times: " + e, false);
        }

        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }

    /**
     * One warning zone per camera, the stages in order: the warning (and the coloured line, and the symbol stepping out)
     * 25 s ahead at the camera's limit by itself, more at more speed; the last metres never before it.
     */
    private static void zones() throws Exception {
        int warnWas = BlitzerDe.WARN, stretchWas = BlitzerDe.STRETCH;
        try {
            BlitzerDe.WARN = 0;
            BlitzerDe.STRETCH = 3;   // the last 300 m
            BlitzerDe.Cam town = new BlitzerDe.Cam(BlitzerDe.FLAG | 1, 51.5, 6.7, "1", 50, 0, true, "", BlitzerDe.G_MOBILE);
            BlitzerDe.Cam road = new BlitzerDe.Cam(BlitzerDe.FLAG | 2, 51.5, 6.7, "107", 100, 0, true, "", BlitzerDe.G_FIXED);
            BlitzerDe.Cam unknown = new BlitzerDe.Cam(BlitzerDe.FLAG | 3, 51.5, 6.7, "1", 0, 0, true, "", BlitzerDe.G_MOBILE);
            DownloadTest.check("zone by itself: 25 s at the camera's limit (50: 350 m, 100: 690 m)",
                    BlitzerDe.zoneMetres(town) == 350 && BlitzerDe.zoneMetres(road) == 690);
            DownloadTest.check("zone by itself without a limit: the shortest (300 m)", BlitzerDe.zoneMetres(unknown) == 300);
            DownloadTest.check("zones reach at most 1.2 km", BlitzerDe.zoneMax() == 1200);
            DownloadTest.check("last metres inside the zone: 300 m of 350 m", BlitzerDe.lastMetres(town) == 300);
            BlitzerDe.WARN = 1;      // 200 m
            DownloadTest.check("warning fixed at 200 m: every zone 200 m, the last metres not before it",
                    BlitzerDe.zoneMetres(road) == 200 && BlitzerDe.lastMetres(road) == 200 && BlitzerDe.zoneMax() == 200);
            BlitzerDe.STRETCH = 0;
            DownloadTest.check("last metres off: none", BlitzerDe.lastMetres(road) == 0);
        } finally {
            BlitzerDe.WARN = warnWas;
            BlitzerDe.STRETCH = stretchWas;
        }
    }

    /** The animations' numbers: the ring's light, the pace by speed, the sheet's settling by the finger's speed. */
    private static void motion() {
        DownloadTest.check("ring: empty from twice the card's reach, half way between, full at the reach",
                CardBrain.ringOf(4000, 2000) == 0f && Math.abs(CardBrain.ringOf(3000, 2000) - 0.5f) < 1e-6
                        && CardBrain.ringOf(2000, 2000) == 1f && CardBrain.ringOf(500, 2000) == 1f && CardBrain.ringOf(800, 0) == -1f);
        DownloadTest.check("pace: calm up to 50 km/h, brisk from 110", BlitzerBanner.Motion.pace(30) == 0f
                && Math.abs(BlitzerBanner.Motion.pace(80) - 0.5f) < 1e-6 && BlitzerBanner.Motion.pace(130) == 1f
                && BlitzerBanner.Motion.pace(Float.NaN) == 0f);
        DownloadTest.check("strip: its steps ease in 450 ms in town, 270 ms on the motorway",
                CardBrain.easeFor(450, 40 / 3.6) == 450 && CardBrain.easeFor(450, 130 / 3.6) == 270);
        DownloadTest.check("sheet: a slow pull settles gently, a flick briskly",
                CardBrain.settleMs(0) == 300 && CardBrain.settleMs(2000) == 200 && CardBrain.settleMs(-9000) == 140);
    }

    /** One of Maps' buttons as the card's look sees it: what shows, and the touch frame (the same here). */
    private static int[] button(int l, int t, int r, int b) {
        return new int[]{l, t, r, b, l, t, r, b};
    }

    /**
     * The card as one more of Maps' round buttons: Maps' column measured on a phone in navigation (compass, search,
     * sound, alternatives, the "Melden" pill, one more), 168 px buttons 225 px apart -- the card goes one step above
     * the compass, as big as they are, its middle on theirs.
     */
    private static void column() {
        java.util.List<int[]> seen = new java.util.ArrayList<>(java.util.Arrays.asList(
                button(208, 846, 376, 1013), button(208, 396, 376, 563), button(208, 621, 376, 788),
                button(208, 1071, 376, 1238), button(150, 1296, 377, 1463), button(208, 1521, 376, 1688),
                button(186, 1750, 398, 1962)));   // a wider square below (as the 54 dp frame that made the card too big)
        java.util.List<int[]> kept = new java.util.ArrayList<>();
        int[] col = BlitzerBanner.column(seen, kept, 42, 21, 56);
        DownloadTest.check("column: Maps' round buttons' size, middle and step; the pill counted; the odd frame not their size",
                col != null && col[0] == 168 && col[1] == 292 && col[2] == 225 && kept.size() == 7);
        int[] slot = BlitzerBanner.slot(kept, col[0], col[1], col[2], 254, 112, 1700, 600,
                java.util.Collections.<int[]>emptyList(), (col[2] - col[0]) / 2);
        DownloadTest.check("column: the card one step above the compass, the same gap as between Maps' buttons",
                slot != null && slot[0] == 208 && slot[2] == 376 && slot[1] == 479 - 225 - 84 && 396 - slot[3] == 621 - 563);
        int[] blocked = BlitzerBanner.slot(kept, col[0], col[1], col[2], 254, 112, 1700, 600,
                java.util.Collections.singletonList(new int[]{0, 250, 434, 300}), (col[2] - col[0]) / 2);
        DownloadTest.check("column: no free place within reach -- the card keeps its own", blocked == null);
        int[] below = BlitzerBanner.slot(kept, col[0], col[1], col[2], 254, 400, 2200, 2000,
                java.util.Collections.<int[]>emptyList(), (col[2] - col[0]) / 2);
        DownloadTest.check("column: under a bar across the top, below the column instead", below != null && below[1] == 1856 + 225 - 84);
        DownloadTest.check("column: none without round buttons", BlitzerBanner.column(java.util.Collections.singletonList(
                button(150, 1296, 377, 1463)), kept, 42, 21, 56) == null);
    }

    /** A point of the website's map, as BlitzerDe.parse makes it. */
    private static BlitzerDe.Cam web(long id, double lat, double lng, String code) {
        return new BlitzerDe.Cam(BlitzerDe.FLAG | id, lat, lng, code, 30, 0, false, "",
                BlitzerDe.groupFor(code, BlitzerDe.F_ALL));
    }

    /** The website's point for an app row, the honest flags and times, this phone's estimates (AppHistory). */
    private static void twinsAndTimes() throws Exception {
        // The app marks a trailer in the street's words: kind, street, confirmed only with a confirmation.
        BlitzerDe.Cam trailer = AppData.camera(4711, 51.4744, 6.8358, 1, "30", "Teilst. - Katharinenstraße", 1, false);
        DownloadTest.check("app trailer mark: a trailer, the street without the mark", trailer != null
                && "ts".equals(trailer.code) && trailer.group == BlitzerDe.G_TRAILER && "Katharinenstraße".equals(trailer.where)
                && trailer.confirmed);
        BlitzerDe.Cam street = AppData.camera(9, 51.5, 6.7, 1, "50", "Teilstraße 5", 0, false);
        DownloadTest.check("app street 'Teilstraße' is no trailer mark", street != null && "1".equals(street.code)
                && "Teilstraße 5".equals(street.where));
        BlitzerDe.Cam fixedMarked = AppData.camera(9, 51.5, 6.7, 7, "50", "Teilstationär: Hauptstraße", 0, true);
        DownloadTest.check("app fixed row keeps its kind, loses the mark", fixedMarked != null && "107".equals(fixedMarked.code)
                && "Hauptstraße".equals(fixedMarked.where));
        BlitzerDe.Cam unconfirmed = AppData.camera(9, 51.5, 6.7, 1, "50", "Weg", 0, false);
        DownloadTest.check("app mobile row without a confirmation is not confirmed", unconfirmed != null && !unconfirmed.confirmed);
        DownloadTest.check("app fixed row is confirmed", fixedMarked.confirmed);

        // No time: how sure an app row is cannot be said; the website's confirmed flag still says "likely".
        long now = System.currentTimeMillis();
        DownloadTest.check("app row without a time: no reliability", BlitzerDe.trust(trailer, now) == 0
                && BlitzerDe.trustLabel(trailer).isEmpty());
        BlitzerDe.Cam webConfirmed = new BlitzerDe.Cam(BlitzerDe.FLAG | 5, 51.5, 6.7, "1", 50, 0, true, "", BlitzerDe.G_MOBILE);
        DownloadTest.check("website row confirmed without a time: likely", BlitzerDe.trust(webConfirmed, now) == 2);

        // The website's point: the same kind nearby (a trailer is the website's mobile camera), never a police check.
        BlitzerDe.Cam webMobile = web(101, 51.47448, 6.83585, "1");
        BlitzerDe.Cam webPolice = web(102, 51.47441, 6.83581, "4");
        BlitzerDe.Cam webFar = web(103, 51.4774, 6.8358, "1");
        DownloadTest.check("twin: the mobile camera for the app's trailer, not the closer police check",
                BlitzerDe.twinOf(trailer, java.util.Arrays.asList(webPolice, webFar, webMobile)) == webMobile);
        DownloadTest.check("twin: none beyond " + (int) BlitzerDe.TWIN_METRES + " m",
                BlitzerDe.twinOf(trailer, java.util.Arrays.asList(webPolice, webFar)) == null);
        BlitzerDe.Cam appSpeed = AppData.camera(55, 51.5, 6.7, 1, "50", "Weg", 1, false);
        BlitzerDe.Cam webOther = web(201, 51.50009, 6.7, "0");     // 10 m, another code of the same kind
        BlitzerDe.Cam webSame = web(202, 51.5004, 6.7, "1");       // 45 m, the same code
        DownloadTest.check("twin: rejects conflicts in speed and position",
                BlitzerDe.twinOf(appSpeed, java.util.Arrays.asList(webOther, webSame)) == null);
        BlitzerDe.Cam webById = web(55, 51.5012, 6.7, "4");        // 130 m, another kind, but the app's own number
        DownloadTest.check("twin: number alone cannot override location and type", BlitzerDe.twinOf(appSpeed, java.util.Arrays.asList(webOther, webSame, webById)) == null);
        DownloadTest.check("ambiguous neighbours leave the time unknown", BlitzerDe.twinOf(trailer, java.util.Arrays.asList(webMobile,web(104,51.47441,6.83581,"1")))==null);
        BlitzerDe.Cam appRoadworks = AppData.camera(66, 51.5, 6.7, 22, "", "A40", 0, false);
        BlitzerDe.Cam webRoadworks = web(301, 51.5001, 6.7, "26");
        DownloadTest.check("twin: roadworks 22 and long-term roadworks 26 are one kind",
                BlitzerDe.twinOf(appRoadworks, java.util.Arrays.asList(webMobile, webRoadworks)) == webRoadworks);
        DownloadTest.check("twin: a hazard is never a camera's twin",
                BlitzerDe.twinOf(appRoadworks, java.util.Collections.singletonList(web(302, 51.5, 6.7, "1"))) == null);

        // The website's details on the app's row: its times and town; the app's kind stays, estimates give way.
        BlitzerDe.Cam estimated = new BlitzerDe.Cam(trailer);
        estimated.reported = now - 5 * 60_000L;
        estimated.estimated = BlitzerDe.EST_REPORTED;
        BlitzerDe.Cam detailed = web(101, 51.47448, 6.83585, "1");
        BlitzerDe.Cam webFull = new BlitzerDe.Cam(detailed.id, detailed.lat, detailed.lng, "1", 30, now - 9 * 24 * 3600_000L,
                false, "Katharinenstraße, Oberhausen", BlitzerDe.G_MOBILE);
        webFull.confirmedAt = now - 5 * 3600_000L;
        webFull.confirmations = 1;
        webFull.key = "abc";
        BlitzerDe.Cam both = BlitzerDe.enrich(estimated, webFull);
        DownloadTest.check("enriched: the town, the website's times, the app's kind", "ts".equals(both.code)
                && "Katharinenstraße, Oberhausen".equals(both.where) && both.reported == webFull.reported
                && both.confirmedAt == webFull.confirmedAt && both.estimated == 0 && "abc".equals(both.key) && both.confirmed);
        DownloadTest.check("enriched: unsure after five hours, as on the website", BlitzerDe.trust(both, now) == 1);
        DownloadTest.check("an estimated time says ca.", BlitzerDe.shortTime(estimated).contains("ca. ")
                && !BlitzerDe.shortTime(both).contains("ca. "));
        DownloadTest.check("an estimate is no reason to stop asking the map", BlitzerDe.needsDetails(estimated));

        // This phone's times: a row new between two answers two minutes apart was reported in between.
        AppHistory.clearForTest();
        double lat = 51.5, lng = 6.7;
        long t0 = now - 10 * 60_000L, t1 = t0 + 2 * 60_000L, t2 = t1 + 2 * 60_000L, t3 = t2 + 10 * 60_000L;
        BlitzerDe.Cam a0 = AppData.camera(1001, 51.501, 6.7, 1, "50", "A", 1, false);
        BlitzerDe.Cam b0 = AppData.camera(1002, 51.55, 6.7, 1, "50", "B", 0, false);     // 5.6 km: what the answer reaches
        AppHistory.observe(null, 0, java.util.Arrays.asList(a0, b0), t0, lat, lng);
        BlitzerDe.Cam a1 = AppData.camera(1001, 51.501, 6.7, 1, "50", "A", 2, false);
        BlitzerDe.Cam c1 = AppData.camera(1003, 51.51, 6.7, 1, "50", "C", 0, false);     // new, 1.1 km: inside
        BlitzerDe.Cam d1 = AppData.camera(1004, 51.572, 6.7, 1, "50", "D", 0, false);    // new, 8 km: beyond the last answer
        AppHistory.observe(java.util.Arrays.asList(a0, b0), t0, java.util.Arrays.asList(a1, b0, c1, d1), t1, lat, lng);
        long middle = t0 + (t1 - t0) / 2;
        BlitzerDe.Cam c = AppHistory.apply(c1), a = AppHistory.apply(a1), d = AppHistory.apply(d1), b = AppHistory.apply(b0);
        DownloadTest.check("history: a new row's report time is between the two answers", c.reported == middle
                && (c.estimated & BlitzerDe.EST_REPORTED) != 0);
        DownloadTest.check("history: a rise in confirmations is a confirmation between the answers", a.confirmedAt == middle
                && (a.estimated & BlitzerDe.EST_CONFIRMED) != 0 && a.reported == 0 && a.seen == t0);
        DownloadTest.check("history: a new row beyond what the last answer reached gets no report time", d.reported == 0 && d.seen == t1);
        DownloadTest.check("history: a row there from the first answer is only seen since", b.reported == 0 && b.seen == t0
                && b.estimated == 0);
        BlitzerDe.Cam e3 = AppData.camera(1005, 51.505, 6.7, 1, "50", "E", 0, false);
        AppHistory.observe(java.util.Arrays.asList(a1, b0, c1, d1), t2, java.util.Arrays.asList(a1, b0, c1, d1, e3), t3, lat, lng);
        BlitzerDe.Cam e = AppHistory.apply(e3);
        DownloadTest.check("history: answers ten minutes apart give no report time", e.reported == 0 && e.seen == t3);
        DownloadTest.check("history: a row with its own times keeps them", AppHistory.apply(both) == both);
        DownloadTest.check("history: the website's time replaces the estimate", BlitzerDe.enrich(c, webFull).reported == webFull.reported);

        // Höchstalter: an app row seen here for longer than the limit is at least that old.
        Object maxAge = DownloadTest.get("MAX_AGE");
        try {
            DownloadTest.set("MAX_AGE", 1);   // 60 minutes
            BlitzerDe.Cam oldSeen = new BlitzerDe.Cam(unconfirmed);
            oldSeen.seen = now - 3 * 3600_000L;
            BlitzerDe.Cam newSeen = new BlitzerDe.Cam(unconfirmed);
            newSeen.seen = now - 10 * 60_000L;
            DownloadTest.check("age limit: seen three hours ago is too old, ten minutes ago is not", !BlitzerDe.young(oldSeen)
                    && BlitzerDe.young(newSeen) && BlitzerDe.young(unconfirmed));
        } finally {
            DownloadTest.set("MAX_AGE", maxAge);
        }

        column();
        zones();
        motion();

        @SuppressWarnings("unchecked")
        java.util.Map<String, Boolean> defaults = (java.util.Map<String, Boolean>) DownloadTest.get("DEFAULTS");
        DownloadTest.check("website fallback is off by default (the website loads slowly)",
                !Boolean.TRUE.equals(defaults.get(BlitzerDe.KEY_FALLBACK)));
        Object fallback = DownloadTest.get("FALLBACK");
        try {
            DownloadTest.set("FALLBACK", true);
            DownloadTest.check("fallback on: our own request limit never hands over to the website",
                    !BlitzerDe.fallsBackOn(new BlitzerDe.Wait(60_000L, true)));
            DownloadTest.check("fallback on: regular failures switch sources, Retry-After never does",
                    BlitzerDe.fallsBackOn(new java.io.IOException("HTTP 500"))
                            && BlitzerDe.fallsBackOn(new AppData.KeyExpired("HTTP 403"))
                            && !BlitzerDe.fallsBackOn(new BlitzerDe.Wait(60_000L, false))
                            && !BlitzerDe.fallsBackOn(new BlitzerDe.Wait(60_000L, 503)));
            DownloadTest.set("FALLBACK", false);
            DownloadTest.check("fallback off: nothing hands over", !BlitzerDe.fallsBackOn(new java.io.IOException("HTTP 500")));
        } finally {
            DownloadTest.set("FALLBACK", fallback);
        }
    }
}
