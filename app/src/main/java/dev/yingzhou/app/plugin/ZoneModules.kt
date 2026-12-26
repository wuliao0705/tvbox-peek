package dev.yingzhou.app.plugin

// 作者：无聊
// 2026-12-25 删插件模式：阅读/直播/音乐/导入源是随包原生区块，
// 与主页/设置组成底栏七键（序同 NavTabs.ALL），原生直达。
// 2026-12-26 哥哥定底栏功能启用开关：四专区可停用摘键
// （hidden_nav 停用集），主页/设置恒在。
// 本注册表只作区块声明登记（入口/权限/版本/区块内底栏），
// 不再决定根底栏显隐。外来插件区块仍登记于此（启停口径不变）。
//
// 如实区分（不冒充）：
// - 内置区块是随包原生代码（阅读含 :archive 模块），代码在包内、
//   不减包体积，权限声明仅作透明展示、不构成沙箱强制
//   （原生代码本就有系统权限面）。
// - 外来插件是声明式清单+脚本式（JS Rhino 沙箱 / Python 桥），只返回
//   页面/取流描述，宿主原生渲染；停用保留脚本与私有 KV，卸载才删。
// - Android 动态原生代码（下载 dex/.so 裸跑）不做：无沙箱隔离、等于
//   给插件任意系统权限，Play 政策与安全审计均不允许（规格文档同口径）。

/** 区块来源：宿主核心（不可卸，防锁死）/ 内置功能区块 / 外来插件区块。 */
enum class ZoneModuleKind { HOST_CORE, BUILTIN, PLUGIN }

/** 实现形态：随包原生代码 / 声明式清单+沙箱脚本。 */
enum class ZoneModuleForm { NATIVE_BUNDLED, DECLARATIVE_SCRIPT }

/** 区块内底栏一键（优化36：各区块键数大概一致、统一「返回主页」、同规格 dock）。 */
data class ZoneBottomTab(val title: String, val icon: String)

data class ZoneModuleDecl(
    /** 区块 id：内置为底栏 key（reading/live/music/drama），插件为 zone.id 或插件 id。 */
    val zoneId: String,
    /** 归属插件 id；内置/核心为 "builtin:<zoneId>"。 */
    val ownerId: String,
    val title: String,
    val icon: String,
    val order: Int,
    val kind: ZoneModuleKind,
    val form: ZoneModuleForm,
    /** 内置随 App 版本；插件为清单 version。 */
    val version: String,
    val permissions: Set<String>,
    val capabilities: Set<String>,
    /** 区块内底栏页签（不含末位「返回主页」，宿主统一补）。 */
    val bottomTabs: List<ZoneBottomTab>,
    /** 可否停用摘入口；四专区 true（底栏功能启用开关），主页/设置 false。 */
    val canDisable: Boolean,
    /** 停用是否保留数据：内置与插件停用均保留（插件卸载才删 KV）。 */
    val dataRetainedOnDisable: Boolean = true,
    /** 停用/卸载是否减小包体积：内置恒 false（代码随包）；插件卸载删脚本。 */
    val reducesPackageOnRemove: Boolean = false,
)

data class ZoneModuleState(val decl: ZoneModuleDecl, val enabled: Boolean)

object ZoneModules {
    /** 统一底栏口径（优化36）：区块内底栏键数（含返回主页）目标区间。 */
    val BOTTOM_TAB_COUNT_RANGE = 4..5
    const val RETURN_HOME_TITLE = "返回主页"

    private fun tab(title: String, icon: String) = ZoneBottomTab(title, icon)

