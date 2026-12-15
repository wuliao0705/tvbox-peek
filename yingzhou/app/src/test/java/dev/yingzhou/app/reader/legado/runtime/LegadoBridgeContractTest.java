package dev.yingzhou.app.reader.legado.runtime;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/** Real Rhino/RuleEvaluator integration; only HTTP and account persistence are replaced.
 *  Bundle cases for java.setContent chaining and the field() template suite are not
 *  carried over: this line keeps setContent returning null and RuleEvaluator templates. */
public class LegadoBridgeContractTest {
    private static final String SOURCE = "bridge-contract";
    private static final String BASE = "https://fixture.example/root/";
    private static final String REQUEST = "https://fixture.example/discovery";
    private static final String RESPONSE = "https://fixture.example/catalog/page.html";
    private static final String HTML = "<main>"
            + "<article class='book'><a href='../books/one'>第一本</a></article>"
            + "<article class='book'><a href='/books/two'>第二本</a></article></main>";

    private static final class Fixture {
        final RuntimeState.Memory state = new RuntimeState.Memory();
        final List<String> requests = new ArrayList<>();
        final LegadoRuntime runtime;

        Fixture(String bookList, String name, String bookUrl) throws Exception {
            this(bookList,name,bookUrl,"");
        }

        Fixture(String bookList, String name, String bookUrl,String lastChapter) throws Exception {
            JSONObject rule = new JSONObject().put("bookList", bookList)
                    .put("name", name).put("bookUrl", bookUrl).put("lastChapter",lastChapter);
            JSONObject source = new JSONObject().put("bookSourceUrl", BASE)
                    .put("bookSourceType", 0)
                    .put("exploreUrl", new JSONArray().put(new JSONObject()
                            .put("title", "HTML 分类").put("url", REQUEST)))
                    .put("ruleExplore", rule);
            runtime = new LegadoRuntime(SOURCE, source.toString(), state, request -> {
                requests.add(request.url);
                assertEquals("Only the injected fixture transport may be used", REQUEST, request.url);
                assertEquals("GET", request.method);
                // Different response URL ensures URL mode uses the loaded page, not source base.
                return new RuntimeHttp.Response(RESPONSE, 200, HTML, Collections.emptyMap());
            });
        }

        JSONArray homeThenCategory() throws Exception {
            JSONObject home = runtime.call("home", "", 1, Collections.emptyMap(), "", "", "");
            JSONArray classes = home.getJSONArray("class");
            assertEquals(1, classes.length());
            assertEquals("HTML 分类", classes.getJSONObject(0).getString("type_name"));
            assertTrue("home must not fetch the list", requests.isEmpty());
            JSONObject category = runtime.call("category", classes.getJSONObject(0).getString("type_id"),
                    1, Collections.emptyMap(), "", "", "");
            assertEquals(Arrays.asList(REQUEST), requests);
            assertEquals(1, category.getInt("page"));
            return category.getJSONArray("list");
        }
    }

    private static void assertBooks(JSONArray books) throws Exception {
        assertEquals("HTML category must contain both books", 2, books.length());
        assertEquals("第一本", books.getJSONObject(0).getString("vod_name"));
        assertEquals("第二本", books.getJSONObject(1).getString("vod_name"));
        assertEquals("https://fixture.example/books/one", books.getJSONObject(0).getString("vod_id"));
        assertEquals("https://fixture.example/books/two", books.getJSONObject(1).getString("vod_id"));
    }

    @Test public void htmlRulesLoadBooksThroughRealHomeAndCategory() throws Exception {
        assertBooks(new Fixture(".book", "a@text", "a@href").homeThenCategory());
    }

    @Test public void getStringFalseUsesCurrentHtmlInsteadOfBooleanBody() throws Exception {
        assertBooks(new Fixture(".book", "@js:java.getString('a@text', false)", "a@href")
                .homeThenCategory());
    }

