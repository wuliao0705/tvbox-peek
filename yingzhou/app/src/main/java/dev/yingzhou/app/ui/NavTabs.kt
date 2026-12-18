package dev.yingzhou.app.ui

// 作者：无聊

/**
 * 底部导航显隐规则（纯逻辑，可单测）。
 * 首页与设置永远保留，避免用户把自己锁在外面；导入源/直播/阅读/音乐均可隐藏或启用。
 * 音乐专区隐藏后仍可从设置页「音乐专区」打开（打开时自动恢复底栏显示）。
 */
object NavTabs {
    val ALL = listOf("home", "drama", "live", "reading", "music", "settings")
    val HIDEABLE = listOf("drama", "live", "reading", "music")
    val LABELS = mapOf(
        "home" to "首页", "drama" to "导入源", "live" to "直播",
        "reading" to "阅读", "music" to "音乐", "settings" to "设置",
    )

    /** 区块一句话说明：设置「区块显示与启用」与外观页共用，避免两处文案漂移。 */
    val DESCRIPTIONS = mapOf(
        "drama" to "导入源专区，一键导入 py 按内容自适应",
        "live" to "直播专区，频道/分组/节目单/收藏",
        "reading" to "阅读专区，书架/发现/书源",
        "music" to "音乐专区，榜单/歌单/歌词",
    )
    val ICONS = mapOf(
        "drama" to "film", "live" to "live",
        "reading" to "book", "music" to "headphones",
    )

    /** 归一化隐藏集合：只保留可隐藏项，去重。 */
    fun normalizeHidden(hidden: Collection<String>): Set<String> =
        hidden.filter { it in HIDEABLE }.toSet()

    fun parseHidden(raw: String): Set<String> =
        normalizeHidden(raw.split(',').map { it.trim() })

    fun encodeHidden(hidden: Collection<String>): String =
        HIDEABLE.filter { it in normalizeHidden(hidden) }.joinToString(",")

    /**
     * 旧偏好迁移：发现区块已删除（13 条），存量 hidden_nav 里的 recommend
     * 经 parseHidden 归一化自动剔除；versioned 参数保留兼容旧调用方。
     * 榜单数据仍供搜索页货架，榜单墙为搜索内页，无底栏入口。
     */
    fun migratedHidden(versioned: Boolean, raw: String?): Set<String> =
        parseHidden(raw.orEmpty())

    /** 当前可见的根导航 key 列表（保序）。 */
    fun visible(hidden: Collection<String>): List<String> {
        val gone = normalizeHidden(hidden)
        return ALL.filter { it !in gone }
    }

    /** 选中项被隐藏时回退首页。 */
    fun resolveSelected(selected: String, hidden: Collection<String>): String =
        if (selected in visible(hidden)) selected else "home"
}
