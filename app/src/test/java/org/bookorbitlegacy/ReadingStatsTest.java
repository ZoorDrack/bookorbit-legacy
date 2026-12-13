package org.bookorbitlegacy;

import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReadingStatsTest {
    private final Calendar now=new GregorianCalendar(2024,Calendar.MARCH,2);

    private JSONObject row(String day,int seconds,int sessions) throws Exception {
        return new JSONObject().put("day",day).put("readingSeconds",seconds).put("eventsCount",sessions);
    }

    @Test public void sparseDaysAndLeapYear() throws Exception {
        JSONArray days=new JSONArray().put(row("2024-02-24",600,1)).put(row("2024-02-25",61,2))
                .put(row("2024-02-29",3599,1)).put(row("2024-03-02",1,1))
                .put(row("2024-03-03",9000,3));
        ReadingStats stats=new ReadingStats(days,now);
        ReadingStats.Period week=stats.period(7);
        assertEquals(7,week.rows.size());
        assertEquals(3661,week.seconds);
        assertEquals(4,week.sessions);
        assertEquals(3,week.active);
        assertEquals(0,week.rows.get(1).seconds);
        assertEquals("1 ч 1 мин",ReadingStats.duration(week.seconds));
        assertEquals(4261,stats.period(30).seconds);
        assertEquals(4260,stats.period(365).rows.get(1).seconds);
        assertEquals(0,new ReadingStats(new JSONArray(),now).period(7).active);
        assertEquals("< 1 мин",ReadingStats.duration(1));
    }

    @Test(expected=JSONException.class) public void missingSessionDataIsNotZero() throws Exception {
        new ReadingStats(new JSONArray().put(new JSONObject().put("day","2024-03-02")),now);
    }

    @Test(expected=JSONException.class) public void noDoubleCounting() throws Exception {
        JSONObject item=row("2024-03-02",500,1);
        new ReadingStats(new JSONArray().put(item).put(item),now);
    }

    @Test public void applicationColorsFollowOnlyAppChoiceAndSystem() {
        int yes=android.content.res.Configuration.UI_MODE_NIGHT_YES;
        int no=android.content.res.Configuration.UI_MODE_NIGHT_NO;
        assertTrue(AppColors.resolve(AppColors.SYSTEM,yes).dark);
        assertFalse(AppColors.resolve(AppColors.SYSTEM,no).dark);
        assertFalse(AppColors.resolve(AppColors.SYSTEM,0).dark);
        assertFalse(AppColors.resolve(AppColors.LIGHT,yes).dark);
        assertTrue(AppColors.resolve(AppColors.DARK,no).dark);
    }
}
