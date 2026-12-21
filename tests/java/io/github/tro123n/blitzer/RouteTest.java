package io.github.tro123n.blitzer;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

public class RouteTest {
    public static void main(String[] args) throws Exception {
        android.util.Log.QUIET = true;
        // A route from Duisburg to Essen, 30 km east; a closure and a mobile camera on it, a jam beside it.
        double[] line = new double[62];
        for (int i = 0; i < 31; i++) { line[2 * i] = 51.45 + i * 0.0005; line[2 * i + 1] = 6.70 + i * 0.0143; }
        DownloadTest.POINTS.add(DownloadTest.pt("5001", 51.4525, 6.7715, "1"));              // on it, 5 km in
        DownloadTest.POINTS.add(DownloadTest.pt("Essen_X_fwd", 51.4600, 6.9860, "closure")); // on it, 20 km in
        DownloadTest.POINTS.add(DownloadTest.pt("5002", 51.5200, 6.9000, "20"));             // 7 km off it
        DownloadTest.set("ON", true); DownloadTest.set("LIVE", true); DownloadTest.set("FOLLOW", true); DownloadTest.set("MAP", false);
        DownloadTest.main(() -> BlitzerDe.located(51.45, 6.70));
        List<double[]> drives = new ArrayList<>(); drives.add(line);
        DownloadTest.main(() -> BlitzerDe.routes(drives));
        DownloadTest.settle();
        BlitzerDe.Route r = BlitzerDe.ROUTE;
        Set<String> on = new TreeSet<>();
        if (r != null) for (BlitzerDe.Cam c : r.cams.values()) on.add(c.code);
        DownloadTest.check("route sees the camera and the closure: " + on, on.contains("1") && on.contains("closure") && !on.contains("20"));
        int[] sum = BlitzerDe.routeSummary(r, 0);
        DownloadTest.check("route summary: 1 camera, 1 closure: " + java.util.Arrays.toString(sum), sum[0] == 1 && sum[1] == 1);
        int[] later = BlitzerDe.routeSummary(r, 21_000);
        DownloadTest.check("route summary past the closure: nothing: " + java.util.Arrays.toString(later), later[0] == 0 && later[1] == 0);
        DownloadTest.check("route summary: the camera is a mobile one, no fixed", sum.length == 6 && sum[5] == 0);
        double known = BlitzerDe.routeChecked(r, 0);
        DownloadTest.check("route known whole to its end: " + known, Double.isInfinite(known));
        final long[][] fresh = new long[1][];
        DownloadTest.main(() -> fresh[0] = BlitzerDe.cardFreshness(true, false));
        DownloadTest.check("the card: the route all loaded, fresh: " + java.util.Arrays.toString(fresh[0]),
                BlitzerDe.green(fresh[0], System.currentTimeMillis()));
        long routeBoxes = DownloadTest.URLS.stream().filter(u -> u.contains("type=0,1,2,3,4,5,6,7,ts,20")).count();
        DownloadTest.check("route checked for what comes and goes: " + routeBoxes + " live requests of " + DownloadTest.URLS.size(), routeBoxes >= 5);
        // Blitzer.de says "too many requests": waits, says so, and goes on later.
        DownloadTest.TOO_MANY = true;
        DownloadTest.main(BlitzerDe::refreshNow);
        Thread.sleep(1500);
        final String[] line1 = new String[1];
        DownloadTest.main(() -> line1[0] = BlitzerDe.loadLine());
        DownloadTest.check("429: button says offline/limit: " + line1[0], line1[0] != null && (line1[0].startsWith("⚠️") || line1[0].startsWith("⏸")));
        // The card, choosing this route meanwhile: all of it is there and fresh -- the limit holds back nothing of it.
        final long[][] during = new long[1][];
        DownloadTest.main(() -> during[0] = BlitzerDe.cardFreshness(true, false));
        DownloadTest.check("429: the card's route still all there, green: " + java.util.Arrays.toString(during[0]),
                BlitzerDe.green(during[0], System.currentTimeMillis()));
        // A route never loaded: neither "Route frei" nor green.
        double[] far = new double[]{48.10, 11.50, 48.12, 11.60, 48.14, 11.70};
        BlitzerDe.Route none = new BlitzerDe.Route(far, BlitzerDe.cumulative(far), new HashMap<>(), new HashMap<>(), new HashMap<>());
        DownloadTest.check("a route not loaded is not known clear: " + BlitzerDe.routeChecked(none, 0), BlitzerDe.routeChecked(none, 0) == 0);
        final long[][] unknown = new long[1][];
        DownloadTest.main(() -> unknown[0] = BlitzerDe.routeFreshness(none, 0, true));
        DownloadTest.check("a route not loaded is not fresh: " + java.util.Arrays.toString(unknown[0]),
                !BlitzerDe.green(unknown[0], System.currentTimeMillis()));
        roadworksPriority(r);
        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }

