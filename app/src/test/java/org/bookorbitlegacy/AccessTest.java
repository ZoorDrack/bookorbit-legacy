package org.bookorbitlegacy;

import java.io.*;
import java.util.Arrays;
import okhttp3.mockwebserver.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.kxml2.io.KXmlParser;
import static org.junit.Assert.*;

public class AccessTest {
    @Rule public TemporaryFolder cache = new TemporaryFolder();
    private final MockWebServer server = new MockWebServer();
    private static final String XML = "<FictionBook><body><section><p>Первая строка</p></section></body></FictionBook>";
    private Api api;
    private File file;

    @Before public void setup() throws Exception {
        server.start();
        server.enqueue(new MockResponse().setBody("{\"accessToken\":\"mock\",\"user\":{\"id\":2}}"));
        api = new Api(server.url("/").toString());
        api.login("demo", "demo");
        server.takeRequest();
        file = new File(cache.getRoot(), "42.fb2");
    }

    @After public void close() throws Exception { server.shutdown(); }

    @Test public void downloadDeniedButInlineReadingAllowed() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(403));
        server.enqueue(new MockResponse().setChunkedBody(XML, 13));
        Api.Reading result = api.openFb2(42, file, new KXmlParser());
        assertTrue(result.onlineOnly);
        assertEquals("Первая строка", result.book.text.trim());
        int hit = Navigation.find(result.book.text,"СтРоКа",0).get(0);
        assertTrue(Navigation.context(result.book.text,hit,6).contains("Первая строка"));
        server.enqueue(new MockResponse().setResponseCode(403));
        server.enqueue(new MockResponse().setBody(XML.replace("Первая", "Другая")));
        Api.Reading replaced = api.openFb2(42, file, new KXmlParser());
        assertNotEquals(result.book.revision,replaced.book.revision);
        assertEquals(0, cache.getRoot().list().length);
        assertEquals("/api/v1/books/files/42/download", server.takeRequest().getPath());
        RecordedRequest inline = server.takeRequest();
        assertEquals("GET", inline.getMethod());
        assertEquals("/api/v1/books/files/42/serve", inline.getPath());
        assertEquals("Bearer mock", inline.getHeader("Authorization"));
    }

    @Test public void streamedImagesAndExplicitReloadLeaveNoFiles() throws Exception {
        String xml=new String(java.nio.file.Files.readAllBytes(new File("../tests/test-layout.fb2").toPath()),"UTF-8");
        server.enqueue(new MockResponse().setResponseCode(403));
        server.enqueue(new MockResponse().setChunkedBody(xml,257));
        Api.Reading result=api.openFb2(42,file,new KXmlParser());
        assertTrue(result.onlineOnly);
        assertEquals(3,server.getRequestCount());
        assertEquals(0,cache.getRoot().list().length);
        assertEquals(800,result.book.pictures.byId.get("bay").width);
        assertEquals(900,result.book.pictures.byId.get("tall").height);
    }

    @Test public void inlineNotesDoNotCreateCacheOrRequestExtraResources() throws Exception {
        String xml = XML.replace("Первая строка","<a type='note' href='#n'>1</a>")
                .replace("</FictionBook>","<body name='notes'><section id='n'><p>Примечание</p></section></body></FictionBook>");
        server.enqueue(new MockResponse().setResponseCode(403));
        server.enqueue(new MockResponse().setChunkedBody(xml,9));
        Api.Reading result = api.openFb2(42,file,new KXmlParser());
        assertTrue(result.onlineOnly);
        assertEquals("Примечание",result.book.notes.links.get(0).target.text());
        assertEquals(0,cache.getRoot().list().length);
        assertEquals(3,server.getRequestCount());
        assertEquals("GET",server.takeRequest().getMethod());
        assertEquals("GET",server.takeRequest().getMethod());
    }

    @Test public void deniedBothWaysLeavesNothingOnDisk() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(403));
        server.enqueue(new MockResponse().setResponseCode(403));
        Api.HttpError error = assertThrows(Api.HttpError.class, () -> api.openFb2(42, file, new KXmlParser()));
        assertEquals(403, error.code);
        assertEquals("books/files/42/serve", error.path);
        assertEquals(0, cache.getRoot().list().length);
    }

    @Test public void noFallbackOnServerFailure() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(500));
        server.enqueue(new MockResponse().setBody(XML));
        Api.HttpError error = assertThrows(Api.HttpError.class, () -> api.openFb2(42, file, new KXmlParser()));
        assertEquals(500, error.code);
        assertEquals(2, server.getRequestCount());
        assertEquals(0, cache.getRoot().list().length);
    }

    @Test public void permittedDownloadRemainsAvailableOffline() throws Exception {
        server.enqueue(new MockResponse().setBody(XML));
        assertFalse(api.openFb2(42, file, new KXmlParser()).onlineOnly);
        assertTrue(file.isFile());
        Fb2 reopened = api.openFb2(42, file, new KXmlParser()).book;
        assertEquals("Первая строка", reopened.text.trim());
        assertEquals(7, (int)Navigation.find(reopened.text,"строка",0).get(0));
        assertEquals(2, server.getRequestCount());
        assertEquals(Arrays.asList("42.fb2"), Arrays.asList(cache.getRoot().list()));
    }

    @Test public void chunkedReaderCannotPassSizeLimit() throws Exception {
        LimitedInput input = new LimitedInput(new ByteArrayInputStream(new byte[5]), 4);
        assertEquals(4, input.read(new byte[10]));
        assertThrows(IOException.class, () -> input.read(new byte[1]));
        LimitedInput exact = new LimitedInput(new ByteArrayInputStream(new byte[1]), 1);
        assertEquals(0, exact.read());
        assertEquals(-1, exact.read());
    }
}
