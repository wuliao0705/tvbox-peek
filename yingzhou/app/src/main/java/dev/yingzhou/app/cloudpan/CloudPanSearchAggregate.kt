package dev.yingzhou.app.cloudpan

/**
 * 网盘资源搜索聚合（蒸馏清单 P0：upvun 类网盘搜索聚合思路，只做公开分享链接的
 * 识别/去重/排序，不抓取、不绕付费墙）。
 *
 * 输入是多处来源的文本块（搜索结果页摘录、用户粘贴的合集、源返回的标题+链接），
 * 输出去重后按相关度排序的分享列表：同一分享在多处出现时合并提取码/标题/来源，
 * 避免用户面对一堆重复链接逐个试。
 */
object CloudPanSearchAggregate {

    data class Entry(
        val share: CloudPanShare,
        /** 出现过的来源标签（去重保序），如搜索站名。 */
        val sources: List<String> = emptyList(),
        /** 展示标题：优先标题线索，其次来源给的标题。 */
        val title: String = "",
    )

    /**
     * 从多块文本中抽取全部网盘分享并去重合并。
     * @param blocks (来源标签, 文本)；文本可含多行、多个链接。
     */
    fun aggregate(blocks: List<Pair<String, String>>): List<Entry> {
        val byKey = LinkedHashMap<String, Entry>()
        for ((source, text) in blocks) {
            for (share in extractAll(text)) {
                val key = dedupeKey(share)
                val existing = byKey[key]
                byKey[key] = if (existing == null) {
                    Entry(
                        share = share,
                        sources = listOf(source).filter { it.isNotBlank() },
                        title = share.titleHint,
                    )
                } else {
                    existing.copy(
                        share = existing.share.copy(
                            extractCode = existing.share.extractCode.ifBlank { share.extractCode },
                            titleHint = existing.share.titleHint.ifBlank { share.titleHint },
                        ),
                        sources = (existing.sources + source).filter { it.isNotBlank() }.distinct(),
                        title = existing.title.ifBlank { share.titleHint },
                    )
                }
            }
        }
        return byKey.values.toList()
    }

    /** 一块文本里可能有多个链接：逐行/逐段尝试解析，解析不到的段跳过。 */
    fun extractAll(text: String): List<CloudPanShare> {
        if (text.isBlank()) return emptyList()
        val segments = text.split('\n', '\r', '；', ';').map { it.trim() }.filter { it.isNotEmpty() }
        val out = LinkedHashMap<String, CloudPanShare>()
        // 先整块解析一次（标题与提取码常与链接同段），再逐段补漏。
        CloudPanLinkParser.parse(text)?.let { out[dedupeKey(it)] = it }
        for (segment in segments) {
            CloudPanLinkParser.parse(segment)?.let { share ->
                val key = dedupeKey(share)
                val old = out[key]
                out[key] = if (old == null) share else old.copy(
                    extractCode = old.extractCode.ifBlank { share.extractCode },
                    titleHint = old.titleHint.ifBlank { share.titleHint },
                )
            }
        }
        return out.values.toList()
    }

    /**
     * 按查询词相关度排序：标题命中越多越靠前；同分时有提取码的靠前
     * （少一步手动输入）、多来源印证的靠前、用户偏好的网盘靠前。
     */
    fun rank(
        entries: List<Entry>,
        query: String,
        preferredProviders: List<CloudPanProvider> = emptyList(),
    ): List<Entry> {
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        fun score(entry: Entry): Int {
            val title = (entry.title + " " + entry.share.titleHint).lowercase()
            var value = tokens.count { it in title } * 10
            if (tokens.isNotEmpty() && tokens.all { it in title }) value += 5
            if (entry.share.extractCode.isNotBlank()) value += 2
            value += (entry.sources.size - 1).coerceIn(0, 3)
            val prefIndex = preferredProviders.indexOf(entry.share.provider)
            if (prefIndex >= 0) value += (preferredProviders.size - prefIndex).coerceAtMost(3)
            return value
        }
        return entries.sortedByDescending { score(it) }
    }

    fun groupByProvider(entries: List<Entry>): Map<CloudPanProvider, List<Entry>> =
        entries.groupBy { it.share.provider }

    /** 去重键：有分享 ID 用 provider+ID，否则用去掉提取码参数的规范化链接。 */
    fun dedupeKey(share: CloudPanShare): String =
        if (share.shareId.isNotBlank()) "${share.provider.name}:${share.shareId}"
        else share.url.substringBefore('?').trimEnd('/').lowercase()
}
