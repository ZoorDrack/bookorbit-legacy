package org.bookorbitlegacy;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReadingShelfTest {
    private JSONObject book(int id,String primary,double progress) throws Exception {
        return new JSONObject().put("id",id).put("title","Маяк").put("authors",new JSONArray().put("А").put("Б"))
                .put("readingProgress",progress).put("files",new JSONArray()
                        .put(new JSONObject().put("id",90).put("format","fb2").put("role","extra"))
                        .put(new JSONObject().put("id",100+id).put("format",primary).put("role","primary")));
    }

    @Test public void continueReadingUsesPrimaryFileProgressInServerOrder() throws Exception {
        MockWebServer server=new MockWebServer();
        JSONArray cards=new JSONArray().put(book(7,"epub",66)).put(book(9,"FB2",37.5)).put(book(9,"fb2",39))
                .put(book(8,"fb2",62)).put(book(10,"fb2",100)).put(book(11,"fb2",0)).put(new JSONObject());
        server.enqueue(new MockResponse().setBody(new JSONObject().put("books",cards).put("total",7).toString()));
        server.start();
        try {
            Api api=new Api("127.0.0.1:"+server.getPort());
            List<ReadingShelf.Item> items=ReadingShelf.parse(api.continueReading());
            RecordedRequest r=server.takeRequest();
            assertEquals("GET",r.getMethod());
            assertEquals("/api/v1/dashboard/scrollers/continue-reading?limit=50",r.getPath());
            assertEquals(2,items.size());
            assertEquals(9,items.get(0).bookId);
            assertEquals(109,items.get(0).fileId);
            assertEquals(37.5,items.get(0).percent,0.001);
            assertEquals("Маяк\nА, Б",items.get(0).label);
            assertEquals(108,items.get(1).fileId);
        } finally { server.shutdown(); }
    }

    @Test public void localProgressSurvivesCacheAndAnOlderResponse() throws Exception {
        List<ReadingShelf.Item> cached=Arrays.asList(
                new ReadingShelf.Item(0,108,"Маяк",53,true),
                new ReadingShelf.Item(7,107,"Даль",19,false));
        cached=ReadingShelf.decode(ReadingShelf.encode(cached));
        List<ReadingShelf.Item> result=ReadingShelf.merge(cached,ReadingShelf.parse(new JSONArray().put(book(8,"fb2",12))));
        assertEquals(1,result.size());
        assertEquals(8,result.get(0).bookId);
        assertTrue(result.get(0).local);
        assertEquals(53,result.get(0).percent,0.001);
        result=ReadingShelf.merge(result,ReadingShelf.parse(new JSONArray().put(book(8,"fb2",70))));
        assertEquals(70,result.get(0).percent,0.001);
        assertFalse(result.get(0).local);
        assertTrue(ReadingShelf.merge(result,Collections.emptyList()).isEmpty());
    }
}
