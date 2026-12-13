package org.bookorbitlegacy;

import java.io.*;
import java.util.*;
import org.junit.Test;
import org.kxml2.io.KXmlParser;
import static org.junit.Assert.*;

public class LayoutTest {
    private Fb2 parse(String xml) throws Exception {
        return Fb2.parse(new ByteArrayInputStream(xml.getBytes("UTF-8")),new KXmlParser());
    }

    private Fb2 sample() throws Exception {
        try (InputStream input=new FileInputStream("../tests/test-layout.fb2")) {
            return Fb2.parse(input,new KXmlParser());
        }
    }

    @Test public void coverReferencesSizesNotesAndBrokenData() throws Exception {
        Fb2 b=sample();
        Fb2Pictures pics=b.pictures;
        assertEquals(30,pics.items.size());
        assertEquals("bay",pics.items.get(0).resource.id);
        assertTrue(pics.items.get(1).inline);
        assertSame(pics.items.get(0).resource,pics.items.get(6).resource);
        assertEquals(800,pics.byId.get("bay").width);
        assertEquals(288,pics.byId.get("bay").height);
        assertEquals(300,pics.byId.get("tall").width);
        assertEquals(900,pics.byId.get("tall").height);
        assertNull(pics.items.get(3).resource.bytes);
        assertNull(pics.items.get(4).resource.id);
        assertNull(pics.items.get(5).resource.bytes);
        assertEquals("Сноска после иллюстрации.",b.notes.links.get(0).target.text());
        assertEquals("Тихая бухта",b.chapters.get(0).title);
        assertEquals(0,b.chapters.get(0).offset);
        assertFalse(b.text.contains("\ufffc"));
        assertTrue(b.text.contains("На карте  отмечен"));
        try (InputStream input=new FileInputStream("../tests/test-layout.fb2")) {
            assertArrayEquals(pics.byId.get("tall").bytes,Fb2Pictures.readOne(input,new KXmlParser(),"tall"));
        }
    }

    @Test public void virtualRangesAndSourceOffsetsRoundTrip() throws Exception {
        Fb2 b=sample();
        Fb2Pictures pics=b.pictures;
        int n=pics.length(b.text);
        String display=pics.slice(b.text,0,n);
        assertEquals(n,display.length());
        assertTrue(display.startsWith("\ufffc\nТихая бухта\n"));
        for (int i=0;i<n;i++) {
            assertEquals(display.charAt(i),pics.character(b.text,i));
            int end=Math.min(n,i+31);
            assertEquals(display.substring(i,end),pics.slice(b.text,i,end));
        }
        for (int i=0;i<b.text.length();i++) {
            assertEquals(i,pics.source(pics.visual(i)));
            assertEquals(b.text.charAt(i),display.charAt(pics.visual(i,true)));
        }
        int at=b.text.indexOf("После рисунка");
        assertEquals(at,b.positions.resolve(b.positions.encode(at,b.text),b.text));
        int before=b.text.indexOf("На карте"), after=b.text.indexOf("отмечен");
        assertEquals(before,b.positions.resolve(b.positions.encode(before,b.text),b.text));
        assertEquals("epubcfi(/6/2!/4/2/8/3:1)",b.positions.encode(after,b.text));
        int hit=Navigation.find(b.text,"плескалась",0).get(0);
        assertTrue(display.startsWith("плескалась",pics.visual(hit,true)));
    }

    @Test public void strongAndEmphasisKeepTheSameUtf16AndNoPhantomParagraphs() throws Exception {
        String xml="<FictionBook><body><section><title><p>Глава</p></title><p>😀<strong>слово"
                +" <emphasis>курсив</emphasis></strong>.</p><subtitle>Итог</subtitle></section></body></FictionBook>";
        Fb2 b=parse(xml);
        assertEquals("Глава\n😀слово курсив.\nИтог\n",b.text);
        Map<Integer,String> ranges=new HashMap<>();
        for (Fb2Markup.Run r:b.markup.runs) if (r.end>r.start) ranges.put(r.kind,b.text.substring(r.start,r.end));
        assertEquals("Глава",ranges.get(Fb2Markup.TITLE));
        assertEquals("слово курсив",ranges.get(Fb2Markup.BOLD));
        assertEquals("курсив",ranges.get(Fb2Markup.ITALIC));
        assertEquals("Итог",ranges.get(Fb2Markup.SUBTITLE));
        assertEquals(b.revision,parse(xml.replaceAll("</?(strong|emphasis)>","")).revision);
    }

    @Test public void unwrappedBase64HasBoundedTokensAndCachedDataCanBeReread() throws Exception {
        byte[] source=Arrays.copyOf(sample().pictures.byId.get("bay").bytes,1600000);
        String data=Base64.getEncoder().encodeToString(source);
        StringBuilder xml=new StringBuilder("<FictionBook><body><section><p>A</p>");
        for (int i=0;i<3;i++) xml.append("<image href='#a"+i+"'/>");
        xml.append("</section></body>");
        for (int i=0;i<3;i++) xml.append("<binary id='a"+i+"' content-type='image/png'>"+data+"</binary>");
        xml.append("</FictionBook>");
        byte[] input=xml.toString().getBytes("UTF-8");
        Fb2 b=Fb2.parse(new ByteArrayInputStream(input),new KXmlParser());
        assertArrayEquals(source,b.pictures.byId.get("a0").bytes);
        assertNull(b.pictures.byId.get("a2").bytes);
        assertTrue(b.pictures.byId.get("a2").deferred);
        assertArrayEquals(source,Fb2Pictures.readOne(new ByteArrayInputStream(input),new KXmlParser(),"a2"));
        BinaryChunks chunks=new BinaryChunks(new ByteArrayInputStream(input));
        chunks.enable();
        KXmlParser parser=new KXmlParser();
        parser.setInput(chunks,null);
        for (int e=parser.getEventType();e!=KXmlParser.END_DOCUMENT;e=parser.nextToken())
            if (e==KXmlParser.TEXT) assertTrue(parser.getText().length()<=2048);
    }
}
