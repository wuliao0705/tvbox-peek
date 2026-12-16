package dev.yingzhou.app.reader.legado.runtime;

import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/**
 * 番茄共读 shape regressions: rich intro @onclick book-discussion entry,
 * chapter content + 本章说 action, blank-chapter diagnosis, explicit
 * script Cookie not clobbered by the stored cookie jar, integral
 * template numbers (offset=0, not 0.0).
 */
public class FanqieContentReviewTest {
    private static final String BASE = "https://fanqie.example.org";

    private JSONObject source() throws Exception {
        String introJs = "<js>var o=JSON.parse(result);"
            + "o.fq_intro='<usehtml><p>🏷️ 恐怖 · 悬疑</p>"
            + "<button>💬 书籍讨论　评论与回复 ›@onclick:fqTap(\"bookctx\",java)</button>"
            + "<p>📚 章节数量：396章</p><p>📖 故事简介：她醒来时不在自己的沙发上。</p></usehtml>';o;</js>";
        String contentJs = "<js>var o=JSON.parse(result);"
            + "if(!o.data||!o.data.content)throw '未取得正文；章节可能下架或仅有音视频';"
            + "o.data.content+'<p><img src=\"data:image/svg+xml;base64,PHN2Zz48L3N2Zz4=,"
            + "{&quot;click&quot;:&quot;fqTap(\\\\&quot;chapterctx\\\\&quot;,java)&quot;}\"></p>';</js>";
        return new JSONObject()
            .put("bookSourceName", "番茄样本").put("bookSourceUrl", BASE)
            .put("bookSourceType", 0).put("enabledCookieJar", false)
            .put("searchUrl", BASE + "/search?offset={{(page-1)*10}}&q={{key}}")
            .put("ruleSearch", new JSONObject().put("bookList", "$.data[*]")
                .put("name", "$.name").put("bookUrl", "$.url"))
            .put("ruleBookInfo", new JSONObject().put("init", introJs)
                .put("name", "$.name").put("intro", "$.fq_intro")
                .put("tocUrl", BASE + "/toc"))
            .put("ruleToc", new JSONObject().put("chapterList", "$.chapters[*]")
                .put("chapterName", "$.title").put("chapterUrl", "$.url"))
            .put("ruleContent", new JSONObject().put("content", contentJs));
    }

    private LegadoRuntime runtime(Map<String, String> pages, RuntimeState.Memory state,
                                  List<RuntimeHttp.Request> seen) throws Exception {
        return new LegadoRuntime("fq-sample", source().toString(), state, req -> {
            if (seen != null) seen.add(req);
            return new RuntimeHttp.Response(req.url, 200,
                pages.getOrDefault(req.url, ""), Collections.emptyMap());
        });
    }

    private Map<String, String> pages() {
        Map<String, String> pages = new HashMap<>();
        pages.put(BASE + "/search?offset=0&q=test",
            "{\"data\":[{\"name\":\"骇夜样本\",\"url\":\"" + BASE + "/book/1\"}]}");
        pages.put(BASE + "/book/1", "{\"name\":\"骇夜样本\"}");
        pages.put(BASE + "/toc", "{\"chapters\":["
            + "{\"title\":\"第1章 这不是他的沙发\",\"url\":\"" + BASE + "/ch1\"},"
            + "{\"title\":\"第2章 空章\",\"url\":\"" + BASE + "/ch2\"}]}");
        pages.put(BASE + "/ch1", "{\"data\":{\"biz_tag\":\"小说\",\"content\":"
            + "\"<p>亲爱的玩家，从看到这个故事的第一个字开始。</p><p>第二段正文。</p>\"}}");
        pages.put(BASE + "/ch2", "{\"data\":{\"content\":\"\"}}");
        return pages;
    }

    private JSONObject detail(LegadoRuntime r) throws Exception {
        return r.call("detail", BASE + "/book/1", 1, Collections.emptyMap(), "", BASE + "/book/1", "")
            .getJSONArray("list").getJSONObject(0);
    }

    private String chapterToken(JSONObject book, int index) {
        String[] chapters = book.optString("vod_play_url").split("#");
        String row = chapters[index];
        return row.substring(row.indexOf('$') + 1);
    }

