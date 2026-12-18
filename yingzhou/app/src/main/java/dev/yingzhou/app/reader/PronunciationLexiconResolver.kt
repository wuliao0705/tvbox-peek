package dev.yingzhou.app.reader

/**
 * TTS 发音词典（蒸馏自 JonJonesBR/LylyReader 的发音词典/角色音色思路，只学概念，GPL 不抄代码）。
 * 用户词条优先于内置、词组优先于单词、未命中保留原文；角色音色缺失确定性回退默认音色。
 * 只做文本规划不绑定语音引擎。
 */
object PronunciationLexiconResolver {
    data class Entry(val term: String, val reading: String, val userDefined: Boolean = false)

    /** 长词优先替换；同词用户词条覆盖内置；reading 为空表示静默该词。 */
    fun apply(text: String, entries: List<Entry>): String {
        if (text.isEmpty() || entries.isEmpty()) return text
        val merged = LinkedHashMap<String, Entry>()
        entries.filter { !it.userDefined }.forEach { if (it.term.isNotEmpty()) merged[it.term] = it }
        entries.filter { it.userDefined }.forEach { if (it.term.isNotEmpty()) merged[it.term] = it }
        val sorted = merged.values.sortedByDescending { it.term.length }
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val hit = sorted.firstOrNull { text.startsWith(it.term, i) }
            if (hit != null) { out.append(hit.reading); i += hit.term.length }
            else { out.append(text[i]); i++ }
        }
        return out.toString()
    }

    /** 按句切分并保留原文偏移，供朗读进度/高亮对齐；超长句按逗号再切。 */
    data class Segment(val text: String, val start: Int, val end: Int)
    fun segments(text: String, maxLen: Int = 120): List<Segment> {
        if (text.isBlank()) return emptyList()
        val result = mutableListOf<Segment>()
        var start = 0
        fun emit(end: Int) {
            val t = text.substring(start, end)
            if (t.isNotBlank()) result += Segment(t.trim(),
                start + (t.length - t.trimStart().length),
                end - (t.length - t.trimEnd().length))
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val sentenceEnd = c in "。！？!?；;\n"
            val tooLong = i - start >= maxLen && c in "，,、"
            if (sentenceEnd || tooLong) { emit(i + 1); start = i + 1 }
            i++
        }
        if (start < text.length) emit(text.length)
        return result
    }

    /** 角色→音色映射；未知角色回退书籍默认音色，再回退全局默认。 */
    fun voiceFor(speaker: String, cast: Map<String, String>, bookDefault: String,
                 globalDefault: String): String =
        cast[speaker]?.takeIf { it.isNotBlank() }
            ?: bookDefault.takeIf { it.isNotBlank() }
            ?: globalDefault
}
