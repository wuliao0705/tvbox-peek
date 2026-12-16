package dev.yingzhou.app.reader.legado.runtime;

import org.json.*;
import org.junit.Test;
import java.util.*;
import java.util.function.Function;
import static org.junit.Assert.*;

/**
 * Core-runtime compatibility fixes: loose URL options, page lists, tocUrl
 * templates, custom data envelopes, {{key}} encoding, loginCheckJs response
 * replacement, header @js: caching/reentrancy, book.type assignment, POST
 * pagination specs, pics headers, sourceRegex/identity direct links, and
 * cookie/charset pass-through. Fixture transport only; no network.
 */
public class RuntimeCompatFix1Test {
    private static final String BASE = "https://fixture.invalid";
    private static final String LIST = "<a href='/book/1'>甲书</a>";

    private static final class Fixture {
        final List<RuntimeHttp.Request> requests = new ArrayList<>();
        final RuntimeState.Memory memory = new RuntimeState.Memory();
        final LegadoRuntime runtime;
        Fixture(String id, JSONObject source, Function<RuntimeHttp.Request, RuntimeHttp.Response> handler)
                throws Exception {
            runtime = new LegadoRuntime(id, source.toString(), memory, request -> {
                requests.add(request);
                return handler.apply(request);
            });
        }
        JSONObject search(String keyword, int page) throws Exception {
            return runtime.call("search", "", page, Collections.emptyMap(), keyword, "", "");
        }
        String firstName(JSONObject result) throws Exception {
            return result.getJSONArray("list").getJSONObject(0).getString("vod_name");
        }
    }

    private static RuntimeHttp.Response ok(RuntimeHttp.Request request, String body) {
        return new RuntimeHttp.Response(request.url, 200, body, Collections.emptyMap());
    }

    private static JSONObject searchSource(String searchUrl) throws Exception {
        return new JSONObject().put("bookSourceUrl", BASE + "/").put("bookSourceType", 0)
            .put("searchUrl", searchUrl)
            .put("ruleSearch", new JSONObject().put("bookList", "a")
                .put("bookUrl", "href").put("name", "text"));
    }

    @Test public void looseOptionsSplitAndInlineDataStatics() throws Exception {
        assertEquals("POST", RuntimeHttp.parseOptions("{'method':'POST'}").optString("method"));
        assertEquals("x", RuntimeHttp.parseOptions("{type:\"x\"}").optString("type"));
        assertEquals("a=1", RuntimeHttp.parseOptions("{method:POST,body:'a=1',}").optString("body"));
        assertNull(RuntimeHttp.parseOptions("{'method':}"));
        assertTrue(RuntimeHttp.isInlineData("data:gydetail;base64,eyJhIjoxfQ=="));
        assertTrue(RuntimeHttp.isInlineData("data:weread;charset=utf-8;base64,eyJhIjoxfQ=="));
        assertTrue(RuntimeHttp.isInlineData("data:;base64,eyJhIjoxfQ=="));
        String[] parts = RuntimeHttp.splitSpec("data:susan;base64,eyJhIjoxfQ==,{'type':'susan'}");
        assertEquals("data:susan;base64,eyJhIjoxfQ==", parts[0]);
        assertEquals("susan", new JSONObject(parts[1]).optString("type"));
        // Invalid options degrade to the pure URL instead of throwing.
        assertEquals(BASE + "/search",
            RuntimeHttp.joinSpec(BASE + "/", BASE + "/search,{'method':}"));
        assertEquals(BASE + "/search",
            RuntimeHttp.joinSpec(BASE + "/", "/search,{'method':'POST'}")
                .split(",", 2)[0]);
    }

    @Test public void loosePostOptionsWithGbkFormKey() throws Exception {
        Fixture f = new Fixture("fix1-gbk",
            searchSource(BASE + "/search,{'method':'POST','charset':'GBK',"
                + "'body':'wd={{key}}&page={{page}}'}"),
            request -> ok(request, LIST));
        assertEquals("甲书", f.firstName(f.search("中文 书", 1)));
        RuntimeHttp.Request request = f.requests.get(0);
        assertEquals("POST", request.method);
        assertEquals("GBK", request.charset);
        assertEquals("wd=%D6%D0%CE%C4+%CA%E9&page=1", request.body);
    }

    @Test public void keyUrlEncodingAndExplicitEncodeNotDoubled() throws Exception {
        Fixture f = new Fixture("fix1-key", searchSource(BASE + "/s?wd={{key}}"),
            request -> ok(request, LIST));
        f.search("a b&c", 1);
        assertEquals(BASE + "/s?wd=a%20b%26c", f.requests.get(0).url);
        Fixture g = new Fixture("fix1-key2",
            searchSource("@js:'" + BASE + "/s?wd=' + encodeURIComponent(key)"),
            request -> ok(request, LIST));
        g.search("a b", 1);
        assertEquals(BASE + "/s?wd=a%20b", g.requests.get(0).url);
    }