    /**
     * 内置区块清单（以现有代码为准）：主页/设置为宿主核心，
     * 阅读/直播/音乐/导入源/海阔为原生区块；七者即底栏七键，
     * 顺序与 NavTabs.ALL 一致，五专区可停用、主页/设置恒在。
     * bottomTabs 与各区块实际 GlassBottomBar 页签一致，单测钉死防漂移。
     * 版本随 App（调用方传 BuildConfig.VERSION_NAME）。
     */
    fun builtinModules(appVersion: String): List<ZoneModuleDecl> = listOf(
        ZoneModuleDecl(
            zoneId = "home", ownerId = "builtin:home", title = "主页", icon = "home",
            order = 0, kind = ZoneModuleKind.HOST_CORE, form = ZoneModuleForm.NATIVE_BUNDLED,
            version = appVersion, permissions = setOf("network", "storage"),
            capabilities = setOf("browse", "search"), bottomTabs = emptyList(),
            canDisable = false,
        ),
        ZoneModuleDecl(
            zoneId = "reading", ownerId = "builtin:reading", title = "阅读", icon = "book",
            order = 10, kind = ZoneModuleKind.BUILTIN, form = ZoneModuleForm.NATIVE_BUNDLED,
            version = appVersion, permissions = setOf("network", "storage", "reading"),
            capabilities = setOf("browse", "chapters", "content"),
            bottomTabs = listOf(tab("书架", "bookmark"), tab("发现", "compass"), tab("书源", "source")),
            canDisable = true,
        ),
        ZoneModuleDecl(
            zoneId = "live", ownerId = "builtin:live", title = "直播", icon = "live",
            order = 20, kind = ZoneModuleKind.BUILTIN, form = ZoneModuleForm.NATIVE_BUNDLED,
            version = appVersion, permissions = setOf("network", "storage", "playback"),
            capabilities = setOf("browse", "detail", "play"),
            bottomTabs = listOf(
                tab("频道", "live"), tab("收藏", "heart"),
                tab("最近", "history"), tab("源管理", "source"),
            ),
            canDisable = true,
        ),
        ZoneModuleDecl(
            zoneId = "music", ownerId = "builtin:music", title = "音乐", icon = "headphones",
            order = 30, kind = ZoneModuleKind.BUILTIN, form = ZoneModuleForm.NATIVE_BUNDLED,
            version = appVersion, permissions = setOf("network", "storage", "playback"),
            capabilities = setOf("search", "play"),
            bottomTabs = listOf(
                tab("发现", "compass"), tab("榜单", "chart"),
                tab("歌单", "list"), tab("我的", "user"),
            ),
            canDisable = true,
        ),
        ZoneModuleDecl(
            zoneId = "drama", ownerId = "builtin:drama", title = "导入源", icon = "film",
            order = 40, kind = ZoneModuleKind.BUILTIN, form = ZoneModuleForm.NATIVE_BUNDLED,
            version = appVersion, permissions = setOf("network", "storage", "playback"),
            capabilities = setOf("browse", "detail", "play"),
            bottomTabs = listOf(tab("精选", "compass"), tab("浏览", "film"), tab("收藏", "bookmark")),
            canDisable = true,
        ),
        ZoneModuleDecl(
            zoneId = "haikuo", ownerId = "builtin:haikuo", title = "海阔", icon = "grid",
            order = 45, kind = ZoneModuleKind.BUILTIN, form = ZoneModuleForm.NATIVE_BUNDLED,
            version = appVersion, permissions = setOf("network", "storage", "playback"),
            capabilities = setOf("browse", "search", "detail", "play"),
            bottomTabs = listOf(tab("小程序", "grid"), tab("最近", "history"), tab("导入", "download")),
            canDisable = true,
        ),
        ZoneModuleDecl(
            zoneId = "settings", ownerId = "builtin:settings", title = "设置", icon = "settings",
            order = 90, kind = ZoneModuleKind.HOST_CORE, form = ZoneModuleForm.NATIVE_BUNDLED,
            version = appVersion, permissions = setOf("storage"),
            capabilities = setOf("configure"), bottomTabs = emptyList(),
            canDisable = false,
        ),
    )

    /** 外来插件的功能区块声明：声明了 zone 或 bottom_bar 插槽才成为区块模块。 */
    fun pluginModule(plugin: InstalledPlugin): ZoneModuleDecl? {
        val m = plugin.manifest
        val zone = m.zone
        val bottomSlot = m.slots.firstOrNull { it.slot == "bottom_bar" }
        if (zone == null && bottomSlot == null) return null
        val title = zone?.title ?: bottomSlot!!.title
        return ZoneModuleDecl(
            zoneId = zone?.id ?: m.id,
            ownerId = m.id,
            title = title,
            icon = zone?.icon ?: bottomSlot!!.icon,
            // 插件区块排在内置之后、设置之前；同 order 按标题稳定排序。
            order = 50 + (zone?.order ?: bottomSlot!!.order).coerceIn(0, 39),
            kind = ZoneModuleKind.PLUGIN, form = ZoneModuleForm.DECLARATIVE_SCRIPT,
            version = m.version,
            permissions = YzPluginManifestRules.effectivePermissions(m),
            capabilities = m.capabilities,
            // 插件页当前是单页页面描述：底栏只摆真实的「区块首页」一键，
            // 不摆假页签凑数；宿主补「返回主页」。页面描述支持多页后
            // 再按声明扩页签（登记缺失，不冒充键数已一致）。
            bottomTabs = listOf(ZoneBottomTab(title, zone?.icon ?: bottomSlot!!.icon)),
            canDisable = true,
            reducesPackageOnRemove = true,
        )
    }

