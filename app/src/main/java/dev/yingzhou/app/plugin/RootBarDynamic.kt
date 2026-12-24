package dev.yingzhou.app.plugin

// 作者：无聊
// 重置根底栏动态化（2026-12-24 路A，主界面预览定稿）：底栏只
// 主页+设置两键恒在；阅读/音乐/直播/导入源/插件中心装对应插件
// 并启用才出现，未装不占底栏、入口隐藏，停用/卸载即消失。安装
// 入口在设置「插件仓库」功能区，不靠底栏常驻插件中心。
//   主页 / [已启用插件区块…] / 设置
// 内置业务区块（ZoneModules BUILTIN，迁移期代码仍随包）一律不占
// 根底栏——没装插件就没有对应区块，不摆内置空壳冒充插件化。
//
// 键数封顶 7：主页+设置+至多 5 个插件区块（PluginSlots
// bottom_bar 限额 5，五区块全装正好满栏）；超额插件区块进
// overflowZoneIds 如实列出（仍启用、数据不丢，可从设置插件仓库
// 打开/管理，停用占位插件后自动补位），不假装全部都在底栏上。
//
// 纯 Kotlin、无 Android 依赖：调用方喂注册表快照，拿回渲染清单；
// 渲染仍是唯一组件 GlassBottomBar（dynamicRootItems 模式），点按
// 分发在 AppNavigation 按 Item.kind 走。

object RootBarDynamic {

    /** 根底栏总键上限（与 ZoneDockRules.ROOT_MAX_KEYS 同值同口径）。 */
    const val MAX_KEYS = 7

    /** 插件区块上限（与 PluginSlots bottom_bar 限额同口径，五区块满栏）。 */
    val MAX_PLUGIN_ZONES: Int = PluginSlots.SLOT_LIMITS["bottom_bar"] ?: 5

    /** 底栏一键的归属类别，点按分发与选中语义按此走。 */
    enum class Kind {
        /** 宿主最低导航：主页。 */
        HOST_HOME,
        /** 插件中心区块：装中心插件才出现，点按进设置插件仓库页。 */
        HOST_PLUGIN_CENTER,
        /** 迁移期内置业务区块（保留枚举兼容，重置后永不进根底栏）。 */
        BUILTIN_ZONE,
        /** 外来插件区块：装上启用才有，停用消失。 */
        PLUGIN_ZONE,
        /** 宿主最低导航：设置。 */
        HOST_SETTINGS,
    }

    data class Item(
        /** 稳定 id：home / 区块 zoneId / settings。 */
        val id: String,
        /** 底栏显示标签（插件标题截 4 字，与区块底栏同口径）。 */
        val title: String,
        val icon: String,
        val kind: Kind,
        /** 归属插件 id（插件区块点按打开用）；宿主/内置为 builtin:<id>。 */
        val ownerId: String,
        /** 打开页面用的完整标题（未截断）；宿主键与 title 相同。 */
        val pageTitle: String = title,
    ) {
        /** 动作键（插件中心/插件区块）：点按进独立界面，不作根页签选中位。 */
        val isAction: Boolean
            get() = kind == Kind.HOST_PLUGIN_CENTER || kind == Kind.PLUGIN_ZONE
    }

    data class Result(
        val items: List<Item>,
        /** 已启用但没挤进底栏的区块 zoneId（注册表序），如实列出不冒充可见。 */
        val overflowZoneIds: List<String>,
    ) {
        /** 空宿主底栏：无任何区块键，只剩主页/设置。 */
        val isEmptyHostBar: Boolean
            get() = items.map { it.id } == EmptyHost.MINIMUM_NAV.map { it.id }

        /** 可作根页签选中位的 id（重置后只有主页/设置）。 */
        val selectableIds: List<String>
            get() = items.filter { !it.isAction }.map { it.id }

        fun item(id: String): Item? = items.firstOrNull { it.id == id }
    }

    /** 宿主保留 id：插件区块不许冒名最低导航（插件中心区块走
     *  yz-plugin-center 规范 id，见 PluginRepositoryRules）。 */
    private val RESERVED_IDS = setOf("home", "settings")

    /** 宿主保留标题：插件区块不许冒名主页/设置/返回主页；
     *  阅读/音乐/直播/导入源/插件中心正是可安装区块标题，放行。 */
    private val RESERVED_TITLES = setOf("主页", "首页", "设置", "返回主页")

    /**
     * 由注册表快照推导根底栏。只认 enabled 区块（停用消失、卸载
     * 不在表里同样消失）；注册表为空（加载中/失败兜底）也恒出
     * 最低两键，永不把用户锁在外面。
     */
    fun compose(states: List<ZoneModuleState>): Result {
        // 只认已启用插件区块：内置区块未装插件不出现，停用/卸载消失。
        val zones = states
            .filter { it.enabled && it.decl.kind == ZoneModuleKind.PLUGIN }
            .filter { it.decl.zoneId.isNotBlank() && it.decl.zoneId !in RESERVED_IDS }
            .filter { it.decl.title.trim() !in RESERVED_TITLES }
            // 同 zoneId/同归属只出一键（重复注册不挤爆底栏）。
            .distinctBy { it.decl.zoneId }
            .distinctBy { it.decl.ownerId }

        val zoneBudget = (MAX_KEYS - EmptyHost.MINIMUM_NAV.size)
            .coerceAtLeast(0).coerceAtMost(MAX_PLUGIN_ZONES)
        val shown = zones.take(zoneBudget)
        val overflow = zones.drop(shown.size)
            .sortedBy { it.decl.order }
            .map { it.decl.zoneId }

        fun zoneItem(state: ZoneModuleState): Item {
            val decl = state.decl
            val fullTitle = decl.title.trim().ifBlank { "区块" }
            return Item(
                id = decl.zoneId,
                title = fullTitle.take(4),
                icon = decl.icon.trim().ifBlank { "plug" },
                kind = if (PluginRepositoryRules.isCenterZone(decl.zoneId))
                    Kind.HOST_PLUGIN_CENTER else Kind.PLUGIN_ZONE,
                ownerId = decl.ownerId,
                pageTitle = fullTitle,
            )
        }

        val min = EmptyHost.MINIMUM_NAV
        val items = listOf(
            Item(min[0].id, min[0].title, min[0].icon, Kind.HOST_HOME, "builtin:home"),
        ) + shown.map(::zoneItem) + listOf(
            Item(min[1].id, min[1].title, min[1].icon,
                Kind.HOST_SETTINGS, "builtin:settings"),
        )
        return Result(items = items, overflowZoneIds = overflow)
    }

    /**
     * 当前根页签在动态底栏里的落点：页签键还在（主页/设置）
     * 就保留；区块停用/挤出/是动作键则回主页，不留无入口
     * 的孤岛页面（与旧 NavTabs.resolveSelected 同口径，换动态清单）。
     */
    fun resolveSelected(selectedId: String, result: Result): String =
        if (selectedId in result.selectableIds) selectedId else "home"
}