    @Test public void pageListForms() throws Exception {
        Fixture a = new Fixture("fix1-page-a", searchSource(BASE + "/list<1,2,3>"),
            request -> ok(request, LIST));
        a.search("x", 2);
        assertEquals(BASE + "/list2", a.requests.get(0).url);
        Fixture b = new Fixture("fix1-page-b", searchSource(BASE + "/list/<{{page}}>"),
            request -> ok(request, LIST));
        b.search("x", 3);
        assertEquals(BASE + "/list/3", b.requests.get(0).url);
        Fixture c = new Fixture("fix1-page-c", searchSource(BASE + "/list<,_2>.html"),
            request -> ok(request, LIST));
        c.search("x", 1);
        assertEquals(BASE + "/list.html", c.requests.get(0).url);
    }

    @Test public void bareWordPageDoesNotMakeListingPaged() throws Exception {
        JSONObject source = new JSONObject().put("bookSourceUrl", BASE + "/")
            .put("bookSourceType", 0)
            .put("exploreUrl", new JSONArray().put(new JSONObject()
                .put("title", "分类").put("url", BASE + "/list?pageSize=20")))
            .put("ruleExplore", new JSONObject().put("bookList", "a.book")
                .put("bookUrl", "href").put("name", "text").put("nextPageUrl", ".next@href"));
        Fixture f = new Fixture("fix1-paged", source, request -> ok(request,
            request.url.endsWith("/list2")
                ? "<a class='book' href='/book/2'>乙书</a>"
                : "<a class='book' href='/book/1'>甲书</a><a class='next' href='/list2'>下一页</a>"));
        JSONObject page2 = f.runtime.call("category", "cat:0", 2,
            Collections.emptyMap(), "", "", "");
        assertEquals("乙书", f.firstName(page2));
        assertEquals(2, f.requests.size());
    }

    @Test public void tocUrlTemplateExpandsToUrl() throws Exception {
        JSONObject source = new JSONObject().put("bookSourceUrl", BASE + "/")
            .put("bookSourceType", 0)
            .put("ruleBookInfo", new JSONObject().put("name", "@js:'甲书'")
                .put("tocUrl", "toc/{{'9'}}"))
            .put("ruleToc", new JSONObject().put("chapterList", "a")
                .put("chapterName", "text").put("chapterUrl", "href"));
        Fixture f = new Fixture("fix1-toc", source, request -> ok(request,
            request.url.endsWith("/book/toc/9")
                ? "<a href='/chapter/1'>第一章</a>" : "<h1>甲书</h1>"));
        JSONObject detail = f.runtime.call("detail", BASE + "/book/1", 1,
            Collections.emptyMap(), "", "", "").getJSONArray("list").getJSONObject(0);
        assertTrue(detail.getString("vod_play_url").contains("第一章$"));
        assertEquals(BASE + "/book/toc/9", f.requests.get(1).url);
    }

    @Test public void customTypeBodyHexEncodedAndHexType() throws Exception {
        // Legado semantics: any non-empty type (incl. custom gydetail)
        // hex-encodes the body; sources hexDecodeToString before parsing.
        String payload = RuntimeBase64.encode("{\"name\":\"甲书\",\"url\":\"/book/1\"}"
            .getBytes("UTF-8"), false);
        JSONObject source = searchSource("data:gydetail;base64," + payload
            + ",{\"type\":\"gydetail\"}");
        source.put("ruleSearch", new JSONObject()
            .put("bookList", "@js:[JSON.parse(java.hexDecodeToString(result))]")
            .put("bookUrl", "$.url").put("name", "$.name"));
        Fixture f = new Fixture("fix1-data", source,
            request -> { throw new AssertionError("data envelope must not fetch"); });
        assertEquals("甲书", f.firstName(f.search("x", 1)));
        assertEquals(0, f.requests.size());

        JSONObject hexSource = searchSource(BASE + "/s,{\"type\":\"hex\"}");
        hexSource.put("ruleSearch", new JSONObject()
            .put("bookList", "@js:[{name:result,url:'/book/1'}]")
            .put("bookUrl", "$.url").put("name", "$.name"));
        Fixture g = new Fixture("fix1-hex", hexSource, request -> ok(request, "AB"));
        assertEquals("4142", g.firstName(g.search("x", 1)));
    }