    /**
     * 同一注册表：内置七键 + 外来插件区块，按 order→标题排序。
     * disabledBuiltin 为底栏功能启用开关的停用集（hidden_nav）：
     * 阅读/直播/音乐/导入源/海阔 canDisable=true，停用即摘根底栏键；
     * 主页/设置恒启用。
     */
    fun registry(
        appVersion: String,
        disabledBuiltin: Set<String>,
        plugins: List<InstalledPlugin>,
    ): List<ZoneModuleState> {
        val builtin = builtinModules(appVersion).map { decl ->
            ZoneModuleState(decl, enabled = !decl.canDisable || decl.zoneId !in disabledBuiltin)
        }
        val pluginStates = plugins.mapNotNull { plugin ->
            pluginModule(plugin)?.let { ZoneModuleState(it, plugin.enabled) }
        }
        return (builtin + pluginStates).sortedWith(
            compareBy({ it.decl.order }, { it.decl.title }, { it.decl.zoneId }))
    }

    /** 根底栏可见键（序同 NavTabs.ALL，停用摘键）；插件区块走附加项限额。 */
    fun rootBarKeys(states: List<ZoneModuleState>): List<String> =
        states.filter { it.enabled && it.decl.kind != ZoneModuleKind.PLUGIN }
            .sortedBy { it.decl.order }
            .map { it.decl.zoneId }

    /** 根底栏插件区块附加项（启用才出现，套 bottom_bar 限额，与 PluginSlots 同口径）。 */
    fun pluginBarModules(states: List<ZoneModuleState>): List<ZoneModuleState> =
        states.filter { it.enabled && it.decl.kind == ZoneModuleKind.PLUGIN }
            .take(PluginSlots.SLOT_LIMITS["bottom_bar"] ?: 2)

    /** 区块内完整底栏：页签 + 统一「返回主页」末位（优化36）。 */
    fun bottomBarTabs(decl: ZoneModuleDecl): List<ZoneBottomTab> =
        if (decl.bottomTabs.isEmpty()) emptyList()
        else decl.bottomTabs + ZoneBottomTab(RETURN_HOME_TITLE, "arrow")

    /** 底栏口径核对：内置功能区块键数（含返回主页）在目标区间且末位返回主页。 */
    fun bottomBarCompliant(decl: ZoneModuleDecl): Boolean {
        val tabs = bottomBarTabs(decl)
        return tabs.size in BOTTOM_TAB_COUNT_RANGE &&
            tabs.lastOrNull()?.title == RETURN_HOME_TITLE
    }

    fun kindLabel(kind: ZoneModuleKind): String = when (kind) {
        ZoneModuleKind.HOST_CORE -> "宿主核心 · 不可卸"
        ZoneModuleKind.BUILTIN -> "内置区块 · 原生直达"
        ZoneModuleKind.PLUGIN -> "插件区块 · 声明式/脚本式"
    }

    /** 停用说明文案（管理页明示，如实区分包体积与数据去向）。 */
    fun disableNote(decl: ZoneModuleDecl): String = when (decl.kind) {
        ZoneModuleKind.HOST_CORE -> "宿主核心常驻，停用会把自己锁在外面，故不可停用"
        ZoneModuleKind.BUILTIN ->
            "原生区块可在底栏功能启用开关停用摘键，数据保留；代码随包"
        ZoneModuleKind.PLUGIN ->
            "停用摘入口，脚本与数据保留、再启用装回；卸载才删脚本与私有数据"
    }
}
