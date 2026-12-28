package io.github.tro123n.blitzer;

/** The app's type codes and rows, without a phone, a database or the network. */
public class AppDataTest {
    public static void main(String[] args) {
        android.util.Log.QUIET = true;
        for (int type : new int[]{-2, -1, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 20, 21, 22, 23, 24, 25, 26, 99}) {
            DownloadTest.check("app type " + type + " known", AppData.codeOf(type, false) != null && AppData.codeOf(type, true) != null);
        }
        DownloadTest.check("unknown app type skipped", AppData.codeOf(0, false) == null && AppData.codeOf(17, false) == null);

        BlitzerDe.Cam mobile = AppData.camera(1234, 51.5, 6.7, 1, "50", "Weg", 3, false);
        DownloadTest.check("mobile speed camera", mobile != null && "1".equals(mobile.code) && mobile.group == BlitzerDe.G_MOBILE
                && mobile.vmax == 50 && "Weg".equals(mobile.where) && mobile.confirmations == 3 && !BlitzerDe.fixed(mobile));
        DownloadTest.check("mobile id source bit", (mobile.id & BlitzerDe.FLAG) != 0 && (mobile.id & (1L << 42)) != 0);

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

        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }
}