    private static Field field(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static BlitzerDe.Cam selected(Method routeHit) throws Exception {
        Object hit = routeHit.invoke(null, new android.location.Location(51.45, 6.70), 1000.0);
        return hit == null ? null : (BlitzerDe.Cam) field(hit.getClass(), "cam").get(hit);
    }

    private static void roadworksPriority(BlitzerDe.Route r) throws Exception {
        Method hit = BlitzerWarn.class.getDeclaredMethod("routeHit", android.location.Location.class, double.class);
        hit.setAccessible(true);
        Map<Long, Double> along = new HashMap<>();
        Map<Long, BlitzerDe.Cam> cams = new HashMap<>();
        BlitzerDe.Route route = new BlitzerDe.Route(r.line, r.cum, r.segments, along, cams);
        BlitzerDe.ROUTES = Collections.singletonList(route);
        BlitzerDe.routesNavigated = false;
        BlitzerDe.routeAt = System.currentTimeMillis();
        BlitzerDe.WARN = 2;  // 300 m, the preview goes to 1000 m
        BlitzerDe.Cam works = new BlitzerDe.Cam(11, 51.45, 6.702, "26", 0, 0, true, "", 106);
        BlitzerDe.Cam mobile = new BlitzerDe.Cam(12, 51.45, 6.704, "1", 50, 0, true, "", BlitzerDe.G_MOBILE);
        cams.put(works.id, works);
        cams.put(mobile.id, mobile);
        along.put(works.id, 130.0);
        along.put(mobile.id, 300.0);
        field(Gps.class, "resumed").setInt(null, 1);
        DownloadTest.check("route planning keeps distance order", selected(hit) == works);
        field(Gps.class, "navigating").setBoolean(null, true);
        DownloadTest.check("mobile at the warning boundary outranks works", selected(hit) == mobile);
        along.put(mobile.id, 301.0);
        DownloadTest.check("a mobile preview alone never hides works", selected(hit) == works);
        along.put(mobile.id, 270.0);
        BlitzerDe.SPEEDING = 1;
        DownloadTest.check("speed filter leaves the works visible", selected(hit) == works);
        field(BlitzerWarn.class, "alertFor").setLong(null, mobile.id);
        DownloadTest.check("a held warning remains visible after slowing", selected(hit) == mobile);
        field(BlitzerWarn.class, "alertFor").setLong(null, Long.MIN_VALUE);
        BlitzerDe.SPEEDING = 0;
        BlitzerDe.MUTED = Collections.singleton("51.4500,6.7040");
        DownloadTest.check("a muted mobile stays out", selected(hit) == works);
        BlitzerDe.MUTED = Collections.emptySet();
        BlitzerDe.CARD_KINDS &= ~(1 << BlitzerDe.G_MOBILE);
        DownloadTest.check("a disabled mobile stays out", selected(hit) == works);
        BlitzerDe.CARD_KINDS |= 1 << BlitzerDe.G_MOBILE;
        BlitzerDe.WARN_KINDS &= ~(1 << BlitzerDe.G_MOBILE);
        BlitzerDe.WARN_HAZARDS = 1 << 6;
        DownloadTest.check("a silent mobile cannot suppress an audible works warning", selected(hit) == works);
        BlitzerDe.WARN_HAZARDS = 0;
        DownloadTest.check("a silent mobile still outranks silent works", selected(hit) == mobile);
        BlitzerDe.WARN_KINDS |= 1 << BlitzerDe.G_MOBILE;
        field(Gps.class, "resumed").setInt(null, 0);
        DownloadTest.check("background keeps distance order", selected(hit) == works);
        field(Gps.class, "resumed").setInt(null, 1);
        cams.put(13L, new BlitzerDe.Cam(13, 51.45, 6.703, "closure", 0, 0, true, "", 108));
        along.put(13L, 220.0);
        DownloadTest.check("never jump over a nearer closure", selected(hit) == works);
        along.put(13L, 70.0);
        DownloadTest.check("the nearest closure stays first", selected(hit) == cams.get(13L));
        along.remove(13L);
        BlitzerDe.ROUTES = Arrays.asList(route, new BlitzerDe.Route(r.line.clone(), r.cum, r.segments,
                Collections.singletonMap(works.id, 130.0), cams));
        DownloadTest.check("no priority on an unconfirmed branch", selected(hit) == works);
        BlitzerDe.ROUTES = Collections.singletonList(route);
        along.put(mobile.id, 5.0);
        DownloadTest.check("a passed mobile stays out", selected(hit) == works);
        along.put(mobile.id, 270.0);
        cams.put(works.id, new BlitzerDe.Cam(works.id, 51.45, 6.702, "22", 0, 0, true, "", 102));
        cams.put(mobile.id, new BlitzerDe.Cam(mobile.id, 51.45, 6.704, "ts", 50, 0, true, "", BlitzerDe.G_TRAILER));
        DownloadTest.check("a trailer outranks temporary works", selected(hit) == cams.get(mobile.id));
        cams.put(mobile.id, new BlitzerDe.Cam(mobile.id, 51.45, 6.704, "4", 0, 0, true, "", BlitzerDe.G_POLICE));
        DownloadTest.check("a police check outranks temporary works", selected(hit) == cams.get(mobile.id));
        cams.put(mobile.id, mobile);
        cams.put(works.id, new BlitzerDe.Cam(works.id, 51.45, 6.702, "vwd", 0, 0, true, "", 109, "Bauarbeiten"));
        DownloadTest.check("roadworks from a traffic message use the same priority", selected(hit) == mobile);
        cams.put(works.id, new BlitzerDe.Cam(works.id, 51.45, 6.702, "vwd", 0, 0, true, "", 109, "Unfall an der Baustelle"));
        DownloadTest.check("a crash at roadworks is still a crash", selected(hit) == cams.get(works.id));
    }
}
