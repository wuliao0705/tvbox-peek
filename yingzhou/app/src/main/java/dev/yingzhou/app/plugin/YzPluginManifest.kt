package dev.yingzhou.app.plugin

// 作者：无聊
// 映舟插件清单规范 yz-plugin v1：借鉴 JieBuDiao idj1 的 manifest+单脚本思路（GPL 只学架构），
// 统一 TVBox/书源/音源/助眠/视频插件的身份、类型、能力与完整性校验。

enum class YzPluginType { VIDEO, SHORTDRAMA, COMIC, LIVE, MUSIC, NOVEL, AUDIOBOOK, SLEEP, TOOL, FEATURE, INTERFACE }

/** UI 插槽声明（优化25）：插件把入口挂到宿主的哪个位置。 */
data class PluginSlotDecl(val slot: String, val title: String, val icon: String = "plug", val order: Int = 100)

/**
 * 优化34 功能区块声明：插件带来一个 App 原本没有的新区块（如阅读区块），
 * 宿主动态挂到底栏（计入 bottom_bar 限额 2），点按调 open() 渲染插件页。
 * 与 slots.bottom_bar 二选一即可；都声明时以 slots 为准不重复挂载。
 */
data class PluginZoneDecl(val id: String, val title: String, val icon: String = "plug", val order: Int = 100)

/**
 * 接口/站点包声明（插件模式扩围）：插件带来的不是代码区块而是一份接口配置。
 * kind=interface 整接口（configUrl 拉取或 entry=config.json 内嵌 TVBox 配置）；
 * kind=site 站点包（同上，但 siteKeys 只挑其中几个站点，空=全部）。
 * 启用后由 InterfacePluginBridge 同步进订阅仓，停用/卸载即摘除，
 * 站点随之不出现在站点列表与搜索；接口管理/历史回滚仍走订阅仓同一链路。
 */
data class PluginContentDecl(
    val kind: String = "interface",
    /** 接口配置 https 地址；空=用 entry 内嵌的 config.json。 */
    val configUrl: String = "",
    /** 只保留这些站点 key（站点包）；空=整接口全部站点。 */
    val siteKeys: List<String> = emptyList(),
    /** 内置预置标记：随包种子安装，用户停用后不被种子逻辑重新启用。 */
    val builtin: Boolean = false,
)

data class YzPluginManifest(
    val schema: Int = 1,
    val id: String = "",
    val name: String = "",
    val version: String = "",
    /** 升级判定优先看 versionCode（学 ant-video 小程序）；0=未声明，回落 semver。 */
    val versionCode: Int = 0,
    val author: String = "",
    val type: YzPluginType? = null,
    val minAppVersion: String = "",
    val entry: String = "main.js",
    val capabilities: Set<String> = emptySet(),
    val homeGroup: String = "",
    val settingKeys: List<String> = emptyList(),
    val secretKeys: List<String> = emptyList(),
    val updateUrl: String = "",
    val integrity: Map<String, String> = emptyMap(),
    // 优化25 自由插件地基：能力权限与 UI 插槽声明。旧包无此字段=遗留包，
    // 运行时按 network+storage 兼容（UI 明示），新包必须显式声明。
    val description: String = "",
    val permissions: Set<String> = emptySet(),
    val networkDomains: List<String> = emptyList(),
    val slots: List<PluginSlotDecl> = emptyList(),
    /** 优化34 功能区块（新底栏区块）；null=不带来新区块。 */
    val zone: PluginZoneDecl? = null,
    /** 签名预留位（base64），本轮不验签、只透传保存，规格见插件系统规格文档。 */
    val signature: String = "",
    /** 接口/站点包内容声明；null=普通插件。type=INTERFACE 时必填。 */
    val content: PluginContentDecl? = null,
    // 扩展点注册：插件间数据与事件声明。须同时声明 inter_plugin 权限；
    // sharedKeys 是可读写的共享键白名单（写者为属主，他人只读），
    // publishes/subscribes 是事件主题白名单（订阅须实现 on_event 能力）。
    val sharedKeys: List<String> = emptyList(),
    val publishes: List<String> = emptyList(),
    val subscribes: List<String> = emptyList(),
    // 宿主能力 API 协商（PluginHostApi）：min=硬下限（高于宿主拒装明示），
    // max=插件认的上限（0=不限；低于宿主时按旧版暴露能力真降级），
    // hostCapabilities=声明想用的宿主能力（未知项不拒装，supports=false）。
    val hostApiMin: Int = 1,
    val hostApiMax: Int = 0,
    val hostCapabilities: List<String> = emptyList(),
    // 数据型载荷插件（旧格式转换落盘，见 InstallCoordinator）：entry 是
    // 数据原文（书源/海阔规则/主题 JSON）而非脚本，由对应引擎/同步桥
    // 解释，不进脚本沙箱。空=普通脚本插件；非空须为 DATA_KINDS 之一。
    val dataKind: String = "",
)

