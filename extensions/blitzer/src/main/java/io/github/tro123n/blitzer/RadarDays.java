package io.github.tro123n.blitzer;

import java.io.*;
import java.util.*;

/** Immutable per-area snapshot. Berlin calendar days are independent of device time and DST. */
final class RadarDays {
    static final class Day {
        // A site may be reported outside the sampled area. These are separate counts, not a ratio.
        final int sites, windows;
        private final long checks;
        private final double loss, baseLoss;

        private Day(double[] row,int offset) {
            sites=(int)row[offset];
            windows=(int)row[offset+1];
            checks=(long)row[offset+2];
            loss=row[offset+3];
            baseLoss=row[offset+4];
        }
    }

    static final class Week {
        static final int MIN_CHECKS=100;
        final long checks;
        final double brier, base;

        private Week(long checks,double loss,double baseLoss) {
            this.checks=checks;
            brier=checks==0 ? 0 : loss/checks;
            base=checks==0 ? 0 : baseLoss/checks;
        }

        boolean ready() { return checks>=MIN_CHECKS; }
    }

    final int count, earliestDay, latestDay;
    private final Day[] recent=new Day[RadarModel.RETAIN+1];
    private final int today;

    RadarDays(NavigableMap<Integer,double[]> rows,int offset,int today) {
        this.today=today;
        int n=0, first=0, last=0;
        for(Map.Entry<Integer,double[]> entry:rows.entrySet()) {
            int date=entry.getKey();
            double[] v=entry.getValue();
            if(date>today || date<today-RadarModel.RETAIN || (v[offset]==0 && v[offset+1]==0)) continue;
            recent[today-date]=new Day(v,offset);
            if(n==0 || date<first) first=date;
            if(n==0 || date>last) last=date;
            n++;
        }
        count=n;
        earliestDay=n==0 ? -1 : first;
        latestDay=n==0 ? -1 : last;
    }

    /** Null denotes missing coverage. Zero sites with observed windows is a real observation. */
    Day day(int date) {
        return date>today || date<today-RadarModel.RETAIN ? null : recent[today-date];
    }

    /** Seven consecutive calendar days ending on lastDay, weighted by individual checks.
     * Gaps do not pull in earlier dates. The UI can move this range at midnight without a download. */
    Week week(int lastDay) {
        long checks=0;
        double loss=0, baseLoss=0;
        for(int i=0;i<7;i++) {
            Day d=day(lastDay-i);
            if(d==null) continue;
            checks+=d.checks;
            loss+=d.loss;
            baseLoss+=d.baseLoss;
        }
        return new Week(checks,loss,baseLoss);
    }

    static RadarDays[] read(byte[] raw,long now) throws IOException {
        TreeMap<Integer,double[]> rows=new TreeMap<>();
        int today=RadarModel.day(now);
        try(BufferedReader in=new BufferedReader(new InputStreamReader(new ByteArrayInputStream(raw),"UTF-8"))) {
            if(!"day,sites,windows,checks,loss,base,du_sites,du_windows,du_checks,du_loss,du_base".equals(in.readLine()))
                throw new IOException("daily schema");
            for(String line;(line=in.readLine())!=null;) {
                String[] parts=line.split(",",-1);
                if(parts.length!=11) throw new IOException("daily row");
                int day=Integer.parseInt(parts[0]);
                double[] values=new double[10];
                for(int i=0;i<10;i++) values[i]=Double.parseDouble(parts[i+1]);
                RadarModel.validateDay(values);
                if(day<=0 || day>today || rows.put(day,values)!=null || rows.size()>RadarModel.RETAIN+2) throw new IOException("daily date");
            }
        } catch(NumberFormatException e) {throw new IOException(e);}
        rows.headMap(today-RadarModel.RETAIN).clear();
        return new RadarDays[]{new RadarDays(rows,5,today),new RadarDays(rows,0,today)};
    }
}
