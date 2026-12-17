package io.github.tro123n.blitzer;

import java.util.List;

/** A historical hint is intentionally harder to put on a route than a reported camera. */
final class RadarRoute {
    static final int RANGE = 1000;
    private RadarRoute() {}

    /** One GPS fix, including all route alternatives the trip could still be following.
     * Both lists are produced once per fix. No map projection or Activity reference is retained. */
    static final class Track {
        final BlitzerDe.Route route;
        final double here;
        private final List<BlitzerDe.Route> candidates;
        private final double[] progress;
        private final int first;

        Track(List<BlitzerDe.Route> routes, double[] positions, int selected) {
            candidates=routes;
            progress=positions;
            first=selected;
            route=routes.get(selected);
            here=positions[selected];
        }

        Track(BlitzerDe.Route r,double at) {
            this(java.util.Collections.singletonList(r),new double[]{at},0);
        }

        /** Check the actual segment at the matched progress. A valid fix beside a parallel
         * street or on the return leg of a loop is insufficient evidence for a forecast. */
        boolean follows(double lat,double lon,double heading) {
            if(!RadarModel.valid(lat,lon) || !(here>=0) || route==null || route.cum.length<2 ||
                    !(here<=route.cum[route.cum.length-1])) return false;
            int lo=0, hi=route.cum.length-1;
            while(hi-lo>1) {
                int mid=(lo+hi)>>>1;
                if(route.cum[mid]<=here) lo=mid;
                else hi=mid;
            }
            double[] p=BlitzerDe.onSegment(lat,lon,route.line,route.cum,2*lo);
            if(!(p[0]<=30) || !(Math.abs(p[1]-here)<=35)) return false;
            return Double.isNaN(heading) || Roads.turn(heading,BlitzerWarn.bearingAt(route,here))<=75;
        }

        double common(RadarFeed.Point p,boolean direction) {
            double at=match(route,here,p,direction);
            if(at<0) return -1;
            for(int i=0;i<progress.length;i++) {
                if(i==first || !(progress[i]>=0)) continue;
                double other=match(candidates.get(i),progress[i],p,direction);
                if(other<0 || Math.abs((other-progress[i])-(at-here))>80) return -1;
            }
            return at;
        }
    }

    static final class Hint {
        final BlitzerDe.Route route;
        final RadarFeed.Point point;
        final double along;
        final long created;
        Hint(BlitzerDe.Route route, RadarFeed.Point point, double along, long created) {
            this.route=route; this.point=point; this.along=along; this.created=created;
        }

        /** Revalidate at display time. Stale frames, reroutes and passed points never linger. */
        int distance(BlitzerDe.Route current, double here, long now) {
            double remaining=along-here;
            if(current!=route || !(here>=0 && remaining>=5 && remaining<=RANGE)
                    || now<created || now-created>3200) return -1;
            return (int)Math.round(remaining);
        }
    }

    static double match(BlitzerDe.Route r, double here, RadarFeed.Point point, boolean direction) {
        if(r==null || !(here>=0)) return -1;
        List<Integer> near=r.segments.get(BlitzerDe.tile(point.lat,point.lon));
        if(near==null) return -1;
        double best=Double.MAX_VALUE, along=-1;
        for(int i:near) {
            // Include the past segment. Snapping a passed spot to the start of the next
            // segment would otherwise resurrect it just before a turn.
            if(r.cum[i/2+1]<here-50 || r.cum[i/2]>here+RANGE+20) continue;
            double[] p=BlitzerDe.onSegment(point.lat,point.lon,r.line,r.cum,i);
            if(p[0]<best) { best=p[0]; along=p[1]; }
        }
        if(best>18 || along-here<5 || along-here>RANGE) return -1;
        if(direction && point.heading>=0) {
            double travel=BlitzerWarn.bearingAt(r,along);
            if(Double.isNaN(travel) || Roads.turn(travel,point.heading)>60) return -1;
        }
        return along;
    }

    /** Overlapping local and central data can originate from the same observation.
     * Pick one source by evidence volume, never add counts or choose the bigger percentage. */
    static boolean prefer(RadarFeed.Point p, RadarFeed.Point other) {
        if(p.history()!=other.history()) return p.history();
        if(p.windows!=other.windows) return p.windows>other.windows;
        if(p.observed()!=other.observed()) return p.observed()>other.observed();
        return !p.shared && other.shared;
    }
}
