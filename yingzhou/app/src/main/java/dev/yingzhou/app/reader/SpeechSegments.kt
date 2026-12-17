package dev.yingzhou.app.reader

/** UTF-16 offsets match Compose's original text; never cut a surrogate pair. */
internal object SpeechSegments {
    data class Chunk(val start: Int, val end: Int, val text: String)
    fun next(text: String, offset: Int, limit: Int = 1400): Chunk? {
        var start = offset.coerceIn(0, text.length)
        if (start > 0 && start < text.length && Character.isLowSurrogate(text[start]) && Character.isHighSurrogate(text[start - 1])) start--
        while (start < text.length && text[start].isWhitespace()) start++
        if (start == text.length) return null
        var end = minOf(start + limit.coerceIn(2, 3000), text.length)
        if (end < text.length) {
            val boundary = (end - 1 downTo start + (end - start) / 3).firstOrNull { text[it] in "。！？!?；;\n" }
            if (boundary != null) {
                end = boundary + 1
                // 吸收紧随的闭引号/闭括号，避免“走。”的引号落到下一段开头。
                while (end < text.length && end < start + limit.coerceIn(2, 3000) &&
                    text[end] in "”’」』】》）)]") end++
            }
            if (end > start && Character.isLowSurrogate(text[end]) && Character.isHighSurrogate(text[end - 1])) end--
        }
        return Chunk(start, end, text.substring(start, end))
    }
}
