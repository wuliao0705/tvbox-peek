package dev.yingzhou.app.plugin

import org.json.JSONArray
import org.json.JSONObject

// 作者：无聊
// 路6 Koreplay 对照吸收（2026-12-23）：学「插件 SDK 开源 + 插件独立
// 更新」的市场侧机制——给映舟补插件市场索引格式。只学机制，不抄
// 代码/UI（对方 AGPL）。
//
// 与已有地基的分工：PluginCatalogPolicy 管「能不能装」的判定（撤销/
// 序号防回滚/能力新增重确认/包哈希对齐），本文件管索引文件本身的
// 格式与解析，并把条目映射成 CatalogPolicy.Entry 喂给它。索引只是
// 预览：权限/能力以包内 manifest 为准，索引声明用于安装前明示，
// 包内超出索引声明时由 CatalogPolicy.admit 拦下重新确认。
// 未验签索引不得触发自动下载（信任分级见 PluginGuardRules）。

data class MarketRepo(
    val id: String,
    val name: String,
    val homepage: String = "",
)

data class MarketEntry(
    val pluginId: String,
    val name: String,
    val version: String,
    val versionCode: Int = 0,
    val author: String = "",
    val description: String = "",
    val type: String = "",
    val capabilities: Set<String> = emptySet(),
    /** 索引声明的权限（预览明示用）；危险权限安装前逐项确认。 */
    val permissions: Set<String> = emptySet(),
    val minAppVersion: String = "",
    val url: String,
    val sha256: String,
    val sizeBytes: Long = 0L,
    val revoked: Boolean = false,
) {
    val dangerousPermissions: Set<String>
        get() = permissions intersect YzPluginManifestRules.DANGEROUS_PERMISSIONS
}

data class MarketIndex(
    val repo: MarketRepo,
    val sequence: Long,
    val generatedAtMs: Long = 0L,
    val expiresAtMs: Long = 0L,
    val entries: List<MarketEntry> = emptyList(),
) {
    /** 映射为已有仓库策略的判定入参，不另造一套准入规则。 */
    fun toCatalogEntry(entry: MarketEntry): PluginCatalogPolicy.Entry =
        PluginCatalogPolicy.Entry(
            repoId = repo.id,
            pluginId = entry.pluginId,
            version = entry.version,
            sequence = sequence,
            expiresAtMs = expiresAtMs,
            artifactUrl = entry.url,
            sha256 = entry.sha256,
            capabilities = entry.capabilities,
            minAppVersion = entry.minAppVersion,
            revoked = entry.revoked,
        )

    /** 市场列表过滤：关键词（名称/作者/描述/id）+ 类型，纯函数供 UI 直接用。 */
    fun search(query: String, type: String = ""): List<MarketEntry> {
        val q = query.trim().lowercase()
        return entries.filter { e ->
            (type.isBlank() || e.type.equals(type, ignoreCase = true)) &&
                (q.isEmpty() || listOf(e.name, e.author, e.description, e.pluginId)
                    .any { it.lowercase().contains(q) })
        }.sortedWith(compareBy({ it.revoked }, { it.name.lowercase() }))
    }
}

object PluginMarketIndex {
    const val SCHEMA = 1
    const val MAX_ENTRIES = 1024
    /** 单插件包体积上限与 .yzp 规格一致（≤4MiB），索引声明超限即拒。 */
    const val MAX_PACKAGE_BYTES = 4L * 1024 * 1024

    private val SHA_RE = Regex("^[0-9a-f]{64}$")

    data class ParseResult(val index: MarketIndex?, val errors: List<String>) {
        val ok: Boolean get() = index != null && errors.isEmpty()
    }

    /**
     * 解析市场索引 JSON（yz-plugin-index v1）：
     * {schema:1, repo:{id,name,homepage}, sequence, generatedAt, expiresAt,
     *  plugins:[{id,name,version,versionCode,author,description,type,
     *   capabilities:[],permissions:[],minAppVersion,url,sha256,sizeBytes,
     *   revoked}]}
     * 任一字段不合法整份拒绝并逐条报因。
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

        val repoObj = root.optJSONObject("repo")
        val repoId = repoObj?.optString("id")?.trim().orEmpty()
        if (repoId.isBlank()) errors += "repo.id 不能为空"
        val homepage = repoObj?.optString("homepage")?.trim().orEmpty()
        if (homepage.isNotEmpty() && !homepage.startsWith("https://"))
            errors += "repo.homepage 须为 https"

        val arr = root.optJSONArray("plugins") ?: JSONArray()
        if (arr.length() > MAX_ENTRIES) errors += "插件数超过上限 $MAX_ENTRIES"

        val entries = mutableListOf<MarketEntry>()
        val seenIds = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o == null) {
                errors += "plugins[$i] 不是对象"; continue
            }
            val id = o.optString("id").trim()
            if (id.isBlank()) errors += "plugins[$i].id 不能为空"
            if (id.isNotEmpty() && !seenIds.add(id)) errors += "插件 id 重复: $id"
            if (o.optString("name").isBlank()) errors += "$id.name 不能为空"
            if (o.optString("version").isBlank()) errors += "$id.version 不能为空"
            val url = o.optString("url").trim()
            if (!url.startsWith("https://") || url.any { it.isWhitespace() })
                errors += "$id.url 须为 https"
            val sha = o.optString("sha256").trim().lowercase()
            if (!SHA_RE.matches(sha)) errors += "$id.sha256 形状无效"
            val size = o.optLong("sizeBytes", 0L)
            if (size < 0 || size > MAX_PACKAGE_BYTES)
                errors += "$id.sizeBytes 超出允许范围（≤4MiB）"
            val permissions = stringSet(o.optJSONArray("permissions"))
            val unknownPerms = permissions - YzPluginManifestRules.KNOWN_PERMISSIONS
            if (unknownPerms.isNotEmpty())
                errors += "$id.permissions 含未知权限: ${unknownPerms.sorted().joinToString()}"

            entries += MarketEntry(
                pluginId = id,
                name = o.optString("name").trim(),
                version = o.optString("version").trim(),
                versionCode = o.optInt("versionCode", 0).coerceAtLeast(0),
                author = o.optString("author").trim(),
                description = o.optString("description").trim(),
                type = o.optString("type").trim().lowercase(),
                capabilities = stringSet(o.optJSONArray("capabilities")),
                permissions = permissions,
                minAppVersion = o.optString("minAppVersion").trim(),
                url = url,
                sha256 = sha,
                sizeBytes = size,
                revoked = o.optBoolean("revoked", false),
            )
        }

        if (errors.isNotEmpty()) return ParseResult(null, errors)
        return ParseResult(
            MarketIndex(
                repo = MarketRepo(
                    id = repoId,
                    name = repoObj?.optString("name")?.trim().orEmpty().ifBlank { repoId },
                    homepage = homepage,
                ),
                sequence = sequence,
                generatedAtMs = root.optLong("generatedAt", 0L),
                expiresAtMs = root.optLong("expiresAt", 0L),
                entries = entries,
            ),
            emptyList(),
        )
    }

    private fun stringSet(arr: JSONArray?): Set<String> {
        if (arr == null) return emptySet()
        val out = linkedSetOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i).trim().lowercase()
            if (s.isNotEmpty()) out += s
        }
        return out
    }
}
