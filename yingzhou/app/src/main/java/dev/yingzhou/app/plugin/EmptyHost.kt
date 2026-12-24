package dev.yingzhou.app.plugin

// 作者：无聊
// P0-1 空宿主验收纯规则（插件化大升级总案第 1、2、9、11 节）：
// 没装业务插件时，宿主只剩最低导航——底栏主页/插件中心/设置，
// 业务入口、插件搜索来源、插件设置入口全部消失；装上业务插件才
// 多出对应区块。纯 Kotlin、无 Android 依赖、不接线：调用方喂已装
// 插件表（与迁移期仍在宿主的内置业务区块），拿回可见面与验收结论。
//
// 迁移期口径（如实不冒充）：阅读/直播/音乐/导入源当前仍是内置
// 区块（ZoneModules BUILTIN），在它们拆成插件之前，空宿主验收的
// builtinBusinessZones 入参会非空，结论恒为「未达空宿主」并逐项
// 列出还留在宿主的业务——这正是 P0-5 拆分要清掉的清单。

/** 空宿主最低导航一键（顺序固定：主页→插件中心→设置）。 */
data class HostNavKey(val id: String, val title: String, val icon: String)

object EmptyHost {

    /** 最低导航：任何状态下恒在，防把自己锁在外面（总案第 11 节）。 */
    val MINIMUM_NAV: List<HostNavKey> = listOf(
        HostNavKey("home", "主页", "home"),
        HostNavKey(PluginCenterRules.ZONE_ID, PluginCenterRules.TITLE, PluginCenterRules.ENTRY_ICON),
        HostNavKey("settings", "设置", "settings"),
    )

    /** 当前仍可能留在宿主的内置业务区块 id（迁移期清单，与 ZoneModules 对齐）。 */
    val BUILTIN_BUSINESS_ZONE_IDS: Set<String> = setOf("drama", "live", "reading", "music")

    /**
     * 可见面推导结果。[bottomBar] 为根底栏完整序列（最低导航 +
     * 已启用业务插件区块，插件区块套 PluginSlots bottom_bar 限额，
     * 插在设置之前）；其余字段是各入口面的归属插件 id 列表，
     * 停用/未装的插件一律不出现。
     */
    data class Surfaces(
        val bottomBar: List<HostNavKey>,
        /** 底栏上业务插件区块的归属插件 id（与 bottomBar 中段同序）。 */
        val bottomBarPluginIds: List<String>,
        /** 首页入口（home_card/home_shelf）的归属插件 id。 */
        val homeEntryPluginIds: List<String>,
        /** 搜索来源（search_source）的归属插件 id。 */
        val searchSourcePluginIds: List<String>,
        /** 设置入口（settings 插槽或声明了 settingKeys）的归属插件 id。 */
        val settingsEntryPluginIds: List<String>,
        /** 详情/播放动作入口的归属插件 id。 */
        val actionEntryPluginIds: List<String>,
        /** 已启用内容源插件 id（接口/站点包：供站点与搜索数据，不带区块）。 */
        val contentSourcePluginIds: List<String>,
    ) {
        /** 无任何业务/插件入口面（内容源供数据不算业务面）。 */
        val hasNoPluginSurfaces: Boolean
            get() = bottomBarPluginIds.isEmpty() && homeEntryPluginIds.isEmpty() &&
                searchSourcePluginIds.isEmpty() && settingsEntryPluginIds.isEmpty() &&
                actionEntryPluginIds.isEmpty()
    }

    /** 空宿主验收结论：是否真空、还剩什么、逐项检查说明。 */
    data class Verdict(
        val isEmptyHost: Boolean,
        val surfaces: Surfaces,
        /** 已启用业务插件 id；空宿主时必须为空。 */
        val enabledBusinessPluginIds: List<String>,
        /** 已装但停用的业务插件 id（不产生业务面，装回启用即出现）。 */
        val disabledBusinessPluginIds: List<String>,
        /** 迁移期仍留在宿主且启用的内置业务区块 id。 */
        val builtinBusinessZones: List<String>,
        /** 验收逐项说明（人话，失败项说清还剩什么）。 */
        val checks: List<String>,
    )

