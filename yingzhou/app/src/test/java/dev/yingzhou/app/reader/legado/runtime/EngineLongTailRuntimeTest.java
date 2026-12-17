package dev.yingzhou.app.reader.legado.runtime;

import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

/** 引擎长尾运行时：imageDecode 执行、concurrentRate 节流、聚合逐章判型、下载源不误判视频。 */
public class EngineLongTailRuntimeTest {
    private static final String BASE = "https://source.example.org";

    private JSONObject source(int type, JSONObject ruleContent) throws Exception {
        return new JSONObject()
            .put("bookSourceUrl", BASE)
            .put("bookSourceType", type)
            .put("ruleBookInfo", new JSONObject().put("name", "h1@text"))
            .put("ruleToc", new JSONObject()
                .put("chapterList", ".ch a")
                .put("chapterName", "text")
                .put("chapterUrl", "href"))
            .put("ruleContent", ruleContent);
    }

    private LegadoRuntime runtime(String id, JSONObject source,
            Map<String, String> pages, Map<String, byte[]> binaries) throws Exception {
        return new LegadoRuntime(id, source.toString(), new RuntimeState.Memory(), req -> {
            byte[] raw = binaries.get(req.url);
            if (raw != null) return new RuntimeHttp.Response(
                req.url, 200, raw, "", Collections.emptyMap());
            return new RuntimeHttp.Response(req.url, 200,
                pages.getOrDefault(req.url, ""), Collections.emptyMap());
        });
    }

    private List<String> chapterTokens(LegadoRuntime r, String bookUrl) throws Exception {
        JSONObject book = r.call("detail", bookUrl, 1, Collections.emptyMap(), "", "", "")
            .getJSONArray("list").getJSONObject(0);
        List<String> tokens = new ArrayList<>();
        for (String entry : book.getString("vod_play_url").split("#"))
            tokens.add(entry.substring(entry.indexOf('$') + 1));
        return tokens;
    }

    private JSONObject content(LegadoRuntime r, String bookUrl, String token) throws Exception {
        return r.call("content", token, 1, Collections.emptyMap(), "", bookUrl, "");
    }

    @Test public void imageDecodeByteScriptDecryptsComicPages() throws Exception {
        // 源图字节逐字节异或 0x5A 花图；imageDecode 按字节语义还原 PNG。
        byte[] png = {(byte) 137, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13};
        byte[] scrambled = new byte[png.length];
        for (int i = 0; i < png.length; i++) scrambled[i] = (byte) (png[i] ^ 0x5A);
        JSONObject src = source(2, new JSONObject()
            .put("content", ".page img@src")
            .put("imageDecode",
                "var out=[];for(var i=0;i<result.length;i++)out.push(result[i]^0x5A);out"));
        Map<String, String> pages = new HashMap<>();
        pages.put(BASE + "/book/1", "<h1>漫画</h1><div class=ch><a href='/c/1'>第1话</a></div>");
        pages.put(BASE + "/c/1", "<div class=page><img src='/img/1.bin'></div>");
        LegadoRuntime r = runtime("decode-bytes", src, pages,
            Collections.singletonMap(BASE + "/img/1.bin", scrambled));
        JSONObject result = content(r, BASE + "/book/1",
            chapterTokens(r, BASE + "/book/1").get(0));
        String url = result.getString("url");
        assertTrue(url, url.startsWith("pics://"));
        JSONArray pics = new JSONArray(url.substring("pics://".length()));
        assertEquals(1, pics.length());
        assertTrue(pics.getString(0), pics.getString(0).startsWith("data:image/png;base64,"));
    }

