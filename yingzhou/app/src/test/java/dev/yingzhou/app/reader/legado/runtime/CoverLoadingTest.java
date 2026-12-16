package dev.yingzhou.app.reader.legado.runtime;

import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class CoverLoadingTest {
    private static final String BASE = "https://source.example.org";

    private LegadoRuntime reader(JSONObject source, Map<String, String> pages) throws Exception {
        return new LegadoRuntime("sample", source.toString(), new RuntimeState.Memory(),
            req -> new RuntimeHttp.Response(req.url, 200,
                pages.getOrDefault(req.url, ""), Collections.emptyMap()));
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

    @Test public void exploreWithoutCoverRuleFallsBackToRowImage() throws Exception {
        // 红牛影视 shape: ruleExplore has no coverUrl at all.
        JSONObject rule = new JSONObject().put("bookList", ".row")
            .put("name", "a@text").put("bookUrl", "a@href");
        Map<String, String> pages = Collections.singletonMap(BASE + "/list.html",
            "<div class=row><img data-src='/covers/1.jpg' src='/img/loading.gif'>"
                + "<a href='/book/1'>测试书</a></div>");
        JSONObject book = firstBook(reader(exploreSource(rule), pages));
        assertEquals(BASE + "/covers/1.jpg", book.getString("vod_pic"));
    }

    @Test public void textOnlyListEnrichesCoverFromDetailAndCaches() throws Exception {
        // 红牛影视 listing rows are text-only; the cover lives on the detail page.
        JSONObject source = exploreSource(new JSONObject().put("bookList", ".xing_vb ul")
            .put("name", ".xing_vb4 a@text").put("bookUrl", ".xing_vb4 a@href"))
            .put("ruleBookInfo", new JSONObject()
                .put("coverUrl", "@css:.vodImg>strong>img@src"));
        Map<String, String> pages = new HashMap<>();
        pages.put(BASE + "/list.html",
            "<div class=xing_vb><ul><li><span class=xing_vb4>"
                + "<a href='/vod/detail/1'>我的假扮男友</a></span></li></ul></div>");
        pages.put(BASE + "/vod/detail/1",
            "<div class=vodImg><img class=lazy alt='我的假扮男友' "
                + "src='https://img.example.net/cover/abc.jpg'></div>");
        List<String> visited = new ArrayList<>();
        LegadoRuntime r = new LegadoRuntime("hongniu-sample", source.toString(),
            new RuntimeState.Memory(), req -> {
                visited.add(req.url);
                return new RuntimeHttp.Response(req.url, 200,
                    pages.getOrDefault(req.url, ""), Collections.emptyMap());
            });
        JSONObject book = firstBook(r);
        assertEquals("https://img.example.net/cover/abc.jpg", book.getString("vod_pic"));
        assertEquals(BASE + "/",
            new JSONObject(book.getString("vod_pic_headers")).getString("Referer"));
        int afterFirst = visited.size();
        assertEquals("https://img.example.net/cover/abc.jpg",
            firstBook(r).getString("vod_pic"));
        // Second listing reuses the cached cover: only the list page is fetched.
        assertEquals(afterFirst + 1, visited.size());
    }

    @Test public void crossHostCoverCarriesSourceRefererAndStripsCookie() throws Exception {
        JSONObject rule = new JSONObject().put("bookList", ".row")
            .put("name", "a@text").put("bookUrl", "a@href")
            .put("coverUrl", "img@data-src");
        Map<String, String> pages = Collections.singletonMap(BASE + "/list.html",
            "<div class=row><img data-src='//cdn.example.net/c/1.jpg@headers:"
                + "{\"Referer\":\"https://source.example.org/\",\"Cookie\":\"secret=1\"}'>"
                + "<a href='/book/1'>测试书</a></div>");
        JSONObject book = firstBook(reader(exploreSource(rule), pages));
        assertEquals("https://cdn.example.net/c/1.jpg", book.getString("vod_pic"));
        JSONObject headers = new JSONObject(book.getString("vod_pic_headers"));
        assertEquals("https://source.example.org/", headers.getString("Referer"));
        assertFalse(headers.has("Cookie"));
    }

    @Test public void detailSelectorMissFallsBackToTitleAltImage() throws Exception {
        // 红牛影视 detail: rule wants .vodImg>strong>img, page has .vodImg>img.
        JSONObject source = new JSONObject().put("bookSourceUrl", BASE)
            .put("ruleBookInfo", new JSONObject()
                .put("name", "h2@text")
                .put("coverUrl", "@css:.vodImg>strong>img@src"))
            .put("ruleToc", new JSONObject()
                .put("chapterList", ".toc a").put("chapterName", "text").put("chapterUrl", "href"));
        String detail = "<div class=vodImg><img class=lazy "
            + "src='https://img.example.net/cover/abc.jpg' alt='我的假扮男友'></div>"
            + "<h2>我的假扮男友</h2><img src='/template/logo.png'>"
            + "<img src='/template/qq.png'><div class=toc><a href='/play/1'>正片</a></div>";
        LegadoRuntime r = reader(source,
            Collections.singletonMap(BASE + "/book/1", detail));
        JSONObject book = r.call("detail", BASE + "/book/1", 1,
            Collections.emptyMap(), "", "", "").getJSONArray("list").getJSONObject(0);
        assertEquals("https://img.example.net/cover/abc.jpg", book.getString("vod_pic"));
        JSONObject headers = new JSONObject(book.getString("vod_pic_headers"));
        assertEquals(BASE + "/", headers.getString("Referer"));
    }

    @Test public void dataUriAndNonAsciiCoversSurvive() throws Exception {
        JSONObject rule = new JSONObject().put("bookList", ".row")
            .put("name", "a@text").put("bookUrl", "a@href").put("coverUrl", "img@src");
        Map<String, String> pages = new HashMap<>();
        pages.put(BASE + "/list.html",
            "<div class=row><img src='data:image/png;base64,iVBORw0KGgo='>"
                + "<a href='/book/1'>甲</a></div>"
                + "<div class=row><img src='/封面/乙 书.jpg'><a href='/book/2'>乙</a></div>");
        JSONArray list = reader(exploreSource(rule), pages)
            .call("category", "cat:0", 1, Collections.emptyMap(), "", "", "")
            .getJSONArray("list");
        assertEquals("data:image/png;base64,iVBORw0KGgo=",
            list.getJSONObject(0).getString("vod_pic"));
        assertEquals(BASE + "/%E5%B0%81%E9%9D%A2/%E4%B9%99%20%E4%B9%A6.jpg",
            list.getJSONObject(1).getString("vod_pic"));
    }

    @Test public void coverResultShapesAreCleaned() {
        assertEquals("https://cdn.example.net/a.jpg?x=1&y=2",
            CoverUrls.parse("\"https://cdn.example.net/a.jpg?x=1&amp;y=2\"").url);
        assertEquals("/a.jpg", CoverUrls.parse("<img data-src='/a.jpg' src='/loading.gif'>").url);
        assertEquals("/a.jpg", CoverUrls.parse("/a.jpg 400w, /b.jpg 800w").url);
        assertEquals("https://cdn.example.net/a.jpg",
            CoverUrls.parse("[\"https://cdn.example.net/a.jpg\"]").url);
        CoverUrls.Parsed options = CoverUrls.parse(
            "https://cdn.example.net/a.jpg,{\"headers\":{\"Referer\":\"https://s.example.org/\"}}");
        assertEquals("https://cdn.example.net/a.jpg", options.url);
        assertEquals("https://s.example.org/", options.headers.get("Referer"));
        assertTrue(CoverUrls.symbolOnly("——"));
        assertTrue(CoverUrls.symbolOnly(" ··· "));
        assertFalse(CoverUrls.symbolOnly("电影"));
    }

    @Test public void symbolCategoriesFilteredKeepingOrdinals() throws Exception {
        JSONArray menu = new JSONArray()
            .put(new JSONObject().put("title", "首页").put("url", ""))
            .put(new JSONObject().put("title", "最近更新").put("url", "/a.html"))
            .put(new JSONObject().put("title", "——").put("url", ""))
            .put(new JSONObject().put("title", "——").put("url", "/sep.html"))
            .put(new JSONObject().put("title", "综艺").put("url", "/c.html"));
        JSONObject rule = new JSONObject().put("bookList", ".row")
            .put("name", "a@text").put("bookUrl", "a@href");
        JSONObject source = new JSONObject().put("bookSourceUrl", BASE)
            .put("exploreUrl", menu).put("ruleExplore", rule);
        List<String> visited = new ArrayList<>();
        LegadoRuntime r = new LegadoRuntime("sample", source.toString(),
            new RuntimeState.Memory(), req -> {
                visited.add(req.url);
                return new RuntimeHttp.Response(req.url, 200,
                    "<div class=row><a href='/book/1'>测试书</a></div>",
                    Collections.emptyMap());
            });
        JSONArray classes = r.call("home", "", 1, Collections.emptyMap(), "", "", "")
            .getJSONArray("class");
        assertEquals(2, classes.length());
        assertEquals("cat:0", classes.getJSONObject(0).getString("type_id"));
        assertEquals("首页", classes.getJSONObject(0).getString("section"));
        // 综艺 is the third linked row: its ordinal must not shift.
        assertEquals("cat:2", classes.getJSONObject(1).getString("type_id"));
        assertEquals("综艺", classes.getJSONObject(1).getString("type_name"));
        assertEquals("首页", classes.getJSONObject(1).getString("section"));
        r.call("category", "cat:2", 1, Collections.emptyMap(), "", "", "");
        assertEquals(Collections.singletonList(BASE + "/c.html"), visited);
    }

    @Test public void sameOriginCoverKeepsDeclaredSourceHeaders() throws Exception {
        // Source header declares a specific Referer/UA; a same-origin cover
        // must still carry them (anti-hotlink checks exactly those).
        JSONObject source = exploreSource(new JSONObject().put("bookList", ".row")
            .put("name", "a@text").put("bookUrl", "a@href").put("coverUrl", "img@src"))
            .put("header", "{\"Referer\":\"/book/\",\"User-Agent\":\"SourceUA/1.0\"}");
        Map<String, String> pages = Collections.singletonMap(BASE + "/list.html",
            "<div class=row><img src='/covers/1.jpg'><a href='/book/1'>测试书</a></div>");
        JSONObject book = firstBook(reader(source, pages));
        JSONObject headers = new JSONObject(book.getString("vod_pic_headers"));
        assertEquals(BASE + "/book/", headers.getString("Referer"));
        assertEquals("SourceUA/1.0", headers.getString("User-Agent"));
    }

    @Test public void relativeAndBareHostReferersAreCompleted() {
        assertEquals("https://source.example.org/book/",
            CoverUrls.cleanReferer("/book/", "https://source.example.org/"));
        assertEquals("https://cdn.example.net/",
            CoverUrls.cleanReferer("//cdn.example.net/", "https://source.example.org/"));
        assertEquals("https://example.org/x",
            CoverUrls.cleanReferer("example.org/x", "https://source.example.org/"));
        assertEquals("https://source.example.org/",
            CoverUrls.cleanReferer("'https://source.example.org/'", null));
        assertNull(CoverUrls.cleanReferer("javascript:alert(1)", "https://s.example.org/"));
        assertNull(CoverUrls.cleanReferer("not a url", "https://s.example.org/"));
    }

    @Test public void lowercaseExplicitRefererDoesNotDuplicate() throws Exception {
        JSONObject rule = new JSONObject().put("bookList", ".row")
            .put("name", "a@text").put("bookUrl", "a@href").put("coverUrl", "img@data-src");
        Map<String, String> pages = Collections.singletonMap(BASE + "/list.html",
            "<div class=row><img data-src='https://cdn.example.net/c/1.jpg@headers:"
                + "{\"referer\":\"https://source.example.org/book/1\"}'>"
                + "<a href='/book/1'>测试书</a></div>");
        JSONObject headers = new JSONObject(firstBook(reader(exploreSource(rule), pages))
            .getString("vod_pic_headers"));
        assertEquals("https://source.example.org/book/1", headers.getString("Referer"));
        assertFalse(headers.has("referer"));
    }

    @Test public void updateTimeRuleIsExtracted() throws Exception {
        JSONObject rule = new JSONObject().put("bookList", ".row")
            .put("name", "a@text").put("bookUrl", "a@href")
            .put("updateTime", ".upd@text").put("lastChapter", ".last@text");
        Map<String, String> pages = Collections.singletonMap(BASE + "/list.html",
            "<div class=row><a href='/book/1'>测试书</a>"
                + "<span class=upd>2026-12-16</span><span class=last>第9章</span></div>");
        JSONObject book = firstBook(reader(exploreSource(rule), pages));
        assertEquals("2026-12-16", book.getString("updateTime"));
        assertEquals("第9章", book.getString("vod_latest"));
    }
}
