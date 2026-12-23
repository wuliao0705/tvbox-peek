package dev.yingzhou.app.plugin

import org.json.JSONArray
import org.json.JSONObject

// 作者：无聊
// 路6 Koreplay 对照吸收（2026-12-23）：学「模块化按需安装 / 运行时与播放
// 插件独立更新 / universal host + per-arch 插件 / 发布给 SHA-256 校验」
// 的机制，不抄代码与 UI（对方 AGPL，代码不并入）。
//
// 本文件是按需模块清单地基：只做索引格式、校验、变体选择与安装计划
// （纯逻辑）。下载、解压、加载 native 库不在本轮——真下载前必须先接
// sha256 校验（verifyDownload）与签名信任分级（PluginGuardRules），
// 未验签索引不得触发自动下载。

enum class ModuleKind { RUNTIME, PLAYER, FEATURE, DATA }

/** 同一模块的一个 ABI 变体；abi="universal" 表示与架构无关。 */
data class ModuleVariant(
    val abi: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
)

data class ModuleEntry(
    val id: String,
    val name: String,
    val kind: ModuleKind,
    val version: String,
    val versionCode: Int,
    /** 低于此 versionCode 的映舟不能装这个模块；0=不限。 */
    val minAppVersionCode: Int = 0,
    /** 必需模块缺失时宿主应提示补装；可选模块缺失只降级对应功能。 */
    val required: Boolean = false,
    val dependsOn: List<String> = emptyList(),
    val variants: List<ModuleVariant> = emptyList(),
    val description: String = "",
)

data class ModuleIndex(
    val sequence: Long,
    val generatedAtMs: Long = 0L,
    val expiresAtMs: Long = 0L,
    val modules: List<ModuleEntry> = emptyList(),
)

object ModuleCatalog {
    const val SCHEMA = 1
    const val UNIVERSAL_ABI = "universal"
    /** 单变体体积上限，防索引写错/被篡改时拉爆流量与存储。 */
    const val MAX_VARIANT_BYTES = 512L * 1024 * 1024
    const val MAX_MODULES = 256

    private val ID_RE = Regex("""^[a-z][a-z0-9_-]*(\.[a-z][a-z0-9_-]*)+$""")
    private val SHA_RE = Regex("^[0-9a-f]{64}$")
    private val ABI_RE = Regex("""^[a-z0-9][a-z0-9_-]*$""")

    data class ParseResult(val index: ModuleIndex?, val errors: List<String>) {
        val ok: Boolean get() = index != null && errors.isEmpty()
    }

    /**
     * 解析模块索引 JSON（yz-module-index v1）：
     * {schema:1, sequence, generatedAt, expiresAt, modules:[{id,name,kind,
     *  version,versionCode,minAppVersionCode,required,dependsOn,description,
     *  variants:[{abi,url,sizeBytes,sha256}]}]}
     * 任一字段不合法即整份拒绝并逐条报因，不做「能解析多少算多少」。
     */
    fun parse(json: String): ParseResult {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return ParseResult(null, listOf("索引不是合法 JSON: ${e.message}"))
        }
        val errors = mutableListOf<String>()
        if (root.optInt("schema", -1) != SCHEMA) errors += "schema 必须为 $SCHEMA"
        val sequence = root.optLong("sequence", -1L)
        if (sequence < 0) errors += "sequence 必须为非负整数"
        val arr = root.optJSONArray("modules") ?: JSONArray()
        if (arr.length() > MAX_MODULES) errors += "模块数超过上限 $MAX_MODULES"

