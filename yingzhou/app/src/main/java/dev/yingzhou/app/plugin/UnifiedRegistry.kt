package dev.yingzhou.app.plugin

// 作者：无聊
// 优化40 全 App 插件化统一注册表：区块/接口站点/导入源/播放器内核/
// 主题/搜索源/玩功能扩展进同一注册表、插件中心同表管理。宿主只留
// 核心（导航壳/插件中心/沙箱/播放服务/存储安全，见 PluginAspects
// 状态表）；本表是「现在装了什么、启停如何、什么形态」的运行态单源，
// PluginAspects 是「每个方面插件化到哪一步」的口径单源，两表同源不漂移。
//
// 同一插件可按方面出现多次（如带 search_source 的玩功能插件同时进
// 搜索源与玩功能两类），这是方面视图不是安装清单；安装/卸载仍以
// 已装页签的插件为单位，启停开关作用于归属插件本身。

enum class RegistryCategory(val label: String, val order: Int) {
    ZONE("功能区块", 0),
    KERNEL("播放器内核", 1),
    INTERFACE_SITE("接口/站点包", 2),
    IMPORT_SOURCE("导入源", 3),
    SEARCH_SOURCE("搜索源", 4),
    THEME("主题包", 5),
    FEATURE("玩功能扩展", 6),
}

/** 实现形态（如实区分，不冒充真拆包）。 */
enum class RegistryForm(val label: String) {
    HOST_CORE("宿主核心 · 不可卸"),
    BUILTIN_NATIVE("内置 · 代码随包"),
    NATIVE_MODULE("原生模块 · .so 随包"),
    PLUGIN_SCRIPT("插件 · 声明式/脚本式"),
    DATA_PACKAGE("数据包 · 可装可卸"),
}

data class RegistryEntry(
    /** 注册表内唯一 id（类别前缀防撞）。 */
    val entryId: String,
    val category: RegistryCategory,
    val title: String,
    val detail: String,
    val form: RegistryForm,
    val enabled: Boolean,
    /** 能否在中心直接启停（false=去归属页管理，detail 写明去向）。 */
    val canToggle: Boolean,
    /** 归属对象 id（插件 id/区块 id/内核 id/主题 key），启停作用于它。 */
    val ownerId: String,
    val version: String = "",
    /** 当前选中标记（首选内核/当前主题/当前站源），空=无此概念。 */
    val selected: Boolean = false,
)

/** 主题注册输入（与 themes 包解耦：中心把 ThemeLibrary 状态喂进来）。 */
data class ThemeRegistryInput(
    val key: String,
    val name: String,
    val version: String,
    val active: Boolean,
    val builtin: Boolean,
)

/** 导入源注册输入（中心喂真值计数，不编数）。 */
data class ImportSourceInput(
    /** 自定义站源（py/js/http）条数与当前选中名。 */
    val customCount: Int,
    val customSelectedName: String,
    /** 接口/站点包插件数（启用数另计）。 */
    val interfacePluginCount: Int,
    val interfaceEnabledCount: Int,
)

object UnifiedRegistry {

    fun fromZones(states: List<ZoneModuleState>): List<RegistryEntry> =
        states.map { state ->
            val decl = state.decl
            RegistryEntry(
                entryId = "zone:${decl.zoneId}",
                category = RegistryCategory.ZONE,
                title = decl.title,
                detail = ZoneModules.kindLabel(decl.kind) + " · " +
                    ZoneModules.disableNote(decl),
                form = when (decl.kind) {
                    ZoneModuleKind.HOST_CORE -> RegistryForm.HOST_CORE
                    ZoneModuleKind.BUILTIN -> RegistryForm.BUILTIN_NATIVE
                    ZoneModuleKind.PLUGIN -> RegistryForm.PLUGIN_SCRIPT
                },
                enabled = state.enabled,
                canToggle = decl.canDisable,
                ownerId = decl.ownerId,
                version = decl.version,
            )
        }

    fun fromKernels(
        disabled: Set<String>,
        available: Set<String>,
        preferred: String,
    ): List<RegistryEntry> = KernelPlugins.DECLARATIONS.map { decl ->
        val enabled = KernelPlugins.isEnabled(decl.kernelId, disabled)
        val usable = decl.kernelId in available
        RegistryEntry(
            entryId = "kernel:${decl.kernelId}",
            category = RegistryCategory.KERNEL,
            title = decl.title,
            detail = decl.detail + "\n" + decl.bundledNative + " · " +
                KernelPlugins.disableNote(decl.kernelId) +
                if (!usable) "\n本机不可用（native 库无法加载或系统版本不够）" else "",
            form = if (decl.hostCore) RegistryForm.HOST_CORE
            else RegistryForm.NATIVE_MODULE,
            enabled = enabled,
            canToggle = !decl.hostCore,
            ownerId = decl.kernelId,
            selected = KernelPlugins.normalize(preferred) == decl.kernelId,
        )
    }

