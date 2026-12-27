package dev.yingzhou.app.ui.library

/**
 * 片库纯逻辑（大升级骨架）：历史首屏继续观看大卡、收藏分类轨真筛选。
 * 全部只用本机真实字段（进度/类型名），缺失不编造。
 */
internal object LibraryShelfRules {
    /** 功能页（历史/收藏/书阁/追剧）统一默认三卡一行；列表/双列可切但不是默认。 */
    const val DEFAULT_COLUMNS = 3
    /** 网格卡固定信息区（dp）：标题两行、说明两行、进度区恒占位，卡片等高。 */
    const val CARD_TITLE_HEIGHT_DP = 40
    const val CARD_CAPTION_HEIGHT_DP = 32
    const val CARD_PROGRESS_ZONE_DP = 24
    const val CARD_ACTION_ZONE_DP = 44

    /**
     * 继续观看主角下标：优先最近一条可续播（有进度未看完），
     * 没有可续播则最近一条；空列表 -1。主角从下方列表剔除不重复出现。
     */
    fun continueHeroIndex(
        positionsMs: List<Long>,
        durationsMs: List<Long>,
    ): Int {
        if (positionsMs.isEmpty()) return -1
        val resumable = positionsMs.indices.firstOrNull { i ->
            positionsMs[i] > 0 && (durationsMs.getOrElse(i) { 0L } <= 0 ||
                positionsMs[i] < durationsMs[i] * 95 / 100)
        }
        return resumable ?: 0
    }

    /** 收藏分类轨：真实 typeName 计数降序，空类型归「未分类」置末；只有一类时不摆轨。 */
    fun favoriteCategories(typeNames: List<String>): List<Pair<String, Int>> {
        val counts = typeNames.groupingBy { it.trim().ifBlank { "未分类" } }.eachCount()
        if (counts.size < 2) return emptyList()
        return counts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }
                .thenBy { it.key == "未分类" }.thenBy { it.key })
            .map { it.key to it.value }
    }

    /**
     * 生效的收藏分类：选中分类已不在分类轨里（删空/只剩一类不摆轨）
     * 时回落全部（null），不留筛出空白页的死状态。
     */
    fun effectiveFavoriteCategory(
        selected: String?,
        available: List<String>,
    ): String? = selected?.takeIf { it in available }

    fun <T> filterFavorites(
        favorites: List<T>,
        category: String?,
        typeNameOf: (T) -> String,
    ): List<T> = if (category == null) favorites else favorites.filter {
        typeNameOf(it).trim().ifBlank { "未分类" } == category
    }
}
