package dev.yingzhou.app.subscription

import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * 猫源（CatVod Node.js / 猫爪）bundle 契约，2026-12-18 以用户给的 8 条
 * index.js.md5 实测为准：
 * - `index.js.md5` 正文是 32 位 hex，即同目录 `index.js` 的 MD5；
 *   客户端下载 index.js 后先校验 MD5 再交给 Node 运行时。
 * - index.js 是 CommonJS bundle，入口 `exports.start(config)` / `exports.stop()`，
 *   start 后在本机起 HTTP 服务（Fastify），`GET /config` 返回站点目录，
 *   站点 api 形如 `/spider/<key>/<type>`，动作走
 *   `/spider/<key>/<type>/home|category|detail|search|play`（POST JSON）。
 * - bundle 依赖 Node 内置模块（fs/http/crypto/net/stream/Buffer/process），
 *   QuickJS/Rhino/WebView 都跑不了，必须内嵌 Node 运行时（libnode）。
 * 本文件只做纯逻辑：地址推导、MD5 校验、目录/动作请求构造与目录解析，
 * 不下载、不执行 bundle。
 */
object CatNodeSource {
    data class Bundle(val md5Url: String, val jsUrl: String, val expectedMd5: String)

    /** index.js.md5 -> index.js；index.js 原样；其它地址返回空。查询串保留（签名地址）。 */
    fun jsUrlOf(url: String): String {
        val clean = url.substringBefore('?').substringBefore('#')
        val query = url.substringAfter('?', "").substringBefore('#')
            .takeIf { it.isNotBlank() }?.let { "?$it" }.orEmpty()
        return when {
            // endsWith 忽略大小写、removeSuffix 不忽略：.Md5 混合大小写
            // 此前剥不掉，js 地址仍指向 md5 文件。按长度截断。
            clean.endsWith("index.js.md5", true) -> clean.dropLast(4) + query
            clean.endsWith("/index.js", true) -> clean + query
            else -> ""
        }
    }

    /** 导入文本解析：md5 正文须为 32 位 hex（兼容 md5sum 的 "hash  index.js" 形）；
     *  index.js 直链无预期 MD5。 */
    fun bundleOf(url: String, text: String): Bundle? {
        val js = jsUrlOf(url)
        if (js.isBlank()) return null
        val md5 = text.removePrefix("\uFEFF").trim().lowercase().substringBefore(' ').substringBefore('\t')
            .substringBefore('\n').trim()
        val expected = if (md5.matches(Regex("[0-9a-f]{32}"))) md5 else ""
        if (url.substringBefore('?').endsWith(".md5", true) && expected.isBlank()) return null
        return Bundle(url, js, expected)
    }

