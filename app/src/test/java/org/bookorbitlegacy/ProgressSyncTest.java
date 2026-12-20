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

    private JSONObject entry(String stamp, String cfi, double percent) throws Exception {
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

    private void assertGet(String path) throws InterruptedException {
        RecordedRequest request = server.takeRequest();
        assertEquals("GET", request.getMethod());
        assertEquals(path, request.getPath());
    }

    private void result(String status, JSONObject progress) throws Exception {
        JSONObject item = new JSONObject().put("fileId",42).put("status",status).put("progress",progress);
        server.enqueue(new MockResponse().setBody(new JSONObject().put("results",new JSONArray().put(item)).toString()));
    }

    private ProgressSync prepare() throws Exception {
        return ProgressSync.prepare(api,42,book,4,null);
    }

    private JSONObject listening(JSONObject row) throws Exception {
        row.getJSONObject("narration").put("seconds",17.25).put("fragment","part#sentence")
                .put("sectionIndex",0).put("percentage",75).put("updatedAt",NEW);
        return row;
    }

    @Test public void manualAndAutoOnlyWriteTextAndKeepListeningSeparate() throws Exception {
        for (boolean manual:new boolean[]{true,false}) {
            JSONObject initial=listening(entry(OLD,FIRST,12));
            JSONObject saved=listening(entry(NEW,NEXT,50));
            get(initial);
            get(initial);
            result("saved",saved);
            get(saved);
            if (manual) {
                ProgressSync plan=prepare();
                assertTrue(plan.description().contains("прослушивания"));
                plan.confirm();
            } else {
                ProgressSync.Session session=new ProgressSync.Session(api,42,book,null);
                assertEquals(12,session.position().getDouble("percentage"),0);
                assertFalse(session.send(new ProgressSync.Ticket(1)));
                assertTrue(session.send(new ProgressSync.Ticket(4)));
                assertEquals(NEXT,session.position().getString("cfi"));
            }
            assertGet("/api/v1/reading-progress?fileId=42");
            assertGet("/api/v1/reading-progress?fileId=42");
            RecordedRequest put=server.takeRequest();
            assertEquals("PUT",put.getMethod());
            assertEquals("/api/v1/reading-progress",put.getPath());
            JSONObject write=new JSONObject(put.getBody().readUtf8()).getJSONArray("writes").getJSONObject(0);
            assertEquals(5,write.length());
            assertFalse(write.has("narration"));
            assertEquals("text",write.getString("kind"));
            assertEquals(OLD,write.getString("editedAt"));
            assertEquals(50,write.getDouble("percentage"),0);
            assertEquals(1,write.getJSONObject("text").length());
            assertEquals(NEXT,write.getJSONObject("text").getString("cfi"));
            assertGet("/api/v1/reading-progress?fileId=42");
        }
    }

    @Test public void zeroAndPartialListeningMarkersAreNotTextPositions() throws Exception {
        for (String field:new String[]{"seconds","fragment","sectionIndex","percentage","updatedAt"}) {
            JSONObject row=entry(OLD,FIRST,12);
            row.getJSONObject("narration").put(field,field.equals("updatedAt") ? NEW :
                    field.equals("fragment") ? "fragment" : 0);
            get(row);
            assertEquals(FIRST,new ProgressSync.Session(api,42,book,null).position().getString("cfi"));
            assertGet("/api/v1/reading-progress?fileId=42");
        }
    }

    @Test public void changedListeningFieldAloneStopsBeforePut() throws Exception {
        for (String field:new String[]{"seconds","fragment","sectionIndex","percentage","updatedAt"}) {
            get(listening(entry(OLD,FIRST,12)));
            ProgressSync plan=prepare();
            JSONObject moved=listening(entry(OLD,FIRST,12));
            moved.getJSONObject("narration").put(field,field.equals("updatedAt") ? OLD :
                    field.equals("fragment") ? "part#next" : 1);
            get(moved);
            assertThrows(ProgressSync.MarkerIssue.class,plan::confirm);
            assertThrows(IOException.class,plan::confirm);
            assertGet("/api/v1/reading-progress?fileId=42");
            assertGet("/api/v1/reading-progress?fileId=42");
        }
        assertEquals(10,server.getRequestCount());
    }

    @Test public void listeningStartedAfterOpeningStopsAutoWithoutRetry() throws Exception {
        get(entry(OLD,FIRST,12));
        ProgressSync.Session session=new ProgressSync.Session(api,42,book,null);
        JSONObject started=entry(OLD,FIRST,12);
        started.getJSONObject("narration").put("seconds",0);
        get(started);
        server.enqueue(new MockResponse().setResponseCode(500));
        assertThrows(IOException.class,()->session.send(new ProgressSync.Ticket(4)));
        assertThrows(IOException.class,()->session.send(new ProgressSync.Ticket(5)));
        assertEquals(2,server.getRequestCount());
    }

    @Test public void bothResponsesMustPreserveOriginalListeningMarker() throws Exception {
        for (int lost:new int[]{1,2,3}) {
            JSONObject before=listening(entry(OLD,FIRST,12));
            get(before);
            get(before);
            JSONObject ok=listening(entry(NEW,NEXT,50)), cleared=entry(NEW,NEXT,50);
            result("saved",(lost&1)==0 ? ok : cleared);
            get((lost&2)==0 ? ok : cleared);
            ProgressSync.Session session=new ProgressSync.Session(api,42,book,null);
            IOException failure=assertThrows(IOException.class,()->session.send(new ProgressSync.Ticket(4)));
            assertTrue(failure.getMessage().contains("не подтверждено"));
            assertThrows(IOException.class,()->session.send(new ProgressSync.Ticket(5)));
            assertEquals(FIRST,session.position().getString("cfi"));
            assertGet("/api/v1/reading-progress?fileId=42");
            assertGet("/api/v1/reading-progress?fileId=42");
            assertEquals("PUT",server.takeRequest().getMethod());
            assertGet("/api/v1/reading-progress?fileId=42");
        }
    }

    @Test public void malformedListeningDataAndOtherLocatorsRemainBlocked() throws Exception {
        JSONObject missing=entry(OLD,FIRST,12);
        missing.getJSONObject("narration").remove("seconds");
        JSONObject page=listening(entry(OLD,FIRST,12));
        page.getJSONObject("text").put("page",0);
        JSONObject kobo=listening(entry(OLD,FIRST,12));
        kobo.getJSONObject("kobo").put("value","secret");
        for (JSONObject bad:new JSONObject[]{missing,page,kobo,listening(entry(null,null,0)),
                listening(entry(OLD,null,35)),listening(entry(OLD,"??",1)),listening(entry(OLD,FIRST,61)),
                listening(entry(OLD,NEXT,12)),listening(entry(OLD,FIRST,12)).put("koreader","secret")}) {
            get(bad);
            assertThrows(IOException.class,this::prepare);
            assertGet("/api/v1/reading-progress?fileId=42");
        }
        for (Object[] invalid:new Object[][]{{"seconds",-1},{"seconds","1"},{"sectionIndex",0.5},
                {"sectionIndex",2147483648L},{"sectionIndex",-1},{"fragment",false},
                {"fragment",new String(new char[4097])},{"percentage",101},{"percentage",-1},
                {"updatedAt","secret"},{"unknown",0}}) {
            JSONObject bad=listening(entry(OLD,FIRST,12));
            bad.getJSONObject("narration").put((String)invalid[0],invalid[1]);
            get(bad);
            IOException failure=assertThrows(IOException.class,this::prepare);
            assertFalse(failure.getMessage().contains("secret"));
            assertGet("/api/v1/reading-progress?fileId=42");
        }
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

    @Test public void manualAndAutoSyncAcceptVerifiedAndroidPageRange() throws Exception {
        // The entire second paragraph is the common path. The local point is one letter ahead.
        String range = "epubcfi(/6/2!/4/2/4,,/1:2)";
        String point = "epubcfi(/6/2!/4/2/4/1:1)";
        JSONObject before = entry(OLD,range,49.75);
        JSONObject after = entry(NEW,point,62.5);
        for (boolean manual : new boolean[]{true,false}) {
            get(before);
            get(before);
            result("saved",after);
            get(after);
            if (manual) {
                ProgressSync plan = ProgressSync.prepare(api,42,book,5,null);
                assertEquals(62.5,plan.percentage,0.0001);
                plan.confirm();
            } else {
                ProgressSync.Session session = new ProgressSync.Session(api,42,book,null);
                assertFalse(session.send(new ProgressSync.Ticket(4)));
                assertTrue(session.send(new ProgressSync.Ticket(5)));
            }
            assertGet("/api/v1/reading-progress?fileId=42");
            assertGet("/api/v1/reading-progress?fileId=42");
            RecordedRequest put = server.takeRequest();
            assertEquals("PUT",put.getMethod());
            assertEquals("/api/v1/reading-progress",put.getPath());
            JSONObject write = new JSONObject(put.getBody().readUtf8()).getJSONArray("writes").getJSONObject(0);
            assertEquals(point,write.getJSONObject("text").getString("cfi"));
            assertEquals(OLD,write.getString("editedAt"));
            assertGet("/api/v1/reading-progress?fileId=42");
        }
    }

    @Test public void lowerServerPercentageCannotBypassRangeChecks() throws Exception {
        String[] unsafe = {
                "epubcfi(/6/2!/4/2/4,,/1:3)",       // Same start as local.
                "epubcfi(/6/2!/4/2/4,/1:1,/1:3)",   // Server is ahead.
                "epubcfi(/6/2!/4/2,/2,/4/1:99)",    // Unknown end.
                "epubcfi(/6/2!/4)"                   // No visible node.
        };
        for (int i=0; i<unsafe.length; i++) {
            JSONObject remote = entry(OLD,unsafe[i],1);
            get(remote);
            assertThrows(IOException.class,this::prepare);
            get(remote);
            if (i<2) {
                ProgressSync.Session session = new ProgressSync.Session(api,42,book,null);
                assertFalse(session.send(new ProgressSync.Ticket(4)));
            } else {
                assertThrows(ProgressSync.UnknownCfi.class,()->new ProgressSync.Session(api,42,book,null));
            }
            assertGet("/api/v1/reading-progress?fileId=42");
            assertGet("/api/v1/reading-progress?fileId=42");
        }
        assertEquals(2*unsafe.length,server.getRequestCount());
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

    @Test public void textTimestampAloneInvalidatesPendingWrite() throws Exception {
        get(entry(OLD,FIRST,12));
        ProgressSync plan = prepare();
        JSONObject changed = entry(OLD,FIRST,12);
        changed.getJSONObject("text").put("updatedAt",NEW);
        get(changed);
        server.enqueue(new MockResponse().setResponseCode(500)); // Fail fast on an unexpected PUT.
        assertThrows(IOException.class,plan::confirm);
        assertEquals(2,server.getRequestCount());
        assertGet("/api/v1/reading-progress?fileId=42");
        assertGet("/api/v1/reading-progress?fileId=42");
    }

    @Test public void unsafeOrUnrecognizedPositionsNeverWrite() throws Exception {
        JSONObject audio = entry(OLD,FIRST,12);
        audio.getJSONObject("narration").put("seconds",-20);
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

    @Test public void changedMarkupBlocksFirstAutoWriteEvenWithIdenticalText() throws Exception {
        String oldXml = "<FictionBook><body><section><p><emphasis>А</emphasis>БВГ</p></section></body></FictionBook>";
        String newXml = oldXml.replace("<emphasis>А</emphasis>БВГ", "АБ<emphasis>В</emphasis>Г");
        byte[] bytes = oldXml.getBytes("UTF-8");
        Fb2 local = Fb2.parse(new ByteArrayInputStream(bytes), new KXmlParser());
        Fb2 remote = Fb2.parse(new ByteArrayInputStream(newXml.getBytes("UTF-8")), new KXmlParser());
        assertEquals(local.revision, remote.revision);
        String cfi = "epubcfi(/6/2!/4/2/2/2/1:0)";
        assertEquals(0, local.positions.resolve(cfi, local.text));
        assertEquals(2, remote.positions.resolve(cfi, remote.text));

        File cached = File.createTempFile("markup", ".fb2");
        try {
            java.nio.file.Files.write(cached.toPath(), bytes);
            get(entry(OLD,cfi,40));
            server.enqueue(new MockResponse().setBody(newXml));
            server.enqueue(new MockResponse().setResponseCode(500));
            ProgressSync.Session session = new ProgressSync.Session(api,42,local,cached);
            assertThrows(IOException.class, () -> session.send(new ProgressSync.Ticket(3)));
            assertThrows(IOException.class, () -> session.send(new ProgressSync.Ticket(4)));
            assertEquals(2,server.getRequestCount());
            assertGet("/api/v1/reading-progress?fileId=42");
            assertGet("/api/v1/books/files/42/serve");
        } finally { cached.delete(); }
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
