package dev.yingzhou.app.reader.legado.runtime;

import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/**
 * Aggregate sources (e.g. 终极全栖接口聚合) call book.setType(4) inside
 * bookUrl / ruleBookInfo.name / ruleToc.chapterList to mark video items.
 * The host book object must provide it and route items as video; a bare
 * object made the whole category fail with "setType is not a function".
 * Fixture transport only; the m3u8 itself must never be fetched.
 */
public class LegadoBookSetTypeTest {
    private static JSONObject source() throws Exception {
        JSONObject explore = new JSONObject()
            .put("bookList", "$.list")
            .put("name", "@js: result.vod_name || ''")
            .put("author", "@js: result.vod_actor || '未知'")
            .put("coverUrl", "@js: result.vod_pic || ''")
            .put("kind", "@js: (result.vod_class || '') + ',' + (result.vod_year || '')")
            .put("lastChapter", "@js: result.vod_remarks || ''")
            .put("bookUrl", "@js:\nvar api = String(baseUrl).split('?')[0];\n"
                + "var isArt = api.indexOf('/art/') !== -1;\n"
                + "if (typeof book !== 'undefined' && book != null) { book.setType(isArt ? 0 : 4); }\n"
                + "api + '?ac=detail&ids=' + result.vod_id;");
        return new JSONObject()
            .put("bookSourceName", "全栖 fixture")
            .put("bookSourceType", 0)
            .put("bookSourceUrl", "苹果通用API接口聚合")
            .put("enabledExplore", true)
            .put("exploreUrl", "@js:\n"
                + "var base = 'https://api.example.com/api.php/provide/vod/';\n"
                + "var ui = [];\n"
                + "ui.push({title:'接口类型',type:'select',chars:['影视-常规'],default:'影视-常规',action:\"java.refreshExplore();\"});\n"
                + "ui.push({title:'接口选择',type:'select',chars:['影视-如意'],default:'影视-如意',action:\"java.refreshExplore();\"});\n"
                + "var rawCats = JSON.parse(java.ajax(base + '?ac=list&at=json')).class || [];\n"
                + "var parentMap = {}; for (var i=0;i<rawCats.length;i++) parentMap[rawCats[i].type_id]=rawCats[i].type_name;\n"
                + "for (var i=0;i<rawCats.length;i++){var c=rawCats[i]; if([1,2,3,4].indexOf(parseInt(c.type_id,10))!==-1) continue;\n"
                + "var p=parentMap[c.type_pid]||''; var name=p&&p!==c.type_name?p+'-'+c.type_name:c.type_name;\n"
                + "ui.push({title:name,url:base+'?ac=videolist&t='+c.type_id+'&pg={{page}}&at=json'});}\n"
                + "JSON.stringify(ui);")
            .put("searchUrl", "@js: 'https://api.example.com/api.php/provide/vod/?ac=videolist&wd=' + encodeURIComponent(key) + '&pg=' + page + '&at=json';")
            .put("ruleExplore", explore)
            .put("ruleSearch", new JSONObject(explore.toString()))
            .put("ruleBookInfo", new JSONObject()
                .put("name", "@js:\nvar d = typeof result === 'string' ? JSON.parse(result) : result;\n"
                    + "var i = (d && d.list) ? d.list[0] : {};\n"
                    + "if (typeof book !== 'undefined' && book != null) { book.setType(4); }\n"
                    + "i.vod_name || '';")
                .put("author", "@js: var d=JSON.parse(result); d.list[0].vod_actor || '未知';")
                .put("coverUrl", "@js: var d=JSON.parse(result); d.list[0].vod_pic || '';")
                .put("intro", "@js: var d=JSON.parse(result); d.list[0].vod_blurb || '';"))
            .put("ruleToc", new JSONObject()
                .put("chapterList", "@js:\n"
                    + "if (typeof book !== 'undefined' && book != null) { book.setType(4); }\n"
                    + "var d = typeof result === 'string' ? JSON.parse(result) : result;\n"
                    + "var vod = (d && d.list) ? d.list[0] : {};\n"
                    + "var from = (vod.vod_play_from || '').split('$$$');\n"
                    + "var urls = (vod.vod_play_url || '').split('$$$');\n"
                    + "var list = [];\n"
                    + "for (var i=0;i<urls.length;i++){ if(!urls[i]) continue;\n"
                    + "  var eps = urls[i].split('#');\n"
                    + "  for (var j=0;j<eps.length;j++){ if(!eps[j]) continue;\n"
                    + "    var parts = eps[j].split('$');\n"
                    + "    list.push({name:(from[i]||'线路'+(i+1))+' - '+parts[0], url:parts[1]}); } }\n"
                    + "list;")
                .put("chapterName", "name")
                .put("chapterUrl", "url"))
            .put("ruleContent", new JSONObject()
                .put("content", "@js: baseUrl;"));
    }

