package dev.yingzhou.app.plugin.modules

// 作者：无聊
// P0-5 路D：v2 清单字段校验（纯逻辑，未接线）。
// 依据：总案第 3 节（完整业务插件走明确隔离的 v2 清单，旧轨 v1 兼容、
// 双轨不静默扩写旧协议；schema=2、id 反向域名、type、mediaKinds、
// zone、permissions）+ 第 6 节海阔 type。
//
// 注意：现有宿主 YzPluginManifestRules 只认 schema=1，v2 示例清单
// （examples/plugins/module-*.json / haikuo-*.json）是拆分目标形态，
// 宿主 v2 安装链路接线前不得声称可直接安装。

/** v2 清单的字段投影：接线时由 JSON 解析填充，本层只做规则裁决。 */
data class ModuleManifestV2(
    val schema: Int,
    val id: String,
    val name: String,
    val version: String,
    val versionCode: Int,
    val author: String,
    /** feature（完整业务）/ haikuo（小程序）/ haikuo_engine（引擎）。 */
    val type: String,
    val mediaKinds: List<String> = emptyList(),
    val capabilities: Set<String> = emptySet(),
    val permissions: Set<String> = emptySet(),
    val networkDomains: List<String> = emptyList(),
    /** zone id；引擎恒 null（不可见为业务区块），其余必填。 */
    val zoneId: String? = null,
    val zoneTitle: String = "",
    /** 小程序依赖引擎版本区间；非小程序为 0。 */
    val engineVersionMin: Int = 0,
    val engineVersionMax: Int = 0,
)

object ModuleManifestV2Rules {

    val KNOWN_TYPES = setOf("feature", "haikuo", "haikuo_engine")

    /** 与现有宿主 KNOWN_PERMISSIONS 同集，不私自扩权限面。 */
    val KNOWN_PERMISSIONS = setOf(
        "network", "storage", "playback", "reading", "notify",
        "inter_plugin", "library", "download", "theme",
    )

    val KNOWN_MEDIA_KINDS = setOf(
        "video", "shortdrama", "comic", "live", "music",
        "novel", "audiobook", "sleep",
    )

    private val ID_RE = Regex("""^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$""")
    private val VERSION_RE = Regex("""^\d+\.\d+\.\d+$""")
    private val ZONE_ID_RE = Regex("^[a-z][a-z0-9_-]{1,31}$")

    /** 校验 v2 清单，返回错误列表，空=合格。 */
    fun validate(m: ModuleManifestV2): List<String> {
        val errors = mutableListOf<String>()
        if (m.schema != 2) errors += "schema 必须为 2（v1 走旧轨，不静默扩写）"
        if (!ID_RE.matches(m.id)) errors += "id 须为反向域名"
        if (m.name.isBlank()) errors += "name 不能为空"
        if (!VERSION_RE.matches(m.version)) errors += "version 须为 x.y.z"
        if (m.versionCode < 1) errors += "versionCode 须为正整数"
        if (m.author.isBlank()) errors += "author 不能为空"
        if (m.type !in KNOWN_TYPES) errors += "type 须为 feature/haikuo/haikuo_engine"

        val unknownKinds = m.mediaKinds.toSet() - KNOWN_MEDIA_KINDS
        if (unknownKinds.isNotEmpty())
            errors += "未知 mediaKinds: ${unknownKinds.sorted().joinToString()}"
        if (m.mediaKinds.distinct().size != m.mediaKinds.size)
            errors += "mediaKinds 不能重复"

        val unknownPerms = m.permissions - KNOWN_PERMISSIONS
        if (unknownPerms.isNotEmpty())
            errors += "未知权限: ${unknownPerms.sorted().joinToString()}"
        if ("network" !in m.permissions && m.networkDomains.isNotEmpty())
            errors += "声明 networkDomains 必须同时声明 network 权限"

        when (m.type) {
            "feature", "haikuo" -> {
                if (m.mediaKinds.isEmpty())
                    errors += "${m.type} 插件 mediaKinds 不能为空"
                if ("open" !in m.capabilities)
                    errors += "${m.type} 插件必须声明 open 能力（装上点得开）"
                val zoneId = m.zoneId
                if (zoneId == null || !ZONE_ID_RE.matches(zoneId))
                    errors += "${m.type} 插件必须声明合法 zone（带来独立区块）"
                if (m.zoneTitle.isBlank() || m.zoneTitle.length > 12)
                    errors += "zone.title 须为 1-12 字"
            }
            "haikuo_engine" -> {
                // 引擎只承载运行时：无 zone、不冒充业务区块；mediaKinds 可空。
                if (m.zoneId != null)
                    errors += "海阔引擎不可见为业务区块，不得声明 zone"
                if ("haikuo_runtime" !in m.capabilities)
                    errors += "海阔引擎必须声明 haikuo_runtime 能力"
            }
        }

        if (m.type == "haikuo") {
            if (m.engineVersionMin < 1)
                errors += "海阔小程序必须声明依赖引擎最低版本（版本协商）"
            if (m.engineVersionMax in 1 until m.engineVersionMin)
                errors += "引擎版本上限不得小于下限"
        } else if (m.engineVersionMin != 0 || m.engineVersionMax != 0) {
            errors += "只有海阔小程序能声明引擎版本依赖"
        }
        return errors
    }

    /** 四模块描述符投影成 v2 清单应合格（描述符与示例 JSON 同源对账用）。 */
    fun fromDescriptor(d: BusinessModuleDescriptor): ModuleManifestV2 =
        ModuleManifestV2(
            schema = 2, id = d.pluginId, name = d.title,
            version = "1.0.0", versionCode = 1, author = "映舟",
            type = d.manifestType, mediaKinds = d.mediaKinds,
            capabilities = d.capabilities, permissions = d.permissions,
            zoneId = d.zoneId, zoneTitle = d.zoneTitle,
        )
}
