package dev.yingzhou.app.reader.legado.runtime;

import org.json.JSONObject;
import org.junit.Test;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.zip.GZIPOutputStream;
import static org.junit.Assert.*;

/** Regression tests for the 2026-12-16 provider-diff landing (reading fixes). */
public class LandingFixTest {
    @Test public void gzipBodyDecodesEvenWithoutNegotiation() throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(buf)) {
            gz.write("<html>书单</html>".getBytes(StandardCharsets.UTF_8));
        }
        byte[] out = RuntimeHttp.decodeBody(buf.toByteArray(), "gzip");
        assertEquals("<html>书单</html>", new String(out, StandardCharsets.UTF_8));
        // Magic bytes alone (no header) also decode.
        assertArrayEquals(out, RuntimeHttp.decodeBody(buf.toByteArray(), null));
    }

    @Test public void bomWinsOverDeclaredCharset() {
        byte[] body = "书单".getBytes(StandardCharsets.UTF_16LE);
        byte[] raw = new byte[body.length + 2];
        raw[0] = (byte) 0xff; raw[1] = (byte) 0xfe;
        System.arraycopy(body, 0, raw, 2, body.length);
        assertEquals("书单", RuntimeHttp.decodeText(raw, "UTF-8"));
    }

    private static String sourceJson() throws Exception {
        return new JSONObject()
            .put("bookSourceName", "test").put("bookSourceUrl", "https://example.com")
            .put("bookSourceType", 0)
            .put("exploreUrl", "分类::https://example.com/list")
            .put("ruleExplore", new JSONObject()
                .put("bookList", ".book").put("name", "a@text").put("bookUrl", "a@href")
                .put("nextPageUrl", ".next@href"))
            .toString();
    }

    private static RuntimeHttp.Transport pagedTransport() {
        return request -> {
            String url = request.url;
            String html;
            if (url.endsWith("/list"))
                html = "<div class='book'><a href='/b1'>第一页书</a></div><a class='next' href='/list2'>下一页</a>";
            else if (url.endsWith("/list2"))
                html = "<div class='book'><a href='/b2'>第二页书</a></div>";
            else html = "";
            return new RuntimeHttp.Response(url, 200, html, Collections.emptyMap());
        };
    }

    @Test public void nextPageUrlIsWalkedForPageTwo() throws Exception {
        LegadoRuntime rt = new LegadoRuntime("t", sourceJson(),
            new RuntimeState.Memory(), pagedTransport());
        rt.explore("", Collections.emptyMap());
        JSONObject page2 = rt.call("category", "cat:0", 2,
            Collections.emptyMap(), "", "", "");
        assertEquals(1, page2.getJSONArray("list").length());
        assertEquals("第二页书",
            page2.getJSONArray("list").getJSONObject(0).getString("vod_name"));
    }

    @Test public void emptyListCarriesDiagnosticMsg() throws Exception {
        RuntimeHttp.Transport empty = request ->
            new RuntimeHttp.Response(request.url, 200, "<html></html>", Collections.emptyMap());
        LegadoRuntime rt = new LegadoRuntime("t", sourceJson(),
            new RuntimeState.Memory(), empty);
        rt.explore("", Collections.emptyMap());
        JSONObject page = rt.call("category", "cat:0", 1,
            Collections.emptyMap(), "", "", "");
        assertEquals(0, page.getJSONArray("list").length());
        assertTrue(page.optString("msg").contains("列表为空"));
    }
}