    @Test public void imageDecodeUrlScriptAndFailureFallback() throws Exception {
        // URL 变换语义：result 为地址字符串时返回新地址。
        JSONObject src = source(2, new JSONObject()
            .put("content", ".page img@src")
            .put("imageDecode",
                "typeof result==='string' ? result.replace('.bin','.jpg') : result"));
        Map<String, String> pages = new HashMap<>();
        pages.put(BASE + "/book/1", "<h1>漫画</h1><div class=ch><a href='/c/1'>第1话</a></div>");
        pages.put(BASE + "/c/1", "<div class=page><img src='/img/1.bin'></div>");
        LegadoRuntime r = runtime("decode-url", src, pages, Collections.emptyMap());
        JSONObject result = content(r, BASE + "/book/1",
            chapterTokens(r, BASE + "/book/1").get(0));
        assertTrue(result.getString("url"), result.getString("url").contains("/img/1.jpg"));

        // 脚本抛错：回退原图，整章不失败。
        JSONObject broken = source(2, new JSONObject()
            .put("content", ".page img@src")
            .put("imageDecode", "throw new Error('boom')"));
        LegadoRuntime r2 = runtime("decode-broken", broken, pages, Collections.emptyMap());
        JSONObject fallback = content(r2, BASE + "/book/1",
            chapterTokens(r2, BASE + "/book/1").get(0));
        assertTrue(fallback.getString("url"),
            fallback.getString("url").contains("/img/1.bin"));
    }

    @Test public void concurrentRateParseAndReserve() {
        ConcurrentRate interval = ConcurrentRate.parse("1000");
        assertNotNull(interval);
        assertEquals(0, interval.reserve(10_000));
        assertEquals(1000, interval.reserve(10_000));
        assertEquals(500, interval.reserve(11_500));
        ConcurrentRate window = ConcurrentRate.parse("2/60000");
        assertNotNull(window);
        assertEquals(0, window.reserve(0));
        assertEquals(0, window.reserve(1000));
        assertEquals(59_000, window.reserve(1000));
        assertNull(ConcurrentRate.parse(""));
        assertNull(ConcurrentRate.parse("abc"));
        assertNull(ConcurrentRate.parse("0"));
        // 288 源长尾单位形态："1200ms"（爱丽丝全站）旧解析失败=不限流。
        ConcurrentRate withUnit = ConcurrentRate.parse("1200ms");
        assertNotNull(withUnit);
        assertEquals(0, withUnit.reserve(10_000));
        assertEquals(1200, withUnit.reserve(10_000));
        ConcurrentRate seconds = ConcurrentRate.parse("2/60s");
        assertNotNull(seconds);
        assertEquals(0, seconds.reserve(0));
        assertEquals(0, seconds.reserve(1000));
        assertEquals(59_000, seconds.reserve(1000));
    }

    @Test public void imageDecodeIdentityKeepsOriginalWithoutFetch() throws Exception {
        // 起点限免/七猫四合一 imageDecode="result"：恒等脚本不抓图、不内嵌，
        // 原图地址原样保留（旧路径逐图抓字节转 data URI）。
        JSONObject src = source(2, new JSONObject()
            .put("content", ".page img@src")
            .put("imageDecode", "result"));
        Map<String, String> pages = new HashMap<>();
        pages.put(BASE + "/book/1", "<h1>漫画</h1><div class=ch><a href='/c/1'>第1话</a></div>");
        pages.put(BASE + "/c/1", "<div class=page><img src='/img/1.jpg'></div>");
        List<String> requested = new ArrayList<>();
        LegadoRuntime r = new LegadoRuntime("decode-identity", src.toString(),
            new RuntimeState.Memory(), req -> {
                requested.add(req.url);
                return new RuntimeHttp.Response(req.url, 200,
                    pages.getOrDefault(req.url, ""), Collections.emptyMap());
            });
        JSONObject result = content(r, BASE + "/book/1",
            chapterTokens(r, BASE + "/book/1").get(0));
        assertTrue(result.getString("url"),
            result.getString("url").contains("/img/1.jpg"));
        assertFalse(requested.toString(), requested.contains(BASE + "/img/1.jpg"));
    }

    @Test public void concurrentRateThrottlesRealRequests() throws Exception {
        JSONObject src = source(0, new JSONObject().put("content", "#c@text"))
            .put("concurrentRate", "150");
        Map<String, String> pages = Collections.singletonMap(BASE + "/book/1",
            "<h1>书</h1><div class=ch><a href='/c/1'>第1章</a></div>");
        LegadoRuntime r = runtime("rate-source", src, pages, Collections.emptyMap());
        long started = System.nanoTime();
        chapterTokens(r, BASE + "/book/1");
        chapterTokens(r, BASE + "/book/1");
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;
        // 第二次调用的请求被节流到距上次 ≥150ms（留调度余量断言 ≥120）。
        assertTrue("elapsed=" + elapsedMs, elapsedMs >= 120);
    }

