package io.github.tro123n.blitzer;

import java.io.*;
import java.util.*;
import java.time.LocalDate;
import static io.github.tro123n.blitzer.BlitzerDe.t;

/** Immutable daily summaries. Build off the UI thread, retain no individual coordinates. */
final class RadarDays {
    final int count;
    final String history, comparison;
    RadarDays(NavigableMap<Integer,double[]> rows, int offset, int today) {
        int n=0, peak=1;
        double[][] weeks=new double[2][3];
        for(double[] row:rows.values()) peak=Math.max(peak,(int)row[offset]);
        StringBuilder text=new StringBuilder();
        for(Map.Entry<Integer,double[]> entry:rows.descendingMap().entrySet()) {
            double[] v=entry.getValue();
            int age=today-entry.getKey();
            if(age<0 || age>RadarModel.RETAIN || (v[offset]==0 && v[offset+1]==0)) continue;
            n++;
            if(age>=1 && age<=14) {
                for(int i=0;i<3;i++) weeks[(age-1)/7][i]+=v[offset+2+i];
            }
            LocalDate date=LocalDate.ofEpochDay(entry.getKey());
            int bars=(int)Math.ceil(10*v[offset]/peak);
            text.append(String.format(Locale.GERMANY,"%02d.%02d.%04d   %d / %d   %s%n",
                    date.getDayOfMonth(),date.getMonthValue(),date.getYear(),(int)v[offset],(int)v[offset+1],
                    "▮▮▮▮▮▮▮▮▮▮".substring(0,bars)));
        }
        count=n;
        history=text.toString();
        comparison=week(weeks[0])+"\n"+week(weeks[1]);
    }
    private static String week(double[] v) {
        if(v[0]<100) return t("Lernphase","Learning")+" · "+(int)v[0]+" / 100";
        return String.format(Locale.GERMANY,"%.4f / %.4f  (n=%d)",v[1]/v[0],v[2]/v[0],(int)v[0]);
    }
    static RadarDays[] read(byte[] raw,long now) throws IOException {
        TreeMap<Integer,double[]> rows=new TreeMap<>();
        int today=RadarModel.day(now);
        try(BufferedReader in=new BufferedReader(new InputStreamReader(new ByteArrayInputStream(raw),"UTF-8"))) {
            if(!"day,sites,windows,checks,loss,base,du_sites,du_windows,du_checks,du_loss,du_base".equals(in.readLine()))
                throw new IOException("daily schema");
            for(String line;(line=in.readLine())!=null;) {
                String[] parts=line.split(",");
                if(parts.length!=11) throw new IOException("daily row");
                int day=Integer.parseInt(parts[0]);
                double[] values=new double[10];
                for(int i=0;i<10;i++) {
                    double x=Double.parseDouble(parts[i+1]);
                    if(!(x>=0 && x<=10000000)) throw new IOException("daily value");
                    values[i]=x;
                }
                if(day>today || rows.put(day,values)!=null || rows.size()>732) throw new IOException("daily date");
            }
        } catch(NumberFormatException e) {throw new IOException(e);}
        return new RadarDays[]{new RadarDays(rows,5,today),new RadarDays(rows,0,today)};
    }
}
