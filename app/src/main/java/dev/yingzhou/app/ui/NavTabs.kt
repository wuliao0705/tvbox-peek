package dev.yingzhou.app.ui

// 作者：无聊

/**
 * 底部导航规则（纯逻辑，可单测）：底栏七键 主页/阅读/直播/音乐/
 * 导入源/海阔/设置（海阔小程序单独区块 2026-12-26 哥哥定）。
 * 底部导航栏各功能要有启用开关——阅读/直播/音乐/导入源/海阔可停用
 * 摘键（设置「主题个性化→底部导航栏→底栏功能启用」），主页与
 * 设置恒在不可停用（停了没入口回来）。停用只摘底栏键，功能与
 * 数据保留，重新启用即恢复。
 */
object NavTabs {
    val ALL = listOf("home", "reading", "live", "music", "drama", "haikuo", "settings")
    val HIDEABLE = listOf("reading", "live", "music", "drama", "haikuo")
    val LABELS = mapOf(
        "home" to "主页", "drama" to "导入源", "live" to "直播",
        "reading" to "阅读", "music" to "音乐", "haikuo" to "海阔",
        "settings" to "设置",
    )

    /** 区块一句话说明：设置「区块显示与启用」与外观页共用，避免两处文案漂移。 */
    val DESCRIPTIONS = mapOf(
        "drama" to "导入源专区，一键导入 py 按内容自适应",
        "live" to "直播专区，频道/分组/节目单/收藏",
        "reading" to "阅读专区，书架/发现/书源",
        "music" to "音乐专区，榜单/歌单/歌词",
        "haikuo" to "海阔专区，小程序导入/运行/管理",
    )
    val ICONS = mapOf(
        "drama" to "film", "live" to "live",
        "reading" to "book", "music" to "headphones", "haikuo" to "grid",
    )

    /** 停用集归一化：只认 HIDEABLE 内的 key，主页/设置/未知一律剔除。 */
    fun normalizeHidden(hidden: Collection<String>): Set<String> =
        HIDEABLE.filter { it in hidden }.toSet()

    fun parseHidden(raw: String): Set<String> =
        normalizeHidden(raw.split(',').map { it.trim() })

    fun encodeHidden(hidden: Collection<String>): String =
        HIDEABLE.filter { it in normalizeHidden(hidden) }.joinToString(",")

    /** 中间键自由排序（2026-12-26 哥哥定）：主页恒首、设置恒尾，
     *  中间五键任意顺序；未知/重复/主页设置剔除，缺失按默认序补齐。 */
    fun normalizeOrder(order: Collection<String>): List<String> {
        val picked = order.map { it.trim() }.filter { it in HIDEABLE }.distinct()
        return picked + HIDEABLE.filter { it !in picked }
    }
    fun parseOrder(raw: String?): List<String> =
        normalizeOrder(raw.orEmpty().split(','))
    fun encodeOrder(order: Collection<String>): String =
        normalizeOrder(order).joinToString(",")
    /** 中间键上移/下移一位（delta=-1/+1），越界原样返回。 */
    fun move(order: Collection<String>, key: String, delta: Int): List<String> {
        val list = normalizeOrder(order).toMutableList()
        val i = list.indexOf(key); val j = i + delta
        if (i < 0 || j !in list.indices) return list
        list[i] = list[j]; list[j] = key; return list
    }

    /**
     * 旧偏好迁移：启用开关上线前（schema 非 nav_enable_v2）的存量
     * hidden_nav 是旧隐藏口径残留，一律不复活、全启用起步；
     * v2 之后存的才是哥哥在开关里亲手停用的，原样读回。
     */
    fun migratedHidden(versioned: Boolean, raw: String?): Set<String> =
        if (versioned) parseHidden(raw.orEmpty()) else emptySet()

    /** 点根底栏一键的去向：主页/设置是根页，阅读走 Archive 本体，
     *  直播/音乐/导入源/海阔进各自新界面（专区自有底栏，含返回主页）。 */
    enum class Destination { ROOT_PAGE, ARCHIVE_READING, ZONE_PAGE }

    fun destination(key: String): Destination = when (key) {
        "reading" -> Destination.ARCHIVE_READING
        "live", "music", "drama", "haikuo" -> Destination.ZONE_PAGE
        else -> Destination.ROOT_PAGE
    }

    /** 根七键底栏只在主页/设置渲染；进专区后由专区底栏接替，
     *  阅读是 Archive 自己的四键底栏——任何时刻不叠双底栏。 */
    fun rootBarVisible(key: String): Boolean =
        destination(key) == Destination.ROOT_PAGE

    /** 根底栏选中索引（全七键口径）：未知 key 回主页位。 */
    fun selectedIndex(key: String): Int =
        ALL.indexOf(key).coerceAtLeast(0)

    /** 停用摘键后的选中索引：按可见清单定位，被停用/未知回主页位。 */
    fun selectedIndex(key: String, hidden: Collection<String>): Int =
        visible(hidden).indexOf(key).coerceAtLeast(0)
    fun selectedIndex(key: String, hidden: Collection<String>,
        order: Collection<String>): Int =
        visible(hidden, order).indexOf(key).coerceAtLeast(0)

    /** 当前可见的根导航 key：主页恒首、设置恒尾，中间按 order、停用摘掉。 */
    fun visible(hidden: Collection<String>): List<String> =
        visible(hidden, HIDEABLE)
    fun visible(hidden: Collection<String>, order: Collection<String>): List<String> =
        listOf("home") + normalizeOrder(order).filter { it !in normalizeHidden(hidden) } +
            listOf("settings")

    /** 选中项被停用时回退首页。 */
    fun resolveSelected(selected: String, hidden: Collection<String>): String =
        if (selected in visible(hidden)) selected else "home"
}