    /** 接口/站点包 + 搜索源 + 玩功能扩展：按插件声明的方面登记。 */
    fun fromPlugins(plugins: List<InstalledPlugin>): List<RegistryEntry> {
        val entries = mutableListOf<RegistryEntry>()
        plugins.forEach { plugin ->
            val m = plugin.manifest
            if (InterfacePluginRules.isInterfacePlugin(m)) {
                entries += RegistryEntry(
                    entryId = "interface:${m.id}",
                    category = RegistryCategory.INTERFACE_SITE,
                    title = m.name,
                    detail = InterfacePluginRules.contentSummary(m) +
                        if (plugin.enabled) " · 已启用，站点进列表与搜索"
                        else " · 已停用，站点已摘除",
                    form = RegistryForm.DATA_PACKAGE,
                    enabled = plugin.enabled,
                    canToggle = true,
                    ownerId = m.id,
                    version = m.version,
                )
            }
            val searchSlot = m.slots.firstOrNull { it.slot == "search_source" }
            if (searchSlot != null) {
                entries += RegistryEntry(
                    entryId = "search:${m.id}",
                    category = RegistryCategory.SEARCH_SOURCE,
                    title = searchSlot.title,
                    detail = "来自插件「${m.name}」· 搜索聚合分组渲染，停用插件即消失",
                    form = RegistryForm.PLUGIN_SCRIPT,
                    enabled = plugin.enabled,
                    canToggle = true,
                    ownerId = m.id,
                    version = m.version,
                )
            }
            val playSlots = m.slots.filter {
                it.slot in setOf("home_shelf", "home_card", "player_action", "detail_action")
            }
            if (playSlots.isNotEmpty()) {
                entries += RegistryEntry(
                    entryId = "feature:${m.id}",
                    category = RegistryCategory.FEATURE,
                    title = m.name,
                    detail = "挂载：" + playSlots.joinToString("、") {
                        YzPluginManifestRules.slotLabel(it.slot) } +
                        " · 玩功能靠插件扩展，不内置堆",
                    form = RegistryForm.PLUGIN_SCRIPT,
                    enabled = plugin.enabled,
                    canToggle = true,
                    ownerId = m.id,
                    version = m.version,
                )
            }
        }
        return entries
    }

    fun fromThemes(themes: List<ThemeRegistryInput>): List<RegistryEntry> =
        themes.map { theme ->
            RegistryEntry(
                entryId = "theme:${theme.key}",
                category = RegistryCategory.THEME,
                title = theme.name,
                detail = (if (theme.builtin) "内置主题包" else "导入主题包") +
                    if (theme.active) " · 当前主题" else " · 点按切换为当前主题",
                form = RegistryForm.DATA_PACKAGE,
                // 主题无启停概念：当前=启用态，切换即换当前（旧主题保留）。
                enabled = theme.active,
                canToggle = true,
                ownerId = theme.key,
                version = theme.version,
                selected = theme.active,
            )
        }

    fun fromImportSources(input: ImportSourceInput): List<RegistryEntry> = listOf(
        RegistryEntry(
            entryId = "import:custom",
            category = RegistryCategory.IMPORT_SOURCE,
            title = "自定义站源（py/js/http）",
            detail = "已导入 ${input.customCount} 条" +
                (if (input.customSelectedName.isBlank()) "，未选中"
                else "，当前「${input.customSelectedName}」") +
                " · 在导入源区块/站源管理里增删切换",
            form = RegistryForm.PLUGIN_SCRIPT,
            enabled = input.customCount > 0,
            canToggle = false,
            ownerId = "import:custom",
        ),
        RegistryEntry(
            entryId = "import:interface",
            category = RegistryCategory.IMPORT_SOURCE,
            title = "接口/站点包导入",
            detail = "已装 ${input.interfacePluginCount} 个，启用 " +
                "${input.interfaceEnabledCount} 个 · 在本中心导入页签装、已装页签管",
            form = RegistryForm.DATA_PACKAGE,
            enabled = input.interfaceEnabledCount > 0,
            canToggle = false,
            ownerId = "import:interface",
        ),
        RegistryEntry(
            entryId = "import:book-music-live",
            category = RegistryCategory.IMPORT_SOURCE,
            title = "书源/音源/直播源",
            detail = "各区块内导入管理（阅读书源、音乐音源、直播源），" +
                "区块停用时入口随区块消失、数据保留",
            form = RegistryForm.DATA_PACKAGE,
            enabled = true,
            canToggle = false,
            ownerId = "import:book-music-live",
        ),
    )

    /** 全表汇总：按类别序、类内保输入序；中心按类别分组渲染。 */
    fun build(
        zones: List<ZoneModuleState>,
        kernelDisabled: Set<String>,
        kernelAvailable: Set<String>,
        kernelPreferred: String,
        plugins: List<InstalledPlugin>,
        themes: List<ThemeRegistryInput>,
        importSources: ImportSourceInput,
    ): List<RegistryEntry> = (
        fromZones(zones) +
            fromKernels(kernelDisabled, kernelAvailable, kernelPreferred) +
            fromPlugins(plugins) +
            fromImportSources(importSources) +
            fromThemes(themes)
        ).sortedBy { it.category.order }

    /** 按类别分组：空类别也保留（中心明示暂无登记，不藏缺口）。 */
    fun grouped(entries: List<RegistryEntry>): Map<RegistryCategory, List<RegistryEntry>> {
        val byCategory = entries.groupBy { it.category }
        return RegistryCategory.entries.sortedBy { it.order }
            .associateWith { byCategory[it].orEmpty() }
    }

    /** 总览一行真值：各类别启用/总数，不编数。 */
    fun summaryLine(entries: List<RegistryEntry>): String =
        grouped(entries).entries.joinToString(" · ") { (category, list) ->
            "${category.label} ${list.count { it.enabled }}/${list.size}"
        }
}
