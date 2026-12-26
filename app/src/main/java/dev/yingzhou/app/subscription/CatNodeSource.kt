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
        // 先剥 fragment 再取 query：index.js#说明?x 旧版会把碎片里的
        // ?x 当签名查询拼回去，下载地址被污染。
        val noFragment = url.substringBefore('#')
        val clean = noFragment.substringBefore('?')
        val query = noFragment.substringAfter('?', "")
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
        // 去重键带 name/ext：同一 spider key 配不同 ext 是两个真站
        // （如不同网盘配置），只按 api|key 去重会静默吞掉后一个。
        return out.filter { it.optString("api").startsWith("/spider/") || it.optString("key").isNotBlank() }
            .distinctBy { it.optString("api") + "|" + it.optString("key") + "|" +
                it.optString("name") + "|" + it.opt("ext")?.toString().orEmpty() }
    }

    /** /config 展开为可运行站点：api 对齐本机 Node 服务，bundle 信息存 raw 供重启对齐。 */
    fun expandedDocument(base: String, jsUrl: String, expectedMd5: String,
                         catalog: List<JSONObject>): JSONObject {
        val sites = org.json.JSONArray()
        catalog.forEach { entry ->
            val apiPath = entry.optString("api").ifBlank {
                "/spider/" + SubscriptionUrls.encodeLoose(entry.optString("key")) +
                    "/" + entry.optInt("type", 3)
            }
            val site = JSONObject(entry.toString())
            site.put("type", 4)
            // 目录里 api 已是完整 http(s) 地址（个别 bundle 直接给远程端点）时
            // 原样用，拼本机基址会变成 127.0.0.1/https://… 必挂。
            site.put("api", if (apiPath.startsWith("http://", true) ||
                apiPath.startsWith("https://", true)) apiPath
                else base.trimEnd('/') + if (apiPath.startsWith("/")) apiPath else "/$apiPath")
            site.put("yzCatBundle", jsUrl)
            site.put("yzCatMd5", expectedMd5)
            site.put("yzCatApi", apiPath)
            if (site.optString("name").isBlank()) site.put("name", entry.optString("key", "猫源站点"))
            sites.put(site)
        }
        return JSONObject().put("spider", jsUrl).put("yzCatNodeMd5", expectedMd5).put("sites", sites)
    }

    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    /** bundle 兄弟配置 index.config.js 地址：保留签名查询串、大小写不敏感；
     *  不是 index.js 结尾返回空（不猜）。 */
    fun configJsUrl(jsUrl: String): String {
        val noFragment = jsUrl.substringBefore('#')
        val clean = noFragment.substringBefore('?')
        if (!clean.endsWith("/index.js", true) && !clean.endsWith("index.js", true)) return ""
        val query = noFragment.substringAfter('?', "")
            .takeIf { it.isNotBlank() }?.let { "?$it" }.orEmpty()
        return clean.dropLast("index.js".length) + "index.config.js" + query
    }

    /** GitHub 系地址的镜像兜底（原链优先）：国内直连 github/raw 常慢或断，
     *  运行时 zip 有双哈希钉死、bundle 有 MD5 可验，镜像只影响可达性不影响可信度。
     *  凭据只留在原链（与同服务的 kstore 双域名）：gh 代理/jsDelivr 是第三方，
     *  带 user:pass@ 的地址拼进镜像等于把账号密码送给代理站，必须剥掉。 */
    fun mirrorUrls(url: String): List<String> {
        // 已是镜像前缀地址（ghfast.top/https://raw...）：先剥回原链再生成镜像，
        // 否则镜像套镜像（ghfast 套 ghfast）必失败，国内免翻版反而导入不了。
        val inner = listOf("https://ghfast.top/", "https://gh-proxy.org/", "https://gh-proxy.com/")
            .firstOrNull { url.startsWith(it) }?.let { url.removePrefix(it) } ?: url
        val host = runCatching { java.net.URI(
            SubscriptionUrls.normalize(inner) ?: inner).host?.lowercase() }.getOrNull()
            ?: return listOf(url)
        // kstore 双域名互备：9280.kstore.vip 真机 TLS 被掐时换 kstore.space
        // 同路径（服务端实测同文件同 MD5），反之亦然。按 host 换，不碰路径/查询
        // 里恰好出现的同名字符串；双域名同属一个服务，凭据保留。
        val kstore = when {
            host.endsWith(".kstore.vip") -> replaceHost(inner, host.removeSuffix(".kstore.vip") + ".kstore.space")
            host.endsWith(".kstore.space") -> replaceHost(inner, host.removeSuffix(".kstore.space") + ".kstore.vip")
            else -> null
        }
        if (kstore != null) return listOf(url, kstore).distinct()
        val github = host in setOf("github.com", "www.github.com",
            "raw.githubusercontent.com", "gist.githubusercontent.com",
            "objects.githubusercontent.com", "codeload.github.com")
        if (!github) return listOf(url)
        val publicInner = splitUserInfo(inner).first
        // jsDelivr 镜像：raw.githubusercontent.com/u/r/refs/heads/b/path
        // -> cdn.jsdelivr.net/gh/u/r@b/path（国内可达性通常好于 raw）。
        val jsdelivr = runCatching {
            val uri = java.net.URI(publicInner)
            if (uri.host != "raw.githubusercontent.com") null else {
                val parts = uri.path.trim('/').split('/')
                // refs/heads 形须 u/r/refs/heads/分支/文件 共 ≥6 段，
                // 普通形须 u/r/分支/文件 ≥4 段；残缺路径拼出的
                // jsDelivr 地址指向目录只会白试一轮。
                val rest = when {
                    parts.size >= 6 && parts[2] == "refs" && parts[3] == "heads" ->
                        parts[4] to parts.drop(5)
                    parts.size >= 4 && parts[2] != "refs" ->
                        parts[2] to parts.drop(3)
                    else -> null
                }
                // 不带原查询串：raw 的签名 token 送给 jsDelivr 既泄漏
                // 又无用（公开仓文件免签），gh 代理候选仍保留完整原链。
                rest?.let { "https://cdn.jsdelivr.net/gh/${parts[0]}/${parts[1]}@${it.first}/" +
                    it.second.joinToString("/") }
            }
        }.getOrNull()
        return listOfNotNull(url, inner, jsdelivr,
            "https://gh-proxy.org/$publicInner",
            "https://ghfast.top/$publicInner",
            "https://gh-proxy.com/$publicInner").distinct()
    }

    /** 只换 authority 里的 host（保留凭据/端口/路径），换不了返回原样。 */
    private fun replaceHost(url: String, newHost: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return url
        val rest = url.substring(schemeEnd + 3)
        val authorityEnd = rest.indexOfFirst { it in "/?#" }.takeIf { it >= 0 } ?: rest.length
        val authority = rest.substring(0, authorityEnd)
        val at = authority.lastIndexOf('@')
        val hostPort = authority.substring(at + 1)
        val colon = hostPort.lastIndexOf(':')
        val port = if (colon >= 0 && hostPort.substring(colon + 1).all { it.isDigit() })
            hostPort.substring(colon) else ""
        return url.substring(0, schemeEnd + 3) +
            authority.substring(0, at + 1) + newHost + port + rest.substring(authorityEnd)
    }

    /** 带账号密码的地址（user:pass@host 形）：拆出凭据供 Basic 鉴权，
     *  返回去凭据地址 + 原始 userinfo（无凭据时第二项为空）。凭据不进日志。
     *  authority 以 /?# 为界（查询里的 @ 不是凭据分隔符）；密码里未编码的 @
     *  以最后一个 @ 为界（RFC 3986 的 host 从最后一个 @ 后算）；只有用户名
     *  没有密码（token@host 形）同样算凭据，Basic 时密码为空。 */
    fun splitUserInfo(url: String): Pair<String, String> {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return url to ""
        val rest = url.substring(schemeEnd + 3)
        val authorityEnd = rest.indexOfFirst { it in "/?#" }.takeIf { it >= 0 } ?: rest.length
        val authority = rest.substring(0, authorityEnd)
        val at = authority.lastIndexOf('@')
        if (at <= 0 || at == authority.length - 1) return url to ""
        return url.substring(0, schemeEnd + 3) + rest.substring(at + 1) to authority.substring(0, at)
    }

    /** userinfo 百分号解码：+ 是字面加号不是空格（URLDecoder 的表单语义在这里
     *  会把密码里的 + 改成空格导致 401），非法 % 序列原样保留。 */
    fun percentDecode(value: String): String {
        if ('%' !in value) return value
        val bytes = java.io.ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            val hex = if (value[i] == '%' && i + 2 < value.length)
                value.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (hex != null) { bytes.write(hex); i += 3 }
            else {
                val cp = Character.codePointAt(value, i)
                bytes.write(String(Character.toChars(cp)).toByteArray(Charsets.UTF_8))
                i += Character.charCount(cp)
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    /** userinfo -> Authorization Basic 头值（解码后 UTF-8 编码）。
     *  只有用户名时补空密码（token@host 形）；空 userinfo 返回空串。 */
    fun basicAuthHeader(userInfo: String): String {
        if (userInfo.isBlank()) return ""
        val decoded = percentDecode(userInfo)
        val credential = if (':' in decoded) decoded else "$decoded:"
        return "Basic " + dev.yingzhou.app.subscription.drpy.Base64Codec
            .encode(credential.toByteArray(Charsets.UTF_8))
    }
}
