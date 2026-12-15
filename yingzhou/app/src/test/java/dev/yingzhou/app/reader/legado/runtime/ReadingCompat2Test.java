package dev.yingzhou.app.reader.legado.runtime;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.Collections;
import static org.junit.Assert.*;

/** Regression tests for the 2026-12-16 reading-compat round 2 (corpus audit gaps). */
public class ReadingCompat2Test {
    private static LegadoRuntime runtime(String extra) throws Exception {
        String source = new JSONObject()
            .put("bookSourceName", "compat2").put("bookSourceUrl", "https://example.com")
            .put("bookSourceType", 0).put("enabledCookieJar", true)
            .put("exploreUrl", "分类::https://example.com/list?page={{page}}")
            .put("ruleExplore", new JSONObject().put("bookList", "$.data[*]")
                .put("name", "$.title").put("bookUrl", "$.url"))
            .put("ruleSearch", new JSONObject().put("bookList", "$.data[*]")
                .put("name", "$.title").put("bookUrl", "$.url"))
            .toString();
        if (!extra.isEmpty()) {
            JSONObject merged = new JSONObject(source);
            JSONObject add = new JSONObject(extra);
            for (java.util.Iterator<String> i = add.keys(); i.hasNext(); ) {
                String k = i.next(); merged.put(k, add.get(k));
            }
            source = merged.toString();
        }
        return new LegadoRuntime("compat2", source, new RuntimeState.Memory(),
            request -> new RuntimeHttp.Response(request.url, 200,
                "{\"data\":[{\"title\":\"甲\",\"url\":\"/b/1\"},{\"title\":\"乙\",\"url\":\"/b/2\"}]}",
                Collections.emptyMap()));
    }

    @Test public void symmetricCryptoRoundTrip() throws Exception {
        JSONObject out = runtime("").action(
            "var c=java.createSymmetricCrypto('AES/CBC/PKCS5Padding','0123456789abcdef','0123456789abcdef');"
            + "var enc=c.encryptBase64('hello');c.decryptStr(enc)+'|'+c.decrypt(enc);",
            Collections.emptyMap());
        assertEquals("hello|hello", out.getString("value"));
    }

    @Test public void aesAndHmacHelpers() throws Exception {
        JSONObject out = runtime("").action(
            "var enc=java.aesBase64EncodeToString('chapter','0123456789abcdef','AES/CBC/PKCS5Padding','0123456789abcdef');"
            + "java.aesBase64DecodeToString(enc,'0123456789abcdef','AES/CBC/PKCS5Padding','0123456789abcdef')"
            + "+'|'+java.HMacBase64('data','HmacSHA256','key').length;",
            Collections.emptyMap());
        assertTrue(out.getString("value").startsWith("chapter|"));
    }

    @Test public void missingBridgeSurfaceDoesNotThrow() throws Exception {
        JSONObject out = runtime("").action(
            "source.putConcurrent('1/1000');infoMap.saveNow();"
            + "typeof source.getJava().ajax+'|'+source.refreshJSLib()+'|'+java.t2s('愛國書')+'|'+java.s2t('爱国书');",
            Collections.emptyMap());
        assertEquals("function|true|爱国书|愛國書", out.getString("value"));
    }

    @Test public void searchBookEmitsEvent() throws Exception {
        JSONObject out = runtime("").action(
            "java.searchBook('斗破','源::https://example.com');'done';",
            Collections.emptyMap());
        assertEquals("searchBook", out.getJSONArray("events").getJSONObject(0).getString("type"));
        assertEquals("斗破", out.getJSONArray("events").getJSONObject(0).getString("title"));
    }

    @Test public void packagesMemoryStreams() throws Exception {
        JSONObject out = runtime("").action(
            "var bos=new Packages.java.io.ByteArrayOutputStream();"
            + "var gz=new Packages.java.util.zip.GZIPOutputStream(bos);"
            + "gz.write(java.strToBytes('hello'));gz.close();"
            + "var buf=Packages.java.nio.ByteBuffer.allocate(16).array();"
            + "var gin=new Packages.java.util.zip.GZIPInputStream(bos.toByteArray());"
            + "var n=gin.read(buf);java.bytesToStr(buf.slice(0,n))"
            + "+'|'+new Packages.java.net.URI('https://example.com/a').getHost();",
            Collections.emptyMap());
        assertEquals("hello|example.com", out.getString("value"));
    }

    @Test public void jsonPathSliceAndFilter() throws Exception {
        RuleEvaluator rules = new RuleEvaluator((code, input) -> "");
        String json = "{\"data\":[{\"title\":\"a\",\"n\":1},{\"title\":\"b\",\"n\":2},{\"title\":\"c\",\"n\":3}]}";
        assertEquals(2, rules.values(json, "$.data[0:2]", false).size());
        assertEquals(1, rules.values(json, "$.data[?(@.n>=3)]", false).size());
        assertEquals("b", rules.string(json, "$.data[?(@.title=='b')].title"));
    }

    @Test public void getStrResponseAndClearCookie() throws Exception {
        JSONObject out = runtime("").action(
            "java.clearCookie('https://example.com');"
            + "var r=java.getStrResponse('https://example.com/list');r.code()+'|'+(r.body().indexOf('甲')>=0);",
            Collections.emptyMap());
        assertEquals("200|true", out.getString("value"));
    }
}
