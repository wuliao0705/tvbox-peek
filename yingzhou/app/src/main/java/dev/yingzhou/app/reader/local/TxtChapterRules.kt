package dev.yingzhou.app.reader.local

/** Local TXT chapter indexing (KOReader/foliate heading ideas). Pure logic. */
object TxtChapterRules {
    data class Chapter(val title: String, val startOffset: Int, val endOffset: Int)
    private val heading = Regex(
        "^[ \\t　]{0,4}(第[0-9０-９零〇一二三四五六七八九十百千万两廿]+[章节卷回部篇集话][^\\n]{0,40}|卷[0-9０-９零〇一二三四五六七八九十百千]+[^\\n]{0,40}|Chapter\\s+[0-9IVXivx]+[^\\n]{0,40}|序章|楔子|引子|尾声|后记|番外[^\\n]{0,30})[ \\t　]*$",
        RegexOption.IGNORE_CASE
    )
    fun index(text: String): List<Chapter> {
        if (text.isBlank()) return emptyList()
        val hits = ArrayList<Pair<String, Int>>()
        var offset = 0
        for (line in text.split("\n")) {
            val m = heading.find(line.trimEnd('\r'))
            if (m != null) hits.add(m.groupValues[1].trim() to offset)
            offset += line.length + 1
        }
        if (hits.isEmpty()) return listOf(Chapter("正文", 0, text.length))
        // 目录区与正文重复标题会产生只有标题行的空章：后一标题紧跟时丢前一空章（保留靠后真章）。
        val deduped = hits.filterIndexed { i, hit ->
            val next = hits.getOrNull(i + 1)?.second ?: text.length
            next - hit.second > hit.first.length + 2 || i == hits.lastIndex
        }
        if (deduped.size != hits.size) return indexFrom(text, deduped)
        return indexFrom(text, hits)
    }

    private fun indexFrom(text: String, hits: List<Pair<String, Int>>): List<Chapter> {
        val out = ArrayList<Chapter>()
        // 目录区重复标题被去重后，首章前只剩目录标题行，不误报「前言」。
        val preface = if (hits.first().second > 0) text.substring(0, hits.first().second) else ""
        if (preface.isNotBlank() && preface.lines().any { it.isNotBlank() && heading.find(it.trimEnd('\r')) == null })
            out.add(Chapter("前言", 0, hits.first().second))
        for (i in hits.indices) {
            val end = if (i + 1 < hits.size) hits[i + 1].second else text.length
            out.add(Chapter(hits[i].first, hits[i].second, end))
        }
        return out
    }
    fun chapterAt(chapters: List<Chapter>, offset: Int): Int =
        chapters.indexOfLast { offset >= it.startOffset }.coerceAtLeast(0)
}