object YzPluginManifestRules {
    private val ID_RE = Regex("""^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$""")
    private val VERSION_RE = Regex("""^\d+\.\d+\.\d+$""")
    private val GROUP_RE = Regex("""^[a-z0-9_-]{1,32}$""")
    private val ZONE_ID_RE = Regex("^[a-z][a-z0-9_-]{1,31}$")
    /** 内置区块 id，插件区块不得冒名顶替。 */
    val RESERVED_ZONE_IDS = setOf("home", "drama", "live", "reading", "music", "settings", "search")
    private val DOMAIN_RE = Regex("""^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$""")

    /** 受控能力权限：宿主只开放这些，插件拿不到系统权限。 */
    val KNOWN_PERMISSIONS = setOf("network", "storage", "playback", "reading", "notify",
        "inter_plugin", "library", "download", "theme")
    /** 危险权限：安装时逐项明示确认（library 能读观看历史、download 落文件）。 */
    val DANGEROUS_PERMISSIONS = setOf("network", "notify", "inter_plugin", "library", "download")
    val KNOWN_SLOTS = setOf("bottom_bar", "home_card", "home_shelf", "settings",
        "detail_action", "player_action", "search_source")
    /** 数据型载荷种类：entry 为数据原文，启用后由同步桥落进对应仓。 */
    val DATA_KINDS = setOf("book_source", "haikuo_rule", "theme")
    fun isDataPayload(m: YzPluginManifest): Boolean = m.dataKind in DATA_KINDS

    fun permissionLabel(p: String): String = when (p) {
        "network" -> "访问网络（仅声明域名）"; "storage" -> "插件私有存储"
        "playback" -> "调用播放"; "reading" -> "调用阅读"; "notify" -> "发送通知"
        "inter_plugin" -> "插件间共享数据与事件"
        "library" -> "读取/修改收藏与观看历史"; "download" -> "下载文件到本机"
        "theme" -> "读取与切换主题"
        else -> p
    }
    fun slotLabel(slot: String): String = when (slot) {
        "bottom_bar" -> "底栏区块"; "home_card" -> "首页卡片"; "home_shelf" -> "首页货架"
        "settings" -> "设置项"; "detail_action" -> "详情动作"
        "player_action" -> "播放器功能"; "search_source" -> "搜索来源"; else -> slot
    }
    /** 实际生效权限：旧包未声明按遗留兼容 network+storage。 */
    fun effectivePermissions(m: YzPluginManifest): Set<String> =
        if (m.permissions.isEmpty()) setOf("network", "storage") else m.permissions

    /** 各类型最低能力：缺了装了也用不了，直接拒装并说明。 */
    fun requiredCapabilities(type: YzPluginType): Set<String> = when (type) {
        YzPluginType.VIDEO, YzPluginType.SHORTDRAMA, YzPluginType.LIVE ->
            setOf("detail", "play")
        YzPluginType.COMIC -> setOf("detail", "pages")
        YzPluginType.NOVEL -> setOf("detail", "chapters", "content")
        YzPluginType.MUSIC, YzPluginType.AUDIOBOOK, YzPluginType.SLEEP ->
            setOf("search", "play")
        // 功能型插件（如阅读插件）：宿主点插槽入口时调 open() 拿页面描述。
        YzPluginType.TOOL, YzPluginType.FEATURE -> setOf("open")
        // 接口/站点包是数据插件：不跑脚本、无最低能力，内容在 content 声明。
        YzPluginType.INTERFACE -> emptySet()
    }

