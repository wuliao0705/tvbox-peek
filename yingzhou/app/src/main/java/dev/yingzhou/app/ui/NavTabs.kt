package dev.yingzhou.app.ui

// 作者：无聊

/**
 * 底部导航显隐规则（纯逻辑，可单测）。
 * 首页与设置永远保留，避免用户把自己锁在外面；发现/导入源/直播/阅读/音乐/HTML 均可隐藏或启用。
 * 音乐专区隐藏后仍可从设置页「音乐专区」打开（打开时自动恢复底栏显示）。
 */
object NavTabs {
    val ALL = listOf("home", "recommend", "drama", "live", "reading", "music", "html", "settings")
    val HIDEABLE = listOf("recommend", "drama", "live", "reading", "music", "html")
    val LABELS = mapOf(
        "home" to "首页", "recommend" to "发现", "drama" to "导入源", "live" to "直播",
        "reading" to "阅读", "music" to "音乐", "html" to "HTML", "settings" to "设置",
    )

    /** 区块一句话说明：设置「区块显示与启用」与外观页共用，避免两处文案漂移。 */
    val DESCRIPTIONS = mapOf(
        "recommend" to "发现榜单墙，也可从搜索页进入",
        "drama" to "导入源专区，一键导入 py 按内容自适应",
        "live" to "直播专区，频道/分组/节目单/收藏",
        "reading" to "阅读专区，书架/发现/书源",
        "music" to "音乐专区，榜单/歌单/歌词",
        "html" to "HTML 专区，自定义页面与网盘",
    )
    val ICONS = mapOf(
        "recommend" to "library", "drama" to "film", "live" to "live",
        "reading" to "book", "music" to "headphones", "html" to "globe",
    )

    /** 归一化隐藏集合：只保留可隐藏项，去重。 */
    fun normalizeHidden(hidden: Collection<String>): Set<String> =
        hidden.filter { it in HIDEABLE }.toSet()

    fun parseHidden(raw: String): Set<String> =
        normalizeHidden(raw.split(',').map { it.trim() })

    fun encodeHidden(hidden: Collection<String>): String =
        HIDEABLE.filter { it in normalizeHidden(hidden) }.joinToString(",")

    /**
     * 发现页默认隐藏迁移（C+D）：榜单墙保留，但入口并入搜索发现区，底栏不占格。
     * 无标记的存量一次性把 recommend 加入隐藏；带标记后手动启用/隐藏都尊重。
     * 搜索页「发现 · 榜单墙」直达，设置「区块显示」也可重新启用底栏入口。
     */
    fun migratedHidden(versioned: Boolean, raw: String?): Set<String> {
        val hidden = parseHidden(raw.orEmpty())
        return if (versioned) hidden else hidden + "recommend"
    }

    /** 当前可见的根导航 key 列表（保序）。 */
    fun visible(hidden: Collection<String>): List<String> {
        val gone = normalizeHidden(hidden)
        return ALL.filter { it !in gone }
    }

    /** 选中项被隐藏时回退首页。 */
    fun resolveSelected(selected: String, hidden: Collection<String>): String =
        if (selected in visible(hidden)) selected else "home"
}
