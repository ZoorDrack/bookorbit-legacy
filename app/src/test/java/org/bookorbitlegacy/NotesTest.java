package org.bookorbitlegacy;

import java.io.*;
import java.util.Arrays;
import org.junit.Test;
import org.kxml2.io.KXmlParser;
import static org.junit.Assert.*;

public class NotesTest {
    private static final String OPEN = "<FictionBook xmlns:l='http://www.w3.org/1999/xlink'>";
    private static Fb2 parse(String xml) throws Exception {
        return Fb2.parse(new ByteArrayInputStream(xml.getBytes("UTF-8")),new KXmlParser());
    }

    @Test public void fixturePreservesBodyPositionsAndSharesRepeatedTarget() throws Exception {
        try (InputStream input = new FileInputStream("../tests/test-notes.fb2")) {
            Fb2 book = Fb2.parse(input,new KXmlParser());
            assertEquals(1,book.chapters.size());
            assertEquals(5,book.notes.links.size());
            Fb2Notes.Link one = book.notes.links.get(0);
            assertEquals("1",one.label(book.text));
            assertTrue(one.target.text().contains("Короткое пояснение к тексту."));
            assertSame(one.target,book.notes.links.get(2).target);
            assertNull(book.notes.links.get(3).target.text());
            assertTrue(book.notes.links.get(1).target.text().contains("Абзац 40."));
            assertFalse(book.text.contains("Абзац 40."));
            assertEquals(8999,book.notes.links.get(4).start);
            assertEquals(4,book.notes.firstOverlapping(9000));
            assertEquals("[1]",book.text.substring(8999,9002));
            assertEquals(one.start,book.positions.resolve(book.positions.encode(one.start,book.text),book.text));
            int at = book.text.indexOf("Место для проверки");
            String cfi = book.positions.encode(at,book.text);
            assertEquals("epubcfi(/6/2!/4/2/12/1:0)",cfi);
            assertEquals(at,book.positions.resolve(cfi,book.text));
        }
    }

    @Test public void secondaryBodiesCannotChangeMainTextOrCfi() throws Exception {
        String main = "<body><section><p>До <a type='note' l:href='#n'><sup>1</sup></a>.</p><p>После.</p></section></body>";
        Fb2 old = parse(OPEN + main + "</FictionBook>");
        Fb2 full = parse(OPEN + main + "<body><section id='n'><p>Один &amp; <strong>два</strong>.</p>"
                + "<p>Продолжение.</p></section></body><binary>ignored</binary></FictionBook>");
        assertEquals("До 1.\nПосле.\n",full.text);
        assertEquals(old.revision,full.revision);
        assertEquals(old.text,full.text);
        for (int i=0;i<old.text.length();i++)
            assertEquals(old.positions.encode(i,old.text),full.positions.encode(i,full.text));
        assertEquals("Один & два.\nПродолжение.",full.notes.links.get(0).target.text());
        assertEquals("1",full.notes.links.get(0).label(full.text));
    }

    @Test public void localFragmentsOnlyAndNoAmbiguousGuesses() throws Exception {
        Fb2 b = parse(OPEN+"<body><section><p><a l:href='#a'>A</a><a l:href='#b'>B</a>"
                + "<a type='note' l:href='#c'>C</a><a type='note' l:href='https://example.org/#a'>X</a>"
                + "<a type='other' l:href='#a'>D</a></p></section></body>"
                + "<body name='comments'><section><section id='a'><p>Да</p></section></section>"
                + "<section id='c'><p>Первый</p></section></body>"
                + "<body><section id='b'><p>Раздел</p></section><section id='c'><p>Второй</p></section></body></FictionBook>");
        assertEquals(3,b.notes.links.size());
        assertTrue(b.notes.links.get(0).visible());
        assertEquals("Да",b.notes.links.get(0).target.text());
        assertFalse(b.notes.links.get(1).visible());
        assertTrue(b.notes.links.get(2).visible());
        assertNull(b.notes.links.get(2).target.text());
    }

    @Test public void boundedIndexCanResolveDeferredTargetFromCacheOnly() throws Exception {
        char[] chars = new char[Fb2Notes.MAX_NOTE];
        Arrays.fill(chars,'x');
        String block = new String(chars);
        StringBuilder main = new StringBuilder(OPEN+"<body><section><p>");
        StringBuilder notes = new StringBuilder("<body name='notes'>");
        for (int i=0;i<10;i++) {
            main.append("<a type='note' l:href='#a"+i+"'>"+i+"</a>");
            notes.append("<section id='a"+i+"'><p>"+block+(i==9 ? "!" : "")+"</p></section>");
        }
        String xml = main+"</p></section></body>"+notes+"</body></FictionBook>";
        Fb2 book = parse(xml);
        assertTrue(book.notes.links.get(8).target.deferred);
        assertNull(book.notes.links.get(8).target.text());
        assertFalse(book.notes.links.get(9).target.deferred);
        assertNull(book.notes.links.get(9).target.text());
        File file = File.createTempFile("legacy-notes",".fb2");
        try {
            try (OutputStream out = new FileOutputStream(file)) { out.write(xml.getBytes("UTF-8")); }
            assertEquals(block,Fb2Notes.fromCache(file,"a8",new KXmlParser()));
        } finally { file.delete(); }
    }
}
