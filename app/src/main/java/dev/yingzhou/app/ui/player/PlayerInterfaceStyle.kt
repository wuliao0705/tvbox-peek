package dev.yingzhou.app.ui.player

/**
 * 播放界面唯一样式：沉浸下半区——沉浸背景、滑动选集剧照卡、
 * 剧照/演员/推荐/豆瓣评分评论单流滚动（哥哥 2026-12-26 定：
 * 只留这一种，另一种页签式与样式切换功能删除）。
 *
 * 存量偏好里即使存了旧的页签式值，解析也一律强制落沉浸，
 * 不再有任何入口能切回去。
 */
enum class PlayerInterfaceStyle(
    val label: String,
    val title: String,
    val hint: String,
) {
    IMMERSIVE(
        "沉浸", "沉浸",
        "沉浸背景单流滚动：滑动选集、剧照、演员、推荐与豆瓣评分评论一页看完",
    ),
}

object PlayerInterfaceStyleRules {

    val DEFAULT: PlayerInterfaceStyle = PlayerInterfaceStyle.IMMERSIVE

    /**
     * 解析落盘值：唯一沉浸样式，任何存量值（含旧页签式
     * TABBED/二式/2、未知、null）一律强制沉浸，永不崩。
     */
    fun parse(stored: String?): PlayerInterfaceStyle = DEFAULT

    /** 落盘只写枚举名。 */
    fun storedValue(style: PlayerInterfaceStyle): String = style.name

    /** 选集区显隐：单集单线路（电影）整区隐藏，多线路保留切换。 */
    fun episodeSectionVisible(episodeCount: Int, groupCount: Int): Boolean =
        episodeCount > 1 || groupCount > 1

    /** 播放选择（线路/集）；进度在播放器里，不经此手。 */
    data class PlaybackSelection(val group: Int, val episode: Int)

    /**
     * 只做越界钳制（切集瞬间旧索引、线路集数变化），绝不重置
     * 到第一集/第一条线路。无线路时落 (0, 0)，UI 据空数据
     * 自隐藏选集区。
     */
    fun preservedSelection(
        group: Int,
        episode: Int,
        episodeCounts: List<Int>,
    ): PlaybackSelection {
        if (episodeCounts.isEmpty()) return PlaybackSelection(0, 0)
        val safeGroup = group.coerceIn(0, episodeCounts.lastIndex)
        val count = episodeCounts[safeGroup]
        val safeEpisode = if (count <= 0) 0 else episode.coerceIn(0, count - 1)
        return PlaybackSelection(safeGroup, safeEpisode)
    }
}
