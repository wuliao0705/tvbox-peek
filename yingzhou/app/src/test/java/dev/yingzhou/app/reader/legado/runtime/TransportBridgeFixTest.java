package dev.yingzhou.app.reader.legado.runtime;

import org.json.JSONObject;
import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

/** Regression tests for transport charset/redirect helpers and the
 *  SafeCompat Packages bridge additions (2026-12-16 round 3). */
public class TransportBridgeFixTest {
    private static LegadoRuntime runtime() throws Exception {
        String source = new JSONObject()
            .put("bookSourceName", "bridge3").put("bookSourceUrl", "https://example.com")
            .put("bookSourceType", 0).put("enabledCookieJar", true)
            .put("exploreUrl", "分类::https://example.com/list?page={{page}}")
            .put("ruleExplore", new JSONObject().put("bookList", "$.data[*]")
                .put("name", "$.title").put("bookUrl", "$.url"))
            .put("ruleSearch", new JSONObject().put("bookList", "$.data[*]")
                .put("name", "$.title").put("bookUrl", "$.url"))
            .toString();
        return new LegadoRuntime("bridge3", source, new RuntimeState.Memory(),
            request -> new RuntimeHttp.Response(request.url, 200,
                "{\"data\":[{\"title\":\"甲\",\"url\":\"/b/1\"}]}",
                Collections.emptyMap()));
    }

    private static String action(String script) throws Exception {
        return runtime().action(script, Collections.emptyMap()).getString("value");
    }

    @Test public void charsetResolutionOrder() throws Exception {
        byte[] metaGbk = "<html><head><meta charset=\"gb2312\"></head>".getBytes("ISO-8859-1");
        byte[] metaUtf8 = "<meta charset=utf-8>".getBytes("ISO-8859-1");
        byte[] httpEquiv = "<meta http-equiv=\"Content-Type\" content=\"text/html; charset=gbk\">"
            .getBytes("ISO-8859-1");
        byte[] bom = new byte[]{(byte) 0xef, (byte) 0xbb, (byte) 0xbf, 'x'};
        byte[] plain = "<html>hello</html>".getBytes("ISO-8859-1");
        // Explicit options.charset beats the response header.
        assertEquals("GBK", RuntimeText.resolveCharset("GBK", "UTF-8", metaUtf8));
        // BOM beats everything.
        assertEquals("UTF-8", RuntimeText.resolveCharset("GBK", "GBK", bom));
        // Header beats meta; meta is sniffed only without a header charset.
        assertEquals("GBK", RuntimeText.resolveCharset("UTF-8", "GBK", metaUtf8));
        assertEquals("GBK", RuntimeText.resolveCharset("UTF-8", null, metaGbk));
        assertEquals("GBK", RuntimeText.resolveCharset("UTF-8", null, httpEquiv));
        assertEquals("UTF-8", RuntimeText.resolveCharset("UTF-8", null, plain));
        assertNull(RuntimeText.sniffMetaCharset(plain));
    }

    @Test public void stripBrotliAndMergeCookies() {
        assertEquals("gzip, deflate", RuntimeText.stripBrotli("gzip, deflate, br"));
        assertEquals("gzip", RuntimeText.stripBrotli("br;q=0, gzip"));
        assertEquals("", RuntimeText.stripBrotli("br"));
        assertEquals("gzip", RuntimeText.stripBrotli("gzip"));
        assertNull(RuntimeText.stripBrotli(null));
        assertEquals("b=3; c=4", RuntimeText.mergeCookies("a=1; b=2",
            Arrays.asList("b=3; Path=/", "c=4", "a=; Path=/")));
        assertEquals("", RuntimeText.mergeCookies("a=1",
            Collections.singletonList("a=2; Max-Age=0")));
        assertEquals("sid=abc", RuntimeText.mergeCookies(null,
            Collections.singletonList("sid=abc; Path=/; HttpOnly")));
    }

    @Test public void packagesSystemThreadListArraysUrl() throws Exception {
        String value = action(
            "var dst=[0,0,0,0];Packages.java.lang.System.arraycopy([1,2,3],0,dst,1,3);"
            + "Packages.java.lang.Thread.sleep(1);"
            + "var l=new Packages.java.util.ArrayList();l.add('a');l.add('b');l.add(0,'z');"
            + "var u=new Packages.java.net.URL('https://example.com:8443/a/b?q=1#frag');"
            + "dst.join(',')+'|'+(Packages.java.lang.System.currentTimeMillis()>0)"
            + "+'|'+l.size()+'/'+l.get(1)+'/'+l.remove(0)+'/'+l[0]"
            + "+'|'+Packages.java.util.Arrays.copyOf([1,2,3],5).join(',')"
            + "+'|'+u.getProtocol()+'/'+u.getHost()+'/'+u.getPort()+'/'+u.getPath()"
            + "+'/'+u.getQuery()+'/'+u.getRef()+'/'+u.getFile();");
        // java.net.URL semantics: getPath()/getFile() keep the leading slash,
        // so the '/'-joined string has double slashes (verified against JDK).
        assertEquals("0,1,2,3|true|3/a/z/a|1,2,3,0,0|https/example.com/8443//a/b/q=1/frag//a/b?q=1",
            value);
    }

