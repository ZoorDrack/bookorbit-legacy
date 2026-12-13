package org.bookorbitlegacy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import okhttp3.mockwebserver.*;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReadingSessionTest {
    private final List<ReadingSession.Snapshot> writes = new ArrayList<>();
    private final ReadingSession clock = new ReadingSession(42, writes::add);

    @Test public void shortViewAndRepeatedPauseCannotAddTime() {
        clock.resume(100, 0);
        clock.pause(10099);
        clock.pause(40000);
        clock.activity(60000, 0);
        clock.checkpoint(70000);
        assertTrue(writes.isEmpty());
        clock.resume(80000, 1);
        clock.pause(80001);
        assertEquals(10, writes.get(0).seconds);
        assertEquals(79901L, writes.get(0).end);
    }

    @Test public void checkpointsAndCloseShareIdAndExcludeLockedTime() {
        clock.resume(0, 1000);
        clock.checkpoint(60000);
        clock.pause(60000);
        clock.resume(100000, 9000000);
        clock.resume(120000, 1);
        clock.pause(125000);
        assertEquals(2, writes.size());
        assertEquals(60, writes.get(0).seconds);
        ReadingSession.Snapshot s = writes.get(1);
        assertEquals(writes.get(0).id, s.id);
        assertEquals(85, s.seconds);
        assertEquals(1000, s.start);
        assertEquals(126000, s.end);
        assertEquals(s.encode(), ReadingSession.Snapshot.decode(s.id,s.encode()).encode());
    }

    @Test public void delayedTimerCannotCountPastIdleLimit() {
        clock.resume(0, 0);
        clock.activity(240000, 240000);
        clock.checkpoint(900000);
        clock.checkpoint(960000);
        clock.activity(970000, 970000);
        clock.pause(981000);
        assertEquals(2, writes.size());
        assertEquals(540, writes.get(0).seconds);
        assertEquals(540000, writes.get(0).end);
        assertEquals(11, writes.get(1).seconds);
        assertNotEquals(writes.get(0).id, writes.get(1).id);
    }

    @Test public void longBackgroundStartsAnotherSession() {
        clock.resume(0, 0);
        clock.pause(12000);
        clock.resume(900000, 900000);
        clock.pause(926000);
        assertEquals(12, writes.get(0).seconds);
        assertEquals(26, writes.get(1).seconds);
        assertNotEquals(writes.get(0).id, writes.get(1).id);
    }

    @Test public void retryUsesSameFileAndSessionWithoutProgress() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            server.enqueue(new MockResponse().setBody("{\"accessToken\":\"mock\",\"user\":{\"id\":2}}"));
            server.enqueue(new MockResponse().setResponseCode(503));
            server.enqueue(new MockResponse().setResponseCode(200).setBody("login"));
            server.enqueue(new MockResponse().setResponseCode(204));
            Api api = new Api(server.url("/").toString());
            api.login("demo", "demo");
            server.takeRequest();
            String id = UUID.randomUUID().toString();
            ReadingSession.Snapshot s = new ReadingSession.Snapshot(id,42,0,16500,15);
            assertEquals(503, assertThrows(Api.HttpError.class, () -> api.sendSession(s)).code);
            assertEquals(200, assertThrows(Api.HttpError.class, () -> api.sendSession(s)).code);
            api.sendSession(ReadingSession.Snapshot.decode(id, s.encode()));
            for (int i=0; i<3; i++) {
                RecordedRequest r = server.takeRequest();
                assertEquals("/api/v1/books/files/42/sessions", r.getPath());
                assertEquals("POST", r.getMethod());
                assertEquals("Bearer mock", r.getHeader("Authorization"));
                JSONObject data = new JSONObject(r.getBody().readUtf8());
                assertEquals(6, data.length());
                assertEquals(id, data.getString("sessionId"));
                assertEquals(15, data.getInt("durationSeconds"));
                assertEquals("1970-01-01T00:00:00.000Z", data.getString("startedAt"));
                assertEquals("1970-01-01T00:00:16.500Z", data.getString("endedAt"));
                assertEquals("android", data.getString("source"));
                assertEquals("read", data.getString("sessionType"));
            }
        }
    }
}
