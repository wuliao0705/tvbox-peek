package dev.yingzhou.app.reader

import java.net.URI

/** No WebView or script execution. Preserve physical lines and block/BR boundaries. */
object ReaderHtml {
    private val tags = Regex("(?is)<(?:!doctype|html|body|p\\b|div\\b|br\\b|article\\b|span\\b|h[1-6]\\b|script\\b|style\\b)")
    fun text(raw: String): String {
        if (!tags.containsMatchIn(raw)) return raw
        val opening = Regex("(?is)<(div|article|section)[^>]*(?:id|class)=[\"'](?:chapter-content|novel-content|book-content|content|con|nr1?)(?: [^\"']*)?[\"'][^>]*>").find(raw)
        val main = if (opening == null) raw else {
            // Match balanced containers so chapter footer/navigation do not become body text.
            val tag = opening.groupValues[1]
            val nodes = Regex("(?is)</?$tag\\b[^>]*>").findAll(raw, opening.range.last + 1)
            var depth = 1
            var end = raw.length
            for (node in nodes) {
                if (node.value.startsWith("</")) depth-- else if (!node.value.endsWith("/>")) depth++
                if (depth == 0) { end = node.range.first; break }
            }
            raw.substring(opening.range.last + 1, end)
        }
        return entities(main
            .replace(Regex("(?is)<(script|style|noscript)\\b[^>]*>.*?</\\1\\s*>"), "")
            .replace(Regex("(?is)<(?:br|hr)\\b[^>]*>|</(?:p|div|article|section|h[1-6]|li|tr)\\s*>"), "\n")
            .replace(Regex("(?s)<[^>]+>"), ""))
    }
    fun entities(raw: String): String = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos|nbsp);").replace(raw) { m ->
        val s = m.groupValues[1]
        when (s) {
            "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "
            else -> try { String(Character.toChars(if (s.startsWith("#x")) s.drop(2).toInt(16) else s.drop(1).toInt())) }
                catch (_: Exception) { m.value }
        }
    }
    fun images(html: String, base: String): List<String> {
        val imageTags = Regex("(?is)<img\\b[^>]*>").findAll(html)
        val pages = imageTags.mapNotNull { tag ->
            val attrs = Regex("(?is)(data-original|data-src|data-echo|src)\\s*=\\s*[\"']([^\"']+)[\"']")
                .findAll(tag.value).associate { it.groupValues[1].lowercase() to entities(it.groupValues[2]) }
            val value = listOf("data-original", "data-src", "data-echo", "src").firstNotNullOfOrNull { attrs[it]?.takeIf { u -> !u.startsWith("data:") } }
            try { value?.let { URI(base).resolve(it).toString() } } catch (_: Exception) { null }
        }.filter { it.startsWith("https://") || it.startsWith("http://") }.take(ReaderProtocol.MAX_PAGES + 1).toList()
        if (pages.isEmpty()) throw ReaderException("页面未提供可用图片")
        if (pages.size > ReaderProtocol.MAX_PAGES) throw ReaderException("图片过多，请分组阅读")
        return pages
    }
}
