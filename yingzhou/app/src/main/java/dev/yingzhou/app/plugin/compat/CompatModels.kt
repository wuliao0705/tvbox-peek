package dev.yingzhou.app.plugin.compat

import dev.yingzhou.app.plugin.PluginContentDecl
import dev.yingzhou.app.plugin.PluginSlotDecl
import dev.yingzhou.app.plugin.PluginZoneDecl
import dev.yingzhou.app.plugin.YzPluginManifest
import dev.yingzhou.app.plugin.YzPluginManifestRules
import dev.yingzhou.app.plugin.YzPluginType

// 作者：无聊
// 通用兼容层模型（总案第 3、7 节 / F 包方案三）：旧格式导入不静默失败，
// 一律落三档之一——直接可用 / 转换后可用并明示差异 / 明确报错说明缺什么。
// 转换产物对齐现有 YzPluginManifest 字段；v2/主题等 v1 装不下的信息
// 放在 CompatStandardManifest 的扩展位，不静默扩写旧协议。

/** 可识别的输入格式。识别只看结构特征，不只凭扩展名（F 包 3.2）。 */
enum class CompatFormat(val label: String) {
    YZ_V1_SINGLE_JSON("yz-plugin v1 单 JSON"),
    YZ_V1_YZP("yz-plugin v1 .yzp 包"),
    YZ_V2_MANIFEST("yz-plugin v2 完整业务清单"),
    PY_SOURCE("TVBox Python 源"),
    BOOK_SOURCE("书源 JSON"),
    HAIKUO_RULE("海阔规则"),
    THEME_JSON("映舟主题 JSON"),
    THEME_YZPACK("映舟主题包 .yzpack"),
    TVBOX_INTERFACE("TVBox 接口配置"),
    TVBOX_SINGLE_SITE("TVBox 单站点"),
    UNKNOWN("未知格式"),
}

/** 三档结果：不许有第四种"装上点了没反应"。 */
enum class CompatTier(val label: String) {
    /** 原生格式且校验全过，确认权限后即可安装。 */
    DIRECT("直接可用"),
    /** 已转成标准清单，但与原格式有差异，差异逐条明示、须用户确认。 */
    CONVERTED("转换后可用"),
    /** 无法转换/缺关键件，errors 说明缺什么、怎么办，不生成入口。 */
    REJECTED("明确报错"),
}

/** 一条可读问题：code 供程序分支，message 给用户看，missing 明说缺什么。 */
data class CompatIssue(
    val code: String,
    val message: String,
    val missing: String = "",
) {
    companion object {
        const val UNKNOWN = "IMPORT_FORMAT_UNKNOWN"
        const val AMBIGUOUS = "IMPORT_AMBIGUOUS"
        const val PARTIAL = "CONVERSION_PARTIAL"
        const val CAPABILITY_MISSING = "HOST_CAPABILITY_MISSING"
        const val LEGACY_API = "LEGACY_API_UNSUPPORTED"
        const val RESOURCE_MISSING = "PACKAGE_RESOURCE_MISSING"
        const val PERMISSION = "PERMISSION_REQUIRED"
        const val INVALID = "IMPORT_INVALID"
        const val TOO_LARGE = "PACKAGE_TOO_LARGE"
        const val UNSAFE = "PACKAGE_UNSAFE"
    }
}

/**
 * 标准清单模型：manifest 与现有 YzPluginManifest 同字段同语义，
 * 宿主安装链路可直接复用；schemaVersion/mediaKinds/kind 是 v2 与
 * 主题/书源等数据型插件的隔离扩展位（v1 校验不看它们）。
 */
data class CompatStandardManifest(
    val manifest: YzPluginManifest,
    /** 清单代际：1=yz-plugin v1，2=v2 完整业务。 */
    val schemaVersion: Int = 1,
    /** feature/tool/source/interface/theme（v2 大类）；v1 旧包为空。 */
    val kind: String = "",
    /** novel/comic/video/live/music/audiobook/podcast 等内容种类。 */
    val mediaKinds: List<String> = emptyList(),
    /** 入口脚本或数据载荷原文（脚本/接口配置/书源/规则/主题 JSON）。 */
    val payload: String = "",
    /** 包内附带资源名（如主题壁纸 assets/...），仅登记不解包执行。 */
    val assets: List<String> = emptyList(),
    /** 同一输入拆出的其余清单（书源数组多条时），主清单在 manifest。 */
    val additionalManifests: List<YzPluginManifest> = emptyList(),
) {
    val id: String get() = manifest.id
    val name: String get() = manifest.name
    /** 实际生效权限（旧包未声明按遗留 network+storage，与宿主一致）。 */
    val effectivePermissions: Set<String>
        get() = YzPluginManifestRules.effectivePermissions(manifest)
}

/** 安装确认页信息（总案第 4 节顺序：来源、权限、信任档、带来的新区块）。 */
data class InstallConfirmInfo(
    val pluginName: String,
    val pluginId: String,
    val sourceFormat: CompatFormat,
    val sourceLabel: String,
    val tier: CompatTier,
    /** 权限中文说明，危险权限单独标出。 */
    val permissionLabels: List<String>,
    val dangerousPermissionLabels: List<String>,
    /** 装上后新增的入口（区块/插槽/站点/主题），人话描述。 */
    val newEntries: List<String>,
    /** 转换差异（CONVERTED 必非空，确认页逐条展示）。 */
    val differences: List<String>,
    /** 是否必须用户逐项确认（转换差异或危险权限时为 true）。 */
    val requiresConfirmation: Boolean,
    val trustNote: String,
)

