package org.bookorbitlegacy;

import okhttp3.mockwebserver.*;
import java.io.*;
import java.nio.file.Files;
import org.junit.Test;
import org.kxml2.io.KXmlParser;
import static org.junit.Assert.*;

public class LegacyTest {
    @Test public void domainAndProxyPathDefaultToHttps() throws Exception {
        assertEquals("https://books.example.org", new Api(" books.example.org/ ").base);
        assertEquals("https://books.example.org:8096", new Api("books.example.org:8096").base);
        assertEquals("https://books.example.org/proxy",
                new Api("HTTPS://books.example.org/proxy/api/v1/").base);
        assertEquals("https://192.168.1.2.example.org", new Api("192.168.1.2.example.org").base);
        assertEquals("https://172.32.0.1", new Api("172.32.0.1").base);
    }

    @Test public void privateIpPortAndExplicitSchemes() throws Exception {
        assertEquals("http://192.168.1.2:8096", new Api("192.168.1.2:8096").base);
        assertEquals("http://10.0.0.2:8096", new Api("10.0.0.2:8096/api/v1/").base);
        assertEquals("http://172.31.0.1", new Api("172.31.0.1").base);
        assertEquals("https://10.0.0.2:443", new Api("10.0.0.2:443").base);
        assertEquals("https://10.0.0.2:8096", new Api("https://10.0.0.2:8096").base);
        assertEquals("http://nas:8096", new Api("HTTP://nas:8096/").base);
    }

    @Test public void invalidServerNeverEchoesInput() {
        for (String value : new String[]{null, "", " ", "https://", "ftp://server", "https:/broken",
                "server:", "host:0", "host:65536", "host:abc", "user:secret@host", "host?secret", "host#secret",
                "bad name", "//host/path://bad", "https://server:8080/?secret"}) {
            IOException e = assertThrows(IOException.class, () -> new Api(value));
            assertFalse(e.getMessage().contains("secret"));
        }
    }

    @Test public void kitKatEnablesTls12() throws Exception {
        KitKatTls factory = new KitKatTls((javax.net.ssl.SSLSocketFactory)
                javax.net.ssl.SSLSocketFactory.getDefault(), null, LegacyTrust.create());
        try (javax.net.ssl.SSLSocket socket = (javax.net.ssl.SSLSocket) factory.createSocket()) {
            assertTrue(java.util.Arrays.asList(socket.getEnabledProtocols()).contains("TLSv1.2"));
            for (String p : socket.getEnabledProtocols()) assertTrue(p.equals("TLSv1.2") || p.equals("TLSv1.3"));
        }
    }

    private Fb2 parse(String xml) throws Exception {
        return Fb2.parse(new ByteArrayInputStream(xml.getBytes("UTF-8")), new KXmlParser());
    }

    @Test public void demoBookAndSecondSectionCfi() throws Exception {
        File fixture = new File("../tests/test-book.fb2");
        try (InputStream input = new FileInputStream(fixture)) {
            Fb2 b = Fb2.parse(input, new KXmlParser());
            assertEquals(6, b.chapters.size());
            assertEquals("Глава 2", b.chapters.get(1).title);
            assertTrue(b.text.startsWith("Глава 2", b.chapters.get(1).offset));
            assertEquals(b.text.indexOf("Глава 2, абзац 01") + 5,
                    b.positions.resolve("epubcfi(/6/4!/4/2/4/1:5)", b.text));
        }
    }

    @Test public void unsupportedCfiNeverMapsToZero() throws Exception {
        Fb2 b = parse("<FictionBook><body><section><p>😀!</p><p>А  Б</p>"
                + "<p><emphasis>В</emphasis></p></section></body>"
                + "<body><section><p>notes</p></section></body></FictionBook>");
        assertFalse(b.text.contains("notes"));
        assertEquals(2, b.positions.resolve("epubcfi(/6/2!/4/2/2/1:2)", b.text));
        for (String invalid : new String[]{null, "", "epubcfi(/6/2!/4/2/2/1:1)",
                "epubcfi(/6/2!/4/2/2/1:5)", "epubcfi(/6/2!/4/2/4/1:2)",
                "epubcfi(/6/2!/4/2/6/1:0)", "epubcfi(/6/2!/4/2/2/1:99999999999999)"}) {
            assertEquals(-1, b.positions.resolve(invalid, b.text));
        }
    }

