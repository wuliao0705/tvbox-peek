package dev.yingzhou.app.plugin

// 作者：无聊
// P0-1 最小宿主边界契约（插件化大升级总案第 1、2 节）：
// 宿主只保留七组职责，业务全部退出宿主、以插件长出来。本文件是纯
// Kotlin 契约层（无 Android 依赖、不接线）：七职责清单、职责归属
// 判定、业务/内容源/辅助插件分类、插件不得越界冒充宿主的校验。
// 空宿主可见面判定见 EmptyHost，安装链路见 InstallPipeline。
//
// 与现有规则的分工：清单字段合法性归 YzPluginManifestRules，跨边界
// 兼容（API/ABI/依赖）归 PluginBoundaryRules，区块注册表归
// ZoneModules；本文件只回答「这件事该归宿主还是插件」与「这个插件
// 是不是业务插件」。三条假插件化（入口开关/只装数据源/网页套壳）
// 在此口径下都不算业务插件化：没装业务插件就没有对应业务面。

/** 宿主保留的七组职责（总案第 2 节，顺序固定，勿增删）。 */
enum class HostDuty(val label: String, val retained: List<String>) {
    NAVIGATION("导航与底栏框架", listOf("根底栏框架", "区块切换", "返回主页", "深链路由")),
    PLUGIN_CENTER("插件中心与生命周期", listOf("导入", "启停", "卸载", "更新", "权限确认")),
    SANDBOX("沙箱运行时", listOf("脚本隔离", "调用超时与并发上限", "崩溃隔离", "自动停用")),
    RENDER_DESIGN("原生渲染与设计系统", listOf("页面描述渲染", "主题变量", "列表与货架组件", "文本布局")),
    PLAYBACK_KERNEL("原生播放器内核", listOf("IJK/MPV/Media3 引擎", "首帧与起播", "音频播放与锁屏通知")),
    CONTROLLED_IO("受控存储与网络", listOf("插件私有 KV", "域名白名单网络", "收藏与历史身份", "文件选择")),
    PERMISSION_SECURITY("权限与安全", listOf("权限声明与确认", "签名信任档", "哈希校验", "危险权限明示")),
}

/** 一件事的归属：宿主保留 / 业务插件 / 内容源插件 / 辅助插件。 */
enum class BoundaryOwner { HOST, BUSINESS_PLUGIN, CONTENT_SOURCE_PLUGIN, AUXILIARY_PLUGIN }

/** 插件在三层结构（宿主能力层→业务插件层→内容源插件层）中的层位。 */
enum class PluginLayer { BUSINESS, CONTENT_SOURCE, AUXILIARY }

object HostBoundary {

    /** 七职责固定清单：恰好七组，顺序即总案顺序。 */
    val duties: List<HostDuty> = HostDuty.entries

    /**
     * 必须退出宿主、只能以插件长出来的业务域（总案第 2 节）。
     * key 为稳定机器码，value 为展示名；宿主代码里出现这些业务的
     * 写死界面即违反最小宿主边界（内置区块迁移期除外，见 EmptyHost
     * 的 builtinBusinessZones 入参口径）。
     */
    val BUSINESS_DOMAINS: Map<String, String> = linkedMapOf(
        "reading" to "阅读",
        "live" to "直播",
        "music" to "音乐",
        "shortdrama" to "短剧",
        "comic" to "漫画",
        "podcast" to "播客",
        "audiobook" to "有声书",
        "interface_sites" to "接口站点",
        "theme" to "主题",
        "haikuo" to "海阔小程序",
        "playground" to "玩法",
    )

    /** 宿主保留面 id：插件区块/入口不得冒名（在 RESERVED_ZONE_IDS 之外补插件中心）。 */
    val HOST_SURFACE_IDS: Set<String> =
        YzPluginManifestRules.RESERVED_ZONE_IDS + PluginCenterRules.ZONE_ID + "plugin_center"

    /**
     * 播放器边界（总案第 2 节）：底层引擎留宿主保首帧与不卡，
     * 策略层走插件。不得把引擎脚本化换「全插件」名义。
     */
    val PLAYBACK_HOST_PARTS: Set<String> = setOf("engine", "decoder", "first_frame", "audio_output")
    val PLAYBACK_PLUGIN_PARTS: Set<String> =
        setOf("strategy", "danmaku", "subtitle", "skip_segment", "stream_resolve", "quality_select")

    fun playbackOwner(part: String): BoundaryOwner? = when (part.trim().lowercase()) {
        in PLAYBACK_HOST_PARTS -> BoundaryOwner.HOST
        in PLAYBACK_PLUGIN_PARTS -> BoundaryOwner.BUSINESS_PLUGIN
        else -> null
    }

    /** 业务域归属：业务域恒归插件；七职责机器码归宿主；未知返回 null 不猜。 */
    fun ownerOf(domain: String): BoundaryOwner? {
        val key = domain.trim().lowercase()
        if (key in BUSINESS_DOMAINS) return BoundaryOwner.BUSINESS_PLUGIN
        if (duties.any { it.name.lowercase() == key }) return BoundaryOwner.HOST
        return null
    }

