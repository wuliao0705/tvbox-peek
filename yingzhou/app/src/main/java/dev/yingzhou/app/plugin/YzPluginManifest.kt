package dev.yingzhou.app.plugin

// 作者：无聊
// 映舟插件清单规范 yz-plugin v1：借鉴 JieBuDiao idj1 的 manifest+单脚本思路（GPL 只学架构），
// 统一 TVBox/书源/音源/助眠/视频插件的身份、类型、能力与完整性校验。

enum class YzPluginType { VIDEO, SHORTDRAMA, COMIC, LIVE, MUSIC, NOVEL, AUDIOBOOK, SLEEP }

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
)

object YzPluginManifestRules {
    private val ID_RE = Regex("""^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$""")
    private val VERSION_RE = Regex("""^\d+\.\d+\.\d+$""")
    private val GROUP_RE = Regex("""^[a-z0-9_-]{1,32}$""")

    /** 各类型最低能力：缺了装了也用不了，直接拒装并说明。 */
    fun requiredCapabilities(type: YzPluginType): Set<String> = when (type) {
        YzPluginType.VIDEO, YzPluginType.SHORTDRAMA, YzPluginType.LIVE ->
            setOf("detail", "play")
        YzPluginType.COMIC -> setOf("detail", "pages")
        YzPluginType.NOVEL -> setOf("detail", "chapters", "content")
        YzPluginType.MUSIC, YzPluginType.AUDIOBOOK, YzPluginType.SLEEP ->
            setOf("search", "play")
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
