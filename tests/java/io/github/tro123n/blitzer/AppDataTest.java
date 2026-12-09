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

        try {
            org.json.JSONArray pois = new org.json.JSONArray("[{\"id\":\"1\",\"lat\":52.0,\"lng\":8.0,"
                    + "\"type\":\"closure\",\"polyline\":\"abc\",\"closure\":{\"since\":\"2026-01-01\"}}]");
            java.util.List<BlitzerDe.Cam> got = new java.util.ArrayList<>();
            BlitzerDe.parse(pois, BlitzerDe.F_ALL, got);
            DownloadTest.check("app map closure line", got.size() == 1 && "closure".equals(got.get(0).code)
                    && "abc".equals(got.get(0).line) && got.get(0).hazard());
        } catch (Exception e) {
            DownloadTest.check("app map closure line: " + e, false);
        }

        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }
}
