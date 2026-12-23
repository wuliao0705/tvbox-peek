package dev.yingzhou.app.plugin

// 作者：无聊
// 优化40 全 App 插件化重做口径：全部方面插件化（含导入源、播放器
// 等），宿主只留核心。本表是代码内状态单源：每个方面现在是什么
// 形态、靠哪些扩展点长出来、还没插件化的理由是什么。插件中心后
// 续可直接渲染本表；报告与规格文档与此表同口径，不各说各话。
//
// 宿主核心只留：导航壳/底栏渲染、插件中心与安装器、沙箱运行时与
// 权限/签名/共享事件总线、播放服务与内核宿主、存储与安全。其余
// 方面一律走区块插件/扩展点/数据包/按需模块，玩功能靠插件长。

enum class PluginAspectStatus {
    /** 宿主核心：不可卸，卸了把自己锁在外面或失去安全边界。 */
    HOST_CORE,
    /** 内置区块：同注册表可启停摘入口，代码随包（不减包体积）。 */
    BUILTIN_ZONE,
    /** 已插件化：外来插件/数据包可装可卸可更新。 */
    PLUGIN,
    /** 扩展点已备：插件可挂入扩展，内置实现仍随包。 */
    EXTENSION_READY,
    /** 按需模块地基：索引/校验/变体已备，真下载加载未接。 */
    MODULE_FOUNDATION,
}

data class PluginAspect(
    val id: String,
    val title: String,
    val status: PluginAspectStatus,
    /** 靠哪些扩展点/机制长出来（插槽名或机制名）。 */
    val extensionPoints: List<String>,
    /** 剩余非插件理由；已插件化为空串。 */
    val nonPluginReason: String = "",
)

object PluginAspects {
    val ALL: List<PluginAspect> = listOf(
        // ---- 宿主核心（只留这些）----
        PluginAspect("host_shell", "导航壳与底栏渲染",
            PluginAspectStatus.HOST_CORE, listOf("bottom_bar"),
            "所有区块/插件的挂载面，卸了无处挂载"),
        PluginAspect("plugin_center", "插件中心与安装器",
            PluginAspectStatus.HOST_CORE, listOf("settings"),
            "装卸/启停/更新/回退的入口，卸了无法再装回"),
        PluginAspect("sandbox", "沙箱运行时与权限/签名/事件总线",
            PluginAspectStatus.HOST_CORE, listOf("inter_plugin"),
            "插件安全边界本身，不能由插件提供"),
        PluginAspect("playback_service", "播放服务与内核宿主",
            PluginAspectStatus.HOST_CORE, listOf("player_action"),
            "后台播放/媒体会话/内核生命周期须宿主持有"),
        PluginAspect("storage_security", "存储与密钥安全",
            PluginAspectStatus.HOST_CORE, emptyList(),
            "私有数据与 secret 的保管边界，不能外包给插件"),
        // ---- 内置区块（同注册表可启停）----
        PluginAspect("import_source", "导入源（短剧工作区）",
            PluginAspectStatus.BUILTIN_ZONE, listOf("bottom_bar", "search_source"),
            "区块代码随包；其内容源已插件化（接口/站点包、py/jar 源导入）"),
        PluginAspect("live", "直播", PluginAspectStatus.BUILTIN_ZONE,
            listOf("bottom_bar"), "区块代码随包；频道源为数据导入"),
        PluginAspect("reading", "阅读", PluginAspectStatus.BUILTIN_ZONE,
            listOf("bottom_bar"), "Archive 原生模块随包；书源已插件化导入"),
        PluginAspect("music", "听歌", PluginAspectStatus.BUILTIN_ZONE,
            listOf("bottom_bar"), "区块代码随包；音源脚本已插件化"),
        // ---- 已插件化 ----
        PluginAspect("interface_site", "接口/站点包",
            PluginAspectStatus.PLUGIN, listOf("search_source")),
        PluginAspect("content_source", "视频/漫画/小说/听书取流源",
            PluginAspectStatus.PLUGIN, listOf("search_source", "home_shelf")),
        PluginAspect("feature_zone", "新功能区块（如阅读/玩功能区块）",
            PluginAspectStatus.PLUGIN, listOf("bottom_bar", "home_card")),
        PluginAspect("theme", "主题包", PluginAspectStatus.PLUGIN,
            listOf("settings")),
        PluginAspect("book_music_source", "书源/音源脚本",
            PluginAspectStatus.PLUGIN, listOf("search_source")),
        // ---- 扩展点已备（插件可扩展，内置仍随包）----
        PluginAspect("home_shelf_play", "首页货架与玩功能",
            PluginAspectStatus.EXTENSION_READY,
            listOf("home_shelf", "home_card", "player_action", "detail_action"),
            "玩法不内置堆：新玩法以插件挂货架/播放/详情长出来"),
        PluginAspect("detail", "详情页动作", PluginAspectStatus.EXTENSION_READY,
            listOf("detail_action"), "详情骨架随包，动作可由插件扩展"),
        PluginAspect("search", "搜索来源", PluginAspectStatus.EXTENSION_READY,
            listOf("search_source"), "聚合搜索骨架随包，来源可由插件扩展"),
        PluginAspect("settings_items", "设置项", PluginAspectStatus.EXTENSION_READY,
            listOf("settings"), "设置壳为宿主核心，条目可由插件扩展"),
        PluginAspect("danmaku", "弹幕", PluginAspectStatus.EXTENSION_READY,
            listOf("player_action"),
            "弹幕渲染与时序随播放器；弹幕源配置导入，插件可挂播放动作扩展"),
        PluginAspect("recommend", "推荐/TMDB 资料",
            PluginAspectStatus.EXTENSION_READY, listOf("home_shelf", "detail_action"),
            "资料匹配管线随包；推荐货架/详情动作可由插件扩展"),
        // ---- 按需模块地基（原生件）----
        PluginAspect("player_kernel", "播放器内核（Exo/IJK/MPV）",
            PluginAspectStatus.MODULE_FOUNDATION, listOf("player_action"),
            "已注册为内核插件（KernelPlugins）：中心同表启停/选首选，" +
                "选择与回退链走注册表，Exo 宿主核心不可停；原生 .so 仍随包、" +
                "不能脚本化裸跑，真拆包走按需模块索引+sha256+验签，下载未接"),
        PluginAspect("runtime_module", "运行时/功能原生模块",
            PluginAspectStatus.MODULE_FOUNDATION, emptyList(),
            "同上：ModuleCatalog 地基已备，未验签索引不得自动下载"),
    )

    fun byStatus(status: PluginAspectStatus): List<PluginAspect> =
        ALL.filter { it.status == status }

    /** 非宿主核心方面都必须有扩展点或明确的非插件理由，不许无主地带。 */
    fun uncovered(): List<PluginAspect> = ALL.filter {
        it.status != PluginAspectStatus.HOST_CORE &&
            it.extensionPoints.isEmpty() && it.nonPluginReason.isBlank()
    }
}
