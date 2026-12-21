package dev.yingzhou.app.reader

/**
 * 本地书籍上下文切片纯逻辑：为摘录检索/端侧问答准备带引用定位的切片。
 * 思路参考 MohammadAliUstad/Quill（端侧 RAG 问书）与 read-aware 的阅读 Agent，
 * 只借鉴口径，不复制代码；不做 EPUB 解析、不跑模型。
 */
object BookContextChunker {

    data class Block(val bookId: String, val chapterId: String, val blockId: String, val ordinal: Int, val text: String)

    data class Chunk(
        val id: String, val bookId: String, val chapterId: String, val blockId: String,
        val ordinal: Int, val text: String, val sourceStart: Int, val sourceEnd: Int,
        val normalizedText: String,
    )

    data class Config(val maxChars: Int = 800, val overlapChars: Int = 120) {
        fun sanitized(): Config {
            val max = maxChars.coerceIn(100, 8000)
            val overlap = overlapChars.coerceIn(0, max / 2)
            return Config(max, overlap)
        }
    }

    private val sentenceEnd = setOf('。', '！', '？', '；', '.', '!', '?', ';', '\n')

    /**
     * 规则：切片不跨章节/内容块；优先在句末切，单句超限才硬切且不切断代理对；
     * 重叠只在同一块内；空块跳过；id 由书/章/块/范围稳定生成（重复导入幂等）；
     * 原文不改写，检索用 normalizedText 单独生成。
     */
    fun chunk(blocks: List<Block>, config: Config = Config()): List<Chunk> {
        val cfg = config.sanitized()
        val out = mutableListOf<Chunk>()
        for (block in blocks.sortedBy { it.ordinal }) {
            val text = block.text
            if (text.isBlank()) continue
            var start = 0
            while (start < text.length) {
                while (start < text.length && text[start].isWhitespace()) start++
                if (start >= text.length) break
                var end = minOf(start + cfg.maxChars, text.length)
                if (end < text.length) {
                    // 在后半窗口内找最后一个句末，找不到就硬切
                    val windowStart = start + cfg.maxChars / 2
                    var cut = -1
                    for (i in end - 1 downTo windowStart) {
                        if (text[i] in sentenceEnd) { cut = i + 1; break }
                    }
                    if (cut > start) end = cut
                    // 不切断代理对
                    if (end in 1 until text.length &&
                        Character.isHighSurrogate(text[end - 1]) && Character.isLowSurrogate(text[end])
                    ) end--
                }
                val slice = text.substring(start, end).trim()
                if (slice.isNotEmpty()) {
                    out += Chunk(
                        id = "${block.bookId}/${block.chapterId}/${block.blockId}/$start-$end",
                        bookId = block.bookId, chapterId = block.chapterId, blockId = block.blockId,
                        ordinal = out.size, text = slice, sourceStart = start, sourceEnd = end,
                        normalizedText = normalize(slice),
                    )
                }
                if (end >= text.length) break
                start = (end - cfg.overlapChars).coerceAtLeast(start + 1)
            }
        }
        return out
    }

    fun normalize(s: String): String =
        s.lowercase().replace(Regex("\\s+"), " ").trim()
}
