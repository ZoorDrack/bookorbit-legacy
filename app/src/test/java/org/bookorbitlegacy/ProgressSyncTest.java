package org.bookorbitlegacy;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import okhttp3.mockwebserver.*;
import org.json.*;
import org.junit.*;
import org.kxml2.io.KXmlParser;
import static org.junit.Assert.*;

public class ProgressSyncTest {
    private static final String OLD = "2026-01-02T03:04:05.001Z";
    private static final String NEW = "2026-01-02T03:04:06.001Z";
    private static final String FIRST = "epubcfi(/6/2!/4/2/2/1:1)";
    private static final String NEXT = "epubcfi(/6/2!/4/2/4/1:0)";
    private final MockWebServer server = new MockWebServer();
    private Api api;
    private Fb2 book;

    @Before public void setup() throws Exception {
        server.start();
        api = new Api("http://127.0.0.1:" + server.getPort());
        api.userId = 1;
        String xml = "<FictionBook><body><section><p>abc</p><p>def</p></section></body></FictionBook>";
        book = Fb2.parse(new ByteArrayInputStream(xml.getBytes("UTF-8")), new KXmlParser());
    }

    @After public void close() throws Exception { server.shutdown(); }

    private JSONObject entry(String stamp, String cfi, int percent) throws Exception {
        JSONObject item = new JSONObject("{\"fileId\":42,\"text\":{\"page\":null},\"koreader\":null,"
                + "\"kobo\":{\"source\":null,\"type\":null,\"value\":null,\"contentPercent\":null},"
                + "\"narration\":{\"seconds\":null,\"fragment\":null,\"sectionIndex\":null,"
                + "\"percentage\":null,\"updatedAt\":null}}");
        item.put("percentage", percent).put("updatedAt", stamp == null ? JSONObject.NULL : stamp);
        item.getJSONObject("text").put("cfi", cfi == null ? JSONObject.NULL : cfi)
                .put("updatedAt", stamp == null ? JSONObject.NULL : stamp);
        return item;
    }

    private void get(JSONObject entry) throws Exception {
        server.enqueue(new MockResponse().setBody(new JSONObject().put("items",new JSONArray().put(entry)).toString()));
    }

    private void result(String status, JSONObject progress) throws Exception {
        JSONObject item = new JSONObject().put("fileId",42).put("status",status).put("progress",progress);
        server.enqueue(new MockResponse().setBody(new JSONObject().put("results",new JSONArray().put(item)).toString()));
    }

    private ProgressSync prepare() throws Exception {
        return ProgressSync.prepare(api,42,book,4,null);
    }

    @Test public void nativeInlinePositionCanStartAutomaticSession() throws Exception {
        String xml="<FictionBook><body><section><p>One <emphasis>two</emphasis> three</p></section></body></FictionBook>";
        Fb2 styled=Fb2.parse(new ByteArrayInputStream(xml.getBytes("UTF-8")),new KXmlParser());
        String inline="epubcfi(/6/2!/4/2/2/2/1:1)";
        get(entry(OLD,inline,20));
        ProgressSync.Session session=new ProgressSync.Session(api,42,styled,null);
        assertEquals(inline,session.position().getString("cfi"));
        get(entry(OLD,"epubcfi(/6/2!/4/2/2/8/1:1)",20));
        assertThrows(IOException.class,()->new ProgressSync.Session(api,42,styled,null));
        assertEquals(2,server.getRequestCount());
    }

    @Test public void onlyConfirmWritesAndUsesNewerTextRevision() throws Exception {
        JSONObject old = entry(NEW,FIRST,12).put("updatedAt", OLD);
        get(old);
        ProgressSync plan = prepare();
        assertEquals(1,server.getRequestCount());
        get(old);
        result("saved", entry(NEW,NEXT,50));
        get(entry(NEW,NEXT,50));
        plan.confirm();
        assertThrows(IOException.class,plan::confirm);
        assertEquals(4,server.getRequestCount());
        for (int i = 0; i < 4; i++) {
            RecordedRequest r = server.takeRequest();
            if (i != 2) {
                assertEquals("GET", r.getMethod());
                assertEquals("/api/v1/reading-progress?fileId=42", r.getPath());
                continue;
            }
            assertEquals("PUT",r.getMethod());
            assertEquals("/api/v1/reading-progress",r.getPath());
            JSONArray writes = new JSONObject(r.getBody().readUtf8()).getJSONArray("writes");
            assertEquals(1,writes.length());
            JSONObject write = writes.getJSONObject(0);
            assertEquals(5,write.length());
            assertEquals(42,write.getInt("fileId"));
            assertEquals("text",write.getString("kind"));
            assertEquals(NEW,write.getString("editedAt"));
            assertEquals(50,write.getDouble("percentage"),0.001);
            assertEquals(1,write.getJSONObject("text").length());
            assertEquals(NEXT,write.getJSONObject("text").getString("cfi"));
        }
    }

    @Test public void emptyFileHasGuardAndServerCanRejectConcurrentMove() throws Exception {
        get(entry(null,null,0));
        get(entry(null,null,0));
        result("superseded",entry(NEW,NEXT,50));
        ProgressSync plan = prepare();
        assertTrue(assertThrows(IOException.class,plan::confirm).getMessage().contains("изменилась"));
        assertEquals(3,server.getRequestCount());
        server.takeRequest();
        server.takeRequest();
        assertTrue(server.takeRequest().getBody().readUtf8().contains("1970-01-01T00:00:00.000Z"));
    }

