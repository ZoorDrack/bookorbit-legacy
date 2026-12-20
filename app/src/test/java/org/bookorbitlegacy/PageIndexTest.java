package org.bookorbitlegacy;

import java.util.concurrent.CancellationException;
import org.junit.Test;
import static org.junit.Assert.*;

public class PageIndexTest {
    @Test public void actualBreaksIncludeShortChaptersAndTheLastPartialScreen() {
        int[] starts={0,6,26,27,84,135,301,302,303,417,520};
        PageIndex pages=new PageIndex(520,at -> starts[java.util.Arrays.binarySearch(starts,at)+1]);
        assertEquals(10,pages.total);
        for (int page=0;page<pages.total;page++) {
            PageIndex.Block block=pages.block(starts[page]);
            for (int i=starts[page];i<starts[page+1];i++) assertEquals(page+1,block.number(i));
        }
        assertEquals(0,pages.block(0).number(303));
        assertEquals(0,pages.block(303).number(302));
        assertEquals(1,new PageIndex(12,at -> 12).block(11).number(11));
    }

    @Test public void sparseIndexCompactsWithoutRoundingThePageNumber() {
        int[] measures={0};
        PageIndex pages=new PageIndex(300002,at -> {
            measures[0]++;
            return Math.min(300002,at+3);
        });
        assertEquals(100001,pages.total);
        for (int at:new int[]{0,2,3,49152,65537,110000,299999,300001}) {
            measures[0]=0;
            assertEquals(at/3+1,pages.block(at).number(at));
            assertTrue(measures[0]<64);
        }
    }

    @Test(expected=IllegalStateException.class)
    public void brokenMeasurementCannotSpinForever() {
        new PageIndex(10,at -> at);
    }

    @Test(expected=CancellationException.class)
    public void stopBetweenPagesWhenReaderCloses() {
        try {
            new PageIndex(100,at -> {
                if (at==3) Thread.currentThread().interrupt();
                assertTrue(at<=3);
                return at+1;
            });
        } finally { Thread.interrupted(); }
    }

    @Test public void batteryUsesSystemScaleAndHandlesMissingValues() {
        assertEquals(0,ReaderFooter.batteryPercent(0,100));
        assertEquals(38,ReaderFooter.batteryPercent(3,8));
        assertEquals(100,ReaderFooter.batteryPercent(255,255));
        assertEquals(-1,ReaderFooter.batteryPercent(-1,100));
        assertEquals(-1,ReaderFooter.batteryPercent(9,8));
        assertEquals(-1,ReaderFooter.batteryPercent(0,0));
    }

    @Test public void progressChoiceKeepsPercentagesAndCountsDistinct() {
        ReaderStyle style=new ReaderStyle();
        assertEquals("12.34%",style.progressLabel("12.34%","13 из 100"));
        style.progressMode=ReaderStyle.PAGES;
        assertEquals("13 из 100",style.progressLabel("12.34%","13 из 100"));
        style.progressMode=ReaderStyle.BOTH;
        assertEquals("12.34% · 13 из 100",style.progressLabel("12.34%","13 из 100"));
        assertEquals("12.34%",style.progressLabel("12.34%",""));
    }
}