    fun md5Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 255) }

    /** 预期 MD5 为空（index.js 直链）时不校验；否则必须一致才可运行。 */
    fun verify(bytes: ByteArray, expectedMd5: String): Boolean =
        expectedMd5.isBlank() || md5Hex(bytes) == expectedMd5.lowercase()

    /** 导入猫源地址时生成的单站配置：站点 api=md5 地址，spider=index.js。 */
    fun importDocument(url: String, text: String, label: String = ""): JSONObject? {
        val bundle = bundleOf(url, text) ?: return null
        val name = label.ifBlank { "猫源" }
        return JSONObject()
            .put("spider", bundle.jsUrl)
            .put("yzCatNodeMd5", bundle.expectedMd5)
            .put("sites", org.json.JSONArray().put(JSONObject()
                .put("key", "catnode")
                .put("name", name)
                .put("type", 3)
                .put("api", url)
                .put("spider", bundle.jsUrl)
                .put("searchable", 1)
                .put("quickSearch", 1)
                .put("filterable", 1)))
    }

    /** 本机 Node 服务目录地址。 */
    fun configUrl(base: String): String = base.trimEnd('/') + "/config"

    /** 站点动作地址：api 为 /spider/<key>/<type> 时拼动作名。 */
    fun actionUrl(base: String, api: String, action: String): String {
        require(action in setOf("home", "category", "detail", "search", "play", "proxy")) { "未知猫源动作" }
        val path = if (api.startsWith("/")) api else "/$api"
        return base.trimEnd('/') + path.trimEnd('/') + "/" + action
    }

    fun actionBody(action: String, args: Map<String, Any?>): JSONObject {
        val body = JSONObject()
        args.forEach { (k, v) -> if (v != null) body.put(k, v) }
        return body
    }

    /** /config 目录解析：兼容 {sites} / {data:{sites}} / {video:{sites},read:{sites}} 等多形态。 */
    fun catalogSites(config: JSONObject): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        fun collect(node: JSONObject?) {
            if (node == null) return
            node.optJSONArray("sites")?.let { sites ->
                for (i in 0 until sites.length()) sites.optJSONObject(i)?.let { out += it }
            }
            for (key in listOf("data", "video", "read", "cartoon", "comic", "music", "live"))
                collect(node.optJSONObject(key))
        }
        collect(config)
        return out.filter { it.optString("api").startsWith("/spider/") || it.optString("key").isNotBlank() }
            .distinctBy { it.optString("api") + "|" + it.optString("key") }
    }

    /** /config 展开为可运行站点：api 对齐本机 Node 服务，bundle 信息存 raw 供重启对齐。 */
    fun expandedDocument(base: String, jsUrl: String, expectedMd5: String,
                         catalog: List<JSONObject>): JSONObject {
        val sites = org.json.JSONArray()
        catalog.forEach { entry ->
            val apiPath = entry.optString("api").ifBlank {
                "/spider/" + entry.optString("key") + "/" + entry.optInt("type", 3)
            }
            val site = JSONObject(entry.toString())
            site.put("type", 4)
            site.put("api", base.trimEnd('/') + if (apiPath.startsWith("/")) apiPath else "/$apiPath")
            site.put("yzCatBundle", jsUrl)
            site.put("yzCatMd5", expectedMd5)
            site.put("yzCatApi", apiPath)
            if (site.optString("name").isBlank()) site.put("name", entry.optString("key", "猫源站点"))
            sites.put(site)
        }
        return JSONObject().put("spider", jsUrl).put("yzCatNodeMd5", expectedMd5).put("sites", sites)
    }

    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    /** GitHub 系地址的镜像兜底（原链优先）：国内直连 github/raw 常慢或断，
     *  运行时 zip 有双哈希钉死、bundle 有 MD5 可验，镜像只影响可达性不影响可信度。 */
    fun mirrorUrls(url: String): List<String> {
        // 已是镜像前缀地址（ghfast.top/https://raw...）：先剥回原链再生成镜像，
        // 否则镜像套镜像（ghfast 套 ghfast）必失败，国内免翻版反而导入不了。
        val inner = listOf("https://ghfast.top/", "https://gh-proxy.org/", "https://gh-proxy.com/")
            .firstOrNull { url.startsWith(it) }?.let { url.removePrefix(it) } ?: url
        val github = inner.contains("://github.com/") || inner.contains("://raw.githubusercontent.com/")
        if (!github) return listOf(url)
        return listOf(url, inner,
            "https://gh-proxy.org/$inner",
            "https://ghfast.top/$inner",
            "https://gh-proxy.com/$inner").distinct()
    }

    /** 带账号密码的猫源地址（user:pass@host 形）：拆出凭据供 Basic 鉴权，
     *  返回去凭据地址 + "user:pass"（无凭据时第二项为空）。凭据不进日志。 */
    fun splitUserInfo(url: String): Pair<String, String> {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return url to ""
        val rest = url.substring(schemeEnd + 3)
        val at = rest.indexOf('@')
        val slash = rest.indexOf('/')
        if (at <= 0 || (slash >= 0 && at > slash)) return url to ""
        val userInfo = rest.substring(0, at)
        if (!userInfo.contains(':')) return url to ""
        return url.substring(0, schemeEnd + 3) + rest.substring(at + 1) to userInfo
    }
}
