package dev.yingzhou.app.reader.legado.runtime;

import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/**
 * 光遇聚合 shape (2026-12-16 真机 [list/book_url]): category rows are fine,
 * but bookUrl/tocUrl/chapterUrl are data:;base64 envelopes with ,{"type":...}
 * options. joinSpec used to reject the data: scheme, so every row counted as
 * a bad link. Aggregate rows also carry per-item tab （小说/漫画/...).
 * Legado semantics: any non-empty options.type hex-encodes the body, so
 * custom aggregate types (gydetail/gycatalog/gycontent) arrive hex-encoded
 * and init / chapterList / content must JSON.parse(java.hexDecodeToString(result)).
 */
public class GuangyuAggregateDataUrlTest {
    private static final String BASE = "https://v1.example.org";

    private JSONObject source() throws Exception {
        JSONObject explore = new JSONObject()
            .put("bookList", "$.data")
            .put("name", "$.book_name")
            .put("author", "$.author")
            .put("coverUrl", "$.thumb_url")
            .put("bookUrl", "<js>let d={book_id:result.book_id,tab:result.tab||'小说'};"
                + "`data:;base64,${java.base64Encode(JSON.stringify(d))},{\"type\":\"gydetail\"}`</js>");
        JSONObject info = new JSONObject()
            .put("init", "<js>let res=JSON.parse(java.hexDecodeToString(result));"
                + "if(!String(baseUrl).startsWith('data:')) throw 'baseUrl not data';"
                + "({book_name:'聚合书',author:'作者',thumb_url:'https://img.example.org/c.jpg',"
                + "book_id:res.book_id,tab:res.tab})</js>")
            .put("name", "$.book_name").put("author", "$.author").put("coverUrl", "$.thumb_url")
            .put("tocUrl", "<js>let d={book_id:result.book_id,tab:result.tab};"
                + "`data:;base64,${java.base64Encode(JSON.stringify(d))},{\"type\":\"gycatalog\"}`</js>");
        JSONObject toc = new JSONObject()
            .put("chapterList", "<js>let res=JSON.parse(java.hexDecodeToString(result));"
                + "[{title:'第一章',item_id:'1',tab:res.tab}]</js>")
            .put("chapterName", "$.title")
            .put("chapterUrl", "<js>let d={item_id:result.item_id,title:result.title,tab:result.tab};"
                + "`data:;base64,${java.base64Encode(JSON.stringify(d))},{\"type\":\"gycontent\"}`</js>");
        JSONObject content = new JSONObject()
            .put("content", "<js>let res=JSON.parse(java.hexDecodeToString(result));"
                + "'正文内容 '+res.title</js>");
        return new JSONObject().put("bookSourceUrl", "光遇聚合").put("bookSourceType", 0)
            .put("exploreUrl", new JSONArray().put(new JSONObject()
                .put("title", "巅峰榜").put("url", BASE + "/get_discover?page={{page}}")))
            .put("ruleExplore", explore).put("ruleBookInfo", info)
            .put("ruleToc", toc).put("ruleContent", content);
    }

    private LegadoRuntime reader() throws Exception {
        String list = "{\"data\":["
            + "{\"book_name\":\"小说甲\",\"book_id\":\"11\",\"author\":\"甲\",\"tab\":\"小说\","
            + "\"thumb_url\":\"https://img.example.org/a.jpg\"},"
            + "{\"book_name\":\"漫画乙\",\"book_id\":\"22\",\"author\":\"乙\",\"tab\":\"漫画\","
            + "\"thumb_url\":\"https://img.example.org/b.jpg\"}]}";
        return new LegadoRuntime("guangyu", source().toString(), new RuntimeState.Memory(),
            req -> new RuntimeHttp.Response(req.url, 200,
                req.url.startsWith(BASE) ? list : "", Collections.emptyMap()));
    }

    @Test public void categoryDataBookUrlsListWithPerItemTab() throws Exception {
        JSONArray books = reader().call("category", "cat:0", 1,
            Collections.emptyMap(), "", "", "").getJSONArray("list");
        assertEquals(2, books.length());
        assertTrue(books.getJSONObject(0).getString("vod_id").startsWith("data:;base64,"));
        assertEquals("novel", books.getJSONObject(0).getString("contentType"));
        assertEquals("pics", books.getJSONObject(1).getString("contentType"));
    }

    @Test public void detailTocContentThroughDataEnvelopes() throws Exception {
        LegadoRuntime r = reader();
        String bookId = r.call("category", "cat:0", 1, Collections.emptyMap(), "", "", "")
            .getJSONArray("list").getJSONObject(0).getString("vod_id");
        JSONObject detail = r.call("detail", bookId, 1, Collections.emptyMap(), "", "", "")
            .getJSONArray("list").getJSONObject(0);
        assertEquals("聚合书", detail.getString("vod_name"));
        String playUrl = detail.getString("vod_play_url");
        String token = playUrl.substring(playUrl.indexOf('$') + 1);
        JSONObject chapter = r.call("content", token, 1, Collections.emptyMap(), "", bookId, "");
        assertTrue(chapter.toString().contains("正文内容"));
    }

    @Test public void joinSpecKeepsDataEnvelopeVerbatim() {
        String spec = "data:;base64,eyJhIjoxfQ==,{\"type\":\"gydetail\"}";
        assertEquals(spec, RuntimeHttp.joinSpec(BASE + "/get_discover", spec));
        assertEquals("data:;base64,eyJhIjoxfQ==",
            RuntimeHttp.join("data:;base64,eyJhIjoxfQ==,{\"type\":\"x\"}", "data:;base64,eyJhIjoxfQ=="));
    }
}
