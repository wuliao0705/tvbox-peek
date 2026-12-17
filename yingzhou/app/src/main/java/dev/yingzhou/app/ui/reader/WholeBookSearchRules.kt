package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.reader.ReaderSearchRules

// 作者：无聊
// 全书逐章正文搜索纯规则（学 Archive 全书搜索思路、独立重写）：
// 已缓存章先扫（秒出结果），未缓存章按距当前章远近有界加载；
// 总章数/总命中/单章命中都有上限，执行层有界并发且可取消。

internal data class WholeBookHit(
    val groupIndex: Int,
    val episodeIndex: Int,
    val chapterTitle: String,
    val offset: Int,
    val snippet: String,
    /** 命中在该章正文中的比例，点结果跳章后按此落点。 */
    val fraction: Float,
)

internal object WholeBookSearchRules {
    /** 单次全书搜索最多扫的章数（超长书只扫当前章附近+已缓存，UI 明示）。 */
    const val MAX_SCAN_CHAPTERS = 1000
    const val MAX_TOTAL_HITS = 200
    const val MAX_HITS_PER_CHAPTER = 5
    /** 执行层并发上限：打源站不叠加，Legado 源内部还会再串行化。 */
    const val CONCURRENCY = 3

    /**
     * 扫描计划：返回要扫的章节序（当前线路内）。
     * 执行顺序 = 已缓存章（目录序）在前、未缓存章按距当前章远近在后，
     * 这样缓存结果秒出、网络加载先补当前章附近；总数超上限时截断，
     * 已缓存章优先保留（不占网络预算）。当前章恒在计划内。
     */
    fun scanPlan(totalChapters: Int, currentIndex: Int, cached: Set<Int>,
                 maxChapters: Int = MAX_SCAN_CHAPTERS): List<Int> {
        if (totalChapters <= 0) return emptyList()
        val current = currentIndex.coerceIn(0, totalChapters - 1)
        val cap = maxChapters.coerceAtLeast(1)
        val cachedInRange = cached.filter { it in 0 until totalChapters }.sorted()
        val rest = (0 until totalChapters).filter { it !in cached }
            .sortedWith(compareBy({ kotlin.math.abs(it - current) }, { it }))
        val ordered = cachedInRange + rest
        if (ordered.size <= cap) return ordered
        val kept = ordered.take(cap).toMutableSet()
        if (current !in kept) {
            // 当前章必须可搜：顶掉计划尾部最远的一章。
            kept.remove(ordered.take(cap).last())
            kept += current
        }
        // 保持「缓存先行、其余按远近」的执行顺序，只过滤掉被截断的。
        return ordered.filter { it in kept }
    }

    /** 单章命中（复用本章搜索的片段/偏移规则），单章封顶。 */
    fun hitsInChapter(groupIndex: Int, episodeIndex: Int, chapterTitle: String,
                      text: String, keyword: String): List<WholeBookHit> =
        ReaderSearchRules.inChapter(text, keyword, MAX_HITS_PER_CHAPTER).map { hit ->
            WholeBookHit(groupIndex, episodeIndex, chapterTitle, hit.offset, hit.snippet,
                ReaderSearchRules.fraction(hit.offset, text.length))
        }

    /** 汇总：按目录序（组/章/偏移）稳定排序、去重、总封顶；渐进到达也保持可读顺序。 */
    fun mergeHits(hits: List<WholeBookHit>, maxTotal: Int = MAX_TOTAL_HITS): List<WholeBookHit> =
        hits.distinctBy { Triple(it.groupIndex, it.episodeIndex, it.offset) }
            .sortedWith(compareBy({ it.groupIndex }, { it.episodeIndex }, { it.offset }))
            .take(maxTotal.coerceAtLeast(1))
}