    @Test public void nestedPointRoundTripsAndChecksIdAssertions() throws Exception {
        Fb2 b = parse("<FictionBook><body><title><p>Book</p></title><section id='a'><section>"
                + "<title><p>Глава</p></title><p id='p1'>😀XYZ</p><p>А  Б</p><p>до<emphasis>В</emphasis></p>"
                + "<unknown/><p>lost</p></section></section></body></FictionBook>");
        int at = b.text.indexOf("X");
        String cfi = "epubcfi(/6/4!/4/2/2/4/1:2)";
        assertEquals(cfi, b.positions.encode(at, b.text));
        assertEquals(at, b.positions.resolve("epubcfi(/6/4!/4/2[a]/2/4[p1]/1:2)", b.text));
        assertEquals(-1, b.positions.resolve("epubcfi(/6/4!/4/2[b]/2/4/1:2)", b.text));
        assertEquals("epubcfi(/6/4!/4/2/2/2/2/1:0)", b.positions.encode(b.text.indexOf("Глава"), b.text));
        for (int bad : new int[]{at-1, -1, b.text.length(), b.text.indexOf("lost")})
            assertNull(b.positions.encode(bad, b.text));
    }

    @Test public void foliateTextChunksAndRangesUseOriginalUtf16() throws Exception {
        Fb2 b=parse("<FictionBook><body><section id='гл,1'><p>Я  вижу <emphasis>свет <strong>звезды</strong></emphasis>"
                +" и   небо &amp; море</p><p>Дальше</p></section></body></FictionBook>");
        String base="/6/2!/4/2/2";
        int star=b.text.indexOf("звезды"), sky=b.text.indexOf("небо");
        assertEquals("epubcfi("+base+"/2/2/1:0)",b.positions.encode(star,b.text));
        assertEquals("epubcfi("+base+"/3:5)",b.positions.encode(sky,b.text));
        assertEquals(star,b.positions.resolve("epubcfi(/6/2!/4/2[гл^,1]/2/2/2/1:0)",b.text));
        assertEquals(star,b.positions.resolve("epubcfi("+base+",/2/2/1:0,/3:5)",b.text));
        assertEquals(-1,b.positions.resolve("epubcfi("+base+",/3:5,/2/2/1:0)",b.text));
        assertEquals(-1,b.positions.resolve("epubcfi("+base+",/1:0,/3:999)",b.text));
        for (int i=0;i<b.text.length();i++) assertEquals("at "+i,i,b.positions.resolve(b.positions.encode(i,b.text),b.text));
    }

    @Test public void foliatePageMayStartOrEndAtAnElement() throws Exception {
        Fb2 b = parse("<FictionBook><body><section><p>abc</p><p id='p2'>def</p><p>ghi</p>"
                + "</section></body></FictionBook>");
        // Generated with Foliate.fromRange. An element at child offset zero has no colon.
        String base = "epubcfi(/6/2!/4/2";
        assertEquals(4, b.positions.resolve(base + "/4[p2])", b.text));
        assertEquals(4, b.positions.resolve(base + "/4[p2],,/1:2)", b.text));
        assertEquals(4, b.positions.resolve(base + ",/4[p2],/6/1:1)", b.text));
        assertEquals(5, b.positions.resolve(base + ",/4[p2]/1:1,/6)", b.text));
        assertEquals(0, b.positions.resolve(base + ",,/4[p2]/1:1)", b.text));
        assertEquals(base + "/4/1:0)", b.positions.encode(4, b.text));
        for (String invalid : new String[]{"/4[wrong]", "/4:0", "/4/1", "/4[p2],,/1:9",
                ",/4,/6[wrong]", ",/6,/4", ",/6/1:0,/6", ",/4,/8", ",/4,", ",,",
                ",/2/1:1,/4/1:99", ",/4/1:1,/6:0", "/4[bad"}) {
            assertEquals(invalid, -1, b.positions.resolve(base + invalid + ")", b.text));
        }
    }

