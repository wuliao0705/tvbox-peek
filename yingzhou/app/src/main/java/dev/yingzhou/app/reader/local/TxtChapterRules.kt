package dev.yingzhou.app.reader.local

/** Local TXT chapter indexing (KOReader/foliate heading ideas). Pure logic. */
object TxtChapterRules {
    data class Chapter(val title: String, val startOffset: Int, val endOffset: Int)
    private val heading = Regex(
        "^[ \\t　]{0,4}(第[0-9零一二三四五六七八九十百千两]+[章节卷回部篇][^\\n]{0,40}|Chapter\\s+\\d+[^\\n]{0,40}|序章|楔子|尾声|后记|番外[^\\n]{0,30})[ \\t　]*$",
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
        val out = ArrayList<Chapter>()
        if (hits.first().second > 0) out.add(Chapter("前言", 0, hits.first().second))
        for (i in hits.indices) {
            val end = if (i + 1 < hits.size) hits[i + 1].second else text.length
            out.add(Chapter(hits[i].first, hits[i].second, end))
        }
        return out
    }
    fun chapterAt(chapters: List<Chapter>, offset: Int): Int =
        chapters.indexOfLast { offset >= it.startOffset }.coerceAtLeast(0)
}