    private static final class Fixture {
        final List<String> requests = new ArrayList<>();
        final LegadoRuntime runtime;
        Fixture() throws Exception {
            runtime = new LegadoRuntime("quanxi-fixture", source().toString(),
                new RuntimeState.Memory(), request -> {
                    assertFalse("Never fetch media", request.url.contains(".m3u8"));
                    requests.add(request.url);
                    String body;
                    if (request.url.contains("ac=list")) {
                        body = "{\"class\":[{\"type_id\":1,\"type_pid\":0,\"type_name\":\"电影片\"},"
                            + "{\"type_id\":7,\"type_pid\":1,\"type_name\":\"喜剧片\"},"
                            + "{\"type_id\":8,\"type_pid\":1,\"type_name\":\"动作片\"}]}";
                    } else if (request.url.contains("ac=detail")) {
                        body = "{\"list\":[{\"vod_id\":92583,\"vod_name\":\"冻土追击\","
                            + "\"vod_pic\":\"https://pic.example.com/a.webp\",\"vod_actor\":\"甲,乙\","
                            + "\"vod_blurb\":\"简介\",\"vod_play_from\":\"rym3u8$$$ruyi\","
                            + "\"vod_play_url\":\"HD中字$https://cdn.example.com/1/index.m3u8"
                            + "$$$HD中字$https://cdn.example.com/share/abc\"}]}";
                    } else {
                        body = "{\"page\":1,\"pagecount\":211,\"list\":["
                            + "{\"vod_id\":92889,\"vod_name\":\"家有妖妻\",\"vod_pic\":\"https://pic.example.com/b.webp\","
                            + "\"vod_actor\":\"丙\",\"vod_class\":\"喜剧\",\"vod_year\":\"2026\",\"vod_remarks\":\"HD\"},"
                            + "{\"vod_id\":92583,\"vod_name\":\"冻土追击\",\"vod_pic\":\"https://pic.example.com/a.webp\","
                            + "\"vod_actor\":\"甲\",\"vod_class\":\"动作\",\"vod_year\":\"2026\",\"vod_remarks\":\"HD\"}]}";
                    }
                    return new RuntimeHttp.Response(request.url, 200, body, Collections.emptyMap());
                });
        }
    }

    @Test public void categoryDetailAndPlaybackRouteAsVideo() throws Exception {
        Fixture f = new Fixture();
        JSONObject home = f.runtime.call("home", "", 1, Collections.emptyMap(), "", "", "");
        JSONArray classes = home.getJSONArray("class");
        assertEquals(2, classes.length());
        assertEquals("电影片-喜剧片", classes.getJSONObject(0).getString("type_name"));

        JSONObject page = f.runtime.call("category", classes.getJSONObject(0).getString("type_id"),
            1, Collections.emptyMap(), "", "", "");
        JSONArray list = page.getJSONArray("list");
        assertEquals(2, list.length());
        assertEquals("家有妖妻", list.getJSONObject(0).getString("vod_name"));
        assertEquals("video", list.getJSONObject(0).getString("contentType"));
        String bookId = list.getJSONObject(1).getString("vod_id");
        assertTrue(bookId.contains("ac=detail&ids=92583"));

        JSONObject detail = f.runtime.call("detail", bookId, 1, Collections.emptyMap(), "", "", "")
            .getJSONArray("list").getJSONObject(0);
        assertEquals("冻土追击", detail.getString("vod_name"));
        assertEquals("video", detail.getString("contentType"));
        String[] episodes = detail.getString("vod_play_url").split("#");
        assertEquals(2, episodes.length);
        assertTrue(episodes[0].startsWith("rym3u8 - HD中字$"));
        String token = episodes[0].substring(episodes[0].indexOf('$') + 1);

        JSONObject play = f.runtime.call("content", token, 1, Collections.emptyMap(), "", bookId, "");
        assertEquals("https://cdn.example.com/1/index.m3u8", play.getString("url"));
        assertEquals("video", play.getString("contentType"));
    }

    @Test public void setTypeZeroStaysNovel() throws Exception {
        JSONObject src = source();
        src.getJSONObject("ruleExplore").put("bookUrl",
            "@js: book.setType(0); 'https://api.example.com/book/' + result.vod_id;");
        LegadoRuntime runtime = new LegadoRuntime("quanxi-novel", src.toString(),
            new RuntimeState.Memory(), request -> new RuntimeHttp.Response(request.url, 200,
                request.url.contains("ac=list")
                    ? "{\"class\":[{\"type_id\":7,\"type_pid\":1,\"type_name\":\"喜剧片\"}]}"
                    : "{\"list\":[{\"vod_id\":1,\"vod_name\":\"小说一\",\"vod_actor\":\"甲\"}]}",
                Collections.emptyMap()));
        runtime.call("home", "", 1, Collections.emptyMap(), "", "", "");
        JSONArray list = runtime.call("category", "cat:0", 1, Collections.emptyMap(), "", "", "")
            .getJSONArray("list");
        assertEquals(1, list.length());
        assertEquals("novel", list.getJSONObject(0).getString("contentType"));
    }
}
