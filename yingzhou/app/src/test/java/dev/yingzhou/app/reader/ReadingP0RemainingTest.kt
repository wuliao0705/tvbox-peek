package dev.yingzhou.app.reader

import dev.yingzhou.app.reader.legado.SourceBatchCheck
import dev.yingzhou.app.reader.local.LocalBookRules
import dev.yingzhou.app.reader.sync.FullBackupCodec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** G组剩余P0：批量校验编解码、本地书TXT/EPUB、完整备份剥凭据。纯逻辑单测。 */
class ReadingP0RemainingTest {

    @Test fun batchResultCodecRoundTripAndMerge() {
        val a = SourceBatchCheck.Result("legado:a", true, "通过", 120, 1000, "search")
        val b = SourceBatchCheck.Result("legado:b", false, "超时", 70000, 2000, "search+explore")
        val decoded = SourceBatchCheck.decode(SourceBatchCheck.encode(listOf(a, b)))
        assertEquals(a, decoded["legado:a"])
        assertEquals(b, decoded["legado:b"])
        assertTrue(SourceBatchCheck.decode(null).isEmpty())
        assertTrue(SourceBatchCheck.decode("{oops").isEmpty())
        assertTrue(SourceBatchCheck.decode("""{"version":2,"results":[]}""").isEmpty())
        val newer = a.copy(ok = false, summary = "挂了", checkedAt = 3000)
        val merged = SourceBatchCheck.mergeResults(decoded, listOf(newer))
        assertFalse(merged.getValue("legado:a").ok)
        assertEquals(2, merged.size)
        // 并发钳制与分项至少一项
        assertEquals(16, SourceBatchCheck.Options(99).normalized().concurrency)
        assertEquals(1, SourceBatchCheck.Options(0).normalized().concurrency)
        assertTrue(SourceBatchCheck.Options(5, checkSearch = false, checkExplore = false)
            .normalized().checkSearch)
    }

    @Test fun batchFailureClassificationIsHonest() {
        assertTrue(SourceBatchCheck.classifyFailure("[list/interaction] x").contains("人工验证"))
        assertTrue(SourceBatchCheck.classifyFailure("请求超时").contains("超时"))
        assertEquals("校验失败", SourceBatchCheck.classifyFailure(null))
    }

    @Test fun txtDecodeUtf8GbkUtf16() {
        assertEquals("第一章 开始", LocalBookRules.decodeText(
            "第一章 开始".toByteArray(Charsets.UTF_8)))
        assertEquals("第一章 开始", LocalBookRules.decodeText(
            byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
                "第一章 开始".toByteArray(Charsets.UTF_8)))
        val gbk = "第一章 中文测试".toByteArray(Charset.forName("GBK"))
        assertEquals("第一章 中文测试", LocalBookRules.decodeText(gbk))
        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            "第一章 开始".toByteArray(Charsets.UTF_16LE)
        assertEquals("第一章 开始", LocalBookRules.decodeText(utf16))
    }

    @Test fun txtChaptersSplitAndStripHeading() {
        val text = "前言内容\n第一章 开始\n正文一\n第二章 继续\n正文二"
        val chapters = LocalBookRules.txtChapters(text)
        assertEquals(listOf("前言", "第一章 开始", "第二章 继续"), chapters.map { it.title })
        assertEquals("正文一", LocalBookRules.txtChapterText(text, chapters[1]))
        // 无标题超长文本按上限切分
        val long = "段落。".repeat(60_000)
        val split = LocalBookRules.txtChapters(long)
        assertTrue(split.size >= 2)
        assertTrue(split.all { it.end - it.start <= LocalBookRules.MAX_CHAPTER_CHARS + 10 })
        assertTrue(LocalBookRules.txtChapters("  \n ").isEmpty())
    }

    private fun epubBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun entry(name: String, body: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(body.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry("mimetype", "application/epub+zip")
            entry("META-INF/container.xml",
                """<?xml version="1.0"?><container><rootfiles>
                   <rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""")
            entry("OEBPS/content.opf", """
                <package><metadata>
                <dc:title>测试之书</dc:title><dc:creator>作者甲</dc:creator>
                <meta name="cover" content="cover-img"/>
                </metadata><manifest>
                <item id="c1" href="ch1.xhtml"/>
                <item id="c2" href="ch2.xhtml"/>
                <item id="cover-img" href="cover.jpg" properties="cover-image"/>
                </manifest><spine>
                <itemref idref="c1"/><itemref idref="c2"/>
                </spine></package>""")
            entry("OEBPS/ch1.xhtml",
                "<html><head><title>第一章</title></head><body><h1>第一章 起</h1><p>正文&amp;一</p><p>第二段</p></body></html>")
            entry("OEBPS/ch2.xhtml",
                "<html><body><p>无标题章正文</p><script>evil()</script></body></html>")
            entry("OEBPS/cover.jpg", "fake-jpeg")
            entry("../evil.txt", "traversal")
        }
        return out.toByteArray()
    }

    @Test fun epubParseSpineMetadataCover() {
        val entries = LocalBookRules.unzip(epubBytes())
        assertFalse(entries.keys.any { it.contains("..") })
        assertTrue(entries.containsKey("evil.txt")) // 穿越被规范化进根，不逃逸
        val book = LocalBookRules.parseEpub(entries)
        assertEquals("测试之书", book.title)
        assertEquals("作者甲", book.author)
        assertEquals("OEBPS/cover.jpg", book.coverEntry)
        assertEquals(2, book.chapters.size)
        assertEquals("第一章 起", book.chapters[0].title)
        assertEquals("第 2 章", book.chapters[1].title)
        val text = LocalBookRules.xhtmlToText(
            entries.getValue(book.chapters[0].entry).toString(Charsets.UTF_8))
        assertTrue(text.contains("正文&一"))
        assertTrue(text.contains("第二段"))
        val text2 = LocalBookRules.xhtmlToText(
            entries.getValue(book.chapters[1].entry).toString(Charsets.UTF_8))
        assertFalse(text2.contains("evil"))
    }

    @Test fun epubRejectsNonEpub() {
        try {
            LocalBookRules.parseEpub(mapOf("a.txt" to "x".toByteArray()))
            fail("应拒绝非 EPUB")
        } catch (expected: IllegalArgumentException) { }
        assertEquals("a/b", LocalBookRules.normalizePath("a/./c/../b"))
        assertEquals("etc/passwd", LocalBookRules.normalizePath("../../etc/passwd"))
    }

    @Test fun fullBackupStripsCredentials() {
        val definition = JSONObject()
            .put("bookSourceName", "源甲").put("bookSourceUrl", "https://example.com")
            .put("cookie", "session=secret").put("loginInfo", "{}")
            .put("header", """{"User-Agent":"x","Authorization":"Bearer secret","Cookie":"a=b"}""")
        val stripped = FullBackupCodec.stripCredentials(definition)
        assertFalse(stripped.has("cookie"))
        assertFalse(stripped.has("loginInfo"))
        val header = JSONObject(stripped.getString("header"))
        assertEquals("x", header.getString("User-Agent"))
        assertFalse(header.has("Authorization"))
        assertFalse(header.has("Cookie"))
        assertEquals("源甲", stripped.getString("bookSourceName"))
    }

    @Test fun entitiesDecode() {
        assertEquals("a & b <c> \"d\" 中", LocalBookRules.decodeEntities(
            "a &amp; b &lt;c&gt; &quot;d&quot; &#20013;"))
    }
}
