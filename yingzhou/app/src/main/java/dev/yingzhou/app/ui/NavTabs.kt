package dev.yingzhou.app.ui

// 作者：无聊

/**
 * 底部导航显隐规则（纯逻辑，可单测）。
 * 首页与设置永远保留，避免用户把自己锁在外面；推荐/短剧/阅读/音乐可隐藏。
 * 音乐专区隐藏后仍可从设置页「音乐专区」打开（打开时自动恢复底栏显示）。
 */
object NavTabs {
    val ALL = listOf("home", "recommend", "drama", "reading", "music", "html", "settings")
    val HIDEABLE = listOf("recommend", "drama", "reading", "music", "html")
    val LABELS = mapOf(
        "home" to "首页", "recommend" to "推荐", "drama" to "短剧",
        "reading" to "阅读", "music" to "音乐", "html" to "HTML", "settings" to "设置",
    )

    /** 归一化隐藏集合：只保留可隐藏项，去重。 */
    fun normalizeHidden(hidden: Collection<String>): Set<String> =
        hidden.filter { it in HIDEABLE }.toSet()

    fun parseHidden(raw: String): Set<String> =
        normalizeHidden(raw.split(',').map { it.trim() })

    fun encodeHidden(hidden: Collection<String>): String =
        HIDEABLE.filter { it in normalizeHidden(hidden) }.joinToString(",")

    /** 当前可见的根导航 key 列表（保序）。 */
    fun visible(hidden: Collection<String>): List<String> {
        val gone = normalizeHidden(hidden)
        return ALL.filter { it !in gone }
    }

    /** 选中项被隐藏时回退首页。 */
    fun resolveSelected(selected: String, hidden: Collection<String>): String =
        if (selected in visible(hidden)) selected else "home"
}