    @Test public void srcVariableBoundToCurrentContent() throws Exception {
        // Archive JS 变量 src=当前内容；51漫画目录脚本 java.getString(rule, src)
        // 缺绑定时 ReferenceError 整目录失败。
        JSONObject src = source(0, new JSONObject().put("content", "#c@text"));
        src.getJSONObject("ruleToc").put("chapterList",
            "<js>java.getString('.ch@html', src) ? "
                + "JSON.stringify([{t:'第1章',u:'/c/1'}]) : '[]'</js>\n$[*]");
        src.getJSONObject("ruleToc").put("chapterName", "$.t");
        src.getJSONObject("ruleToc").put("chapterUrl", "$.u");
        Map<String, String> pages = new HashMap<>();
        pages.put(BASE + "/book/1",
            "<h1>书</h1><div class=ch><a href='/c/1'>第1章</a></div>");
        pages.put(BASE + "/c/1", "<div id=c>正文内容足够长的一段文字。</div>");
        LegadoRuntime r = runtime("src-binding", src, pages, Collections.emptyMap());
        List<String> tokens = chapterTokens(r, BASE + "/book/1");
        assertEquals(1, tokens.size());
        assertEquals("novel", content(r, BASE + "/book/1", tokens.get(0))
            .getString("contentType"));
    }

    @Test public void aggregateChaptersJudgedPerChapter() throws Exception {
        // 聚合源条目为小说，但目录混排视频/音频/漫画直链章，逐章判型。
        JSONObject src = source(0, new JSONObject().put("content", "#c@text"));
        Map<String, String> pages = new HashMap<>();
        pages.put(BASE + "/book/1", "<h1>聚合书</h1><div class=ch>"
            + "<a href='/c/1'>文字章</a><a href='/v/2.mp4'>视频章</a>"
            + "<a href='/a/3.mp3'>音频章</a><a href='/p/4.jpg'>漫画章</a></div>");
        pages.put(BASE + "/c/1", "<div id=c>正文内容足够长的一段文字。</div>");
        LegadoRuntime r = runtime("aggregate-chapters", src, pages, Collections.emptyMap());
        List<String> tokens = chapterTokens(r, BASE + "/book/1");
        assertEquals(4, tokens.size());
        assertEquals("novel", content(r, BASE + "/book/1", tokens.get(0))
            .getString("contentType"));
        JSONObject video = content(r, BASE + "/book/1", tokens.get(1));
        assertEquals("video", video.getString("contentType"));
        assertEquals(BASE + "/v/2.mp4", video.getString("url"));
        assertEquals("audio", content(r, BASE + "/book/1", tokens.get(2))
            .getString("contentType"));
        JSONObject pics = content(r, BASE + "/book/1", tokens.get(3));
        assertEquals("pics", pics.getString("contentType"));
        assertTrue(pics.getString("url"), pics.getString("url").startsWith("pics://"));
    }

    @Test public void downloadSourceMp4ChapterNotJudgedVideo() throws Exception {
        JSONObject src = source(3, new JSONObject().put("content", "#c@text"));
        Map<String, String> pages = Collections.singletonMap(BASE + "/book/1",
            "<h1>下载书</h1><div class=ch><a href='/f/movie.mp4'>文件</a></div>");
        LegadoRuntime r = runtime("download-source", src, pages, Collections.emptyMap());
        String token = chapterTokens(r, BASE + "/book/1").get(0);
        try {
            content(r, BASE + "/book/1", token);
            fail("下载源 mp4 章应诚实报下载文件，而不是判视频播放");
        } catch (Exception e) {
            assertTrue(String.valueOf(e.getMessage()),
                String.valueOf(e.getMessage()).contains("下载文件"));
        }
    }
}