    fun validate(m: YzPluginManifest, appVersion: String): List<String> {
        val errors = mutableListOf<String>()
        if (m.schema != 1) errors += "schema 必须为 1"
        if (!ID_RE.matches(m.id)) errors += "id 须为反向域名"
        if (m.name.isBlank()) errors += "name 不能为空"
        if (!VERSION_RE.matches(m.version)) errors += "version 须为 x.y.z"
        if (m.author.isBlank()) errors += "author 不能为空"
        val type = m.type ?: run { errors += "type 未知"; null }
        if (m.entry.isBlank() || '/' in m.entry || '\\' in m.entry ||
            m.entry == "." || m.entry == ".." || m.entry.startsWith("."))
            errors += "entry 须为单文件名"
        // ant-video 2.0.6 小程序加 Python：入口语言由扩展名定，.js 走 Rhino 沙箱、
        // .py 走 Chaquopy 桥；其它扩展名以前能装却必在试运行时炸，现装时明拒。
        if (m.dataKind.isNotBlank() && m.dataKind !in DATA_KINDS)
            errors += "dataKind 未知：${m.dataKind}"
        if (!m.entry.endsWith(".js") && !m.entry.endsWith(".py") &&
            !(type == YzPluginType.INTERFACE && m.entry.endsWith(".json")) &&
            !(isDataPayload(m) && m.entry.endsWith(".json")))
            errors += "entry 须为 .js 或 .py 脚本（接口包/数据型载荷可用 .json）"
        if (isDataPayload(m) && !m.entry.endsWith(".json"))
            errors += "数据型载荷 entry 须为 .json 数据原文"
        if (m.versionCode < 0) errors += "versionCode 须为非负整数"
        if (m.name.length > 40) errors += "name 太长（最多 40 字）"
        if (m.minAppVersion.isNotBlank() && !VERSION_RE.matches(m.minAppVersion))
            errors += "minAppVersion 须为 x.y.z"
        if (m.minAppVersion.isNotBlank() && compareVersion(appVersion, m.minAppVersion) < 0)
            errors += "需要映舟 ${m.minAppVersion} 以上"
        // 数据型载荷由引擎解释原文，不调脚本能力，不套脚本最低能力
        // （如有声书源 type=AUDIOBOOK 却没有 play，规则在阅读引擎里跑）。
        if (type != null && !isDataPayload(m)) {
            val missing = requiredCapabilities(type) - m.capabilities
            if (missing.isNotEmpty()) errors += "缺最低能力: ${missing.joinToString()}"
        }
        if (m.updateUrl.isNotBlank() &&
            (!m.updateUrl.startsWith("https://") || m.updateUrl.length <= 8 ||
                m.updateUrl.any { it.isWhitespace() }))
            errors += "update.url 必须为有效 https 地址"
        if (m.secretKeys.any { it !in m.settingKeys }) errors += "secret 必须是已声明的 setting"
        val unknownPerms = m.permissions - KNOWN_PERMISSIONS
        if (unknownPerms.isNotEmpty()) errors += "未知权限: ${unknownPerms.sorted().joinToString()}"
        if ("network" !in m.permissions && m.networkDomains.isNotEmpty())
            errors += "声明 networkDomains 必须同时声明 network 权限"
        if (m.networkDomains.any { !DOMAIN_RE.matches(it) }) errors += "networkDomains 须为域名"
        if (m.slots.size > 8) errors += "插槽最多 8 个"
        m.slots.forEach { slot ->
            if (slot.slot !in KNOWN_SLOTS) errors += "未知插槽: ${slot.slot}"
            if (slot.title.isBlank() || slot.title.length > 12) errors += "插槽标题须为 1-12 字"
        }
        if (m.slots.map { it.slot }.distinct().size != m.slots.size) errors += "同一插槽只能声明一次"
        // 扩展点能力对齐：声明了宿主位就必须实现宿主会调的能力，
        // 否则装上是点了没反应的假入口，拒装说明。home_shelf 调
        // shelf() 取货架条目，search_source 调 search() 供结果，
        // 其余入口点按调 open()（带宿主上下文）渲染页面描述。
        m.slots.forEach { slot ->
            // 货架/搜索条目点按同样调 open() 打开插件页，故双能力。
            val needs = when (slot.slot) {
                "home_shelf" -> setOf("shelf", "open")
                "search_source" -> setOf("search", "open")
                "bottom_bar", "home_card", "settings", "detail_action",
                "player_action" -> setOf("open")
                else -> emptySet()
            }
            val missing = needs - m.capabilities
            if (missing.isNotEmpty())
                errors += "插槽 ${slot.slot} 必须同时声明 ${missing.sorted().joinToString()} 能力"
        }
        // 插件间数据与事件：声明即须 inter_plugin 权限（安装确认明示），
        // 主题/共享键白名单格式与条数钳制，订阅须有 on_event 处理函数。
        val topicRe = Regex("^[a-z][a-z0-9_-]{1,63}(\\.[a-z0-9_-]{1,32})*$")
        val sharedKeyRe = Regex("^[a-z][a-z0-9_.-]{0,63}$")
        if ((m.sharedKeys.isNotEmpty() || m.publishes.isNotEmpty() ||
                m.subscribes.isNotEmpty()) && "inter_plugin" !in m.permissions)
            errors += "声明共享键/事件主题必须同时声明 inter_plugin 权限"
        if (m.sharedKeys.size > 16 || m.publishes.size > 16 || m.subscribes.size > 16)
            errors += "sharedKeys/publishes/subscribes 各最多 16 个"
        if (m.sharedKeys.any { !sharedKeyRe.matches(it) }) errors += "sharedKeys 须为小写标识键"
        if ((m.publishes + m.subscribes).any { !topicRe.matches(it) })
            errors += "事件主题须为小写标识（可用 . 分段）"
        if (m.sharedKeys.distinct().size != m.sharedKeys.size ||
            m.publishes.distinct().size != m.publishes.size ||
            m.subscribes.distinct().size != m.subscribes.size)
            errors += "sharedKeys/publishes/subscribes 不能重复"
        if (m.subscribes.isNotEmpty() && "on_event" !in m.capabilities)
            errors += "声明 subscribes 必须同时声明 on_event 能力"
        m.zone?.let { zone ->
            if (!ZONE_ID_RE.matches(zone.id)) errors += "zone.id 须为小写字母开头的标识"
            if (zone.id in RESERVED_ZONE_IDS) errors += "zone.id 与内置区块冲突: ${zone.id}"
            if (zone.title.isBlank() || zone.title.length > 12) errors += "区块标题须为 1-12 字"
            // 区块点按走 open() 页面描述；没声明 open 的区块装了点不开，拒装说明。
            if ("open" !in m.capabilities) errors += "声明区块必须同时声明 open 能力"
        }
        if (m.description.length > 200) errors += "description 最多 200 字"
        // 宿主能力 API 协商：min 高于宿主是硬下限，拒装明示（降级版插件
        // 把 min 放低、用 supports 查可选能力）；max<min 是写错；
        // hostCapabilities 未知项不拒装（向前兼容，运行时 supports=false）。
        if (m.hostApiMin < 1) errors += "hostApiMin 须为正整数"
        if (m.hostApiMin > PluginHostApi.VERSION)
            errors += "需要宿主能力 API v${m.hostApiMin}，当前映舟支持 " +
                "v${PluginHostApi.VERSION}，请升级映舟或安装降级版插件"
        if (m.hostApiMax < 0 || (m.hostApiMax in 1 until m.hostApiMin))
            errors += "hostApiMax 须为 0（不限）或不小于 hostApiMin"
        if (m.hostCapabilities.size > 32) errors += "hostCapabilities 最多 32 个"
        val hostCapRe = Regex("^[a-z][a-z0-9]*(\\.[a-z][a-zA-Z0-9]*)+$")
        if (m.hostCapabilities.any { !hostCapRe.matches(it) })
            errors += "hostCapabilities 须为点分能力名（如 library.pool）"
        if (m.hostCapabilities.distinct().size != m.hostCapabilities.size)
            errors += "hostCapabilities 不能重复"
        // 接口/站点包：内容声明必填且形态二选一（链接拉取 / 内嵌 config.json），
        // 避免装上却同步不出任何站点。普通插件声明 content 视为写错类型，拒装说明。
        if (type == YzPluginType.INTERFACE) {
            val c = m.content
            if (c == null) errors += "接口包必须声明 content（接口/站点内容）"
            else {
                if (c.kind !in setOf("interface", "site")) errors += "content.kind 须为 interface 或 site"
                if (c.configUrl.isNotBlank() &&
                    (!c.configUrl.startsWith("https://") || c.configUrl.length <= 8 ||
                        c.configUrl.any { it.isWhitespace() }))
                    errors += "content.configUrl 必须为有效 https 地址"
                if (c.configUrl.isBlank() && !m.entry.endsWith(".json"))
                    errors += "未声明 configUrl 的接口包 entry 须为内嵌配置 .json"
                if (c.siteKeys.size > 200) errors += "content.siteKeys 最多 200 个"
                if (c.siteKeys.any { it.isBlank() || it.length > 64 }) errors += "content.siteKeys 须为 1-64 字站点 key"
                if (c.siteKeys.distinct().size != c.siteKeys.size) errors += "content.siteKeys 不能重复"
                if (c.kind == "site" && c.siteKeys.isEmpty()) errors += "站点包（kind=site）必须声明 siteKeys"
            }
            if (m.zone != null) errors += "接口包不带来功能区块，不能声明 zone"
        } else if (m.content != null) {
            errors += "只有 type=interface 的插件能声明 content"
        }
        return errors
    }

    /** homeGroup 归一化：非法按未声明处理，不拒装。 */
    fun normalizeHomeGroup(raw: String): String =
        raw.trim().lowercase().takeIf { GROUP_RE.matches(it) }.orEmpty()

    fun compareVersion(a: String, b: String): Int {
        fun parts(v: String) = v.split('.').map {
            it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0
        }
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrElse(i) { 0 }).compareTo(pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    val YzPluginManifest.isPythonEntry: Boolean get() = entry.endsWith(".py")

    fun isUpgrade(old: YzPluginManifest, new: YzPluginManifest): Boolean {
        if (old.id != new.id) return false
        // 两边都声明 versionCode 时只看它（展示 version 可任意），否则 semver。
        if (old.versionCode > 0 && new.versionCode > 0)
            return new.versionCode > old.versionCode
        return compareVersion(new.version, old.version) > 0
    }
}
