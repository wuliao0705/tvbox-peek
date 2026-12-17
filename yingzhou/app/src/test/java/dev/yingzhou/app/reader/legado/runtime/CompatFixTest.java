package dev.yingzhou.app.reader.legado.runtime;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import static org.junit.Assert.*;

/** Regression tests for the 2026-12-16 Archive-compat landing (Alice login bridge,
 *  explore select filters, Fanqie content timeout). */
public class CompatFixTest {
    private static RuntimeHttp.Transport emptyTransport() {
        return request -> new RuntimeHttp.Response(request.url, 200, "{}", Collections.emptyMap());
    }

    private static String aliceLikeSource() throws Exception {
        JSONArray explore = new JSONArray()
            .put(new JSONObject().put("title", "分类").put("type", "select")
                .put("chars", new JSONArray().put("全部分类").put("校园"))
                .put("default", "全部分类")
                .put("action", "infoMap.save(0,true);java.refreshExplore();")
                .put("style", new JSONObject().put("layout_flexBasisPercent", 0.47)))
            .put(new JSONObject().put("title", "━━  无聊精选  ━━").put("url", "")
                .put("style", new JSONObject().put("layout_flexBasisPercent", 1)))
            .put(new JSONObject().put("title", "热门作品")
                .put("url", "https://example.com/books?page={{page}}")
                .put("style", new JSONObject().put("layout_flexBasisPercent", 0.47)));
        return new JSONObject()
            .put("bookSourceName", "alice-like").put("bookSourceUrl", "https://example.com")
            .put("bookSourceType", 0).put("enabledCookieJar", true)
            .put("exploreUrl", "@js:return " + explore.toString() + ";")
            .put("loginUrl", "@js:function login(){ java.showBrowser('https://example.com/login'); }")
            .put("ruleExplore", new JSONObject().put("bookList", "$.data[*]")
                .put("name", "$.title").put("bookUrl", "$.url"))
            .toString();
    }

    @Test public void selectFilterSaveActionDoesNotThrow() throws Exception {
        LegadoRuntime rt = new LegadoRuntime("alice", aliceLikeSource(),
            new RuntimeState.Memory(), emptyTransport());
        rt.explore("", Collections.emptyMap());
        Map<String, String> selection = new HashMap<>();
        selection.put("分类", "校园");
        JSONObject home = rt.explore("infoMap.save(0,true);java.refreshExplore();", selection);
        assertEquals("校园", home.getJSONObject("controlValues").getString("分类"));
        assertTrue(home.optBoolean("refresh"));
    }

    @Test public void removeLoginInfoClearsSavedToken() throws Exception {
        LegadoRuntime rt = new LegadoRuntime("alice", aliceLikeSource(),
            new RuntimeState.Memory(), emptyTransport());
        JSONObject out = rt.action(
            "source.putLoginInfo(JSON.stringify({access_token:'t1',refresh_token:'r1'}));"
            + "source.putLoginHeader(JSON.stringify({Authorization:'Bearer t1'}));"
            + "var before=source.getLoginInfo();"
            + "source.removeLoginHeader();source.removeLoginInfo();"
            + "before+'|'+source.getLoginInfo()+'|'+source.getLoginHeader();",
            Collections.emptyMap());
        String value = out.getString("value");
        assertTrue(value.contains("access_token"));
        assertTrue(value.endsWith("{}|{}"));
    }

    @Test public void webViewEventCarriesUrlHtmlAndScript() throws Exception {
        LegadoRuntime rt = new LegadoRuntime("alice", aliceLikeSource(),
            new RuntimeState.Memory(), emptyTransport());
        String[] captured = new String[4];
        rt.setUiAwaitHandler((sourceId, type, url, title, html, webJs, config) -> {
            captured[0] = type; captured[1] = url; captured[2] = html; captured[3] = webJs;
            return "tok";
        });
        JSONObject out = rt.action(
            "java.webView('<!doctype html><html></html>','https://example.com/',"
            + "'(function(){return localStorage.getItem(\\'access_token\\')})()');",
            Collections.emptyMap());
        assertEquals("tok", out.getString("value"));
        assertEquals("webView", captured[0]);
        assertEquals("https://example.com/", captured[1]);
        assertTrue(captured[2].contains("doctype"));
        assertTrue(captured[3].contains("access_token"));
    }

    @Test public void perRequestTimeoutCapAllowsSlowContent() {
        RuntimeHttp.Request request = new RuntimeHttp.Request(
            "https://example.com/chapter", "GET", "", "UTF-8",
            Collections.emptyMap(), 55_000, Collections.emptySet());
        assertEquals(30_000, request.timeoutMillis);
    }
}
