package dev.yingzhou.app.plugin

// 作者：无聊
// 映舟插件清单规范 yz-plugin v1：借鉴 JieBuDiao idj1 的 manifest+单脚本思路（GPL 只学架构），
// 统一 TVBox/书源/音源/助眠/视频插件的身份、类型、能力与完整性校验。

enum class YzPluginType { VIDEO, SHORTDRAMA, COMIC, LIVE, MUSIC, NOVEL, AUDIOBOOK, SLEEP, TOOL, FEATURE }

/** UI 插槽声明（优化25）：插件把入口挂到宿主的哪个位置。 */
data class PluginSlotDecl(val slot: String, val title: String, val icon: String = "plug", val order: Int = 100)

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
    /** 签名预留位（base64），本轮不验签、只透传保存，规格见插件系统规格文档。 */
    val signature: String = "",
)

object YzPluginManifestRules {
    private val ID_RE = Regex("""^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$""")
    private val VERSION_RE = Regex("""^\d+\.\d+\.\d+$""")
    private val GROUP_RE = Regex("""^[a-z0-9_-]{1,32}$""")
    private val DOMAIN_RE = Regex("""^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$""")

    /** 受控能力权限：宿主只开放这些，插件拿不到系统权限。 */
    val KNOWN_PERMISSIONS = setOf("network", "storage", "playback", "reading", "notify")
    /** 危险权限：安装时逐项明示确认。 */
    val DANGEROUS_PERMISSIONS = setOf("network", "notify")
    val KNOWN_SLOTS = setOf("bottom_bar", "home_card", "settings", "player_action", "search_source")

    fun permissionLabel(p: String): String = when (p) {
        "network" -> "访问网络（仅声明域名）"; "storage" -> "插件私有存储"
        "playback" -> "调用播放"; "reading" -> "调用阅读"; "notify" -> "发送通知"
        else -> p
    }
    fun slotLabel(slot: String): String = when (slot) {
        "bottom_bar" -> "底栏区块"; "home_card" -> "首页卡片"; "settings" -> "设置项"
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
        if (!m.entry.endsWith(".js") && !m.entry.endsWith(".py"))
            errors += "entry 须为 .js 或 .py 脚本"
        if (m.versionCode < 0) errors += "versionCode 须为非负整数"
        if (m.name.length > 40) errors += "name 太长（最多 40 字）"
        if (m.minAppVersion.isNotBlank() && !VERSION_RE.matches(m.minAppVersion))
            errors += "minAppVersion 须为 x.y.z"
        if (m.minAppVersion.isNotBlank() && compareVersion(appVersion, m.minAppVersion) < 0)
            errors += "需要映舟 ${m.minAppVersion} 以上"
        if (type != null) {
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
        if (m.description.length > 200) errors += "description 最多 200 字"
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
