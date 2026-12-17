package dev.yingzhou.app.reader.local

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream

/**
 * 本地书纯逻辑：TXT 编码探测/分章、EPUB 容器解析（OPF/spine/元数据）、
 * XHTML 转可读文本。独立实现，只学通用格式逻辑；无 Android 依赖可单测。
 */
object LocalBookRules {
    const val MAX_TXT_BYTES = 64 * 1024 * 1024
    const val MAX_EPUB_BYTES = 128 * 1024 * 1024
    private const val MAX_ZIP_ENTRIES = 4000
    private const val MAX_ENTRY_BYTES = 32 * 1024 * 1024
    private const val MAX_TOTAL_UNZIPPED = 256L * 1024 * 1024
    /** 单章字符上限：无标题的整本 TXT 按此切分，避免一章撑爆分页。 */
    const val MAX_CHAPTER_CHARS = 120_000

    data class ChapterRef(val title: String, val start: Int, val end: Int, val entry: String = "")

    // ---------- TXT ----------
    /** BOM → UTF-16/UTF-8；严格 UTF-8 成功用 UTF-8，否则 GBK 回退（中文 TXT 常见）。 */
    fun decodeText(bytes: ByteArray): String {
        require(bytes.size <= MAX_TXT_BYTES) { "TXT 超过 64 MiB 上限" }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte())
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte())
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        val offset = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
        val strict = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            strict.decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset)).toString()
        } catch (_: Exception) {
            String(bytes, offset, bytes.size - offset, Charset.forName("GBK"))
        }
    }

    /** 分章：标题规则索引 + 超长章按段落边界切分。偏移为字符偏移。 */
    fun txtChapters(text: String): List<ChapterRef> {
        if (text.isBlank()) return emptyList()
        val indexed = TxtChapterRules.index(text)
        val out = ArrayList<ChapterRef>()
        for (chapter in indexed) {
            var start = chapter.startOffset
            var part = 1
            while (chapter.endOffset - start > MAX_CHAPTER_CHARS) {
                var cut = start + MAX_CHAPTER_CHARS
                val paragraph = text.lastIndexOf("\n\n", cut)
                if (paragraph > start + MAX_CHAPTER_CHARS / 2) cut = paragraph
                out += ChapterRef(
                    if (part == 1) chapter.title else "${chapter.title}（$part）", start, cut)
                start = cut; part++
            }
            out += ChapterRef(
                if (part == 1) chapter.title else "${chapter.title}（$part）",
                start, chapter.endOffset)
        }
        return out
    }

    /** 章节正文：去掉首行标题（阅读器自己显示章名），保留段落。 */
    fun txtChapterText(text: String, chapter: ChapterRef): String {
        val raw = text.substring(chapter.start.coerceIn(0, text.length),
            chapter.end.coerceIn(0, text.length))
        val firstBreak = raw.indexOf('\n')
        // 只删与章名完全一致的首行（合成名“正文/前言”不删，避免误删正文首行）。
        val body = if (firstBreak in 1..80 && chapter.title !in setOf("正文", "前言") &&
            raw.substring(0, firstBreak).trim() == chapter.title.substringBefore("（").trim())
            raw.substring(firstBreak + 1) else raw
        return body.trim()
    }

    // ---------- EPUB ----------
    data class EpubBook(
        val title: String,
        val author: String,
        val chapters: List<ChapterRef>,
        val coverEntry: String,
        val encrypted: Boolean,
    )

    /** 读取 zip 全部条目（带上限与路径穿越防护），key 为规范化路径。 */
    fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        require(bytes.size <= MAX_EPUB_BYTES) { "EPUB 超过 128 MiB 上限" }
        val out = LinkedHashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (out.size >= MAX_ZIP_ENTRIES) throw IllegalArgumentException("EPUB 条目过多")
                val name = normalizePath(entry.name)
                if (entry.isDirectory || name.isEmpty()) continue
                val data = zip.readBytesLimited(MAX_ENTRY_BYTES)
                total += data.size
                if (total > MAX_TOTAL_UNZIPPED) throw IllegalArgumentException("EPUB 解压后过大")
                out[name] = data
            }
        }
        if (out.isEmpty()) throw IllegalArgumentException("不是有效的 EPUB（zip 为空）")
        return out
    }

    fun parseEpub(entries: Map<String, ByteArray>): EpubBook {
        val container = entries["META-INF/container.xml"]?.toString(Charsets.UTF_8)
            ?: throw IllegalArgumentException("EPUB 缺少 META-INF/container.xml")
        val opfPath = Regex("""<rootfile\b[^>]*>""", RegexOption.IGNORE_CASE).find(container)
            ?.let { attr(it.value, "full-path") }
            ?.let { normalizePath(it) }?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("EPUB container 未声明 OPF")
        val opf = entries[opfPath]?.toString(Charsets.UTF_8)
            ?: throw IllegalArgumentException("EPUB 缺少 OPF 文件")
        val opfDir = opfPath.substringBeforeLast('/', "")
        fun resolve(href: String): String {
            // URLDecoder 会把路径里的字面量 + 解成空格，先保护再解百分号编码。
            val decoded = runCatching {
                java.net.URLDecoder.decode(
                    href.substringBefore('#').replace("+", "%2B"), "UTF-8")
            }.getOrDefault(href.substringBefore('#'))
            return normalizePath(if (opfDir.isEmpty()) decoded else "$opfDir/$decoded")
        }
        val manifest = LinkedHashMap<String, Pair<String, String>>() // id -> href, properties
        Regex("""<item\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(opf).forEach { m ->
            val tag = m.value
            val id = attr(tag, "id") ?: return@forEach
            val href = attr(tag, "href") ?: return@forEach
            manifest[id] = resolve(href) to (attr(tag, "properties") ?: "")
        }
        // linear="no" 是封面/版权等非线性页，不进正文章节序。
        val spineIds = Regex("""<itemref\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(opf)
            .filter { !attr(it.value, "linear").equals("no", ignoreCase = true) }
            .mapNotNull { attr(it.value, "idref") }.toList()
        if (spineIds.isEmpty()) throw IllegalArgumentException("EPUB spine 为空")
        val title = tagText(opf, "title").ifBlank { "未命名 EPUB" }
        val author = tagText(opf, "creator")
        var cover = manifest.values.firstOrNull { "cover-image" in it.second.split(Regex("\\s+")) }?.first.orEmpty()
        if (cover.isEmpty()) {
            val coverId = Regex("""<meta\b[^>]*name\s*=\s*"cover"[^>]*>""", RegexOption.IGNORE_CASE)
                .find(opf)?.let { attr(it.value, "content") }
            if (coverId != null) cover = manifest[coverId]?.first.orEmpty()
        }
        val encrypted = entries.containsKey("META-INF/encryption.xml")
        val chapters = spineIds.mapNotNull { id ->
            val href = manifest[id]?.first ?: return@mapNotNull null
            val data = entries[href] ?: return@mapNotNull null
            ChapterRef(xhtmlHeading(data.toString(Charsets.UTF_8)), 0, 0, href)
        }.mapIndexed { index, chapter ->
            if (chapter.title.isBlank()) chapter.copy(title = "第 ${index + 1} 章") else chapter
        }
        if (chapters.isEmpty()) throw IllegalArgumentException("EPUB 没有可读章节")
        return EpubBook(title.take(300), author.take(200), chapters, cover, encrypted)
    }

    fun xhtmlHeading(xhtml: String): String {
        // h1/h2 是章标题，<title> 常只是书名/短标题，仅作兜底。
        val head = (Regex("""<(?:h1|h2)\b[^>]*>(.*?)</(?:h1|h2)>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(xhtml)
            ?: Regex("""<title\b[^>]*>(.*?)</title>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(xhtml))
            ?.groupValues?.get(1).orEmpty()
        return stripTags(head).replace(Regex("\\s+"), " ").trim().let { if (it.length > 80 && Character.isHighSurrogate(it[79])) it.substring(0, 79) else it.take(80) }
    }

    /** XHTML → 可读纯文本：段落/换行保留，脚本样式剔除，实体解码。 */
    fun xhtmlToText(xhtml: String): String {
        var text = xhtml
            .replace(Regex("""(?is)<(script|style|head)\b[^>]*>.*?</\1>"""), "")
            .replace(Regex("""(?i)<br\s*/?>"""), "\n")
            .replace(Regex("""(?i)</(p|div|h[1-6]|li|tr|blockquote|section|article)>"""), "\n\n")
            .replace(Regex("""(?i)<li\b[^>]*>"""), "· ")
        text = stripTags(text)
        return text.lines().joinToString("\n") { it.trim() }
            .replace(Regex("\n{3,}"), "\n\n").trim()
    }

    private fun stripTags(html: String): String {
        val noTags = html.replace(Regex("<[^>]+>"), "")
        return decodeEntities(noTags)
    }

    fun decodeEntities(text: String): String {
        var out = text
            .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
        out = Regex("""&#(\d+);""").replace(out) { m ->
            m.groupValues[1].toIntOrNull()?.takeIf { it in 1..0x10FFFF }
                ?.let { String(Character.toChars(it)) } ?: m.value
        }
        out = Regex("""&#x([0-9a-fA-F]+);""").replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.takeIf { it in 1..0x10FFFF }
                ?.let { String(Character.toChars(it)) } ?: m.value
        }
        return out.replace("&amp;", "&")
    }

    /** 规范化 zip 内路径：去 ./ 与 ../ 穿越，统一斜杠。 */
    fun normalizePath(path: String): String {
        val parts = ArrayDeque<String>()
        for (part in path.replace('\\', '/').split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(part)
            }
        }
        return parts.joinToString("/")
    }

    private fun attr(tag: String, name: String): String? =
        // 负向后顾防 data-id 被当 id、xml:id 串扰。
        Regex("""(?<![\w:-])$name\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)
            ?: Regex("""(?<![\w:-])$name\s*=\s*'([^']*)'""", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1)

    private fun tagText(xml: String, localName: String): String {
        val match = Regex("""<(?:\w+:)?$localName\b[^>]*>(.*?)</(?:\w+:)?$localName>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(xml)
            ?: return ""
        return stripTags(match.groupValues[1]).trim()
    }

    private fun java.io.InputStream.readBytesLimited(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            require(out.size().toLong() + count <= limit) { "EPUB 单个文件过大" }
            out.write(buffer, 0, count)
        }
        return out.toByteArray()
    }
}