/** 转换结果：三档 + 标准清单 + 差异/错误 + 已映射/不支持特性清单。 */
data class CompatResult(
    val tier: CompatTier,
    val format: CompatFormat,
    val standard: CompatStandardManifest? = null,
    val differences: List<String> = emptyList(),
    val errors: List<CompatIssue> = emptyList(),
    val mappedFeatures: List<String> = emptyList(),
    val unsupportedFeatures: List<String> = emptyList(),
    val confirmInfo: InstallConfirmInfo? = null,
) {
    val usable: Boolean get() = tier != CompatTier.REJECTED && standard != null

    companion object {
        fun rejected(format: CompatFormat, vararg issues: CompatIssue): CompatResult =
            CompatResult(CompatTier.REJECTED, format, errors = issues.toList())
    }
}

/** 一次导入输入：字节 + 来源名（文件名/链接 host/粘贴），识别不执行任何代码。 */
data class CompatInput(
    val bytes: ByteArray,
    val sourceName: String = "",
    /** 用户在多重匹配时选定的格式；非空时跳过歧义判定按此转换。 */
    val forcedFormat: CompatFormat? = null,
) {
    val text: String get() = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
    val isZip: Boolean
        get() = bytes.size > 3 && bytes[0] == 80.toByte() && bytes[1] == 75.toByte()
    override fun equals(other: Any?): Boolean =
        other is CompatInput && sourceName == other.sourceName &&
            forcedFormat == other.forcedFormat && bytes.contentEquals(other.bytes)
    override fun hashCode(): Int =
        31 * (31 * bytes.contentHashCode() + sourceName.hashCode()) +
            (forcedFormat?.hashCode() ?: 0)
}

/** 宿主侧策略：版本与能力上限决定 v2/必选能力是可用还是明确报错。 */
data class CompatPolicy(
    val appVersion: String = "0.16.39",
    /** 宿主支持的最高清单 schema；旧宿主传 1，v2 包会被明确拒装。 */
    val maxSchema: Int = 2,
    /** 宿主已公开能力（v2 必选能力缺失即拒装，可选缺失降级明示）。 */
    val hostCapabilities: Set<String> = DEFAULT_HOST_CAPABILITIES,
    val maxPackageBytes: Int = 4 * 1024 * 1024,
    val maxScriptBytes: Int = 2 * 1024 * 1024,
) {
    companion object {
        val DEFAULT_HOST_CAPABILITIES = setOf(
            "open", "search", "detail", "play", "chapters", "content",
            "pages", "shelf", "home", "category", "action", "on_event",
            "ui.page", "ui.list", "ui.document", "reading.open",
            "playback.play", "network.request", "storage.private",
            "theme.apply", "files.pick",
        )
    }
}

/** 格式候选：置信分 + 识别理由，多重匹配时给用户选而不是静默选错。 */
data class CompatCandidate(
    val format: CompatFormat,
    val confidence: Int,
    val reasons: List<String>,
)

/** 内部小工具：确定性生成反向域名 id（同输入同 id，更新判定才成立）。 */
internal object CompatIds {
    private val slugRe = Regex("[^a-z0-9]+")

    fun slug(raw: String): String =
        raw.lowercase().replace(slugRe, "-").trim('-').take(32)
            .ifBlank { "unnamed" }
            .let { if (it.first().isDigit()) "s$it" else it }

    fun hash8(text: String): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .take(4).joinToString("") { "%02x".format(it) }

    /** compat.<类别>.<slug>.<hash8>，满足清单 id 反向域名正则。 */
    fun generated(kind: String, name: String, seed: String): String =
        "compat.$kind.${slug(name).replace('-', '_')}.h${hash8(seed)}"

    /** 已是合法反向域名就原样用，否则套 compat 前缀并明示（调用方记差异）。 */
    fun normalize(raw: String, kind: String, seed: String): Pair<String, Boolean> {
        val id = raw.trim().lowercase()
        val ok = Regex("""^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$""").matches(id)
        return if (ok) id to false
        else "compat.$kind.${slug(id.ifBlank { seed }).replace('-', '_')}.h${hash8(seed)}" to true
    }

    fun hostOf(url: String): String =
        runCatching { java.net.URI(url.trim()).host?.lowercase() }.getOrNull().orEmpty()

    /** 域名是否命中声明（含 *.example.com 通配），权限越界判定共用。 */
    fun domainAllowed(host: String, domains: List<String>): Boolean {
        val h = host.trim().lowercase()
        if (h.isBlank()) return false
        return domains.any { raw ->
            val d = raw.trim().lowercase()
            when {
                d.startsWith("*.") -> h == d.removePrefix("*.") || h.endsWith(d.removePrefix("*"))
                else -> h == d
            }
        }
    }
}

// 便捷构造别名，避免转换器里反复写全名。
internal typealias StdManifest = CompatStandardManifest
internal typealias M = YzPluginManifest
internal typealias T = YzPluginType
internal typealias Slot = PluginSlotDecl
internal typealias Zone = PluginZoneDecl
internal typealias Content = PluginContentDecl