    @Test public void getStringTrueResolvesAgainstResponseUrl() throws Exception {
        Fixture f = new Fixture(".book", "a@text", "@js:var u=java.getString('a@href',true);"
                + "java.put('resolved.'+java.getString('a@text'),u);u;");
        assertBooks(f.homeThenCategory());
        assertEquals("https://fixture.example/books/one", f.state.get(SOURCE, "rule.resolved.第一本"));
        assertEquals("https://fixture.example/books/two", f.state.get(SOURCE, "rule.resolved.第二本"));
    }

    @Test public void getStringListFalseUsesCurrentHtmlInsteadOfBooleanBody() throws Exception {
        assertBooks(new Fixture("@js:java.getStringList('.book@all',false)", "a@text", "a@href")
                .homeThenCategory());
    }

    @Test public void getStringListTrueReturnsMultipleAbsoluteUrls() throws Exception {
        Fixture f = new Fixture("@js:var names=java.getStringList('.book a@text');"
                + "var urls=java.getStringList('.book a@href',true);"
                + "java.put('urls',JSON.stringify(urls));"
                + "urls.map(function(u,i){return {url:u,name:names[i]};});", "$.name", "$.url");
        assertBooks(f.homeThenCategory());
        JSONArray urls = new JSONArray(f.state.get(SOURCE, "rule.urls"));
        assertEquals(2, urls.length());
        assertEquals("https://fixture.example/books/one", urls.getString(0));
        assertEquals("https://fixture.example/books/two", urls.getString(1));
    }

    @Test public void actualSearchFallbackSourceBuildsMenuAndLoadsCategoryOffline() throws Exception {
        String raw;
        try (java.io.InputStream input=getClass().getClassLoader().getResourceAsStream("legado/valid-search-fallback.json")) {
            assertNotNull("fixture JSON must be packaged",input);
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            byte[] buffer=new byte[4096]; int count;
            while((count=input.read(buffer))!=-1)out.write(buffer,0,count);
            raw=new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);
        }
        String html="<div class='item'><p><a href='/a'>A</a><a href='/b'>B</a></p><h3><a>离线第一本</a></h3></div>"
                +"<div class='item'><p><a href='/c'>C</a><a href='/d'>D</a></p><h3><a>离线第二本</a></h3></div>";
        RuntimeState.Memory memory=new RuntimeState.Memory();
        LegadoRuntime actual=new LegadoRuntime("actual-search-fallback",raw,memory,request->{
            assertTrue(request.url,request.url.startsWith("https://www.sudugu.org/"));
            return new RuntimeHttp.Response("https://www.sudugu.org/paihang/1.html",200,html,Collections.emptyMap());
        });
        JSONObject home=actual.call("home","",1,Collections.emptyMap(),"","","");
        JSONArray classes=home.getJSONArray("class");
        assertEquals("3 rankings + 14 categories",17,classes.length());
        assertEquals("cat:3",classes.getJSONObject(3).getString("type_id"));
        JSONObject category=actual.call("category","cat:3",1,Collections.emptyMap(),"","","");
        JSONArray books=category.getJSONArray("list");
        assertEquals(2,books.length());
        assertEquals("离线第一本",books.getJSONObject(0).getString("vod_name"));
        assertEquals("https://www.sudugu.org/a",books.getJSONObject(0).getString("vod_id"));
        assertEquals("离线第二本",books.getJSONObject(1).getString("vod_name"));
        assertEquals("https://www.sudugu.org/c",books.getJSONObject(1).getString("vod_id"));
    }

    @Test public void cacheFileRemoveLoginInfoAndInfoGuard() throws Exception {
        Fixture f = new Fixture(".book", "a@text", "a@href");
        JSONObject out = f.runtime.action(
            "cache.putFile('k','v',60000);"
            + "[cache.getFile('k'),cache.getFile('missing')===null,"
            + "source.removeLoginInfo()===true,"
            + "java.getString('a@text','<a>explicit</a>')].join('|')",
            Collections.emptyMap());
        assertEquals("v|true|true|explicit", out.getString("value"));
        JSONObject guard = f.runtime.action(
            "infoMap.put('__proto__','x');infoMap.put('constructor','y');"
            + "[infoMap['__proto__']==='x',infoMap['constructor']==='y'].join('|')",
            Collections.emptyMap());
        assertEquals("false|false", guard.getString("value"));
    }
}