    @Test public void packagesBase64Variants() throws Exception {
        String value = action(
            "var enc=Packages.java.util.Base64.getUrlEncoder().encodeToString(java.strToBytes('hello?'));"
            + "var dec=java.bytesToStr(Packages.java.util.Base64.getMimeDecoder().decode('aGVs bG8='));"
            + "var mime=Packages.java.util.Base64.getMimeEncoder().encodeToString(java.strToBytes('hello'));"
            + "var android=Packages.android.util.Base64.encodeToString(java.strToBytes('hello'),2);"
            + "var androidDec=java.bytesToStr(Packages.android.util.Base64.decode('aGVsbG8=',0));"
            + "enc+'|'+dec+'|'+mime+'|'+android+'|'+androidDec;");
        assertEquals("aGVsbG8_|hello|aGVsbG8=|aGVsbG8=|hello", value);
    }

    @Test public void packagesCookieManagerDigestTimeout() throws Exception {
        String value = action(
            "var cm=Packages.android.webkit.CookieManager.getInstance();"
            + "cm.setCookie('https://example.com/','sid=abc; Path=/');"
            + "var before=cm.getCookie('https://example.com/x');"
            + "cm.removeAllCookies();"
            + "var e=new Packages.io.legato.TimeoutCancellationException('slow');"
            + "before+'|'+String(cm.getCookie('https://example.com/x'))"
            + "+'|'+Packages.cn.hutool.crypto.digest.DigestUtil.md5Hex('hello')"
            + "+'|'+e.getMessage()+'|'+(e instanceof Packages.kotlinx.coroutines.TimeoutCancellationException);");
        assertEquals("sid=abc|null|5d41402abc4b2a76b9719d911017c592|slow|true", value);
    }

    @Test public void packagesInflaterAndByteBuffer() throws Exception {
        String value = action(
            "var d=new Packages.java.util.zip.Deflater();d.setInput(java.strToBytes('hello hello'));d.finish();"
            + "var cbuf=Packages.java.nio.ByteBuffer.allocate(64).array();var cn=d.deflate(cbuf);d.end();"
            + "var inf=new Packages.java.util.zip.Inflater();inf.setInput(cbuf.slice(0,cn));"
            + "var obuf=Packages.java.nio.ByteBuffer.allocate(64).array();var on=inf.inflate(obuf);inf.end();"
            + "var bb=Packages.java.nio.ByteBuffer.allocate(16);"
            + "bb.order(Packages.java.nio.ByteOrder.LITTLE_ENDIAN);"
            + "bb.putInt(16909060);var pos=bb.position();bb.flip();var intValue=bb.getInt();"
            + "bb.clear();bb.put(java.strToBytes('hi'));bb.flip();var first=bb.get();"
            + "java.bytesToStr(obuf.slice(0,on))+'|'+pos+'|'+intValue"
            + "+'|'+bb.order().toString()+'|'+first+'|'+bb.remaining();");
        assertEquals("hello hello|4|16909060|LITTLE_ENDIAN|104|1", value);
    }

    @Test public void packagesDesedeAndGcmCipher() throws Exception {
        String value = action(
            "var key='0123456789abcdefghijklmn',iv='12345678';"
            + "var c1=Packages.javax.crypto.Cipher.getInstance('DESede/CBC/PKCS5Padding');"
            + "c1.init(1,new Packages.javax.crypto.spec.SecretKeySpec(java.strToBytes(key),'DESede'),"
            + "new Packages.javax.crypto.spec.IvParameterSpec(java.strToBytes(iv)));"
            + "var enc=c1.doFinal(java.strToBytes('hello'));"
            + "var c2=Packages.javax.crypto.Cipher.getInstance('DESede/CBC/PKCS5Padding');"
            + "c2.init(2,new Packages.javax.crypto.spec.SecretKeySpec(java.strToBytes(key),'DESede'),"
            + "new Packages.javax.crypto.spec.IvParameterSpec(java.strToBytes(iv)));"
            + "var des=java.bytesToStr(c2.doFinal(enc));"
            + "var gkey='0123456789abcdef',giv='123456789012';"
            + "var g1=Packages.javax.crypto.Cipher.getInstance('AES/GCM/NoPadding');"
            + "g1.init(1,new Packages.javax.crypto.spec.SecretKeySpec(java.strToBytes(gkey),'AES'),"
            + "new Packages.javax.crypto.spec.GCMParameterSpec(128,java.strToBytes(giv)));"
            + "g1.updateAAD(java.strToBytes('aad'));var genc=g1.doFinal(java.strToBytes('hello'));"
            + "var g2=Packages.javax.crypto.Cipher.getInstance('AES/GCM/NoPadding');"
            + "g2.init(2,new Packages.javax.crypto.spec.SecretKeySpec(java.strToBytes(gkey),'AES'),"
            + "new Packages.javax.crypto.spec.GCMParameterSpec(128,java.strToBytes(giv)));"
            + "g2.updateAAD(java.strToBytes('aad'));"
            + "des+'|'+java.bytesToStr(g2.doFinal(genc));");
        assertEquals("hello|hello", value);
    }
}
