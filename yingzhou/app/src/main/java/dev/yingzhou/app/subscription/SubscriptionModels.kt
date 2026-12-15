package dev.yingzhou.app.subscription

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest

/** Recognition is independent of runtime support. Never route type=3 to CMS. */
enum class AdapterKind { CMS_JSON, CMS_XML, REMOTE_PYTHON, CATVOD, T4, JAVASCRIPT, LIVE_M3U, LIVE_TXT, UNKNOWN }

data class SubscriptionSite(
    val id: String, val groupId: String, val key: String, val name: String,
    val kind: AdapterKind, val api: String, val spider: String,
    val headers: Map<String, String>, val raw: JSONObject,
    val resourceBaseUrl: String = "",
) {
    val ext: Any? get() {
        val value = raw.opt("ext")?.takeUnless { it === JSONObject.NULL }
        return if (value is String && resourceBaseUrl.isNotBlank() &&
            (value.startsWith("./") || value.startsWith("../") || value.startsWith("/")))
            SubscriptionParser.resolve(resourceBaseUrl, value) else value
    }
    val extend: String get() = when (val value = ext) { null -> ""; is String -> value; else -> value.toString() }
    val runtimeSupported: Boolean get() = kind !in setOf(AdapterKind.JAVASCRIPT, AdapterKind.UNKNOWN, AdapterKind.CMS_XML)
}
data class SubscriptionConfig(val id: String, val url: String, val label: String,
    val updatedAt: Long, val sites: List<SubscriptionSite>, val raw: JSONObject,
    val baseUrl: String = url, val importedFromFile: Boolean = false) {
    val runnableCount: Int get() = sites.count { it.runtimeSupported }
    val unsupportedCount: Int get() = sites.size - runnableCount
    val invalidCount: Int get() = raw.optInt("yzInvalidCount", 0)
    val importSummary: String get() = "可运行 $runnableCount · 已识别未支持 $unsupportedCount" +
        if (invalidCount > 0) " · 无效已隔离 $invalidCount" else ""
}

data class SubscriptionLine(val name: String, val url: String)
/** Not a failure and not a saved interface: callers must explicitly choose a child URL. */
class SubscriptionLineSelection(val lines: List<SubscriptionLine>, val invalidCount: Int = 0, val origin: String = "") :
    IllegalArgumentException("检测到多线路，请选择一条线路后下载") {
    fun unvisited(visited: Set<String>): List<SubscriptionLine> {
        val seen = (visited + origin).map(::identity).toSet()
        return lines.filter { identity(it.url) !in seen }
    }
    companion object {
        /** URL fragments and default ports must not turn a loop into a fresh line. */
        fun identity(url: String): String = runCatching {
            val uri = URI(url).normalize()
            val scheme = uri.scheme.orEmpty().lowercase()
            val port = uri.port.takeUnless { (scheme == "https" && it == 443) || (scheme == "http" && it == 80) } ?: -1
            URI(scheme, uri.userInfo, uri.host?.lowercase(), port, uri.path.ifBlank { "/" }, uri.query, null).toString()
        }.getOrDefault(url.substringBefore('#'))
    }
}

data class ResourceSpec(val url: String, val algorithm: String = "", val digest: String = "") {
    companion object {
        fun parse(base: String, value: String): ResourceSpec {
            val parts = value.split(';')
            val alg = parts.getOrNull(1)?.lowercase().orEmpty()
            require(alg.isEmpty() || alg in setOf("md5", "sha256", "sha1")) { "不支持的资源校验算法" }
            val hash = parts.getOrNull(2).orEmpty().lowercase()
            if (alg.isNotEmpty()) require(hash.matches(Regex(if (alg == "md5") "[a-f0-9]{32}" else if (alg == "sha1") "[a-f0-9]{40}" else "[a-f0-9]{64}"))) { "资源校验值格式无效" }
            return ResourceSpec(SubscriptionParser.resolve(base, parts[0]), alg, hash)
        }
    }
}

