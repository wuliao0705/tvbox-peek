package dev.yingzhou.app.subscription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

/** 配置解码层单测。仓库交付环境无 JDK，这些用例未实际执行（同 ModelsTest 说明）。 */
class SubscriptionCodecTest {
    private val json = """{"sites":[{"key":"a","name":"站A","type":1,"api":"https://example.com/api"}]}"""

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    @Test fun plainJsonPassesThrough() {
        assertEquals(json, SubscriptionCodec.decode(json.toByteArray()))
    }

    @Test fun base64JsonDecodes() {
        val encoded = Base64.getEncoder().encodeToString(json.toByteArray())
        assertEquals(json, SubscriptionCodec.decode(encoded.toByteArray()))
    }

    @Test fun base64WithNewlinesDecodes() {
        val encoded = Base64.getMimeEncoder().encodeToString(json.toByteArray())
        assertEquals(json, SubscriptionCodec.decode(encoded.toByteArray()))
    }

    @Test fun hexJsonDecodes() {
        assertEquals(json, SubscriptionCodec.decode(hex(json.toByteArray()).toByteArray()))
    }

    @Test fun tvBox2423Decodes() {
        // 2423 = hex("$#")，整串 hex 解出 "$#…**<base64>"
        val inner = "\$#salt**" + Base64.getEncoder().encodeToString(json.toByteArray())
        val encoded = hex(inner.toByteArray())
        assertTrue(encoded.startsWith("2423"))
        assertEquals(json, SubscriptionCodec.decode(encoded.toByteArray()))
    }


    @Test fun tvBox2423AesCbcDecodes() {
        // 真实形态（pan.meil.wang 接口实测）：hex("$#123456#$" + AES-CBC密文 + 13位时间戳)
        // key 与时间戳右补 '0' 到 16 字节作密钥/IV，key 转小写。
        val key = "123456"
        val ivSeed = "1796308376160"
        fun pad16(v: String) = (v + "0000000000000000").substring(0, 16).toByteArray()
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            javax.crypto.Cipher.ENCRYPT_MODE,
            javax.crypto.spec.SecretKeySpec(pad16(key), "AES"),
            javax.crypto.spec.IvParameterSpec(pad16(ivSeed)),
        )
        val raw = ("\$#" + key + "#\$").toByteArray() + cipher.doFinal(json.toByteArray()) + ivSeed.toByteArray()
        val encoded = hex(raw)
        assertTrue(encoded.startsWith("2423"))
        assertEquals(json, SubscriptionCodec.decode(encoded.toByteArray()))
    }

    @Test fun tvBox2426Decodes() {
        val inner = "\$&salt**" + Base64.getEncoder().encodeToString(json.toByteArray())
        val encoded = hex(inner.toByteArray())
        assertTrue(encoded.startsWith("2426"))
        assertEquals(json, SubscriptionCodec.decode(encoded.toByteArray()))
    }

    @Test fun pngDisguisedJsonExtracts() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) +
            ByteArray(64) { it.toByte() } + json.toByteArray()
        assertEquals(json, SubscriptionCodec.decode(png))
    }

    @Test fun jpegDisguisedBase64Extracts() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) +
            ByteArray(32) { 0x11 } + byteArrayOf(0xFF.toByte(), 0xD9.toByte()) +
            Base64.getEncoder().encode(json.toByteArray())
        assertEquals(json, SubscriptionCodec.decode(jpeg))
    }

    @Test fun imageWithoutConfigGivesEncryptedDiagnostic() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(128) { 0x22 }
        try {
            SubscriptionCodec.decode(png); fail("应抛疑似加密配置")
        } catch (e: SubscriptionFailure) {
            assertEquals("ENCRYPTED_CONFIG", e.code)
            assertTrue(e.explanation.contains("疑似加密配置"))
        }
    }

    @Test fun base64OfNonConfigGivesEncryptedDiagnostic() {
        val blob = Base64.getEncoder().encodeToString(ByteArray(200) { (it * 37 % 251).toByte() })
        try {
            SubscriptionCodec.decode(blob.toByteArray()); fail("应抛疑似加密配置")
        } catch (e: SubscriptionFailure) {
            assertEquals("ENCRYPTED_CONFIG", e.code)
        }
    }

    @Test fun gbkJsonDecodes() {
        val text = """{"sites":[{"key":"a","name":"中文站","type":1,"api":"https://example.com/api"}]}"""
        assertEquals(text, SubscriptionCodec.decode(text.toByteArray(charset("GBK"))))
    }

    @Test fun liveTxtPassesThrough() {
        val txt = "央视,#genre#\nCCTV1,https://example.com/cctv1.m3u8\n"
        assertEquals(txt, SubscriptionCodec.decode(txt.toByteArray()))
    }

    @Test fun gzipXmltvDecodes() {
        val xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE tv SYSTEM \"xmltv.dtd\">\n" +
            "<tv><channel id=\"1\"><display-name>CCTV1</display-name></channel>" +
            "<programme start=\"20261218080000 +0800\" stop=\"20261218090000 +0800\" channel=\"1\">" +
            "<title>新闻</title></programme></tv>"
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(out).use { it.write(xml.toByteArray()) }
        assertEquals(xml, SubscriptionCodec.decode(out.toByteArray()))
        assertTrue(EpgGuide.isXmltv(xml))
        assertEquals(1, EpgGuide.parse(xml).programmeCount)
    }

    @Test fun base64M3uDecodes() {
        val m3u = "#EXTM3U\n#EXTINF:-1,CCTV1\nhttps://example.com/cctv1.m3u8\n"
        val encoded = Base64.getEncoder().encodeToString(m3u.toByteArray())
        assertEquals(m3u, SubscriptionCodec.decode(encoded.toByteArray()))
    }

    // 2026-12-26 整体升级：本地包/加密兼容补强
    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            for ((name, body) in entries) {
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(body.toByteArray()); zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test fun zipLocalPackagePicksConfigJson() {
        val bytes = zipOf("readme.txt" to "说明", "config.json" to json, "spider.jar" to "PK")
        assertEquals(json, SubscriptionCodec.decode(bytes))
    }

    @Test fun zipLocalPackageJsRuleOnly() {
        val rule = "var rule = {title:'x', host:'https://example.com'}"
        assertEquals(rule, SubscriptionCodec.decode(zipOf("rule.js" to rule)))
    }

    @Test fun zipLocalPackageXmlOnly() {
        val xml = "<?xml version=\"1.0\"?><rss><list/></rss>"
        assertEquals(xml, SubscriptionCodec.decode(zipOf("cms.xml" to xml)))
    }

    @Test fun doubleEncodedJsonStringDecodes() {
        val wrapped = "\"" + json.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        assertEquals(json, SubscriptionCodec.decode(wrapped.toByteArray()))
    }

    @Test fun hexWith0xPrefixDecodes() {
        assertEquals(json, SubscriptionCodec.decode(("0x" + hex(json.toByteArray())).toByteArray()))
    }
}
