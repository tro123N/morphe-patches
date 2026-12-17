package io.github.tro123n.blitzer;

import android.graphics.Bitmap;
import android.location.Location;

import java.util.LinkedHashMap;
import java.util.Map;

/** Navigation worker only. Positions always come from Maps, only the view of a model is cached. */
final class NavigationModels {
    private static final int STEP = 3, FULL = 48, SMALL = 1 << 20;
    private static final int[] NEARBY = {-STEP, STEP, -2*STEP, 2*STEP, -3*STEP, 3*STEP};
    // Keep the high-resolution cache under 10 MiB. Additional views on crowded maps get a 112 px mip level.
    private static Map<Integer, Bitmap> cache(int limit) {
        return new LinkedHashMap<Integer, Bitmap>(32, .75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<Integer, Bitmap> entry) {
                return size() > limit; // a previous UI frame can still own the bitmap
            }
        };
    }
    private final Map<Integer, Bitmap> large = cache(FULL), small = cache(112);
    private final java.util.LinkedHashSet<Integer> visible = new java.util.LinkedHashSet<>();
    private final java.util.LinkedHashSet<Integer> missing = new java.util.LinkedHashSet<>();
    private final java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>();
    private final java.util.concurrent.ExecutorService renderThread = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "blitzer-models");
        t.setDaemon(true);
        return t;
    });
    private final float[] point = new float[2];
    private StreetModels renderer;
    private double bearing;
    private int tilt, generation;
    private boolean drawing;
    volatile boolean pending;
    int count;

    synchronized void clear() {
        generation++;
        large.clear();
        small.clear();
        queue.clear();
        visible.clear();
        missing.clear();
        renderer = null;
        pending = false;
        count = 0;
    }

    static double travel() {
        Location fix = Gps.lastLocation();
        return FixPolicy.live(fix, android.os.SystemClock.elapsedRealtimeNanos())
                && fix.hasBearing() && fix.hasSpeed() && fix.getSpeed() >= 2.5f ? fix.getBearing() : Double.NaN;
    }

    /** Only an explicitly named traffic_heading field has this convention. A generic bearing
     * could just as well describe the lens, the person reporting it or a road segment. */
    static int heading(String value) {
        if (value == null || value.isEmpty()) return -1;
        String s = value.trim();
        if (!s.matches("[0-9]{1,3}(?:\\.[0-9]+)?")) return -1;
        double degrees = Double.parseDouble(s);
        return degrees <= 360 ? (int) Math.round(degrees) % 360 : -1;
    }

    private static final java.util.regex.Pattern BOTH = java.util.regex.Pattern.compile(
            "\\b(?:beide[nr]?\\s+(?:fahrt)?richtungen|beidseitig|both\\s+(?:ways|directions)|two-way|bidirectional)\\b",
            java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);

    // Interpret only explicit directions of traffic, never a town, a street number or a speed.
    private static final java.util.regex.Pattern HEADING = java.util.regex.Pattern.compile(
            "\\b(?:(?:fahrtrichtung|richtung|ri\\.|direction)\\s*[:=]?\\s*(\\p{L}+(?:-\\p{L}+)?|[0-9]{1,3}\\s*°)(?![\\p{L}0-9/-])"
            + "|(north|south|east|west)bound\\b)(?!\\s*(?:/|und\\b|and\\b))",
            java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
    static double reportedCourse(String words) {
        if (words == null || words.isEmpty() || BOTH.matcher(words).find()) return Double.NaN;
        java.util.regex.Matcher m = HEADING.matcher(words);
        if (!m.find()) return Double.NaN;
        String token = m.group(1) == null ? m.group(2) : m.group(1);
        if (m.find()) return Double.NaN;
        switch (token.toLowerCase(java.util.Locale.ROOT).replace("-", "")) {
            case "nord": case "norden": case "north": return 0;
            case "nordost": case "nordosten": case "northeast": case "no": return 45;
            case "ost": case "osten": case "east": case "o": return 90;
            case "südost": case "südosten": case "southeast": case "so": return 135;
            case "süd": case "süden": case "south": return 180;
            case "südwest": case "südwesten": case "southwest": return 225;
            case "west": case "westen": return 270;
            case "nordwest": case "nordwesten": case "northwest": return 315;
            default: return Roads.facing(token.replace("°", ""));
        }
    }

    /** Resolve explicit reports only. Never feed an inferred route or phone heading into Messradar. */
    static double reported(BlitzerDe.Cam c) {
        if (c.trafficHeading >= 0 && c.trafficHeading < 360) return c.trafficHeading;
        double found = Double.NaN;
        for (String words : new String[]{c.desc, c.note, c.where}) {
            if (words == null || words.isEmpty()) continue;
            if (BOTH.matcher(words).find()) return Double.NaN;
            double angle = reportedCourse(words);
            if (Double.isNaN(angle)) continue;
            if (Double.isFinite(found) && Roads.turn(found, angle) > 22.5) return Double.NaN;
            if (!Double.isFinite(found)) found = angle;
        }
        return found;
    }

    /** The front of the model faces -Y. Traffic travels in +Y, so only a lens axis needs inversion. */
    static double course(BlitzerDe.Cam c, Roads.Graph g, double route, double travel) {
        double heading = reported(c);
        if (Double.isFinite(heading)) return heading;
        double axis = Direction.axis(g, c);
        if (Double.isFinite(axis)) return (axis + 180) % 360;
        // A matched route describes the local road ahead, even at a bend. Do not silently
        // flip 180 degrees to a slightly nearer one-way street on the opposite carriageway.
        if (Double.isFinite(route)) return (route % 360 + 360) % 360;
        if (!Double.isFinite(travel)) travel = Double.NaN;
        if (g == null) return travel;
        double best = 35, course = travel;
        for (int s : g.near(c.lat, c.lng, 35)) {
            double distance = g.project(s, c.lat, c.lng)[0];
            if (distance >= 35) continue;
            boolean forward = Direction.ok(g, s, true), reverse = Direction.ok(g, s, false);
            if (!forward && !reverse) continue;
            double angle = g.bearing(g.segA[s], g.segB[s]);
            if (reverse && (!forward || (Double.isFinite(travel) && Roads.turn(travel, angle) > 90)))
                angle = (angle + 180) % 360;
            // Where roads cross, favour an aligned road only when it is similarly close.
            double score = distance + (Double.isFinite(travel) ? 10 * Roads.turn(travel, angle) / 180 : 0);
            if (score >= best) continue;
            course = angle;
            best = score;
        }
        return course;
    }

    static String degrees(double bearing) {
        return ((int) Math.round(bearing) % 360) + "°";
    }

    static String orientation(BlitzerDe.Cam c) {
        double heading = reported(c);
        if (Double.isFinite(heading))
            return BlitzerDe.f("Fahrtrichtung %s gemeldet", "Reported travel direction %s", degrees(heading));
        double axis = Direction.axis(Roads.graph(), c);
        if (Double.isFinite(axis))
            return BlitzerDe.f("Blickrichtung %s laut OSM", "Lens faces %s per OSM", degrees(axis));
        return BlitzerDe.t("Ausrichtung geschätzt", "Estimated orientation");
    }

    // Orthogonal component of the local map projection (screen Y increases downwards).
    // For a north-up map, east is (+s,0) and north is (0,-s*cos(tilt)).
    static double rotation(double ex, double ey, double nx, double ny) {
        return Math.toDegrees(Math.atan2(-ey-nx,ex-ny));
    }

    static double pitch(double ex, double ey, double nx, double ny) {
        double a = Math.hypot(ex-ny,ey+nx), b = Math.hypot(ex+ny,ey-nx);
        if (a <= b || a < 4) return Double.NaN;
        return Math.toDegrees(Math.acos((a-b)/(a+b)));
    }

    void begin(Object projection, double[] at, float sx, float sy) {
        pending = false;
        visible.clear();
        missing.clear();
        count = 0;
        BlitzerDe.View v = BlitzerDe.viewNow();
        bearing = v != null && !Float.isNaN(v.bearing) ? v.bearing : travel();
        if (Double.isNaN(bearing)) bearing = 0;
        double angle = v != null && !Float.isNaN(v.tilt) ? v.tilt : 52;
        if (at != null && Math.abs(at[0])<85 && Pins.screen(projection,at[0],at[1],point)) {
            float x = point[0], y = point[1];
            double step = Math.max(.00004,Math.min(.005,.00045*Math.pow(2,15-at[2])));
            if (Pins.screen(projection,at[0],at[1]+step/Math.cos(Math.toRadians(at[0])),point)) {
                double ex = (point[0]-x)*sx, ey = (point[1]-y)*sy;
                if (Pins.screen(projection,at[0]+step,at[1],point)) {
                    double nx = (point[0]-x)*sx, ny = (point[1]-y)*sy;
                    double pitch = pitch(ex,ey,nx,ny);
                    if (!Double.isNaN(pitch)) {
                        bearing = rotation(ex,ey,nx,ny);
                        angle = pitch;
                    }
                }
            }
        }
        // Keep a minimum view of the front even on the straight-down navigation map.
        tilt = 4 * (int)Math.round(Math.max(36,Math.min(72,angle))/4);
    }

    static int yaw(double course, double bearing) {
        if (!Double.isFinite(course) || !Double.isFinite(bearing)) return 15;
        double relative = Math.IEEEremainder(course-bearing,360);
        if (Math.abs(relative) <= 2) return 0; // keep the front steady across GPS jitter at north
        return (360 + STEP*(int)Math.round(relative/STEP))%360;
    }

    Bitmap view(int kind, double course) {
        int angle = yaw(course,bearing);
        // Keep the text-free faces of the double-sided warning signs legible when seen edge-on.
        if (kind == Icons.ICE || kind == Icons.FOG || kind == Icons.HAZARD)
            angle = (int) Math.round(54 * Math.sin(Math.toRadians(angle*2))/STEP) * STEP + 360;
        angle %= 360;
        int key = (kind*100+tilt)*360+angle;
        if (visible.size() >= FULL && !visible.contains(key)) key |= SMALL;
        visible.add(key);
        Bitmap image;
        synchronized (this) {
            Map<Integer,Bitmap> views = (key & SMALL) == 0 ? large : small;
            image = views.get(key);
            if (image == null) {
                missing.add(key);
                for (int delta : NEARBY) {
                    image = views.get(key-angle+(360+angle+delta)%360);
                    if (image != null) break;
                }
                if (image == null) image = views.get(key-4*360);
                if (image == null) image = views.get(key+4*360);
            }
        }
        if (image != null) count++;
        return image;
    }

    /** Replace obsolete requests rather than building up a backlog during a turn. */
    synchronized void finish() {
        queue.clear();
        queue.addAll(missing);
        if (!drawing && !queue.isEmpty()) {
            drawing = true;
            renderThread.execute(this::drain);
        }
    }

    private void drain() {
        for (;;) {
            int key, epoch;
            StreetModels mesh;
            synchronized (this) {
                if (queue.isEmpty()) {
                    drawing = false;
                    return;
                }
                key = queue.removeFirst();
                if (large.containsKey(key) || small.containsKey(key)) continue;
                epoch = generation;
                if (renderer == null) renderer = new StreetModels();
                mesh = renderer;
            }
            try {
                int id = key & ~SMALL;
                int[] rgb = mesh.render(id/36000, id%360, (id/360)%100);
                Bitmap image = Bitmap.createBitmap(rgb,StreetModels.SIZE,StreetModels.SIZE,Bitmap.Config.ARGB_8888);
                boolean reduced = (key & SMALL) != 0;
                if (reduced) image = Bitmap.createScaledBitmap(image,StreetModels.SIZE/2,StreetModels.SIZE/2,true);
                synchronized (this) {
                    if (epoch != generation) continue;
                    (reduced ? small : large).put(key,image);
                    pending = true;
                }
            } catch (RuntimeException problem) {
                BlitzerDe.log("navigation model: "+problem);
            }
        }
    }
}