        val modules = mutableListOf<ModuleEntry>()
        val seenIds = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o == null) {
                errors += "modules[$i] 不是对象"; continue
            }
            val id = o.optString("id").trim()
            if (!ID_RE.matches(id)) errors += "modules[$i].id 须为反向域名式标识"
            if (id.isNotEmpty() && !seenIds.add(id)) errors += "模块 id 重复: $id"
            val kind = try {
                ModuleKind.valueOf(o.optString("kind").trim().uppercase())
            } catch (e: Exception) {
                errors += "$id.kind 未知: ${o.optString("kind")}"; ModuleKind.FEATURE
            }
            val versionCode = o.optInt("versionCode", 0)
            if (versionCode <= 0) errors += "$id.versionCode 必须为正整数"
            if (o.optString("version").isBlank()) errors += "$id.version 不能为空"

            val variants = mutableListOf<ModuleVariant>()
            val seenAbis = mutableSetOf<String>()
            val varr = o.optJSONArray("variants") ?: JSONArray()
            if (varr.length() == 0) errors += "$id 至少要有一个 variants 变体"
            for (j in 0 until varr.length()) {
                val v = varr.optJSONObject(j)
                if (v == null) {
                    errors += "$id.variants[$j] 不是对象"; continue
                }
                val abi = v.optString("abi").trim().lowercase()
                val url = v.optString("url").trim()
                val size = v.optLong("sizeBytes", 0L)
                val sha = v.optString("sha256").trim().lowercase()
                if (!ABI_RE.matches(abi)) errors += "$id.variants[$j].abi 不合法"
                if (abi.isNotEmpty() && !seenAbis.add(abi)) errors += "$id 变体 abi 重复: $abi"
                if (!url.startsWith("https://") || url.any { it.isWhitespace() })
                    errors += "$id.variants[$j].url 须为 https"
                if (size <= 0 || size > MAX_VARIANT_BYTES)
                    errors += "$id.variants[$j].sizeBytes 超出允许范围"
                if (!SHA_RE.matches(sha)) errors += "$id.variants[$j].sha256 形状无效"
                variants += ModuleVariant(abi, url, size, sha)
            }

            val deps = mutableListOf<String>()
            val darr = o.optJSONArray("dependsOn") ?: JSONArray()
            for (j in 0 until darr.length()) {
                val dep = darr.optString(j).trim()
                if (dep.isNotEmpty()) deps += dep
            }
            if (id in deps) errors += "$id 不能依赖自己"

            modules += ModuleEntry(
                id = id,
                name = o.optString("name").ifBlank { id },
                kind = kind,
                version = o.optString("version").trim(),
                versionCode = versionCode,
                minAppVersionCode = o.optInt("minAppVersionCode", 0).coerceAtLeast(0),
                required = o.optBoolean("required", false),
                dependsOn = deps.distinct(),
                variants = variants,
                description = o.optString("description").trim(),
            )
        }

        // 依赖必须指向索引内模块，且无环（否则安装顺序无解）。
        val byId = modules.associateBy { it.id }
        for (m in modules) for (dep in m.dependsOn) {
            if (dep !in byId) errors += "${m.id} 依赖的模块不在索引内: $dep"
        }
        if (errors.isEmpty() && topoOrder(modules) == null) errors += "模块依赖存在环"

        if (errors.isNotEmpty()) return ParseResult(null, errors)
        return ParseResult(
            ModuleIndex(
                sequence = sequence,
                generatedAtMs = root.optLong("generatedAt", 0L),
                expiresAtMs = root.optLong("expiresAt", 0L),
                modules = modules,
            ),
            emptyList(),
        )
    }

    /** 依赖在前的拓扑序；有环返回 null。同层按 id 排序保证结果稳定。 */
    fun topoOrder(modules: List<ModuleEntry>): List<ModuleEntry>? {
        val byId = modules.associateBy { it.id }
        val done = mutableSetOf<String>()
        val out = mutableListOf<ModuleEntry>()
        var progressed = true
        while (out.size < modules.size && progressed) {
            progressed = false
            for (m in modules.sortedBy { it.id }) {
                if (m.id in done) continue
                if (m.dependsOn.all { it in done || it !in byId }) {
                    done += m.id; out += m; progressed = true
                }
            }
        }
        return if (out.size == modules.size) out else null
    }

    /**
     * 为本机挑变体：按设备 ABI 优先序精确匹配，其次 universal，
     * 都没有返回 null（该模块在此设备不可用，不许拿错架构的包硬装）。
     */
    fun selectVariant(entry: ModuleEntry, deviceAbis: List<String>): ModuleVariant? {
        for (abi in deviceAbis) {
            entry.variants.firstOrNull { it.abi.equals(abi, ignoreCase = true) }
                ?.let { return it }
        }
        return entry.variants.firstOrNull { it.abi == UNIVERSAL_ABI }
    }

    enum class Action { INSTALL, UPDATE, UP_TO_DATE, UNAVAILABLE_ABI, NEEDS_NEWER_APP }

    data class PlanItem(
        val entry: ModuleEntry,
        val action: Action,
        val variant: ModuleVariant?,
        val reason: String,
    )

    data class Plan(
        val items: List<PlanItem>,
        /** 需下载项按依赖序排列的 id 列表（依赖先装）。 */
        val downloadOrder: List<String>,
        val totalDownloadBytes: Long,
        val indexRejectedReason: String = "",
    ) {
        val indexUsable: Boolean get() = indexRejectedReason.isEmpty()
    }

    /**
     * 生成安装计划。installed 为本机已装模块 id -> versionCode；
     * acceptedSequence 为已接受索引序号高水位（防旧索引回滚，同
     * PluginCatalogPolicy 口径）。索引被拒时 items 为空并说明原因。
     */
    fun plan(
        index: ModuleIndex,
        installed: Map<String, Int>,
        deviceAbis: List<String>,
        appVersionCode: Int,
        acceptedSequence: Long,
        nowMs: Long,
    ): Plan {
        if (index.sequence < acceptedSequence)
            return Plan(emptyList(), emptyList(), 0L, "索引序号回退")
        if (index.expiresAtMs in 1..nowMs)
            return Plan(emptyList(), emptyList(), 0L, "索引已过期")

        val ordered = topoOrder(index.modules) ?: index.modules
        val items = ordered.map { entry ->
            val variant = selectVariant(entry, deviceAbis)
            val installedCode = installed[entry.id]
            when {
                entry.minAppVersionCode > appVersionCode -> PlanItem(
                    entry, Action.NEEDS_NEWER_APP, variant,
                    "需要映舟 versionCode ${entry.minAppVersionCode} 以上",
                )
                variant == null -> PlanItem(
                    entry, Action.UNAVAILABLE_ABI, null,
                    "没有适用于本机架构（${deviceAbis.joinToString()}）的变体",
                )
                installedCode == null -> PlanItem(entry, Action.INSTALL, variant, "未安装")
                installedCode < entry.versionCode -> PlanItem(
                    entry, Action.UPDATE, variant, "可从 $installedCode 更新到 ${entry.versionCode}",
                )
                else -> PlanItem(entry, Action.UP_TO_DATE, variant, "已是最新")
            }
        }
        val downloads = items.filter { it.action == Action.INSTALL || it.action == Action.UPDATE }
        return Plan(
            items = items,
            downloadOrder = downloads.map { it.entry.id },
            totalDownloadBytes = downloads.sumOf { it.variant?.sizeBytes ?: 0L },
        )
    }

    /**
     * 下载完成后、落盘/加载前的准入校验：体积与 sha256 必须与索引
     * 声明逐项对上，任一不符整包拒绝（不做部分采用）。
     */
    fun verifyDownload(variant: ModuleVariant, actualSizeBytes: Long, actualSha256: String): String? {
        if (actualSizeBytes != variant.sizeBytes)
            return "体积与索引不符（声明 ${variant.sizeBytes}，实际 $actualSizeBytes）"
        if (!actualSha256.equals(variant.sha256, ignoreCase = true))
            return "sha256 与索引不符"
        return null
    }
}