    @Test public void rangeChecksImagesLineBreaksAndTableCellsWithoutChangingText() throws Exception {
        Fb2 b = parse("<FictionBook><body><section><p>abc</p><empty-line/><image href='#x'/>"
                + "<table><tr><th>Title</th><td>A<strong>B</strong>C</td></tr></table>"
                + "<p>def</p></section></body></FictionBook>");
        assertEquals("abc\n\nTitle\nABC\ndef\n", b.text);
        String base = "epubcfi(/6/2!/4/2";
        assertEquals(1, b.positions.resolve(base + ",/2/1:1,/6)", b.text));
        assertEquals(4, b.positions.resolve(base + "/4)", b.text));
        assertEquals(5, b.positions.resolve(base + ",/6,/8/2/4/2/1:0)", b.text));
        assertEquals(12, b.positions.resolve(base + "/8/2/4/2/1:0)", b.text));
        assertEquals(base + "/8/2/4/3:0)", b.positions.encode(13, b.text));
        assertEquals(base + "/10/1:0)", b.positions.encode(15, b.text));
        assertEquals(-1, b.positions.resolve(base + ",/2/1:1,/6/1:0)", b.text));
        assertEquals(-1, b.positions.resolve(base + ",/6,/4)", b.text));
        assertEquals(-1, b.positions.resolve(base + ",/2,/8/2/4/3:9)", b.text));
    }

    @Test public void unknownCfiDiagnosticNeverShowsAssertionsOrForeignData() {
        assertEquals("epubcfi(/6/2!/4/2[…],/4,/6/1:3[…])",
                Fb2Positions.diagnostic("epubcfi(/6/2!/4/2[secret^]123],/4,/6/1:3[quote,text])"));
        assertEquals("неизвестный формат", Fb2Positions.diagnostic("epubcfi(/6/2!/4/2[secret)"));
        assertEquals("неизвестный формат", Fb2Positions.diagnostic("epubcfi(/6/2!/4/2/password)"));
        assertEquals("нет CFI", Fb2Positions.diagnostic(null));
    }

    @Test public void rejectsWrongOrEmptyBooks() {
        for (String xml : new String[]{"<html/>", "<FictionBook><body/></FictionBook>",
                "<!DOCTYPE FictionBook><FictionBook><body><p>bad</p></body></FictionBook>",
                "<FictionBook><body><p>broken"}) {
            assertThrows(Exception.class, () -> parse(xml));
        }
    }

    @Test public void boundedCopy() throws Exception {
        byte[] source = new byte[8193];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThrows(IOException.class, () -> Api.copy(new ByteArrayInputStream(source), out, 8192));
        assertEquals(8192, out.size());
    }

    @Test public void nativeRefreshRotatesInMemoryAcrossCatalogAndSync() throws Exception {
        MockWebServer server = new MockWebServer();
        server.enqueue(new MockResponse().setBody("{\"accessToken\":\"old\",\"refreshToken\":\"one\",\"user\":{\"id\":7}}"));
        for (String pair : new String[]{"two","three"}) {
            server.enqueue(new MockResponse().setResponseCode(401));
            server.enqueue(new MockResponse().setBody("{\"accessToken\":\"access-"+pair+"\",\"refreshToken\":\""+pair+"\"}"));
            server.enqueue(new MockResponse().setBody(pair.equals("two") ? "[]" : "{\"items\":[]}"));
        }
        server.enqueue(new MockResponse().setResponseCode(401));
        server.enqueue(new MockResponse().setResponseCode(503));
        server.start();
        try {
            Api api=new Api("127.0.0.1:"+server.getPort()+"/proxy");
            api.login("demo","demo");
            api.libraries();
            api.readingProgress(42);
            assertTrue(assertThrows(IOException.class,api::libraries).getMessage().contains("503"));
            assertTrue(server.takeRequest().getBody().readUtf8().contains("\"clientKind\":\"native\""));
            for (String previous : new String[]{"one","two","three"}) {
                server.takeRequest();
                RecordedRequest r=server.takeRequest();
                assertEquals("/proxy/api/v1/auth/refresh",r.getPath());
                assertNull(r.getHeader("Authorization"));
                assertNull(r.getHeader("Cookie"));
                assertEquals("{\"refreshToken\":\""+previous+"\"}",r.getBody().readUtf8());
                if (!previous.equals("three")) assertEquals(previous.equals("one") ? "Bearer access-two" : "Bearer access-three",
                        server.takeRequest().getHeader("Authorization"));
            }
        } finally { server.shutdown(); }
    }

