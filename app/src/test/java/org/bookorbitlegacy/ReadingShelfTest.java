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

    private List<ReadingShelf.Item> refresh(List<ReadingShelf.Item> cached,JSONArray cards) {
        ReadingShelf.Cache shelf=new ReadingShelf.Cache();
        shelf.books.addAll(cached);
        return ReadingShelf.merge(shelf,ReadingShelf.parse(cards)).books;
    }

    @Test public void continueReadingUsesPrimaryFileProgressInServerOrder() throws Exception {
        MockWebServer server=new MockWebServer();
        JSONArray cards=new JSONArray().put(book(7,"epub",66)).put(book(9,"FB2",37.5)).put(book(9,"fb2",39))
                .put(book(8,"fb2",62)).put(book(10,"fb2",100)).put(book(11,"fb2",0)).put(new JSONObject());
        server.enqueue(new MockResponse().setBody(new JSONObject().put("books",cards).put("total",7).toString()));
        server.start();
        try {
            Api api=new Api("127.0.0.1:"+server.getPort());
            List<ReadingShelf.Item> items=refresh(Collections.emptyList(),api.continueReading());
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
        cached=ReadingShelf.decode(ReadingShelf.encode(cached)).books;
        List<ReadingShelf.Item> result=refresh(cached,new JSONArray().put(book(8,"fb2",12)));
        assertEquals(1,result.size());
        assertEquals(8,result.get(0).bookId);
        assertTrue(result.get(0).local);
        assertEquals(53,result.get(0).percent,0.001);
        result=refresh(result,new JSONArray().put(book(8,"fb2",70)));
        assertEquals(70,result.get(0).percent,0.001);
        assertFalse(result.get(0).local);
        assertTrue(refresh(result,new JSONArray()).isEmpty());
    }

    @Test public void hidesDisplayedHundredPercentFromServerAndOldOfflineCache() throws Exception {
        JSONArray cards=new JSONArray().put(book(1,"fb2",99.949)).put(book(2,"fb2",99.95))
                .put(book(3,"fb2",99.999)).put(book(4,"fb2",100));
        List<ReadingShelf.Item> remote=refresh(Collections.emptyList(),cards);
        assertEquals(1,remote.size());
        assertEquals(99.949,remote.get(0).percent,0);
        String old="[[1,101,\"A\",99.949,true],[2,102,\"B\",99.95,false],"
                + "[3,103,\"C\",99.999,true],[4,104,\"D\",100,false]]";
        ReadingShelf.Cache cached=ReadingShelf.decode(old);
        assertEquals(1,cached.books.size());
        assertEquals(101,cached.books.get(0).fileId);
        assertEquals(99.949,cached.books.get(0).percent,0);
        assertEquals(Collections.singleton("103"),cached.pending);
        ReadingShelf.Cards older=ReadingShelf.parse(new JSONArray().put(book(3,"fb2",90)));
        ReadingShelf.Cache result=ReadingShelf.merge(cached,older);
        assertEquals(1,result.books.size());
        assertEquals(101,result.books.get(0).fileId);
        assertEquals(Collections.singleton("103"),result.pending);
    }

    @Test public void finishedServerCardsOverrideOlderLocalPreviewsOnlyForTheirPrimaryFiles() throws Exception {
        List<ReadingShelf.Item> cached=Arrays.asList(
                new ReadingShelf.Item(1,101,"A",25,true),new ReadingShelf.Item(2,102,"B",50,true),
                new ReadingShelf.Item(3,103,"C",80,true),new ReadingShelf.Item(4,104,"D",36,true),
                new ReadingShelf.Item(1,90,"Extra",12,true));
        JSONArray cards=new JSONArray().put(book(1,"fb2",100)).put(book(2,"fb2",99.95))
                .put(book(3,"fb2",40).put("readStatus",new JSONObject().put("status","read")))
                .put(book(1,"fb2",1)).put(book(5,"fb2",10).put("readStatus",new JSONObject().put("status","rereading")));
        List<ReadingShelf.Item> result=refresh(cached,cards);
        assertEquals(3,result.size());
        assertEquals(104,result.get(0).fileId);
        assertEquals(90,result.get(1).fileId);
        assertEquals(105,result.get(2).fileId);
    }
}
