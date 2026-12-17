package io.github.tro123n.blitzer;

import static io.github.tro123n.blitzer.DownloadTest.check;

/** Geometry, evidence and freshness, independent of the particular Maps layout. */
public final class RadarRouteTest {
    private static RadarFeed.Point point(double ahead, double cross, int heading, int windows, int percent) {
        return new RadarFeed.Point(51.5+ahead/110540,6.7+cross/(111320*Math.cos(Math.toRadians(51.5))),
                heading,25,windows,2,percent,20000,2,12,0b101101,0xfffffffL,true);
    }
    public static void main(String[] args) {
        BlitzerDe.Route north=BlitzerDe.lineRoute(new double[]{51.5,6.7,51.505,6.7,51.52,6.7});
        RadarFeed.Point p=point(650,4,0,50,25);
        double along=RadarRoute.match(north,100,p,true);
        check("along route, not distance from route origin",Math.abs(along-650)<2);
        check("parallel road hidden",RadarRoute.match(north,100,point(650,24,0,50,25),true)<0);
        check("opposite and perpendicular headings hidden",
                RadarRoute.match(north,100,point(650,4,182,50,25),true)<0 &&
                RadarRoute.match(north,100,point(650,4,90,50,25),true)<0);
        check("known same direction across 360 degrees",
                RadarRoute.match(north,100,point(650,4,334,50,25),true)>0);
        check("passed spot never snaps to next segment",RadarRoute.match(north,550,point(545,0,0,50,25),true)<0);
        check("different threshold stays optional",RadarRoute.match(north,100,point(650,0,180,50,25),false)>0);
        check("historical hint limited to next kilometre",
                RadarRoute.match(north,100,point(1104,0,-1,50,25),true)<0 &&
                RadarRoute.match(north,100,point(1097,0,-1,50,25),true)>0);
        check("no forecast on unobserved route",RadarRoute.match(north,-1,p,true)<0);
        RadarRoute.Track tracked=new RadarRoute.Track(north,100);
        check("accurate northbound GPS fix on route",
                tracked.follows(51.5+100.0/110540,6.7,359) && tracked.follows(51.5+100.0/110540,6.7,Double.NaN));
        check("no history while driving away, beside the route or at an outdated progress",
                !tracked.follows(51.5+100.0/110540,6.7,180) && !tracked.follows(51.5+100.0/110540,6.7006,0)
                && !tracked.follows(51.5+200.0/110540,6.7,0) && !tracked.follows(Double.NaN,6.7,0));
        BlitzerDe.Route fork=BlitzerDe.lineRoute(new double[]{51.5,6.7,51.503,6.7,51.503,6.71});
        java.util.List<BlitzerDe.Route> possibilities=java.util.Arrays.asList(north,fork);
        RadarRoute.Track unclear=new RadarRoute.Track(possibilities,new double[]{100,100},0);
        check("no hint for one branch until we know the chosen route", unclear.common(p,true)<0 &&
                unclear.common(point(260,0,0,50,25),true)>0 &&
                new RadarRoute.Track(possibilities,new double[]{100,-1},0).common(p,true)>0);
        RadarRoute.Hint hint=new RadarRoute.Hint(north,p,along,5000);
        check("distance follows progress",hint.distance(north,300,5500)==350);
        check("hint expires after passing, reroute, stale or future fix",hint.distance(north,650,5500)<0 &&
                hint.distance(null,200,5200)<0 && hint.distance(north,250,8900)<0 && hint.distance(north,200,4950)<0);
        check("evidence volume wins over a higher percent",RadarRoute.prefer(p,point(650,0,0,29,60)));
        check("zoom and opt-out never imply unverified percentages",
                RadarMarker.label(p,14,true).isEmpty() && RadarMarker.label(p,16,true).equals("25% · 4/60")
                && RadarMarker.label(p,16,false).equals("4/60")
                && RadarMarker.label(point(650,0,-1,5,0),17,true).equals("4/60"));
        RadarMarker left=new RadarMarker(p,200,300,"25%",-40);
        check("flipped marker hit test",left.touch(167,300,1)==0 && left.touch(234,300,1)==Float.MAX_VALUE);
        check("default collapse horizon is one kilometre even at speed",
                CardDynamics.horizon(true,false,3000)==1000 && CardDynamics.horizon(true,false,300)==1000);
        check("respect chosen preview and explicit collapse opt-out",
                CardDynamics.horizon(true,true,3000)==3000 && CardDynamics.horizon(false,false,2500)==2500);
        if(DownloadTest.fails>0) System.exit(1);
        System.out.println("ALL PASSED");
    }
}
