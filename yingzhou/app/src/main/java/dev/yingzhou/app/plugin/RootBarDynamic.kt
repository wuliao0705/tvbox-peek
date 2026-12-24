package dev.yingzhou.app.plugin

// 作者：无聊
// 空宿主根底栏动态化（插件化总案第 1、2、9 节 + 第一批报告未接线项
// 「根底栏未按空宿主规则动态挂载」）：根底栏不再写死六键，改由区块
// 注册表（ZoneModules.registry）实时推导——
//   主页 / 插件中心 / [启用中的区块…] / 设置
// 最低导航三键恒在（EmptyHost.MINIMUM_NAV 单源，防把自己锁在外面）；
// 区块装上且启用才出、停用/卸载即消失，内置区块迁移期同口径
// （启用=未被 hiddenNav 停用，拆成插件后自动走插件分支，宿主代码
// 不用再改）。无任何启用区块时底栏恰好只剩三键，即空宿主底栏。
//
// 键数封顶：沿用优化36 根底栏总键上限 7（ZoneDockRules.ROOT_MAX_KEYS
// 同值，格宽不被压到与区块底栏明显不一致），即区块预算 4 个；
// 插件区块另套 PluginSlots bottom_bar 限额 2。预算不够时插件区块
// 优先占位（「装插件才出区块」必须当场可见，不能被迁移期内置区块
// 挤到看不见），被挤出的内置/超额插件区块进 overflowZoneIds 如实
// 列出（仍启用、数据不丢，可从插件中心「区块」页打开/管理，停用
// 占位插件后自动补位回来），不假装全部都在底栏上。
//
// 纯 Kotlin、无 Android 依赖：调用方喂注册表快照，拿回渲染清单；
// 渲染仍是唯一组件 GlassBottomBar（dynamicRootItems 模式），点按
// 分发在 AppNavigation 按 Item.kind 走。

object RootBarDynamic {

    /** 根底栏总键上限（与 ZoneDockRules.ROOT_MAX_KEYS 同值同口径）。 */
    const val MAX_KEYS = 7

    /** 插件区块上限（与 PluginSlots bottom_bar 限额同口径）。 */
    val MAX_PLUGIN_ZONES: Int = PluginSlots.SLOT_LIMITS["bottom_bar"] ?: 2

    /** 底栏一键的归属类别，点按分发与选中语义按此走。 */
    enum class Kind {
        /** 宿主最低导航：主页。 */
        HOST_HOME,
        /** 宿主最低导航：插件中心（管理区块，不是业务插件）。 */
        HOST_PLUGIN_CENTER,
        /** 迁移期内置业务区块（拆分后此类别自然为空）。 */
        BUILTIN_ZONE,
        /** 外来插件区块：装上启用才有，停用消失。 */
        PLUGIN_ZONE,
        /** 宿主最低导航：设置。 */
        HOST_SETTINGS,
    }

    data class Item(
        /** 稳定 id：home / plugin-center / 区块 zoneId / settings。 */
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
        /** 空宿主底栏：无任何区块键，只剩主页/插件中心/设置。 */
        val isEmptyHostBar: Boolean
            get() = items.map { it.id } == EmptyHost.MINIMUM_NAV.map { it.id }

        /** 可作根页签选中位的 id（主页/内置区块/设置）。 */
        val selectableIds: List<String>
            get() = items.filter { !it.isAction }.map { it.id }

        fun item(id: String): Item? = items.firstOrNull { it.id == id }
    }

    /** 宿主保留 id：插件区块不许冒名最低导航。 */
    private val RESERVED_IDS = setOf("home", PluginCenterRules.ZONE_ID, "settings")

    /** 宿主保留标题：插件区块不许冒名主页/插件中心/设置/返回主页。 */
    private val RESERVED_TITLES = setOf("主页", "首页", PluginCenterRules.TITLE, "设置", "返回主页")

    /**
     * 由注册表快照推导根底栏。只认 enabled 区块（停用消失、卸载
     * 不在表里同样消失）；注册表为空（加载中/失败兜底）也恒出
     * 最低三键，永不把用户锁在外面。
     */
    fun compose(states: List<ZoneModuleState>): Result {
        val zones = states
            .filter { it.enabled && it.decl.kind != ZoneModuleKind.HOST_CORE }
            .filter { it.decl.zoneId.isNotBlank() && it.decl.zoneId !in RESERVED_IDS }
            .filter { state ->
                // 内置区块标题由宿主定，不查冒名；插件标题冒名宿主键直接丢弃。
                state.decl.kind != ZoneModuleKind.PLUGIN ||
                    state.decl.title.trim() !in RESERVED_TITLES
            }
            // 同 zoneId/同归属只出一键（重复注册不挤爆底栏）。
            .distinctBy { it.decl.zoneId }
            .distinctBy { it.decl.ownerId }

        val builtin = zones.filter { it.decl.kind == ZoneModuleKind.BUILTIN }
        val plugin = zones.filter { it.decl.kind == ZoneModuleKind.PLUGIN }
            .take(MAX_PLUGIN_ZONES)
        val pluginOverflow = zones.filter { it.decl.kind == ZoneModuleKind.PLUGIN }
            .drop(MAX_PLUGIN_ZONES)

        // 区块预算 = 总键上限 - 最低导航 3；插件优先占位，内置补余位。
        val zoneBudget = (MAX_KEYS - EmptyHost.MINIMUM_NAV.size).coerceAtLeast(0)
        val shownPlugin = plugin.take(zoneBudget)
        val shownBuiltin = builtin.take((zoneBudget - shownPlugin.size).coerceAtLeast(0))
        val overflow = (builtin.drop(shownBuiltin.size) +
            plugin.drop(shownPlugin.size) + pluginOverflow)
            .sortedBy { it.decl.order }
            .map { it.decl.zoneId }

        fun zoneItem(state: ZoneModuleState): Item {
            val decl = state.decl
            val isPlugin = decl.kind == ZoneModuleKind.PLUGIN
            val fullTitle = decl.title.trim().ifBlank { "区块" }
            return Item(
                id = decl.zoneId,
                title = if (isPlugin) fullTitle.take(4) else fullTitle,
                icon = decl.icon.trim().ifBlank { "plug" },
                kind = if (isPlugin) Kind.PLUGIN_ZONE else Kind.BUILTIN_ZONE,
                ownerId = decl.ownerId,
                pageTitle = fullTitle,
            )
        }

        val min = EmptyHost.MINIMUM_NAV
        val items = listOf(
            Item(min[0].id, min[0].title, min[0].icon, Kind.HOST_HOME, "builtin:home"),
            Item(min[1].id, min[1].title, min[1].icon,
                Kind.HOST_PLUGIN_CENTER, "builtin:${PluginCenterRules.ZONE_ID}"),
        ) + shownBuiltin.map(::zoneItem) + shownPlugin.map(::zoneItem) + listOf(
            Item(min[2].id, min[2].title, min[2].icon,
                Kind.HOST_SETTINGS, "builtin:settings"),
        )
        return Result(items = items, overflowZoneIds = overflow)
    }

    /**
     * 当前根页签在动态底栏里的落点：页签键还在（主页/设置/启用中
     * 内置区块）就保留；被停用/挤出/是动作键则回主页，不留无入口
     * 的孤岛页面（与旧 NavTabs.resolveSelected 同口径，换动态清单）。
     */
    fun resolveSelected(selectedId: String, result: Result): String =
        if (selectedId in result.selectableIds) selectedId else "home"
}
