package dev.yingzhou.app.reader

/**
 * 阅读选区转生词卡草稿纯逻辑。
 * 思路参考 Chimahon/chimahon（词典查词+Anki 制卡）与 Mangayaku 词汇标注，
 * 只借鉴口径，不复制代码。不做词典查询、不做 Anki 同步，只生成可去重草稿。
 */
object VocabularyCardDraftBuilder {

    const val DEFAULT_CONTEXT_RADIUS = 60

    data class Draft(
        val term: String,
        val contextExcerpt: String,
        val definition: String,
        val needsDefinition: Boolean,
        val dedupeKey: String,
        val source: String,
    )

    /**
     * 规则：空选区返回 null；选区空白规范化；上下文按选区位置截取并避开代理对拆分，
     * 位置越界时退化为仅词条；释义缺失标记待补充、绝不臆造；
     * 去重键优先词条+词义 id，无词义 id 时词条+上下文指纹，避免多义词误合并。
     */
    fun build(
        selection: String,
        context: String = "",
        selectionStart: Int = -1,
        selectionEnd: Int = -1,
        definition: String? = null,
        senseId: String? = null,
        source: String = "",
        contextRadius: Int = DEFAULT_CONTEXT_RADIUS,
    ): Draft? {
        val term = selection.trim().replace(Regex("\\s+"), " ")
        if (term.isEmpty()) return null
        val radius = contextRadius.coerceIn(0, 500)
        var excerpt = term
        if (context.isNotEmpty() && selectionStart in 0..context.length &&
            selectionEnd in selectionStart..context.length
        ) {
            var from = (selectionStart - radius).coerceAtLeast(0)
            var to = (selectionEnd + radius).coerceAtMost(context.length)
            // 避开代理对拆分：边界落在低代理上则外扩一格
            if (from > 0 && from < context.length && context[from].isLowSurrogate()) from--
            if (to > 0 && to < context.length && context[to].isLowSurrogate()) to++
            excerpt = context.substring(from, to).trim().replace(Regex("\\s+"), " ")
            if (excerpt.isEmpty()) excerpt = term
        }
        val def = definition?.trim().orEmpty()
        val key = if (!senseId.isNullOrBlank()) {
            term.lowercase() + "|" + senseId.trim()
        } else {
            term.lowercase() + "|" + excerpt.lowercase().hashCode().toString(16)
        }
        return Draft(term, excerpt, def, def.isEmpty(), key, source.trim())
    }
}