    @Test public void searchTemplateOffsetIsIntegral() throws Exception {
        List<RuntimeHttp.Request> seen = new ArrayList<>();
        JSONObject result = runtime(pages(), new RuntimeState.Memory(), seen)
            .call("search", "", 1, Collections.emptyMap(), "test", "", "");
        assertEquals(1, result.getJSONArray("list").length());
        assertTrue(seen.get(0).url.contains("offset=0&"));
        assertFalse(seen.get(0).url.contains("0.0"));
    }

    @Test public void introHidesOnclickKeepsEmojiAndBookAction() throws Exception {
        JSONObject book = detail(runtime(pages(), new RuntimeState.Memory(), null));
        String intro = book.optString("vod_content");
        assertFalse(intro, intro.contains("@onclick"));
        assertFalse(intro, intro.contains("fqTap"));
        assertTrue(intro, intro.contains("💬 书籍讨论"));
        assertTrue(intro, intro.contains("📚 章节数量：396章"));
        assertTrue(intro, intro.contains("📖 故事简介"));
        JSONArray actions = book.optJSONArray("actions");
        assertNotNull(actions);
        assertEquals(1, actions.length());
        assertTrue(actions.getJSONObject(0).optString("title").contains("书籍讨论"));
        assertTrue(actions.getJSONObject(0).optString("script").contains("fqTap"));
    }

    @Test public void chapterContentAndTalkActionSurvive() throws Exception {
        LegadoRuntime r = runtime(pages(), new RuntimeState.Memory(), null);
        JSONObject book = detail(r);
        JSONObject content = r.call("content", chapterToken(book, 0), 1,
            Collections.emptyMap(), "", BASE + "/book/1", chapterToken(book, 1));
        assertEquals("novel", content.optString("contentType"));
        String url = content.optString("url");
        assertTrue(url, url.startsWith("novel://"));
        String text = new JSONObject(url.substring("novel://".length())).optString("content");
        assertTrue(text, text.contains("亲爱的玩家"));
        assertTrue(text, text.contains("第二段正文"));
        assertTrue(content.optString("html").contains("data:image/svg+xml"));
        JSONArray actions = content.optJSONArray("actions");
        assertNotNull(actions);
        boolean talk = false;
        for (int i = 0; i < actions.length(); i++)
            if (actions.getJSONObject(i).optString("script").contains("fqTap")) talk = true;
        assertTrue("本章说 action missing: " + actions + " html=" + content.optString("html"), talk);
    }

    @Test public void blankChapterSurfacesSourceDiagnosis() throws Exception {
        LegadoRuntime r = runtime(pages(), new RuntimeState.Memory(), null);
        JSONObject book = detail(r);
        try {
            r.call("content", chapterToken(book, 1), 1,
                Collections.emptyMap(), "", BASE + "/book/1", "");
            fail("blank chapter must not succeed silently");
        } catch (IllegalArgumentException e) {
            assertTrue(String.valueOf(e.getMessage()),
                String.valueOf(e.getMessage()).contains("未取得正文"));
        }
    }

    @Test public void refreshCallsCarryTheirType() throws Exception {
        // The reader reloads the open chapter only for refreshContent-style
        // requests; refreshExplore must stay distinguishable from them.
        LegadoRuntime r = runtime(pages(), new RuntimeState.Memory(), null);
        JSONObject content = r.action("java.refreshContent()", Collections.emptyMap());
        assertTrue(content.optBoolean("refresh"));
        assertEquals("refreshContent",
            content.getJSONArray("events").getJSONObject(0).optString("type"));
        JSONObject explore = r.action("java.refreshExplore()", Collections.emptyMap());
        assertEquals("refreshExplore",
            explore.getJSONArray("events").getJSONObject(0).optString("type"));
    }

    @Test public void explicitScriptCookieNotClobberedByJar() throws Exception {
        RuntimeState.Memory state = new RuntimeState.Memory();
        state.setCookie("fq-sample", BASE + "/api", "stored=jar-value");
        List<RuntimeHttp.Request> seen = new ArrayList<>();
        LegadoRuntime r = runtime(pages(), state, seen);
        String script = "java.ajax('" + BASE + "/api,"
            + "{\"headers\":{\"Cookie\":\"install_id=script-value\"}}')";
        r.action(script, Collections.emptyMap());
        assertEquals(1, seen.size());
        String cookie = "";
        for (Map.Entry<String, String> e : seen.get(0).headers.entrySet())
            if (e.getKey().equalsIgnoreCase("Cookie")) cookie = e.getValue();
        assertTrue(cookie, cookie.contains("install_id=script-value"));
    }
}
