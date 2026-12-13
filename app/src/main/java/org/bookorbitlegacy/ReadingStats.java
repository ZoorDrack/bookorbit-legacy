package org.bookorbitlegacy;

import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

/** Profile statistics returned by BookOrbit. Never mix pending local session data into totals. */
final class ReadingStats {
    static final class Books {
        final int reading,finished;
        Books(JSONObject data) throws JSONException {
            reading=count(data,"inProgressBooks");
            finished=count(data,"completedBooks");
        }
    }

    static final class Bucket {
        final String label;
        long seconds,sessions;
        Bucket(String label) { this.label=label; }
    }

    static final class Period {
        final ArrayList<Bucket> rows=new ArrayList<>();
        long seconds,sessions,max;
        int active;
    }

    private final Map<String,Bucket> days=new HashMap<>();
    private final Calendar today;

    ReadingStats(JSONArray input,Calendar today) throws JSONException {
        this.today=(Calendar)today.clone();
        SimpleDateFormat iso=format("yyyy-MM-dd",Locale.US);
        iso.setLenient(false);
        for (int i=0;i<input.length();i++) {
            JSONObject item=input.getJSONObject(i);
            String key=item.getString("day");
            if (key.length()!=10 || days.containsKey(key)) throw new JSONException("Invalid reading day");
            try {
                if (!iso.format(iso.parse(key)).equals(key)) throw new JSONException("Invalid date");
            } catch (java.text.ParseException invalid) { throw new JSONException("Invalid reading day"); }
            Bucket day=new Bucket(key);
            day.seconds=count(item,"readingSeconds");
            day.sessions=count(item,"eventsCount");
            days.put(key,day);
        }
    }

    private static int count(JSONObject data,String key) throws JSONException {
        long value=data.getLong(key);
        if (value<0 || value>Integer.MAX_VALUE) throw new JSONException("Invalid count");
        return (int)value;
    }

    private SimpleDateFormat format(String pattern,Locale locale) {
        SimpleDateFormat format=new SimpleDateFormat(pattern,locale);
        format.setTimeZone(today.getTimeZone());
        return format;
    }

    Period period(int length) {
        Calendar cursor=(Calendar)today.clone();
        SimpleDateFormat iso=format("yyyy-MM-dd",Locale.US);
        boolean monthly=length>30;
        SimpleDateFormat label=format(monthly ? "MMM yyyy" : "d MMM",new Locale("ru"));
        Period period=new Period();
        Bucket row=null;
        int previous=-1;
        for (int i=0;i<length;i++,cursor.add(Calendar.DATE,-1)) {
            int month=cursor.get(Calendar.MONTH);
            if (!monthly || previous!=month) {
                row=new Bucket(!monthly && i==0 ? "Сегодня" : label.format(cursor.getTime()));
                period.rows.add(row);
                previous=month;
            }
            Bucket day=days.get(iso.format(cursor.getTime()));
            if (day==null) continue;
            if (day.seconds>0 || day.sessions>0) period.active++;
            period.seconds+=day.seconds;
            period.sessions+=day.sessions;
            row.seconds+=day.seconds;
            row.sessions+=day.sessions;
            period.max=Math.max(period.max,row.seconds);
        }
        return period;
    }

    static String duration(long seconds) {
        if (seconds==0) return "0 мин";
        if (seconds<60) return "< 1 мин";
        long minutes=seconds/60;
        if (minutes<60) return minutes+" мин";
        return minutes/60+" ч"+(minutes%60==0 ? "" : " "+minutes%60+" мин");
    }
}