    @Test public void sessionRefreshCatalogDownloadAndReadOnlyProgress() throws Exception {
        MockWebServer server = new MockWebServer();
        server.enqueue(new MockResponse().addHeader("Set-Cookie", "refresh_token=demo; Path=/api/v1/auth; HttpOnly")
                .setBody("{\"accessToken\":\"expired\",\"user\":{\"id\":11}}"));
        server.enqueue(new MockResponse().setResponseCode(401));
        server.enqueue(new MockResponse().setBody("{\"accessToken\":\"new\"}"));
        server.enqueue(new MockResponse().setBody("[{\"id\":1}]"));
        server.enqueue(new MockResponse().setBody("{\"items\":[{\"id\":7}]}"));
        server.enqueue(new MockResponse().setBody("{\"files\":[{\"id\":42}]}"));
        server.enqueue(new MockResponse().setBody("текст"));
        server.enqueue(new MockResponse().setBody("{\"percentage\":7.25}"));
        server.enqueue(new MockResponse().setBody("{\"percentage\":0,\"cfi\":null}"));
        server.enqueue(new MockResponse().setBody("{\"percentage\":110}"));
        server.start();
        File file = File.createTempFile("legacy", ".fb2");
        try {
            Api api = new Api("127.0.0.1:" + server.getPort() + "/api/v1/");
            api.login("demo", "demo");
            assertEquals(11, api.userId);
            assertEquals(1, api.libraries().getJSONObject(0).getInt("id"));
            assertEquals(7, api.books(1, 0).getJSONArray("items").getJSONObject(0).getInt("id"));
            assertEquals(42, api.book(7).getJSONArray("files").getJSONObject(0).getInt("id"));
            api.download(42, file);
            assertEquals("текст", Api.string(Files.readAllBytes(file.toPath())));
            assertEquals(7.25, api.progress(42).getDouble("percentage"), 0.0001);
            assertNull(api.progress(43));
            assertThrows(IOException.class, () -> api.progress(44));
            String[] routes = {"POST auth/login", "GET libraries", "POST auth/refresh", "GET libraries",
                    "POST libraries/1/books", "GET books/7", "GET books/files/42/download",
                    "GET books/files/42/progress", "GET books/files/43/progress", "GET books/files/44/progress"};
            assertEquals(routes.length, server.getRequestCount());
            for (int i = 0; i < routes.length; i++) {
                RecordedRequest req = server.takeRequest();
                assertEquals(routes[i].replace(" ", " /api/v1/"), req.getMethod()+" "+req.getPath());
                if (i == 0) assertTrue(req.getBody().readUtf8().contains("\"username\":\"demo\""));
                if (i == 2) assertTrue(req.getHeader("Cookie").contains("refresh_token=demo"));
                if (i >= 3) assertEquals("Bearer new", req.getHeader("Authorization"));
                if (i == 4) {
                    String query = req.getBody().readUtf8();
                    assertTrue(query.contains("\"page\":0") && query.contains("\"size\":50"));
                }
            }
        } finally {
            server.shutdown();
            file.delete();
        }
    }
}
