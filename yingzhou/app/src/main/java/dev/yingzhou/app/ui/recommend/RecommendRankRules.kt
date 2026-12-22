package dev.yingzhou.app.ui.recommend

/**
 * 榜单名次纯逻辑（大升级骨架）：每架前三名大数字横卡、其余海报横滑。
 * 不足 4 条不拆领奖台（拆了横滑只剩空架，名次语言反而断裂）。
 */
internal object RecommendRankRules {
    const val PODIUM_SIZE = 3

    fun <T> podiumSplit(items: List<T>): Pair<List<T>, List<T>> =
        if (items.size > PODIUM_SIZE) items.take(PODIUM_SIZE) to items.drop(PODIUM_SIZE)
        else emptyList<T>() to items

    /** 名次大字：1–3 两位补零与货架编号同语言，其余原样。 */
    fun rankLabel(rank: Int): String = rank.toString().padStart(2, '0')
}