    /**
     * 插件层位判定（只看清单声明，不看启用状态）：
     * - 接口/站点包（type=INTERFACE）是内容源层：只供数据、不带业务界面；
     * - 声明了 zone / bottom_bar 区块，或类型本身是完整业务
     *   （feature 与各媒体业务类型），是业务层：装上多一个完整区块；
     * - 其余（工具、玩法辅助等不带区块）是辅助层。
     * 注意假插件化二：只装内容源不等于装了业务，内容源插件不计入
     * 「业务插件」——没装阅读业务插件时，装十个书源也没有阅读区块。
     */
    fun layerOf(manifest: YzPluginManifest): PluginLayer = when {
        manifest.type == YzPluginType.INTERFACE -> PluginLayer.CONTENT_SOURCE
        manifest.zone != null -> PluginLayer.BUSINESS
        manifest.slots.any { it.slot == "bottom_bar" } -> PluginLayer.BUSINESS
        manifest.type?.let { it in BUSINESS_TYPES } == true -> PluginLayer.BUSINESS
        else -> PluginLayer.AUXILIARY
    }

    private val BUSINESS_TYPES: Set<YzPluginType> = setOf(
        YzPluginType.FEATURE, YzPluginType.VIDEO, YzPluginType.SHORTDRAMA,
        YzPluginType.COMIC, YzPluginType.LIVE, YzPluginType.MUSIC,
        YzPluginType.NOVEL, YzPluginType.AUDIOBOOK, YzPluginType.SLEEP,
    )

    fun isBusinessPlugin(manifest: YzPluginManifest): Boolean =
        layerOf(manifest) == PluginLayer.BUSINESS

    /** 已启用业务插件（空宿主判定的核心输入，停用的不产生任何业务面）。 */
    fun enabledBusinessPlugins(plugins: List<InstalledPlugin>): List<InstalledPlugin> =
        plugins.filter { it.enabled && isBusinessPlugin(it.manifest) }

    /**
     * 插件越界校验：插件不得冒充宿主面、不得自带原生引擎、不得声明
     * 宿主未开放的权限/插槽。返回违规说明列表，空=不越界。
     * 字段级合法性仍归 YzPluginManifestRules.validate，本函数只查边界。
     */
    fun boundaryViolations(manifest: YzPluginManifest): List<String> {
        val violations = mutableListOf<String>()
        manifest.zone?.let { zone ->
            if (zone.id in HOST_SURFACE_IDS)
                violations += "区块 id ${zone.id} 是宿主保留面，插件不得冒名顶替"
        }
        manifest.slots.forEach { slot ->
            if (slot.slot !in YzPluginManifestRules.KNOWN_SLOTS)
                violations += "插槽 ${slot.slot} 不在宿主开放清单内"
            if (slot.title == ZoneModules.RETURN_HOME_TITLE)
                violations += "插槽标题不得冒用宿主统一的「${ZoneModules.RETURN_HOME_TITLE}」"
        }
        val unknownPerms = manifest.permissions - YzPluginManifestRules.KNOWN_PERMISSIONS
        if (unknownPerms.isNotEmpty())
            violations += "权限 ${unknownPerms.sorted().joinToString()} 不在宿主受控清单内，插件拿不到系统权限"
        val entry = manifest.entry.lowercase()
        if (entry.endsWith(".dex") || entry.endsWith(".so") || entry.endsWith(".apk"))
            violations += "入口不得是原生代码（dex/.so/apk）：不裸跑原生代码，播放引擎留宿主"
        if (manifest.type == YzPluginType.INTERFACE && manifest.zone != null)
            violations += "内容源插件（接口/站点包）不带来业务区块，不能声明 zone"
        return violations
    }

    fun respectsBoundary(manifest: YzPluginManifest): Boolean =
        boundaryViolations(manifest).isEmpty()

    /**
     * 真插件化验收口径（总案第 1 节）机器可查部分：业务面必须完全
     * 由已启用业务插件驱动——有业务面却无对应已启用业务插件（且非
     * 迁移期内置区块）即假插件化。完整可见面推导见 EmptyHost。
     */
    fun isFakePluginization(
        visibleBusinessZoneIds: Set<String>,
        plugins: List<InstalledPlugin>,
        builtinBusinessZoneIds: Set<String> = emptySet(),
    ): Boolean {
        val pluginZoneIds = enabledBusinessPlugins(plugins).mapNotNull { plugin ->
            plugin.manifest.zone?.id
                ?: plugin.manifest.slots.firstOrNull { it.slot == "bottom_bar" }
                    ?.let { plugin.manifest.id }
        }.toSet()
        return visibleBusinessZoneIds.any { it !in pluginZoneIds && it !in builtinBusinessZoneIds }
    }
}