    @Test public void loginHeaderMapDeviceAndCookieBridges() throws Exception {
        JSONObject source = searchSource(BASE + "/search").put("loginCheckJs",
            "var m=source.getLoginHeaderMap(); m.put('X-A','1');"
            + "if(m.get('X-A')!=='1') false;"
            + "else if(java.deviceID()!==java.deviceID()||!java.deviceID()) false;"
            + "else { var c=java.readBookConfig(); c.put('k','v');"
            + " if(c.get('k')!=='v') false;"
            + " else { cookie.replaceCookie('" + BASE + "/','sid=abc');"
            + " java.replaceCookie('" + BASE + "/','sid=def'); true; } }");
        Fixture f = new Fixture("fix1-bridges", source, request -> ok(request, LIST));
        assertEquals("甲书", f.firstName(f.search("x", 1)));
        assertEquals("sid=def", f.memory.cookie("fix1-bridges", BASE + "/"));
    }

    @Test public void loginCheckRunsOnNon2xxAndReplacesResponse() throws Exception {
        JSONObject stringSource = searchSource(BASE + "/search").put("loginCheckJs",
            "result.body().replace('blocked',\"<a href='/book/1'>甲书</a>\")");
        Fixture f = new Fixture("fix1-login-str", stringSource,
            request -> new RuntimeHttp.Response(request.url, 403, "blocked",
                Collections.emptyMap()));
        assertEquals("甲书", f.firstName(f.search("x", 1)));

        JSONObject objectSource = searchSource(BASE + "/search").put("loginCheckJs",
            "if(java.url!=='" + BASE + "/search') false;"
            + "else if(java.ruleUrl!=='" + BASE + "/search') false;"
            + "else ({body:\"<a href='/book/2'>乙书</a>\",code:200,url:'"
            + BASE + "/final'})");
        Fixture g = new Fixture("fix1-login-obj", objectSource,
            request -> new RuntimeHttp.Response(request.url, 401, "denied",
                Collections.emptyMap()));
        assertEquals("乙书", g.firstName(g.search("x", 1)));
    }

    @Test public void headerJsCachedAndNotReentered() throws Exception {
        JSONObject source = searchSource(BASE + "/search").put("header",
            "@js: java.ajax('" + BASE + "/guest');"
            + " JSON.stringify({'X-Token':'tok'})");
        Fixture f = new Fixture("fix1-header", source, request -> ok(request,
            request.url.endsWith("/guest") ? "{}" : LIST));
        f.search("x", 1);
        f.search("x", 1);
        long guests = f.requests.stream().filter(r -> r.url.endsWith("/guest")).count();
        assertEquals(1, guests);
        RuntimeHttp.Request guest = f.requests.get(0);
        assertFalse(guest.headers.containsKey("X-Token"));
        RuntimeHttp.Request search = f.requests.get(1);
        assertEquals("tok", search.headers.get("X-Token"));
    }

    @Test public void bookTypeAssignmentSyncsMedia() throws Exception {
        JSONObject source = new JSONObject().put("bookSourceUrl", BASE + "/")
            .put("bookSourceType", 0)
            .put("exploreUrl", new JSONArray().put(new JSONObject()
                .put("title", "分类").put("url", BASE + "/list")))
            .put("ruleExplore", new JSONObject().put("bookList", "$.data")
                .put("name", "@js: book.type = result.url==='/a' ? 32 : 64; result.name")
                .put("bookUrl", "$.url"));
        Fixture f = new Fixture("fix1-booktype", source, request -> ok(request,
            "{\"data\":[{\"name\":\"听书\",\"url\":\"/a\"},"
            + "{\"name\":\"漫画\",\"url\":\"/b\"}]}"));
        JSONArray books = f.runtime.call("category", "cat:0", 1,
            Collections.emptyMap(), "", "", "").getJSONArray("list");
        assertEquals("audio", books.getJSONObject(0).getString("contentType"));
        assertEquals("pics", books.getJSONObject(1).getString("contentType"));
    }

