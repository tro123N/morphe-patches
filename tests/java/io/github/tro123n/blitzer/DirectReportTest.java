package io.github.tro123n.blitzer;

/** DirectReport: the app's own report URL and type mapping. */
public class DirectReportTest {
    public static void main(String[] args) {
        String mobile = DirectReport.url("abc123", 0, 48.137154, 11.576124, 50, 90, 37);
        DownloadTest.check("direct: the app's endpoint and key", mobile != null
                && mobile.startsWith("https://direct.blitzer.de/iphone_put.php?key=AP5qnd%5D894FJ&requesttype=0"));
        DownloadTest.check("direct: the bracket is encoded once", !mobile.contains("%255D"));
        DownloadTest.check("direct: all of the app's fields", mobile.contains("&lat=48.137154&lon=11.576124&session=abc123")
                && mobile.contains("&speed=50&cspeed=37&ver=3.9.7&art=0&type=1&direction=90"));

        DownloadTest.check("direct: fixed camera", DirectReport.url("s", 2, 1, 2, 0, 0, 0).contains("&art=1&type=7"));
        DownloadTest.check("direct: accident", DirectReport.url("s", 4, 1, 2, 0, 0, 0).contains("&art=2&type=21"));
        DownloadTest.check("direct: obstacle", DirectReport.url("s", 7, 1, 2, 0, 0, 0).contains("&art=2&type=23"));
        DownloadTest.check("direct: roadworks", DirectReport.url("s", 10, 1, 2, 0, 0, 0).contains("&art=2&type=22"));
        DownloadTest.check("direct: no report for a closure", !DirectReport.supported(11) && DirectReport.url("s", 11, 1, 2, 0, 0, 0) == null);
        DownloadTest.check("direct: speed and direction stay non-negative",
                DirectReport.url("s", 0, 1, 2, -5, -10, -3).contains("&speed=0&cspeed=0") && DirectReport.url("s", 0, 1, 2, -5, -10, -3).contains("&direction=0"));
        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }
}