object SubscriptionParser {
    fun hash(value: String): String = digest(value.toByteArray())
    fun digest(bytes: ByteArray, algorithm: String = "SHA-256"): String =
        MessageDigest.getInstance(algorithm).digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
    fun resolve(base: String, value: String): String {
        if (value.isBlank()) return value
        // java.net.URI differs from urljoin for query-only references.
        val origin = URI(base)
        return if (value.startsWith("?")) base.substringBefore('#').substringBefore('?') + value
        else origin.resolve(value).normalize().toString()
    }
    fun headers(value: Any?): Map<String, String> {
        val obj = when (value) { is JSONObject -> value; is String -> runCatching { JSONObject(value) }.getOrNull(); else -> null } ?: return emptyMap()
        return obj.keys().asSequence().associateWith { obj.optString(it) }.filter { (key, value) ->
            key.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) && '\r' !in value && '\n' !in value && !key.equals("host", true)
        }
    }
    fun scopedHeaders(from: String, to: String, headers: Map<String, String>): Map<String, String> {
        val a = URI(from); val b = URI(to)
        fun port(u: URI) = if (u.port >= 0) u.port else if (u.scheme == "https") 443 else 80
        return if (a.scheme == b.scheme && a.host.equals(b.host, true) && port(a) == port(b)) headers
        else headers.filterKeys { it.lowercase() !in setOf("authorization", "cookie", "proxy-authorization") }
    }
    fun recognize(type: Int, api: String): AdapterKind {
        val path = api.substringBefore('?').substringBefore(';').lowercase()
        return when {
            path.endsWith(".py") -> AdapterKind.REMOTE_PYTHON
            path.endsWith(".js") || api.contains("drpy", true) -> AdapterKind.JAVASCRIPT
            path.endsWith(".m3u") || path.endsWith(".m3u8") -> AdapterKind.LIVE_M3U
            path.endsWith(".txt") -> AdapterKind.LIVE_TXT
            api.startsWith("csp_") || api.startsWith("com.github.catvod.") -> AdapterKind.CATVOD
            type == 4 -> AdapterKind.T4
            type == 0 || path.endsWith(".xml") -> AdapterKind.CMS_XML
            type == 1 -> AdapterKind.CMS_JSON
            else -> AdapterKind.UNKNOWN
        }
    }
    fun parse(url: String, text: String, label: String = "", stamp: Long = System.currentTimeMillis()): SubscriptionConfig {
        val root = SubscriptionFormats.normalize(url, text)
        val group = hash(url).take(24)
        val globalHeaders = headers(root.opt("headers")) + headers(root.opt("header"))
        val spider = root.optString("spider")
        val entries = root.getJSONArray("sites")
        require(entries.length() in 1..5000) { "订阅站点数须为1至5000" }
        val seen = mutableSetOf<String>()
        var invalid = root.optInt("yzInvalidCount", 0)
        val accepted = JSONArray()
        val sites = (0 until entries.length()).mapNotNull { index ->
            try {
                val site = entries.optJSONObject(index) ?: error("站点不是对象")
                val rawApi = (site.opt("api") as? String)?.trim().orEmpty()
                require(rawApi.isNotBlank()) { "站点缺少api" }
                val api = if (rawApi.startsWith("csp_") || rawApi.startsWith("com.github.catvod.")) rawApi else resolve(url, rawApi)
                val uri = URI(api)
                val protocol = uri.scheme?.lowercase()
                require((protocol in setOf("http", "https") && !uri.host.isNullOrBlank()) || protocol == "file" ||
                    api.startsWith("csp_") || api.startsWith("com.github.catvod.")) { "站点地址协议无效" }
                var kind = recognize(site.optInt("type", -1), api)
                if (site.optString("yzLiveFormat") == "m3u") kind = AdapterKind.LIVE_M3U
                if (site.optString("yzLiveFormat") == "txt") kind = AdapterKind.LIVE_TXT
                val jar = site.optString("jar").ifBlank { site.optString("spider").ifBlank { spider } }
                if (jar.isNotBlank()) ResourceSpec.parse(url, jar)
                val key = site.optString("key").ifBlank { "site-$index" }
                var uniqueKey = key
                var duplicate = 1
                while (!seen.add(uniqueKey)) { uniqueKey = "$key#${duplicate++}" }
                site.put("key", uniqueKey)
                accepted.put(site)
                SubscriptionSite("sub:$group:${hash(uniqueKey).take(20)}", group, uniqueKey,
                    site.optString("name").ifBlank { key }, kind, api, jar,
                    globalHeaders + headers(site.opt("headers")) + headers(site.opt("header")), site, url)
            } catch (_: Exception) { invalid++; null }
        }
        require(sites.isNotEmpty()) { "未找到有效站点，原配置不会替换" }
        root.put("sites", accepted).put("yzInvalidCount", invalid)
        return SubscriptionConfig(group, url, label.ifBlank { URI(url).host.orEmpty().ifBlank { "导入接口" } }, stamp, sites, root)
    }
}
