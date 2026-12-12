package org.bookorbitlegacy;

import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.kxml2.io.KXmlParser;
import static org.junit.Assert.*;

public class LegacyTest {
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
                "epubcfi(/6/2!/4/2/2/1:5)", "epubcfi(/6/2!/4/2/4/1:0)",
                "epubcfi(/6/2!/4/2/6/1:0)", "epubcfi(/6/2!/4/2/2/1:99999999999999)"}) {
            assertEquals(-1, b.positions.resolve(invalid, b.text));
        }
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

    @Test public void sessionRefreshCatalogDownloadAndReadOnlyProgress() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        List<String> requests = new ArrayList<>();
        server.createContext("/api/v1/", exchange -> {
            String route = exchange.getRequestMethod()+" "+exchange.getRequestURI().getPath().substring(8);
            requests.add(route);
            String bearer = exchange.getRequestHeaders().getFirst("Authorization");
            String body = Api.string(Api.read(exchange.getRequestBody(), 4096));
            int code = 200;
            String answer = "{}";
            if ("POST auth/login".equals(route) && body.contains("\"username\":\"demo\"")) {
                exchange.getResponseHeaders().add("Set-Cookie", "refresh_token=demo; Path=/api/v1/auth; HttpOnly");
                answer = "{\"accessToken\":\"expired\",\"user\":{\"id\":11}}";
            } else if ("POST auth/refresh".equals(route)
                    && String.valueOf(exchange.getRequestHeaders().getFirst("Cookie")).contains("refresh_token=demo")) {
                answer = "{\"accessToken\":\"new\"}";
            } else if (!"Bearer new".equals(bearer)) code = 401;
            else if ("GET libraries".equals(route)) answer = "[{\"id\":1}]";
            else if ("POST libraries/1/books".equals(route) && body.contains("\"page\":0")
                    && body.contains("\"size\":50")) answer = "{\"items\":[{\"id\":7}]}";
            else if ("GET books/7".equals(route)) answer = "{\"files\":[{\"id\":42}]}";
            else if ("GET books/files/42/download".equals(route)) answer = "текст";
            else if ("GET books/files/42/progress".equals(route)) answer = "{\"percentage\":7.25}";
            else if ("GET books/files/43/progress".equals(route)) answer = "{\"percentage\":0,\"cfi\":null}";
            else if ("GET books/files/44/progress".equals(route)) answer = "{\"percentage\":110}";
            else code = 405;
            byte[] data = answer.getBytes("UTF-8");
            exchange.sendResponseHeaders(code, data.length);
            try (OutputStream out = exchange.getResponseBody()) { out.write(data); }
        });
        server.start();
        File file = File.createTempFile("legacy", ".fb2");
        try {
            Api api = new Api("http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1/");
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
            assertEquals(10, requests.size());
            for (String route : requests) if (route.endsWith("/progress")) assertTrue(route.startsWith("GET "));
        } finally {
            server.stop(0);
            file.delete();
        }
    }
}
