package org.bookorbitlegacy;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReadingTimeTest {
    private static String repeat(char c,int n) {
        char[] chars=new char[n];
        Arrays.fill(chars,c);
        return new String(chars);
    }

    @Test public void utf8BytesFromUtf16Positions() throws Exception {
        String text=repeat('я',255)+"\ud83d\udcda"+"漢字, мир!\n"+repeat('a',505);
        ReadingTime time=new ReadingTime(text);
        for (int i=0;i<=text.length();i++) {
            if (i<text.length() && Character.isLowSurrogate(text.charAt(i))) continue;
            assertEquals(text.substring(i).getBytes("UTF-8").length,time.remaining(i));
        }
        assertEquals(time.remaining(0),time.remaining(-1));
        assertEquals(0,time.remaining(text.length()+1));
        assertEquals(0,new ReadingTime("").remaining(0));
    }

    @Test public void noFalseChapterInPrefaceAndNoLostFinalChapter() {
        ReadingTime time=new ReadingTime(repeat('а',4000));
        List<Fb2.Chapter> chapters=Arrays.asList(new Fb2.Chapter("I",800),
                new Fb2.Chapter("II",2400),new Fb2.Chapter("II.1",2400));
        assertEquals("",time.chapter(Collections.<Fb2.Chapter>emptyList(),800));
        assertEquals("",time.chapter(chapters,0));
        assertEquals("≈ 2 мин",time.chapter(chapters,800));
        assertEquals("≈ 4 мин",time.book(800));
        assertEquals("< 1 мин",time.chapter(chapters,2399));
        assertEquals("≈ 2 мин",time.chapter(chapters,2400));
        assertEquals("0 мин",time.book(4000));
    }

    @Test public void roundingAndCarry() {
        assertEquals("< 1 мин",ReadingTime.format(1599));
        assertEquals("≈ 1 мин",ReadingTime.format(1600));
        assertEquals("≈ 2 мин",ReadingTime.format(2400));
        assertEquals("≈ 1 ч",ReadingTime.format(59*1600+800));
        assertEquals("≈ 2 ч",ReadingTime.format(120*1600-1));
        assertEquals("≈ 2 ч 4 мин",ReadingTime.format(124*1600));
    }
}