    @Test public void nextTocUrlKeepsPostOptions() throws Exception {
        JSONObject source = new JSONObject().put("bookSourceUrl", BASE + "/")
            .put("bookSourceType", 0)
            .put("ruleBookInfo", new JSONObject().put("name", "@js:'甲书'")
                .put("tocUrl", "/toc"))
            .put("ruleToc", new JSONObject().put("chapterList", "a.ch")
                .put("chapterName", "text").put("chapterUrl", "href")
                .put("nextTocUrl", ".next@href"));
        Fixture f = new Fixture("fix1-nexttoc", source, request -> ok(request,
            request.url.endsWith("/toc2")
                ? "<a class='ch' href='/chapter/2'>第二章</a>"
                : request.url.endsWith("/toc")
                    ? "<a class='ch' href='/chapter/1'>第一章</a>"
                        + "<a class='next' href=\"/toc2,{'method':'POST','body':'p=2'}\">下一页</a>"
                    : "<h1>甲书</h1>"));
        JSONObject detail = f.runtime.call("detail", BASE + "/book/1", 1,
            Collections.emptyMap(), "", "", "").getJSONArray("list").getJSONObject(0);
        assertTrue(detail.getString("vod_play_url").contains("第二章$"));
        RuntimeHttp.Request post = f.requests.get(f.requests.size() - 1);
        assertEquals("POST", post.method);
        assertEquals("p=2", post.body);
    }

    @Test public void picsHeadersAndDefaultReferer() throws Exception {
        String bid = BASE + "/book/1";
        JSONObject source = new JSONObject().put("bookSourceUrl", BASE + "/")
            .put("bookSourceType", 2)
            .put("ruleContent", new JSONObject().put("content", "@js:result")
                .put("nextContentUrl", ".next@href"));
        Fixture f = new Fixture("fix1-pics", source, request -> ok(request,
            request.url.endsWith("/c2")
                ? "<img src='/3.jpg'>"
                : "<img src=\"https://img.fixture.invalid/1.jpg,"
                    + "{'headers':{'Referer':'https://ref.fixture.invalid/'}}\">"
                    + "<img src='/2.jpg'>"
                    + "<a class='next' href=\"/c2,{'method':'POST','body':'p=2'}\">下一页</a>"));
        String token = LegadoRuntime.token(bid, BASE + "/chapter/1", "第一话",
            BASE + "/chapter/2", "pics");
        JSONObject chapter = f.runtime.call("content", token, 1,
            Collections.emptyMap(), "", bid, "");
        JSONArray images = new JSONArray(chapter.getString("url").substring(7));
        assertEquals(3, images.length());
        assertEquals("https://img.fixture.invalid/1.jpg", images.getString(0));
        assertEquals("https://ref.fixture.invalid/",
            chapter.getJSONObject("header").getString("Referer"));
        assertEquals(BASE + "/",
            chapter.getJSONArray("picsHeaders").getJSONObject(1).getString("Referer"));
        RuntimeHttp.Request post = f.requests.get(f.requests.size() - 1);
        assertEquals("POST", post.method);
        assertEquals("p=2", post.body);
    }

    @Test public void sourceRegexAndIdentityDirectLinksSkipFetch() throws Exception {
        String bid = BASE + "/book/1";
        JSONObject regexSource = new JSONObject().put("bookSourceUrl", BASE + "/")
            .put("bookSourceType", 4)
            .put("ruleContent", new JSONObject().put("content", "@js:baseUrl")
                .put("sourceRegex", "play/\\d+"));
        Fixture f = new Fixture("fix1-regex", regexSource,
            request -> { throw new AssertionError("direct link must not fetch"); });
        String token = LegadoRuntime.token(bid, BASE + "/play/123", "第一集", "", "video");
        JSONObject chapter = f.runtime.call("content", token, 1,
            Collections.emptyMap(), "", bid, "");
        assertEquals(BASE + "/play/123", chapter.getString("url"));
        assertEquals(0, f.requests.size());

        JSONObject identitySource = new JSONObject().put("bookSourceUrl", BASE + "/")
            .put("bookSourceType", 4)
            .put("ruleContent", new JSONObject().put("content", "<js>result</js>"));
        Fixture g = new Fixture("fix1-identity", identitySource,
            request -> { throw new AssertionError("identity link must not fetch"); });
        String token2 = LegadoRuntime.token(bid, BASE + "/watch/9", "第一集", "", "video");
        JSONObject chapter2 = g.runtime.call("content", token2, 1,
            Collections.emptyMap(), "", bid, "");
        assertEquals(BASE + "/watch/9", chapter2.getString("url"));
        assertEquals(0, g.requests.size());
    }

    @Test public void crossDomainCookiePersistedAndCharsetUndeclared() throws Exception {
        Fixture f = new Fixture("fix1-cookie", searchSource(BASE + "/search"),
            request -> new RuntimeHttp.Response("https://other.fixture.invalid/landed",
                200, LIST, Collections.singletonMap("Set-Cookie",
                    Collections.singletonList("sid=xyz; Path=/"))));
        assertEquals("甲书", f.firstName(f.search("x", 1)));
        assertEquals("", f.requests.get(0).charset);
        assertEquals("sid=xyz",
            f.memory.cookie("fix1-cookie", "https://other.fixture.invalid/"));
    }
}
