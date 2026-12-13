package org.bookorbitlegacy;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReadingPlaceTest {
    private final List<Fb2.Chapter> chapters = Arrays.asList(new Fb2.Chapter("I", 10),
            new Fb2.Chapter("II", 20), new Fb2.Chapter("III", 20), new Fb2.Chapter("IV", 90));

    @Test public void chapterBarTracksPrefaceAndRepeatedTitles() {
        assertEquals(-1, ReadingPlace.chapter(chapters, 5));
        assertEquals(500, ReadingPlace.chapterProgress(chapters, 5, 100));
        assertEquals(0, ReadingPlace.chapter(chapters, 19));
        assertEquals(900, ReadingPlace.chapterProgress(chapters, 19, 100));
        assertEquals(2, ReadingPlace.chapter(chapters, 20));
        assertEquals(0, ReadingPlace.chapterProgress(chapters, 20, 100));
        assertEquals(1000, ReadingPlace.chapterProgress(chapters, 100, 100));
    }

    @Test public void booksWithoutHeadingsAndLongChapters() {
        List<Fb2.Chapter> empty = Collections.emptyList();
        assertEquals(-1, ReadingPlace.chapter(empty, 0));
        assertEquals(750, ReadingPlace.chapterProgress(empty, 3145728, 4194304));
        assertEquals(1000, ReadingPlace.chapterProgress(chapters, 90, 90));
    }

    @Test public void centerIsIndependentOfOrientation() {
        assertTrue(ReadingPlace.center(160, 300, 320, 600));
        assertTrue(ReadingPlace.center(300, 160, 600, 320));
        assertFalse(ReadingPlace.center(18, 300, 320, 600));
        assertFalse(ReadingPlace.center(300, 300, 600, 320));
        assertFalse(ReadingPlace.center(0, 0, 0, 0));
    }

    @Test public void tapsSwipesAndMirrorDoNotOverlap() {
        assertEquals(1, ReadingPlace.pageGesture(301,0,0,320,36,true,false));
        assertEquals(-1, ReadingPlace.pageGesture(301,0,0,320,36,true,true));
        assertEquals(0, ReadingPlace.pageGesture(160,0,0,320,36,true,false));
        assertEquals(-1, ReadingPlace.pageGesture(15,0,0,320,36,true,false));
        assertEquals(1, ReadingPlace.pageGesture(15,-150,22,320,36,false,false));
        assertEquals(-1, ReadingPlace.pageGesture(15,-150,22,320,36,false,true));
        assertEquals(0, ReadingPlace.pageGesture(15,-150,170,320,36,false,false));
        assertEquals(0, ReadingPlace.pageGesture(15,-32,0,320,36,false,false));
    }
}
