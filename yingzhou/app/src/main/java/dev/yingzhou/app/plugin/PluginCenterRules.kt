package dev.yingzhou.app.plugin

// 作者：无聊
// 优化38 插件中心特色区块：插件模式单独成一个区块，是映舟特色功能，
// 不再只是设置里深藏的一页。中心自有页头 + 自有底栏页签（已装/导入/
// 区块/更新 + 宿主统一「返回主页」末位，共 5 键，落优化36 的 4–5 键
// 统一区间、与阅读/直播/音乐同规格 dock 渲染）；入口显眼不藏深：
// 首页船舱菜单首位（特色入口）+ 设置目录保留同一落点。
//
// 本文件只锁纯逻辑（页签定义/索引映射/总览计数/更新候选/权限摘要），
// 渲染在 PluginManagerScreen，底栏唯一组件仍是 GlassBottomBar
// （zoneTabs 通用模式，宿主补返回主页），不另画一套底栏。
// 中心本身是宿主功能不进 ZoneModules 注册表：注册表 rootBarKeys 会把
// 非插件区块喂给根底栏（路8 底栏统一并行施工中），等根底栏口径定版
// 再评估是否给中心一个根底栏位；当前显眼入口走船舱菜单首位。

/** 插件中心底栏页签（不含末位「返回主页」，宿主统一补）。 */
enum class PluginCenterTab(val title: String, val icon: String) {
    INSTALLED("已装", "plug"),
    IMPORT("导入", "download"),
    ZONES("区块", "layers"),
    UPDATES("更新", "refresh"),
}

object PluginCenterRules {
    /** 中心区块身份（页头/入口文案单源，防各入口写漂移）。 */
    const val ZONE_ID = "plugin-center"
    const val TITLE = "插件中心"
    const val EYEBROW = "映舟特色区块"
    const val ENTRY_LABEL = "插件中心 · 特色区块"
    const val ENTRY_ICON = "plug"

    /** 底栏页签（标题 to 图标），直接喂 GlassBottomBar.zoneTabs。 */
    val bottomTabs: List<Pair<String, String>> =
        PluginCenterTab.entries.map { it.title to it.icon }

    /** 底栏总键数（含返回主页）：5，落优化36 统一区间。 */
    val bottomKeyCount: Int get() = bottomTabs.size + 1

    fun bottomBarCompliant(): Boolean =
        bottomKeyCount in ZoneModules.BOTTOM_TAB_COUNT_RANGE &&
            bottomTabs.none { it.first == ZoneModules.RETURN_HOME_TITLE }

    /** 底栏点按索引 → 页签；末位（页签数）是返回主页退出动作，不是页签。 */
    fun tabForIndex(index: Int): PluginCenterTab? =
        PluginCenterTab.entries.getOrNull(index)

    fun isExitIndex(index: Int): Boolean = index == PluginCenterTab.entries.size

    /** 中心总览计数（页头副标题/总览舱同源真值，不编数）。 */
    data class Summary(
        val total: Int,
        val enabled: Int,
        val disabled: Int,
        /** 声明了功能区块（zone 或 bottom_bar 插槽）的插件数。 */
        val zonePlugins: Int,
        /** 声明了更新地址、可检查更新的插件数。 */
        val updatable: Int,
        /** 含危险权限（network/notify）的插件数，权限展示提醒用。 */
        val dangerous: Int,
        /** 接口/站点包数（启用后站点进列表与搜索）。 */
        val interfacePlugins: Int = 0,
    )

    fun summarize(plugins: List<InstalledPlugin>): Summary {
        val enabled = plugins.count { it.enabled }
        return Summary(
            total = plugins.size,
            enabled = enabled,
            disabled = plugins.size - enabled,
            zonePlugins = plugins.count { ZoneModules.pluginModule(it) != null },
            updatable = plugins.count { it.manifest.updateUrl.isNotBlank() },
            interfacePlugins = plugins.count {
                InterfacePluginRules.isInterfacePlugin(it.manifest) },
            dangerous = plugins.count { plugin ->
                YzPluginManifestRules.effectivePermissions(plugin.manifest)
                    .any { it in YzPluginManifestRules.DANGEROUS_PERMISSIONS }
            },
        )
    }

    /** 更新页签只列真能查更新的（声明了 updateUrl），不摆查不了的假行。 */
    fun updateCandidates(plugins: List<InstalledPlugin>): List<InstalledPlugin> =
        plugins.filter { it.manifest.updateUrl.isNotBlank() }

    /**
     * 单插件权限摘要（已装列表权限展示单源）：有效权限中文标签 +
     * 旧包遗留兼容标注 + 可访问域名；无权限明示「无」不留空。
     */
    fun permissionSummary(manifest: YzPluginManifest): String {
        val perms = YzPluginManifestRules.effectivePermissions(manifest)
        val base = "权限：" + if (perms.isEmpty()) "无" else perms.sorted()
            .joinToString("、") { YzPluginManifestRules.permissionLabel(it) }
        val legacy = if (manifest.permissions.isEmpty()) "（旧包未声明，按遗留兼容）" else ""
        val domains = if (manifest.networkDomains.isEmpty()) ""
            else "\n可访问域名：" + manifest.networkDomains.joinToString("、")
        return base + legacy + domains
    }
}
