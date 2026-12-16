package dev.yingzhou.app.convenience

// 作者：无聊
// 各区块编辑模式纯逻辑：每页一份「顺序 + 隐藏」布局，可单测。
// 固定板块用目录 key；动态板块（首页分类横滑/推荐货架/直播分组）用标题作 key，
// applyDynamic 按已保存顺序重排当前出现项、剔除隐藏项，新出现项补到末尾。

data class BlockDef(val key: String, val label: String, val hideable: Boolean = true)

data class SectionLayout(
    val order: List<String> = emptyList(),
    val hidden: Set<String> = emptySet(),
) {
    /** 对固定目录归一化：未知 key 丢弃、缺失补末尾、不可隐藏项强制显示。 */
    fun normalized(catalog: List<BlockDef>): SectionLayout {
        val known = catalog.map { it.key }
        val ordered = order.filter { it in known }.distinct() + known.filter { it !in order }
        val hideable = catalog.filter { it.hideable }.map { it.key }.toSet()
        return SectionLayout(ordered, hidden.intersect(hideable))
    }

    fun visibleKeys(catalog: List<BlockDef>): List<String> =
        normalized(catalog).let { layout -> layout.order.filter { it !in layout.hidden } }

    fun move(catalog: List<BlockDef>, key: String, delta: Int): SectionLayout {
        val layout = normalized(catalog)
        val list = layout.order.toMutableList()
        val index = list.indexOf(key)
        if (index < 0) return layout
        val target = (index + delta).coerceIn(0, list.lastIndex)
        if (target == index) return layout
        list.removeAt(index); list.add(target, key)
        return layout.copy(order = list)
    }

    fun toggle(catalog: List<BlockDef>, key: String): SectionLayout {
        val layout = normalized(catalog)
        val def = catalog.firstOrNull { it.key == key } ?: return layout
        if (!def.hideable) return layout
        return layout.copy(hidden = if (key in layout.hidden) layout.hidden - key else layout.hidden + key)
    }

    /** 动态板块：按保存顺序排当前 key、去掉隐藏、新 key 补末尾（保原序）。 */
    fun applyDynamic(present: List<String>): List<String> {
        val presentSet = present.distinct()
        val ranked = order.filter { it in presentSet } + presentSet.filter { it !in order }
        return ranked.filter { it !in hidden }
    }

    /** 动态板块编辑用全量顺序：保存顺序优先，当前出现但未保存的补末尾。 */
    fun dynamicOrder(present: List<String>): List<String> {
        val presentSet = present.distinct()
        return order.filter { it in presentSet } + presentSet.filter { it !in order }
    }

    fun moveDynamic(present: List<String>, key: String, delta: Int): SectionLayout {
        val list = dynamicOrder(present).toMutableList()
        val index = list.indexOf(key)
        if (index < 0) return this
        val target = (index + delta).coerceIn(0, list.lastIndex)
        if (target == index) return this
        list.removeAt(index); list.add(target, key)
        // 保存时保留不在当前页的旧 key，避免换站后顺序丢失。
        return copy(order = list + order.filter { it !in list })
    }

    fun toggleDynamic(key: String): SectionLayout =
        copy(hidden = if (key in hidden) hidden - key else hidden + key)

    fun encode(): String {
        // 动态 key 是标题，可能混入分隔符控制字符，编码前剔除防串位。
        fun clean(key: String) = key.filter { it != SEP[0] && it != FIELD[0] }
        return order.joinToString(SEP) { clean(it) } + FIELD +
            hidden.joinToString(SEP) { clean(it) }
    }

    companion object {
        private const val SEP = "\u0001"
        private const val FIELD = "\u0002"
        val EMPTY = SectionLayout()

        fun decode(raw: String): SectionLayout {
            if (raw.isBlank()) return EMPTY
            val parts = raw.split(FIELD)
            fun keys(s: String) = s.split(SEP).map { it.trim() }.filter { it.isNotBlank() }.distinct()
            return SectionLayout(keys(parts.getOrElse(0) { "" }),
                keys(parts.getOrElse(1) { "" }).toSet())
        }
    }
}

/** 各页固定板块目录。动态页（横滑/货架/分组）不在此列，走 applyDynamic。 */
object SectionCatalogs {
    const val PAGE_HOME = "home"
    const val PAGE_HOME_RAILS = "home_rails"
    const val PAGE_RECOMMEND = "recommend"
    const val PAGE_LIVE_GROUPS = "live_groups"
    const val PAGE_BLOCKS = "blocks"
    const val PAGE_SETTINGS = "settings"

    val HOME = listOf(
        BlockDef("hero", "轮播大图"),
        BlockDef("categories", "分类标签"),
        BlockDef("toolbar", "站源工具栏"),
        BlockDef("rails", "分类板块横滑"),
        BlockDef("featured", "为你精选标题"),
    )

    val BLOCKS = listOf(
        BlockDef("music", "音乐音源"),
        BlockDef("wechat", "公众号视频"),
        BlockDef("social", "B站 / 抖音订阅"),
        BlockDef("follow", "追剧日历"),
        BlockDef("heal", "换源自愈探活"),
        BlockDef("danmaku", "弹幕聚合"),
    )

    val PAGES = listOf(
        PAGE_HOME to "首页板块",
        PAGE_HOME_RAILS to "首页分类横滑",
        PAGE_RECOMMEND to "推荐货架",
        PAGE_LIVE_GROUPS to "直播分组",
        PAGE_BLOCKS to "更多区块",
    )

    fun catalog(page: String): List<BlockDef> = when (page) {
        PAGE_HOME -> HOME
        PAGE_BLOCKS -> BLOCKS
        else -> emptyList()
    }
}
