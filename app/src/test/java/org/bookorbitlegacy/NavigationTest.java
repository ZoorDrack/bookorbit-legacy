package org.bookorbitlegacy;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.util.*;
import org.junit.Test;
import org.kxml2.io.KXmlParser;
import static org.junit.Assert.*;

public class NavigationTest {
    private Fb2 parse(String body) throws Exception {
        String xml = "<FictionBook><body>" + body + "</body></FictionBook>";
        return Fb2.parse(new ByteArrayInputStream(xml.getBytes("UTF-8")), new KXmlParser());
    }

    @Test public void nestedSectionsKeepTextAndCfi() throws Exception {
        Fb2 book = parse("<section><title><p>I</p></title><p>До</p>"
                + "<section><title><p>А</p></title><p>Ёж😀</p></section></section>"
                + "<section><title><p>II</p></title></section>");
        assertEquals("I\nДо\nА\nЁж😀\nII\n",book.text);
        assertEquals(0,book.chapters.get(0).level);
        assertEquals(1,book.chapters.get(1).level);
        assertEquals(0,book.chapters.get(2).level);
        int hit = Navigation.find(book.text,"ёж",0).get(0);
        assertEquals(1,ReadingPlace.chapter(book.chapters,hit));
        String cfi = book.positions.encode(hit,book.text);
        assertNotNull(cfi);
        assertEquals(hit,book.positions.resolve(cfi,book.text));
    }

    @Test public void batchesHaveNoDuplicatesOrMissingMatches() {
        char[] repeated = new char[100];
        Arrays.fill(repeated,'я');
        String source = new String(repeated);
        List<Integer> all = new ArrayList<>();
        int from = 0;
        while (true) {
            List<Integer> hits = Navigation.find(source,"ЯяЯ",from);
            assertTrue(hits.size() <= Navigation.BATCH + 1);
            all.addAll(hits.subList(0,Math.min(Navigation.BATCH,hits.size())));
            if (hits.size() <= Navigation.BATCH) break;
            from = hits.get(Navigation.BATCH);
        }
        assertEquals(98,all.size());
        for (int i=0; i<98; i++) assertEquals(i,(int)all.get(i));
        assertTrue(Navigation.find(source,"",0).isEmpty());
        assertTrue(Navigation.find(source,"ё",0).isEmpty());
    }

    @Test public void crossWindowSearchAndContextRespectSurrogates() {
        StringBuilder text = new StringBuilder();
        while (text.length() < 8999) text.append('x');
        String source = text + "😀Слово";
        assertEquals(8999,Navigation.boundary(source,9000));
        assertEquals(Collections.singletonList(8999),Navigation.find(source,"😀слОВО",0));
        assertTrue(Navigation.find(source,"\ude00",0).isEmpty());
        assertTrue(Navigation.context(source,8948,0).endsWith("x…"));
        assertTrue(Navigation.context(source,9001,5).endsWith("😀Слово"));
    }

    @Test public void labelRoundTripStoresNoExcerptAndRejectsBadOffsets() {
        String text = "А😀 приватный текст";
        Set<String> data = new HashSet<>(Arrays.asList("1:Метка: А", "4:", "2:bad", "999:bad", "-1:", "x:"));
        SortedMap<Integer,String> marks = Navigation.marks(data,text);
        assertEquals(Arrays.asList(1,4),new ArrayList<>(marks.keySet()));
        assertEquals("Метка: А", marks.get(1));
        assertEquals("", marks.get(4));
        Set<String> saved = Navigation.encode(marks);
        assertEquals(marks, Navigation.marks(saved,text));
        assertFalse(saved.toString().contains("приватный"));
    }

    @Test public void revisionCoversEveryCodeUnitAcrossBufferBoundary() throws Exception {
        StringBuilder s = new StringBuilder();
        for (int i=0; i<4095; i++) s.append('Ж');
        String text = s + "😀текст";
        byte[] bytes = MessageDigest.getInstance("SHA-256").digest(text.getBytes("UTF-16BE"));
        StringBuilder expected = new StringBuilder();
        for (byte b : bytes) expected.append(String.format(Locale.US,"%02x",b & 255));
        assertEquals(expected.toString(), Navigation.revision(text));
        assertNotEquals(Navigation.revision(text), Navigation.revision(s + "😀тест!"));
    }
}
