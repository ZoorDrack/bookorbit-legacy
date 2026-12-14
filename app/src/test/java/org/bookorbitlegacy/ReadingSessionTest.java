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
    private double position = 37.2;
    private final ReadingSession clock = new ReadingSession(42, writes::add, () -> position);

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

    @Test public void sameSessionTracksNetChangeThroughCheckpointsAndBackwardsJumps() {
        clock.resume(0, 1000);
        position = 42.8;
        clock.checkpoint(60000);
        position = 80;
        clock.pause(70000);
        clock.resume(82000, 83000);
        position = 33.333333;
        clock.pause(102000);
        assertEquals(3, writes.size());
        assertEquals(5.6, writes.get(0).progressDelta, 0);
        assertEquals(42.8, writes.get(0).endProgress, 0);
        assertEquals(42.8, writes.get(1).progressDelta, 0);
        ReadingSession.Snapshot last = writes.get(2);
        assertEquals(writes.get(0).id, last.id);
        assertEquals(90, last.seconds);
        assertEquals(-3.8667, last.progressDelta, 0);
        assertEquals(33.333333, last.endProgress, 0);
    }

    @Test public void noMovementIsZeroAndNewSessionStartsFromCurrentPage() {
        clock.resume(0, 0);
        clock.checkpoint(ReadingSession.IDLE);
        assertEquals(0, writes.get(0).progressDelta, 0);
        position = 50;
        clock.activity(400000, 400000);
        position = 0;
        clock.pause(420000);
        assertEquals(-50, writes.get(1).progressDelta, 0);
        assertEquals(0, writes.get(1).endProgress, 0);
        clock.resume(820000, 820000);
        position = 100;
        clock.pause(840000);
        assertEquals(100, writes.get(2).progressDelta, 0);
        assertNotEquals(writes.get(1).id, writes.get(2).id);
    }

    @Test public void rejectIncompleteAndInvalidStoredPercentages() {
        String id = UUID.randomUUID().toString();
        for (String invalid : new String[]{"101:1","NaN:2","32:Infinity","12:20","44","11:"})
            assertThrows(IllegalArgumentException.class, () ->
                    ReadingSession.Snapshot.decode(id,"42:0:16500:15:"+invalid));
    }

    @Test public void retryUsesOriginalPercentagesAndLegacyRecordsStayTimeOnly() throws Exception {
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
            ReadingSession.Snapshot s = new ReadingSession.Snapshot(id,42,0,16500,15,42.8,5.6);
            assertEquals(503, assertThrows(Api.HttpError.class, () -> api.sendSession(s)).code);
            assertEquals(200, assertThrows(Api.HttpError.class, () -> api.sendSession(s)).code);
            api.sendSession(ReadingSession.Snapshot.decode(id, s.encode()));
            for (int i=0; i<3; i++) {
                RecordedRequest r = server.takeRequest();
                assertEquals("/api/v1/books/files/42/sessions", r.getPath());
                assertEquals("POST", r.getMethod());
                assertEquals("Bearer mock", r.getHeader("Authorization"));
                JSONObject data = new JSONObject(r.getBody().readUtf8());
                assertEquals(8, data.length());
                assertEquals(42.8, data.getDouble("endProgress"), 0);
                assertEquals(5.6, data.getDouble("progressDelta"), 0);
                assertEquals(id, data.getString("sessionId"));
                assertEquals(15, data.getInt("durationSeconds"));
                assertEquals("1970-01-01T00:00:00.000Z", data.getString("startedAt"));
                assertEquals("1970-01-01T00:00:16.500Z", data.getString("endedAt"));
                assertEquals("android", data.getString("source"));
                assertEquals("read", data.getString("sessionType"));
            }
            server.enqueue(new MockResponse().setResponseCode(204));
            ReadingSession.Snapshot old = ReadingSession.Snapshot.decode(UUID.randomUUID().toString(),"42:0:16500:15");
            assertEquals("42:0:16500:15", old.encode());
            api.sendSession(old);
            JSONObject legacy = new JSONObject(server.takeRequest().getBody().readUtf8());
            assertEquals(6, legacy.length());
            assertFalse(legacy.has("endProgress") || legacy.has("progressDelta"));
        }
    }
}
