package io.github.tro123n.blitzer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.GZIPOutputStream;

/** Public publisher and manual device export share the same cut-off and table.
 * No IDs, street names or hashes, query coordinates, exact times or current day.
 * Monthly rows contain precise site locations. Daily totals carry no locations. */
final class RadarHistory {
    private static final class Place {
        final double lat,lon;
        final int heading;
        final RadarModel.History history;
        Place(RadarModel.Site s,boolean detach) {
            lat=s.lat;lon=s.lon;heading=s.heading;
            history=detach?s.history.copy():s.history;
        }
    }

    private final int today;
    private final List<Place> places=new ArrayList<>();
    private final StringBuilder daily=new StringBuilder();
    private int dailyRows;

    private RadarHistory(RadarModel m,int day,boolean monthly,boolean detach) {
        today=day;
        if(!monthly) {
            daily.append("date,sites,observed_windows,checks,brier,baseline_brier\n");
            for(Map.Entry<Integer,double[]> entry:m.days.subMap(day-RadarModel.RETAIN,true,day,false).entrySet()) {
                double[] row=entry.getValue();
                if(row[0]==0 && row[1]==0) continue;
                daily.append(LocalDate.ofEpochDay(entry.getKey())).append(',').append((long)row[0])
                        .append(',').append((long)row[1]).append(',').append((long)row[2]).append(',');
                if(row[2]>0) daily.append(row[3]/row[2]);
                daily.append(',');
                if(row[2]>0) daily.append(row[4]/row[2]);
                daily.append('\n');
                dailyRows++;
            }
            return;
        }
        for(List<RadarModel.Site> list:m.cells.values()) for(RadarModel.Site site:list) {
            if(site.history.size()>=8 && RadarModel.score(site,day,0,0).recurring())
                places.add(new Place(site,detach));
        }
    }

    /** Device writer runs separately from the learner. Copy only eligible sites. */
    static RadarHistory snapshot(RadarModel m,int day,boolean monthly) {
        return new RadarHistory(m,day,monthly,true);
    }
    /** The publisher has exclusive access to an immutable model for this step. */
    static void publish(RadarModel m,int day,OutputStream out) throws IOException {
        new RadarHistory(m,day,true,false).write(out);
    }
    int size() {return daily.length()>0?dailyRows:places.size();}

    /** Consumes and closes the stream. */
    void write(OutputStream raw) throws IOException {
        if(daily.length()>0) {
            try(OutputStream out=raw){out.write(daily.toString().getBytes(StandardCharsets.UTF_8));}
            return;
        }
        places.sort(Comparator.comparingDouble((Place s)->s.lat)
                .thenComparingDouble(s->s.lon).thenComparingInt(s->s.heading));
        // Reuse a single calendar across all sites, including leap days and DST transitions.
        int start=today-RadarModel.RETAIN;
        String[] dates=new String[RadarModel.RETAIN];
        for(int i=0;i<dates.length;i++) dates[i]=LocalDate.ofEpochDay(start+i).toString();
        try(BufferedWriter out=new BufferedWriter(new OutputStreamWriter(
                new GZIPOutputStream(raw,16384), StandardCharsets.UTF_8))) {
            out.write("lat,lon,traffic_heading,month,covered_days,observed_windows,positive_windows,deployment_days,last_deployment");
            for(int i=0;i<24;i+=4) out.write(",samples_"+i+",reports_"+i);
            out.write(",covered_dates,positive_dates,deployment_dates\n");
            for(Place site:places) {
                String prefix=String.format(Locale.ROOT,"%.5f,%.5f,%d,",site.lat,site.lon,site.heading);
                RadarModel.History h=site.history;
                int i=0;
                while(i<h.size() && h.day(i)<start) i++;
                while(i<h.size() && h.day(i)<today) {
                    String month=dates[h.day(i)-start].substring(0,7);
                    int observed=0, windows=0, positives=0, deployments=0;
                    int[] counts=new int[12];
                    String last="";
                    StringJoiner covered=new StringJoiner("|"),positive=new StringJoiner("|"),deployed=new StringJoiner("|");
                    while(i<h.size() && h.day(i)<today) {
                        String date=dates[h.day(i)-start];
                        if(!date.startsWith(month)) break;
                        int mask=h.bits(i++);
                        if((mask&4096)!=0) {
                            deployments++;
                            last=date;
                            deployed.add(date);
                        }
                        if((mask&63)!=0) { observed++; covered.add(date); }
                        if((mask&(63<<6))!=0) positive.add(date);
                        for(int j=0;j<6;j++) {
                            if((mask&(1<<j))!=0) { counts[2*j]++; windows++; }
                            if((mask&(64<<j))!=0) { counts[2*j+1]++; positives++; }
                        }
                    }
                    if(observed==0 && deployments==0) continue;
                    out.write(prefix+month+","+observed+","+windows+","+positives+","+deployments+","+last);
                    for(int n:counts) out.write(","+n);
                    out.write(","+covered+","+positive+","+deployed+"\n");
                }
            }
        }
    }
}
