package dev.yingzhou.app.reader.legado.runtime;

import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** 0.16.7 真机回归：tab 重声明、封面 js 解析、浏览器形请求头。 */
public class ReaderFix0167Test {
    private static final String BASE = "https://source.example.org";

    private LegadoRuntime reader(JSONObject source, Map<String, String> pages,
                                 List<RuntimeHttp.Request> seen) throws Exception {
        return new LegadoRuntime("fix0167", source.toString(), new RuntimeState.Memory(),
            req -> {
                if (seen != null) seen.add(req);
                return new RuntimeHttp.Response(req.url, 200,
                    pages.getOrDefault(req.url, ""), Collections.emptyMap());
            });
    }

    private JSONObject exploreSource(JSONObject ruleExplore) throws Exception {
        return new JSONObject().put("bookSourceUrl", BASE)
            .put("exploreUrl", new JSONArray().put(new JSONObject()
                .put("title", "最近更新").put("url", BASE + "/list.html")))
            .put("ruleExplore", ruleExplore);
    }

    private JSONObject firstBook(LegadoRuntime r) throws Exception {
        return r.call("category", "cat:0", 1, Collections.emptyMap(), "", "", "")
            .getJSONArray("list").getJSONObject(0);
    }

    @Test public void constRedeclaredAcrossFieldRulesDoesNotFail() throws Exception {
        // 光遇详情形：jsLib 与每条字段规则都声明 const tab，共享作用域下
        // 第二条规则曾抛 TypeError: redeclaration of const tab。
        JSONObject source = exploreSource(new JSONObject()
                .put("bookList", ".row")
                .put("name", "<js>const tab='小说'; '测试书'</js>")
                .put("author", "<js>const tab='作者'; tab</js>")
                .put("bookUrl", "a@href"))
            .put("jsLib", "const tab='lib';");
        Map<String, String> pages = Collections.singletonMap(BASE + "/list.html",
            "<div class=row><a href='/book/1'>x</a></div>");
        JSONObject book = firstBook(reader(source, pages, null));
        assertEquals("测试书", book.getString("vod_name"));
        assertEquals("作者", book.getString("vod_author"));
    }

    @Test public void coverJsOptionResolvesFreshUrl() throws Exception {
        // 番茄形：coverUrl 返回 url,{"js":"...","headers":{...}}，宿主必须
        // 执行 js 拿新签名封面，而不是把过期原图交给 Coil 吃 403。
        JSONObject source = exploreSource(new JSONObject()
                .put("bookList", ".row")
                .put("name", "a@text")
                .put("bookUrl", "a@href")
                .put("coverUrl", "<js>'https://cdn.example.net/stale.jpg,'"
                    + "+JSON.stringify({js:\"freshCover()\",headers:{Referer:'https://fanqienovel.com/'}})</js>"))
            .put("jsLib", "function freshCover(){return 'https://cdn.example.net/fresh.jpg';}");
        Map<String, String> pages = Collections.singletonMap(BASE + "/list.html",
            "<div class=row><a href='/book/1'>测试书</a></div>");
        JSONObject book = firstBook(reader(source, pages, null));
        assertEquals("https://cdn.example.net/fresh.jpg", book.getString("vod_pic"));
        assertEquals("https://fanqienovel.com/",
            new JSONObject(book.getString("vod_pic_headers")).getString("Referer"));
    }

    @Test public void coverOptionsParseKeepsJs() {
        CoverUrls.Parsed parsed = CoverUrls.parse(
            "https://cdn.example.net/a.jpg,{\"js\":\"fresh()\",\"headers\":{\"Referer\":\"https://s.example.org/\"}}");
        assertEquals("https://cdn.example.net/a.jpg", parsed.url);
        assertEquals("fresh()", parsed.js);
        assertEquals("https://s.example.org/", parsed.headers.get("Referer"));
    }

    @Test public void sameOriginApiGetsBrowserHeaders() throws Exception {
        // 爱丽丝形：同源章节 API 拒绝无 Referer/Origin 的裸请求。
        JSONObject source = exploreSource(new JSONObject()
            .put("bookList", ".row").put("name", "a@text").put("bookUrl", "a@href"));
        Map<String, String> pages = Collections.singletonMap(BASE + "/list.html",
            "<div class=row><a href='/book/1'>测试书</a></div>");
        List<RuntimeHttp.Request> seen = new ArrayList<>();
        firstBook(reader(source, pages, seen));
        assertFalse(seen.isEmpty());
        Map<String, String> headers = seen.get(0).headers;
        assertEquals(BASE, headers.get("Origin"));
        assertNotNull(headers.get("Referer"));
        assertEquals("same-origin", headers.get("Sec-Fetch-Site"));
    }
}
