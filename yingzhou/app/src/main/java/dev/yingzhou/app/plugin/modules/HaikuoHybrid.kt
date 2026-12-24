package dev.yingzhou.app.plugin.modules

// 作者：无聊
// P0-5 路D：海阔小程序混合形态（纯逻辑，未接线）。
// 依据：总案第 6 节裁决——主推混合形态：一个海阔引擎插件承载运行时、
// 每个小程序以独立插件清单/独立入口安装管理，引擎只装一次、
// 小程序装一个多一个；report-E C2/C6（底栏统一返回主页、打开中停用失效）。
//
// 铁律：引擎不可见为业务区块（无 zone、无底栏入口）；小程序各自独立清单、
// 独立启停；首次装小程序自动引导装引擎；引擎与小程序各自更新、版本协商；
// 清单级权限 + 引擎内沙箱双隔离；海阔规则无 Java 加密约束继续遵守。

/** 海阔引擎插件描述：只承载运行时，不带来任何业务区块。 */
data class HaikuoEngineDescriptor(
    val pluginId: String = ENGINE_PLUGIN_ID,
    val manifestType: String = "haikuo_engine",
    /** 引擎不可见为业务区块：恒 false，校验钉死。 */
    val visibleAsZone: Boolean = false,
    val zoneId: String? = null,
    val capabilities: Set<String> = setOf("haikuo_runtime"),
    val permissions: Set<String> = setOf("network", "storage"),
) {
    companion object {
        const val ENGINE_PLUGIN_ID = "com.yingzhou.haikuo.engine"
    }
}

/** 一个海阔小程序 = 一份独立插件清单 + 独立入口 + 独立启停。 */
data class HaikuoMiniProgramDescriptor(
    val pluginId: String,
    val title: String,
    val manifestType: String = "haikuo",
    val mediaKinds: List<String>,
    val zoneId: String,
    val zoneTitle: String,
    val zoneIcon: String = "plug",
    val zoneOrder: Int = 60,
    /** 依赖的引擎版本区间：min 必填，max=0 表示不限。 */
    val engineVersionMin: Int,
    val engineVersionMax: Int = 0,
    val permissions: Set<String>,
    val networkDomains: List<String> = emptyList(),
    /** 小程序规则入口（rule.json/规则代码），与清单同包交付。 */
    val ruleEntry: String = "rule.json",
    /** 小程序内底栏页签（不含返回主页，宿主统一追加）。 */
    val bottomTabs: List<String> = listOf("首页", "分类", "收藏"),
) {
    val fullBottomTabs: List<String>
        get() = bottomTabs + ModuleZoneBottomBarSpec.RETURN_HOME_TITLE
}

/** 引擎/小程序安装与版本协商裁决。 */
enum class HaikuoInstallDecision {
    /** 引擎已装且版本兼容，可直接装/开小程序。 */
    READY,

    /** 首次装小程序但引擎未装：自动引导装引擎，装完继续原小程序安装不丢失。 */
    GUIDE_INSTALL_ENGINE_FIRST,

    /** 引擎太旧：先升级引擎再装/开小程序。 */
    UPGRADE_ENGINE_FIRST,

    /** 引擎太新超出小程序声明上限：需小程序更新适配，不静默硬跑。 */
    MINI_NEEDS_UPDATE_FOR_ENGINE,

    /** 引擎已装但被停用：提示启用引擎，小程序入口同步隐藏。 */
    ENGINE_DISABLED,
}

object HaikuoHybridRules {

    val engine = HaikuoEngineDescriptor()

    /**
     * 版本协商：引擎与小程序各自更新，靠声明区间协商。
     * engineVersionCode=null 表示引擎未装。
     */
    fun negotiate(
        mini: HaikuoMiniProgramDescriptor,
        engineVersionCode: Int?,
        engineEnabled: Boolean,
    ): HaikuoInstallDecision = when {
        engineVersionCode == null -> HaikuoInstallDecision.GUIDE_INSTALL_ENGINE_FIRST
        !engineEnabled -> HaikuoInstallDecision.ENGINE_DISABLED
        engineVersionCode < mini.engineVersionMin ->
            HaikuoInstallDecision.UPGRADE_ENGINE_FIRST
        mini.engineVersionMax > 0 && engineVersionCode > mini.engineVersionMax ->
            HaikuoInstallDecision.MINI_NEEDS_UPDATE_FOR_ENGINE
        else -> HaikuoInstallDecision.READY
    }

    /** 小程序入口是否可见：小程序已装已启用 + 引擎协商 READY 才出现。 */
    fun miniEntryVisible(
        mini: HaikuoMiniProgramDescriptor,
        miniInstalled: Boolean,
        miniEnabled: Boolean,
        engineVersionCode: Int?,
        engineEnabled: Boolean,
    ): Boolean = miniInstalled && miniEnabled &&
        negotiate(mini, engineVersionCode, engineEnabled) == HaikuoInstallDecision.READY

    /** 引擎入口恒不可见：不进底栏、不进首页区块，只在插件中心管理。 */
    fun engineEntryVisible(): Boolean = false

    /**
     * 双隔离权限：有效权限 = 小程序清单声明 ∩ 引擎放行 ∩ 宿主允许。
     * 任一层没放行即没有；引擎自身权限不自动转给小程序。
     */
    fun effectivePermissions(
        mini: HaikuoMiniProgramDescriptor,
        engineGranted: Set<String>,
        hostAllowed: Set<String>,
    ): Set<String> = mini.permissions intersect engineGranted intersect hostAllowed

