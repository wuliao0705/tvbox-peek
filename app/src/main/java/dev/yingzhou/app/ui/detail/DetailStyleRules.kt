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

    /** 紧凑规格（2026-12-25）：评分大字 34→26、人物名 30→24（displaySmall 档）、
     *  集详情占位集号 26→20；大字只留一处层级，不与标题抢。 */
    const val RATING_SCORE_SP = 26
    const val PERSON_NAME_SP = 24
    const val EPISODE_DIALOG_CODE_SP = 20

    /**
     * 详情骨架唯一化（2026-12-23 大升级）：沉浸骨架是唯一默认骨架，
     * 不再按存量偏好分夜航/沉浸两套呈现。
     *
     * 存量处理口径（写清，勿改回双骨架）：
     * - 存量为 IMMERSIVE：原样保留，不写盘。
     * - 存量为 NIGHT_VOYAGE（旧默认或用户曾在详情页/设置页选过夜航）：
     *   一次性迁移为 IMMERSIVE 并写回同一偏好键，之后设置页读到的
     *   也是沉浸版，不再出现「设置写夜航、详情显沉浸」的账实不符。
     * - 存量缺失/未知值（新装、旧版 JSON 无此字段）：同样落 IMMERSIVE
     *   并写回，避免下次仍走旧默认 NIGHT_VOYAGE。
     * - TMDB 未匹配/短剧等跳过类目不换骨架：同沉浸骨架，外部数据
     *   缺位留空（评分/演职不硬凑），只影响数据区显隐，不影响骨架。
     * 设置页的详情形式选择器不在本模块范围；其若再写入夜航，
     * 下次进详情仍按本规则迁回沉浸（选择器应由设置侧下线）。
     */
    data class SkeletonResolution(
        val styleName: String,
        val needsMigration: Boolean,
    )

    const val SKELETON_STYLE_NAME = "IMMERSIVE"

    fun resolveSkeleton(storedStyleName: String?): SkeletonResolution =
        SkeletonResolution(
            styleName = SKELETON_STYLE_NAME,
            needsMigration = storedStyleName != SKELETON_STYLE_NAME,
        )

    /**
     * 站源集卡横滑的初始定位：高亮集（正在播放/续播）在合法范围内
     * 就定位到它（前面留一卡上下文，首集不负），否则回首卡。
     * 高亮为 null 表示正在播的集不在本线路，不乱定位。
     */
    fun episodeCardScrollTarget(highlightEpisode: Int?, total: Int): Int {
        if (total <= 0 || highlightEpisode == null) return 0
        if (highlightEpisode !in 0 until total) return 0
        return (highlightEpisode - 1).coerceAtLeast(0)
    }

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