    @Test public void cancelWhenServerMovedEvenIfStillBehind() throws Exception {
        get(entry(OLD,FIRST,12));
        get(entry(NEW,FIRST,12));
        assertThrows(IOException.class,prepare()::confirm);
        assertEquals(2,server.getRequestCount());
    }

    @Test public void unsafeOrUnrecognizedPositionsNeverWrite() throws Exception {
        JSONObject audio = entry(OLD,FIRST,12);
        audio.getJSONObject("narration").put("seconds",20);
        for (JSONObject bad : new JSONObject[]{entry(OLD,NEXT,10), entry(OLD,FIRST,60),
                entry(OLD,"??",1),entry(OLD,null,2),entry(null,FIRST,1),audio,
                entry(OLD,FIRST,12).put("fileId",7),entry(OLD,FIRST,12).put("koreader","external")}) {
            get(bad);
            assertThrows(IOException.class,this::prepare);
            assertEquals("GET", server.takeRequest().getMethod());
        }
        server.enqueue(new MockResponse().setResponseCode(404));
        assertThrows(IOException.class,this::prepare);
        assertEquals(9,server.getRequestCount());
    }

    @Test public void noReplayAfterFailureOrDifferentReadback() throws Exception {
        for (int status : new int[]{401,500,200}) {
            get(entry(OLD,FIRST,12));
            get(entry(OLD,FIRST,12));
            if (status == 200) {
                result("saved",entry(NEW,NEXT,50));
                get(entry(OLD,FIRST,12));
            } else server.enqueue(new MockResponse().setResponseCode(status));
            ProgressSync plan = prepare();
            assertTrue(assertThrows(IOException.class,plan::confirm).getMessage().contains("не подтверждено"));
            assertThrows(IOException.class,plan::confirm);
        }
        assertEquals(10, server.getRequestCount());
    }

    @Test public void rejectChangedCache() throws Exception {
        File cached = File.createTempFile("legacy",".fb2");
        try {
            get(entry(OLD,FIRST,12));
            server.enqueue(new MockResponse().setBody("new edition"));
            assertThrows(IOException.class, () -> ProgressSync.prepare(api,42,book,4,cached));
            assertEquals(2, server.getRequestCount());
        } finally {
            cached.delete();
        }
    }

    @Test public void sessionChecksCachedBytesOnceAndAdvancesOnlyAfterReadback() throws Exception {
        File cached = File.createTempFile("session",".fb2");
        try {
            java.nio.file.Files.write(cached.toPath(), new byte[]{97});
            JSONObject original = entry(OLD,FIRST,12);
            JSONObject saved = entry(NEW,NEXT,50);
            get(original);
            server.enqueue(new MockResponse().setBody("a"));
            get(original);
            result("saved",saved);
            get(saved);
            get(saved);
            JSONObject later = entry("2026-01-02T03:04:07.001Z","epubcfi(/6/2!/4/2/4/1:2)",75);
            result("saved",later);
            get(later);
            ProgressSync.Session session = new ProgressSync.Session(api,42,book,cached);
            assertFalse(session.send(new ProgressSync.Ticket(1)));
            assertTrue(session.send(new ProgressSync.Ticket(4)));
            assertFalse(session.send(new ProgressSync.Ticket(3)));
            assertTrue(session.send(new ProgressSync.Ticket(6)));
            assertEquals(8,server.getRequestCount());
            for (int i=0; i<8; i++) {
                RecordedRequest request = server.takeRequest();
                if (i == 1) assertEquals("/api/v1/books/files/42/serve",request.getPath());
                if (i == 6) assertTrue(request.getBody().readUtf8().contains(NEW));
            }
        } finally { cached.delete(); }
    }

    @Test public void sessionBlocksRemoteChangeEvenIfStillBehindAndDoesNotRetry() throws Exception {
        get(entry(OLD,FIRST,12));
        get(entry(NEW,FIRST,12));
        ProgressSync.Session session = new ProgressSync.Session(api,42,book,null);
        assertThrows(IOException.class, () -> session.send(new ProgressSync.Ticket(4)));
        assertThrows(IOException.class, () -> session.send(new ProgressSync.Ticket(6)));
        assertEquals(2,server.getRequestCount());
    }

    @Test public void cancelledAndUnknownLocalPositionsDoNotWrite() throws Exception {
        get(entry(null,null,0));
        ProgressSync.Session session = new ProgressSync.Session(api,42,book,null);
        ProgressSync.Ticket old = new ProgressSync.Ticket(4);
        old.cancelled = true;
        assertFalse(session.send(old));
        assertThrows(IOException.class, () -> session.send(new ProgressSync.Ticket(book.text.length())));
        assertEquals(1,server.getRequestCount());
    }

    @Test public void uncertainAutoWriteIsNeverReplayed() throws Exception {
        get(entry(OLD,FIRST,12));
        get(entry(OLD,FIRST,12));
        server.enqueue(new MockResponse().setResponseCode(503));
        ProgressSync.Session session = new ProgressSync.Session(api,42,book,null);
        assertThrows(IOException.class, () -> session.send(new ProgressSync.Ticket(4)));
        assertThrows(IOException.class, () -> session.send(new ProgressSync.Ticket(5)));
        assertEquals(3,server.getRequestCount());
    }
}