    /**
     * 由已装插件表推导全部可见面。停用即消失：只认 enabled 插件；
     * 底栏插件区块复用 PluginSlots.visible 的排序与限额口径，
     * 不另 invent 一套。
     */
    fun surfaces(plugins: List<InstalledPlugin>): Surfaces {
        val enabled = plugins.filter { it.enabled }
        val bottomEntries = PluginSlots.visible(plugins, "bottom_bar")
        val pluginKeys = bottomEntries.map { entry ->
            HostNavKey(
                id = enabled.firstOrNull { it.manifest.id == entry.pluginId }
                    ?.manifest?.zone?.id ?: entry.pluginId,
                title = entry.title, icon = entry.icon,
            )
        }
        val bottomBar = listOf(MINIMUM_NAV[0], MINIMUM_NAV[1]) + pluginKeys + MINIMUM_NAV[2]
        fun slotOwners(slot: String): List<String> =
            PluginSlots.resolve(plugins)[slot].orEmpty().map { it.pluginId }.distinct()
        return Surfaces(
            bottomBar = bottomBar,
            bottomBarPluginIds = bottomEntries.map { it.pluginId },
            homeEntryPluginIds = (slotOwners("home_card") + slotOwners("home_shelf")).distinct(),
            searchSourcePluginIds = slotOwners("search_source"),
            settingsEntryPluginIds = enabled.filter { plugin ->
                plugin.manifest.slots.any { it.slot == "settings" } ||
                    plugin.manifest.settingKeys.isNotEmpty()
            }.map { it.manifest.id },
            actionEntryPluginIds =
                (slotOwners("detail_action") + slotOwners("player_action")).distinct(),
            contentSourcePluginIds = enabled
                .filter { HostBoundary.layerOf(it.manifest) == PluginLayer.CONTENT_SOURCE }
                .map { it.manifest.id },
        )
    }

    /**
     * 空宿主判定：无已启用业务插件、无启用中的内置业务区块、且
     * 可见面只剩最低导航，三者全满足才算空宿主。
     * [enabledBuiltinBusinessZones] 为迁移期仍启用着的内置业务区块
     * （调用方按 ZoneModules 注册表喂入）；拆分完成后恒传空集。
     * 内容源/辅助插件启用不破坏空宿主的业务面口径，但其搜索/设置
     * 入口仍计入可见面检查——空宿主时它们也必须消失（停用或卸载）。
     */
    fun evaluate(
        plugins: List<InstalledPlugin>,
        enabledBuiltinBusinessZones: Set<String> = emptySet(),
    ): Verdict {
        val surfaces = surfaces(plugins)
        val enabledBusiness = HostBoundary.enabledBusinessPlugins(plugins)
            .map { it.manifest.id }
        val disabledBusiness = plugins
            .filter { !it.enabled && HostBoundary.isBusinessPlugin(it.manifest) }
            .map { it.manifest.id }
        val builtin = enabledBuiltinBusinessZones
            .intersect(BUILTIN_BUSINESS_ZONE_IDS).sorted()
        val checks = mutableListOf<String>()
        checks += if (surfaces.bottomBar.map { it.id } == MINIMUM_NAV.map { it.id })
            "底栏只剩主页/插件中心/设置"
        else "底栏仍有业务区块：" +
            surfaces.bottomBar.filter { key -> MINIMUM_NAV.none { it.id == key.id } }
                .joinToString { it.title }
        checks += if (surfaces.searchSourcePluginIds.isEmpty()) "无插件搜索来源"
            else "仍有插件搜索来源：${surfaces.searchSourcePluginIds.joinToString()}"
        checks += if (surfaces.settingsEntryPluginIds.isEmpty()) "无插件设置入口"
            else "仍有插件设置入口：${surfaces.settingsEntryPluginIds.joinToString()}"
        checks += if (surfaces.homeEntryPluginIds.isEmpty() &&
            surfaces.actionEntryPluginIds.isEmpty()) "无插件首页/动作入口"
            else "仍有插件入口：" +
                (surfaces.homeEntryPluginIds + surfaces.actionEntryPluginIds)
                    .distinct().joinToString()
        checks += if (builtin.isEmpty()) "宿主内无内置业务区块"
            else "内置业务区块仍在宿主（待拆插件）：${builtin.joinToString()}"
        val isEmpty = enabledBusiness.isEmpty() && builtin.isEmpty() &&
            surfaces.hasNoPluginSurfaces &&
            surfaces.bottomBar.map { it.id } == MINIMUM_NAV.map { it.id }
        return Verdict(
            isEmptyHost = isEmpty,
            surfaces = surfaces,
            enabledBusinessPluginIds = enabledBusiness,
            disabledBusinessPluginIds = disabledBusiness,
            builtinBusinessZones = builtin,
            checks = checks,
        )
    }

    /**
     * 停用消失核对（总案第 1 节）：某插件停用后，其区块/入口/搜索/
     * 设置面必须全部不在可见面里。调用方传停用后的插件表。
     */
    fun pluginFullyHidden(pluginId: String, pluginsAfterDisable: List<InstalledPlugin>): Boolean {
        val s = surfaces(pluginsAfterDisable)
        return pluginId !in s.bottomBarPluginIds &&
            pluginId !in s.homeEntryPluginIds &&
            pluginId !in s.searchSourcePluginIds &&
            pluginId !in s.settingsEntryPluginIds &&
            pluginId !in s.actionEntryPluginIds &&
            pluginId !in s.contentSourcePluginIds
    }
}
