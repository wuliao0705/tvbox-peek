package dev.yingzhou.app.ui

// 作者：无聊

/**
 * 底部导航规则（纯逻辑，可单测）：2026-12-25 哥哥定删插件模式、
 * 用回正常结构——底栏固定六键 主页/阅读/直播/音乐/导入源/设置，
 * 不装插件、不停用摘键、不隐藏；存量 hidden_nav 一律忽略。
 */
object NavTabs {
    val ALL = listOf("home", "reading", "live", "music", "drama", "settings")
    val HIDEABLE = emptyList<String>()
    val LABELS = mapOf(
        "home" to "主页", "drama" to "导入源", "live" to "直播",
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

    /** 固定六键无可隐藏项：存量隐藏偏好归一化为空，不再摘键。 */
    fun normalizeHidden(hidden: Collection<String>): Set<String> = emptySet()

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

    /** 点根底栏一键的去向：主页/设置是根页，阅读走 Archive 本体，
     *  直播/音乐/导入源进各自新界面（专区自有底栏，含返回主页）。 */
    enum class Destination { ROOT_PAGE, ARCHIVE_READING, ZONE_PAGE }

    fun destination(key: String): Destination = when (key) {
        "reading" -> Destination.ARCHIVE_READING
        "live", "music", "drama" -> Destination.ZONE_PAGE
        else -> Destination.ROOT_PAGE
    }

    /** 根六键底栏只在主页/设置渲染；进专区后由专区底栏接替，
     *  阅读是 Archive 自己的四键底栏——任何时刻不叠双底栏。 */
    fun rootBarVisible(key: String): Boolean =
        destination(key) == Destination.ROOT_PAGE

    /** 根底栏选中索引：未知 key 回主页位，选中态永远落在六键内。 */
    fun selectedIndex(key: String): Int =
        ALL.indexOf(key).coerceAtLeast(0)

    /** 当前可见的根导航 key 列表：恒固定六键，忽略存量隐藏。 */
    fun visible(hidden: Collection<String>): List<String> = ALL

    /** 选中项被隐藏时回退首页。 */
    fun resolveSelected(selected: String, hidden: Collection<String>): String =
        if (selected in visible(hidden)) selected else "home"
}