    /**
     * 网络域名双白名单：域名须同时命中小程序清单 networkDomains
     * 与引擎/宿主放行域名（支持 *.example.com 通配一段）。
     */
    fun networkAllowed(
        mini: HaikuoMiniProgramDescriptor,
        hostGrantedDomains: List<String>,
        domain: String,
    ): Boolean {
        if ("network" !in mini.permissions) return false
        return domainMatchesAny(domain, mini.networkDomains) &&
            domainMatchesAny(domain, hostGrantedDomains)
    }

    private fun domainMatchesAny(domain: String, patterns: List<String>): Boolean =
        patterns.any { pattern ->
            when {
                pattern == domain -> true
                pattern.startsWith("*.") -> {
                    val suffix = pattern.removePrefix("*")
                    domain.endsWith(suffix) &&
                        domain.removeSuffix(suffix).let { it.isNotBlank() && '.' !in it }
                }
                else -> false
            }
        }

    /** 引擎内沙箱存储命名空间：每小程序独立，互不可读、也读不到引擎自身存储。 */
    fun storageNamespace(miniPluginId: String): String = "haikuo:$miniPluginId"

    fun canAccessStorage(requesterPluginId: String, namespace: String): Boolean =
        namespace == storageNamespace(requesterPluginId)

    /** 宿主接口映射（总案第 6 节）：海阔能力一律映射到宿主原生面。 */
    enum class HaikuoHostMapping(
        val haikuoCapability: String,
        val hostSurface: String,
        val requiredPermission: String?,
    ) {
        LIST("列表", "宿主原生列表", null),
        DETAIL("详情", "宿主原生详情", null),
        SEARCH("搜索", "宿主搜索源插槽 search_source", null),
        PLAY("播放", "宿主原生播放器", "playback"),
        FAVORITE("收藏", "宿主收藏身份体系", "library"),
    }

    fun hostMapping(capability: String): HaikuoHostMapping? =
        HaikuoHostMapping.entries.firstOrNull { it.haikuoCapability == capability }

    /**
     * 未映射能力明确报错、不静默失败：返回错误文案，已映射返回 null。
     * 海阔规则里的 Java 加密类调用属此类（无 Java 加密约束继续遵守）。
     */
    fun unsupportedCapabilityError(capability: String): String? =
        if (hostMapping(capability) != null) null
        else "海阔能力「$capability」无宿主映射，已明确拒绝，不静默跳过"

    /** 打开中停用的失效步骤（report-E C6）：顺序不可乱，终点回主页+提示。 */
    enum class HaikuoDisableStep {
        INVALIDATE_SESSION,   // 失效当前会话
        CANCEL_REQUESTS,      // 取消未完成请求
        SAVE_ALLOWED_STATE,   // 保存允许保存的状态（进度/收藏不丢）
        REVOKE_ROUTES,        // 撤销路由与入口
        RETURN_HOME,          // 返回安全的主页
        SHOW_NOTICE,          // 显示提示，不许空白/无限加载
    }

    /** 停用小程序本身：只失效该小程序，其它小程序与引擎不受影响。 */
    fun disableMiniPlan(): List<HaikuoDisableStep> =
        HaikuoDisableStep.entries

    /**
     * 停用引擎：级联失效全部小程序会话与入口（数据保留），
     * 返回受影响小程序 id 列表；再启用引擎后入口按协商结果恢复。
     */
    fun disableEngineCascade(
        installedMinis: List<HaikuoMiniProgramDescriptor>,
    ): List<String> = installedMinis.map { it.pluginId }

    /** 卸载引擎前裁决：还有小程序依赖时必须先明示，不静默连带删小程序。 */
    fun engineUninstallBlockedBy(
        installedMinis: List<HaikuoMiniProgramDescriptor>,
    ): List<String> = installedMinis.map { it.pluginId }

    fun disableNotice(title: String): String =
        "$title 已停用，已返回主页。重新启用后可以继续使用。"

    /** 引擎/小程序描述符自检，返回错误列表，空=合格。 */
    fun validateEngine(e: HaikuoEngineDescriptor): List<String> {
        val errors = mutableListOf<String>()
        if (e.visibleAsZone || e.zoneId != null)
            errors += "海阔引擎不可见为业务区块，不得声明 zone"
        if (e.manifestType != "haikuo_engine") errors += "引擎 type 须为 haikuo_engine"
        return errors
    }

    fun validateMini(m: HaikuoMiniProgramDescriptor): List<String> {
        val errors = mutableListOf<String>()
        if (m.manifestType != "haikuo") errors += "小程序 type 须为 haikuo"
        if (m.mediaKinds.isEmpty()) errors += "小程序 mediaKinds 不能为空"
        if (m.zoneId.isBlank() || m.zoneTitle.isBlank())
            errors += "小程序必须有独立 zone 入口"
        if (m.pluginId == HaikuoEngineDescriptor.ENGINE_PLUGIN_ID)
            errors += "小程序 id 不得与引擎 id 相同"
        if (m.engineVersionMin < 1) errors += "小程序必须声明引擎最低版本"
        if (m.engineVersionMax in 1 until m.engineVersionMin)
            errors += "引擎版本上限不得小于下限"
        if (m.ruleEntry.isBlank()) errors += "小程序必须声明规则入口"
        if (ModuleZoneBottomBarSpec.RETURN_HOME_TITLE in m.bottomTabs)
            errors += "小程序不得自声明返回主页页签"
        if (m.fullBottomTabs.lastOrNull() != ModuleZoneBottomBarSpec.RETURN_HOME_TITLE)
            errors += "小程序底栏末位必须是返回主页"
        if ("network" !in m.permissions && m.networkDomains.isNotEmpty())
            errors += "声明 networkDomains 必须同时声明 network 权限"
        return errors
    }
}
