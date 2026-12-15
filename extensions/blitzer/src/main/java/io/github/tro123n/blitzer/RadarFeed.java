package io.github.tro123n.blitzer;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** A daily forecast, not a historical dump. All six periods are scored before today's outcomes. */
final class RadarFeed {
    static final int MAX_POINTS=30000;
    static final class Point {
        final double lat, lon;
        final int heading, events, windows, level, percent;
        Point(double lat,double lon,int heading,int events,int windows,int level,int percent) {
            this.lat=lat;this.lon=lon;this.heading=heading;this.events=events;
            this.windows=windows;this.level=level;this.percent=percent;
        }
    }
    static Point point(RadarModel m,RadarModel.Site s,int day,int slot) {
        if (day-RadarModel.day(s.last)>90 || s.history.size()<9) return null;
        RadarModel.Score f=RadarModel.score(s,day,slot,m.blend());
        if(f.level()==0) return null;
        int bin=Math.min(9,(int)(10*f.chance));
        // Numerical estimates need both sufficient local support and prior calibration in this risk band.
        boolean calibrated=m.predicted[bin]>=100 &&
                Math.abs(m.probability[bin]-m.observed[bin])<=.05*m.predicted[bin];
        int percent=f.numeric() && calibrated ? Math.max(5,Math.min(95,5*(int)Math.round(20*f.chance))) : 0;
        return new Point(s.lat,s.lon,s.heading,f.events,f.windows,f.level(),percent);
    }
    static void export(RadarModel m,long at,OutputStream raw) throws IOException {
        int day=RadarModel.day(at);
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(raw)))) {
            out.writeInt(RadarModel.FEED); out.writeLong(at);
            for(int i=0;i<6;i++) {
                ArrayList<Point> points=new ArrayList<>();
                for(List<RadarModel.Site> list:m.cells.values()) for(RadarModel.Site s:list) {
                    Point p=point(m,s,day,i);
                    if(p!=null) points.add(p);
                }
                if(points.size()>MAX_POINTS) throw new IOException("forecast capacity");
                out.writeInt(points.size());
                for(Point p:points) {
                    out.writeInt((int)Math.round(p.lat*100000)); out.writeInt((int)Math.round(p.lon*100000));
                    out.writeShort(p.heading);out.writeShort(p.events);out.writeShort(p.windows);
                    out.writeByte(p.level);out.writeByte(p.percent);
                }
            }
        }
    }
    static final class Batch {
        final long at;
        final List<List<Point>> slots=new ArrayList<>();
        Batch(long at){this.at=at;}
        List<Point> current(long now) {
            return RadarModel.day(at)==RadarModel.day(now) && now>=at-300000L ?
                    slots.get(RadarModel.slot(now)) : Collections.emptyList();
        }
    }
    static Batch parse(InputStream raw,long now) throws IOException {
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)))) {
            if(in.readInt()!=RadarModel.FEED) throw new IOException("forecast schema");
            long at=in.readLong();
            if(at>now+300000L || RadarModel.day(at)!=RadarModel.day(now)) throw new IOException("forecast date");
            Batch batch=new Batch(at);
            for(int i=0;i<6;i++) {
                List<Point> points=new ArrayList<>();
                for(int n=RadarModel.count(in,MAX_POINTS);n>0;n--) {
                    double y=in.readInt()/100000.0,x=in.readInt()/100000.0;
                    int h=in.readShort(),e=in.readShort(),w=in.readShort(),l=in.readUnsignedByte(),p=in.readUnsignedByte();
                    if(!RadarModel.valid(y,x) || h< -1 || h>359 || e<3 || e>730 || w<4 || w>730
                            || l<1 || l>3 || p>95 || p%5!=0 || (p!=0 && (w<28 || e<5)))
                        throw new IOException("invalid forecast");
                    points.add(new Point(y,x,h,e,w,l,p));
                }
                batch.slots.add(Collections.unmodifiableList(points));
            }
            if(in.read()!=-1) throw new IOException("forecast trailing data");
            return batch;
        }
    }
}
