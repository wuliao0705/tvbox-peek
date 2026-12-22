package dev.yingzhou.app.ui.detail

// 作者：无聊
/**
 * 优化03 沉浸版纯规则（可单测）：TMDB 集卡 → 站源线路集索引的映射判定
 * 与区间 chips 分段。
 *
 * 点卡播错集比不能播更伤（特别篇/合集/缺集/倒序源都会错位），
 * 所以映射只在可信时成立，不可信返回 null，UI 只弹集详情不盲播：
 * 1. 站源集名带明确集号且唯一命中（如「第2集」「E02」「2」）→ 用该索引；
 *    集名集号多处重复（合集/重复线路）视为不可信，不猜。
 * 2. 集名无集号时，仅当站源集数与 TMDB 本季集数完全相等、且季号对得上
 *    （单季 / 站源标题季号与本季一致 / 本季为第1季且站源未标季）才按序映射。
 * 3. 其余一律 null。
 */
object DetailStyleRules {

    private val episodeNumberPatterns = listOf(
        Regex("""第\s*0*(\d{1,4})\s*[集期话回]"""),
        Regex("""(?i)\bS\d{1,2}\s*E\s*0*(\d{1,4})\b"""),
        Regex("""(?i)\bEP?\s*0*(\d{1,4})\b"""),
        Regex("""^\s*0*(\d{1,4})\s*$"""),
    )

    /** 站源集名里解析出的集号；解析不出或为 0 返回 null。 */
    fun siteEpisodeNumber(name: String): Int? {
        val text = name.trim()
        if (text.isEmpty()) return null
        for (pattern in episodeNumberPatterns) {
            val value = pattern.find(text)?.groupValues?.getOrNull(1)
                ?.toIntOrNull() ?: continue
            if (value > 0) return value
        }
        return null
    }

    /**
     * TMDB 第 [tmdbEpisodeNumber] 集在当前站源线路的索引；不可信返回 null。
     *
     * @param tmdbSeasonEpisodeCount TMDB 本季集数（未知传 0）
     * @param seasonNumber 本季季号
     * @param seasonCount TMDB 总季数（未知传 0）
     * @param siteSeason 站源标题解析出的季号（未标季传 null）
     * @param siteEpisodeNames 当前线路全部集名（顺序即播放索引）
     */
    fun mapTmdbEpisode(
        tmdbEpisodeNumber: Int,
        tmdbSeasonEpisodeCount: Int,
        seasonNumber: Int,
        seasonCount: Int,
        siteSeason: Int?,
        siteEpisodeNames: List<String>,
    ): Int? {
        if (tmdbEpisodeNumber <= 0 || siteEpisodeNames.isEmpty()) return null
        val named = siteEpisodeNames.map { siteEpisodeNumber(it) }
        val hits = named.indices.filter { named[it] == tmdbEpisodeNumber }
        if (hits.size == 1) {
            // 集名明确标了集号且唯一：还需季号不冲突（站源标了季且与本季不同则不认）。
            if (siteSeason == null || siteSeason == seasonNumber) return hits.single()
            return null
        }
        if (hits.size > 1) return null
        // 集名无集号可核：只剩等集数按序映射一条路，季号必须对得上。
        if (tmdbSeasonEpisodeCount <= 0 ||
            siteEpisodeNames.size != tmdbSeasonEpisodeCount ||
            tmdbEpisodeNumber > siteEpisodeNames.size
        ) {
            return null
        }
        val seasonTrust = when {
            siteSeason != null -> siteSeason == seasonNumber
            seasonCount == 1 -> true
            seasonNumber == 1 -> true
            else -> false
        }
        return if (seasonTrust) tmdbEpisodeNumber - 1 else null
    }

    /** 区间 chips：10 集一段（与集卡行锚点对齐），集数 ≤10 不显示。 */
    fun episodeRanges(total: Int, segmentSize: Int = 10): List<IntRange> {
        if (total <= segmentSize || segmentSize <= 0) return emptyList()
        return (0 until total step segmentSize).map { start ->
            start until minOf(start + segmentSize, total)
        }
    }

    /**
     * 区间 chip 标签：用该区间在当前排序下首尾集的实际集号。
     * 旧版按位置写 range.first+1-range.last+1，倒序时标签与卡片集号
     * 完全反着（首段写 1-10、卡上却是 24-15）。集号缺失/区间越界返回空。
     */
    fun rangeLabel(orderedEpisodeNumbers: List<Int>, range: IntRange): String {
        if (orderedEpisodeNumbers.isEmpty() || range.isEmpty() ||
            range.first !in orderedEpisodeNumbers.indices
        ) {
            return ""
        }
        val first = orderedEpisodeNumbers[range.first]
        val last = orderedEpisodeNumbers[
            range.last.coerceAtMost(orderedEpisodeNumbers.lastIndex)]
        return if (first == last) "$first" else "$first-$last"
    }

    /**
     * 区间 chip 高亮：首个可见集卡所在区间为选中（滚动跟随）。
     * 旧版 selected 恒 false 永无高亮。可见序号落在区间外（尾部
     * 空档）时取其前最近区间；无区间返回 -1。
     */
    fun selectedRangeIndex(ranges: List<IntRange>, firstVisibleIndex: Int): Int {
        if (ranges.isEmpty()) return -1
        val hit = ranges.indexOfFirst { firstVisibleIndex in it }
        if (hit >= 0) return hit
        return ranges.indexOfLast { it.first <= firstVisibleIndex }
            .coerceAtLeast(0)
    }

    /** 集卡续播进度条比例：只认真实 position/duration，非法值返回 null 不画假条。 */
    fun resumeFraction(positionMs: Long, durationMs: Long): Float? {
        if (positionMs <= 0L || durationMs <= 0L || positionMs >= durationMs) return null
        return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }
}
