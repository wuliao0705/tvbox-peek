package dev.yingzhou.app.subscription

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest

/** Recognition is independent of runtime support. Never route type=3 to CMS.
 * supportNote is the user-facing explanation UI can show next to a site. */
enum class AdapterKind(val supportNote: String) {
    CMS_JSON("CMS JSON 接口，可直接使用"),
    CMS_XML("CMS XML（type=0）接口，可直接使用"),
    REMOTE_PYTHON("Python 源，可直接使用"),
    CATVOD("安卓 JAR 源（csp_），可直接使用"),
    CAT_NODE("猫源（CatVod Node.js）：内嵌 Node 运行时，首次使用下载运行时后展开站点"),
    T4("T4 接口，可直接使用"),
    JAVASCRIPT("drpy/JS 源：经典 drpy 规则可直接使用（async/drpyS 形态会明示不支持）"),
    LIVE_M3U("直播 M3U，可直接使用"),
    LIVE_TXT("直播 TXT，可直接使用"),
    EMBY("Emby/Jellyfin 媒体库：填服务器地址与 API Key 后可浏览搜索播放"),
    IDJ_PLUGIN("iDuanju 插件（.idjplugin）：已识别，QuickJS 插件运行时尚未启用，不会误当 drpy 运行"),
    REX_WIDGET("Rex JS 模块（WidgetMetadata/.rex）：已识别，Rex 运行时尚未启用，不会误当 drpy 运行"),
    UNKNOWN("未能识别的站点类型，暂不支持，请确认接口为 TVBox/CMS/直播格式"),
}

data class SubscriptionSite(
    val id: String, val groupId: String, val key: String, val name: String,
    val kind: AdapterKind, val api: String, val spider: String,
    val headers: Map<String, String>, val raw: JSONObject,
    val resourceBaseUrl: String = "",
) {
    val ext: Any? get() {
        val value = raw.opt("ext")?.takeUnless { it === JSONObject.NULL }
        // ext 相对文件除 ./ ../ / 外还有裸相对形 lib/x.json：不解析 spider
        // 拿到相对路径必拉不到。只认无空格、带目录、以已知文件后缀结尾的
        // 形态，普通 ext 参数串（如 token/键值）不误改。
        val relativeFile = value is String && value.none { it.isWhitespace() } &&
            !value.contains("://") && '/' in value &&
            value.substringBefore('?').lowercase().let { p ->
                listOf(".json", ".txt", ".py", ".js", ".xml", ".m3u").any { p.endsWith(it) }
            }
        return if (value is String && resourceBaseUrl.isNotBlank() &&
            (value.startsWith("./") || value.startsWith("../") || value.startsWith("/") || relativeFile))
            SubscriptionParser.resolve(resourceBaseUrl, value) else value
    }
    val extend: String get() = when (val value = ext) { null -> ""; is String -> value; else -> value.toString() }
    val runtimeSupported: Boolean get() = kind !in setOf(AdapterKind.UNKNOWN, AdapterKind.IDJ_PLUGIN, AdapterKind.REX_WIDGET)
    /** 配置/网盘 Guard 类站：没配网盘登录基本用不了，默认选站与排序靠后并标注。 */
    val needsPanConfig: Boolean get() = kind == AdapterKind.CATVOD &&
        Regex("Guard|Config|MyDrive|PanConfig|Market|Local$", RegexOption.IGNORE_CASE).containsMatchIn(api.removePrefix("csp_"))
    /** XBPQ/XYQ 规则站：ext 是明文规则，映舟自研引擎可直接跑（规则先行回退 jar）。 */
    val isRuleSite: Boolean get() = kind == AdapterKind.CATVOD &&
        dev.yingzhou.app.subscription.rule.RuleSite.isRuleApi(api)
    /** csp 站但接口没带 spider/jar（meijia 实测：32 站无 spider 字段）：
     *  jarFile 必抛「没有 spider/JAR」，不能标可运行、不能当默认站。
     *  规则站豁免：无 spider 靠规则引擎救活，正是引擎的价值。 */
    val missingSpider: Boolean get() = kind == AdapterKind.CATVOD && spider.isBlank() && !isRuleSite
    val searchableFlag: Boolean get() = raw.optInt("searchable", 1) != 0
    /** 默认选站优先级：CMS 直连最稳，其次 py/csp 普通站，配置/网盘站最后。 */
    val defaultRank: Int get() = when {
        !runtimeSupported -> 99
        kind in setOf(AdapterKind.LIVE_M3U, AdapterKind.LIVE_TXT) -> 90
        missingSpider -> 85
        needsPanConfig -> 80
        kind == AdapterKind.EMBY -> 5
        kind in setOf(AdapterKind.CMS_JSON, AdapterKind.CMS_XML, AdapterKind.T4) -> 0
        kind == AdapterKind.REMOTE_PYTHON -> 10
        isRuleSite -> 15
        searchableFlag -> 20
        else -> 30
    }
    val usabilityNote: String get() = when {
        missingSpider -> "接口未带 spider/JAR，此站无法运行，请用同接口的 py/CMS 站"
        needsPanConfig -> "需先在网盘配置里登录/填凭据，未配置时基本用不了"
        kind == AdapterKind.JAVASCRIPT -> unsupportedReason
        kind == AdapterKind.CAT_NODE && raw.optString("yzCatError").isNotBlank() ->
            "猫源展开失败：${raw.optString("yzCatError")}，打开此站会重试"
        else -> ""
    }
    /** Specific unsupported reason for UI; empty when runnable. */
    val unsupportedReason: String get() = when {
        runtimeSupported -> ""
        SubscriptionParser.isCatSourceUrl(api) -> SubscriptionParser.CAT_SOURCE_MESSAGE
        else -> kind.supportNote
    }
}
data class SubscriptionConfig(val id: String, val url: String, val label: String,
    val updatedAt: Long, val sites: List<SubscriptionSite>, val raw: JSONObject,
    val baseUrl: String = url, val importedFromFile: Boolean = false) {
    val runnableCount: Int get() = sites.count { it.runtimeSupported }
    val unsupportedCount: Int get() = sites.size - runnableCount
    /** Guard 打包站：jar 内校验宿主包名/签名，映舟可能整站不可用（牛二
     *  97/97 全 Guard、饭太硬三方 46/49 实测）。导入预检明示占比，
     *  不等用户点开才发现全灭。 */
    val guardCount: Int get() = sites.count {
        it.kind == AdapterKind.CATVOD && it.api.contains("Guard", true) }
    val guardNote: String get() = if (guardCount == 0 || sites.isEmpty()) "" else
        "Guard 站 $guardCount/${sites.size}（约${guardCount * 100 / sites.size}%，签名校验可能不可用" +
            (if (guardCount == sites.size) "，此接口大概率整站不能播" else "") + "）"
    val invalidCount: Int get() = raw.optInt("yzInvalidCount", 0)
    /** First isolation reasons recorded at parse time (sanitized, no URLs). */
    val invalidReasons: List<String> get() {
        val array = raw.optJSONArray("yzInvalidReasons") ?: return emptyList()
        return (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
    }
    val catError: String get() = raw.optString("yzCatError")
    /** 直播分流明示（23 条）：接口入口导入的 M3U/TXT 按内容识别为直播站，
     *  LiveScreen 从全部接口收集，导入摘要与成功提示都要告诉用户去直播看。 */
    val liveCount: Int get() = sites.count {
        it.kind == AdapterKind.LIVE_M3U || it.kind == AdapterKind.LIVE_TXT }
    val liveNote: String get() = if (liveCount == 0) "" else
        "含直播源 $liveCount 个，已转到直播区块"
    val importSummary: String get() = "可运行 $runnableCount · 已识别未支持 $unsupportedCount" +
        (if (liveNote.isNotBlank()) " · $liveNote" else "") +
        (if (guardNote.isNotBlank()) " · $guardNote" else "") +
        (if (catError.isNotBlank()) " · 猫源展开失败：$catError" else "") +
        (if (invalidCount > 0) " · 无效已隔离 $invalidCount" else "") +
        invalidReasons.take(3).takeIf { it.isNotEmpty() }
            ?.joinToString("；", prefix = "（隔离原因：", postfix = "）").orEmpty()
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
            val uri = URI(SubscriptionUrls.normalize(url) ?: url).normalize()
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
    const val CAT_SOURCE_MESSAGE =
        "这是猫源（CatVod Node.js）接口，首次打开会下载 Node 运行时并展开站点"

    /** 猫源 nodejs 的 spider/接口地址以 index.js.md5（或 index.js）结尾。 */
    fun isCatSourceUrl(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith("index.js.md5") || path.endsWith("/index.js")
    }

    fun resolve(base: String, value: String): String {
        if (value.isBlank()) return value
        val trimmed = value.trim()
        // Absolute or protocol-relative: normalize directly so IDN hosts become
        // punycode instead of percent-encoded bytes in the authority.
        SubscriptionUrls.normalize(trimmed)?.let { return it }
        if (trimmed.startsWith("//")) {
            val scheme = base.substringBefore("://", "https")
            SubscriptionUrls.normalize("$scheme:$trimmed")?.let { return it }
        }
        // Chinese paths: encode first, URI rejects them raw.
        val encoded = SubscriptionUrls.encodeLoose(trimmed)
        val origin = SubscriptionUrls.normalize(base) ?: SubscriptionUrls.encodeLoose(base)
        // java.net.URI differs from urljoin for query-only references.
        val resolved = if (encoded.startsWith("?"))
            origin.substringBefore('#').substringBefore('?') + encoded
        else runCatching { URI(origin).resolve(encoded).normalize().toString() }.getOrDefault(encoded)
        return SubscriptionUrls.normalize(resolved) ?: resolved
    }
    fun headers(value: Any?): Map<String, String> {
        // header 三形态：对象 / JSON 字符串 / 原始行串 "User-Agent: x\r\nReferer: y"
        // （py spider 与部分配置常用行串，此前整串丢弃表现为播放 403）。
        // 值类型混写：数组取首个、数字转文本、对象丢弃（旧版 optString
        // 把数组/对象变成 JSON 文本塞进请求头，服务端直接 400/403）。
        fun textOf(raw: Any?): String? = when (raw) {
            null, JSONObject.NULL -> null
            is String -> raw
            is Number, is Boolean -> raw.toString()
            is org.json.JSONArray -> (0 until raw.length())
                .firstNotNullOfOrNull { textOf(raw.opt(it)) }
            else -> null
        }
        fun objectHeaders(obj: JSONObject): Map<String, String> =
            obj.keys().asSequence().mapNotNull { key ->
                textOf(obj.opt(key))?.let { key to it }
            }.toMap()
        val raw: Map<String, String> = when (value) {
            is JSONObject -> objectHeaders(value)
            // 数组形态三写："K: V" 行 / {"name":"K","value":"V"} / ["K","V"]。
            is org.json.JSONArray -> (0 until value.length()).mapNotNull { i ->
                when (val entry = value.opt(i)) {
                    is String -> entry.takeIf { ':' in it }?.let {
                        it.substringBefore(':').trim() to it.substringAfter(':').trim() }
                    is JSONObject -> {
                        val name = listOf("name", "key", "k")
                            .firstNotNullOfOrNull { textOf(entry.opt(it))?.takeIf { v -> v.isNotBlank() } }
                        val headerValue = listOf("value", "val", "v")
                            .firstNotNullOfOrNull { textOf(entry.opt(it)) }
                        if (name != null && headerValue != null) name.trim() to headerValue else null
                    }
                    is org.json.JSONArray -> {
                        val name = textOf(entry.opt(0))?.trim()
                        val headerValue = textOf(entry.opt(1))
                        if (!name.isNullOrBlank() && headerValue != null) name to headerValue else null
                    }
                    else -> null
                }
            }.toMap()
            is String -> runCatching { JSONObject(value) }.getOrNull()?.let { obj ->
                objectHeaders(obj)
            } ?: value.lineSequence().map { it.trim() }.filter { ':' in it }
                .associate { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
            else -> return emptyMap()
        }
        return raw.filter { (key, value) ->
            key.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) && '\r' !in value && '\n' !in value && !key.equals("host", true)
        }
    }
    fun scopedHeaders(from: String, to: String, headers: Map<String, String>): Map<String, String> {
        val a = runCatching { URI(SubscriptionUrls.normalize(from) ?: from) }.getOrNull() ?: return headers
        val b = runCatching { URI(SubscriptionUrls.normalize(to) ?: to) }.getOrNull()
            ?: return headers.filterKeys { it.lowercase() !in setOf("authorization", "cookie", "proxy-authorization") }
        fun port(u: URI) = if (u.port >= 0) u.port else if (u.scheme == "https") 443 else 80
        return if (a.scheme == b.scheme && a.host.equals(b.host, true) && port(a) == port(b)) headers
        else headers.filterKeys { it.lowercase() !in setOf("authorization", "cookie", "proxy-authorization") }
    }
    /** JAR 类名形态：csp_X / 全限定类名 / 裸类名（type=3 时）。 */
    fun isJarApi(api: String): Boolean {
        val a = api.trim()
        return a.startsWith("csp_") || a.startsWith("com.github.catvod.") ||
            a.matches(Regex("[A-Za-z_$][\\w$]*(\\.[A-Za-z_$][\\w$]*)+")) ||
            a.matches(Regex("[A-Z][\\w$]*"))
    }
    /** type=3 槽位里的裸类名（含小写开头，如 mySpider）：JAR 类名形态。 */
    fun isBareClassName(api: String): Boolean =
        api.trim().matches(Regex("[A-Za-z_$][\\w$]*"))

    fun recognize(type: Int, api: String): AdapterKind {
        val path = api.substringBefore('?').substringBefore(';').substringBefore('#').lowercase()
        val http = path.startsWith("http://") || path.startsWith("https://") || path.startsWith("file:")
        return when {
            path.endsWith(".idjplugin") || api.startsWith("idj://", true) -> AdapterKind.IDJ_PLUGIN
            path.endsWith(".rex") || api.startsWith("rex://", true) -> AdapterKind.REX_WIDGET
            api.startsWith("emby://", true) || "/emby/" in path || path.endsWith("/emby") -> AdapterKind.EMBY
            isCatSourceUrl(api) -> AdapterKind.CAT_NODE
            path.endsWith(".py") || api.startsWith("py_") -> AdapterKind.REMOTE_PYTHON
            // T4 是远程 HTTP 服务，端点可能带 .js/.php 后缀，type=4 优先于后缀猜测
            type == 4 && http -> AdapterKind.T4
            // 显式 type=0/1/2 是 CMS 声明，优先于 drpy 字样猜测：
            // api 在 drpy 子域/路径下的 CMS 站此前被误判 JS 不可用。
            type == 0 -> AdapterKind.CMS_XML
            type == 1 || type == 2 -> AdapterKind.CMS_JSON
            path.endsWith(".js") || api.contains("drpy", true) || api.startsWith("js_") -> AdapterKind.JAVASCRIPT
            path.endsWith(".m3u") || path.endsWith(".m3u8") -> AdapterKind.LIVE_M3U
            path.endsWith(".txt") -> AdapterKind.LIVE_TXT
            isJarApi(api) || (type == 3 && isBareClassName(api)) -> AdapterKind.CATVOD
            type == 4 -> AdapterKind.T4
            // type=3 是本地脚本/JAR 槽位：HTTP 地址按 JS 脚本源识别，不再 UNKNOWN 丢站
            type == 3 && http -> AdapterKind.JAVASCRIPT
            // type 缺失/未知但地址是 MacCMS 经典形态（api.php/provide/vod）：
            // 按 CMS JSON 跑总比 UNKNOWN 整站不可用强；显式 type 已在上面优先。
            http && ("/provide/vod" in path || path.endsWith("api.php") ||
                "/api.php/" in path) -> AdapterKind.CMS_JSON
            path.endsWith(".xml") -> AdapterKind.CMS_XML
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
        val reasons = mutableListOf<String>()
        root.optJSONArray("yzInvalidReasons")?.let { saved ->
            for (i in 0 until saved.length()) saved.optString(i).takeIf { it.isNotBlank() }?.let { reasons += it }
        }
        val accepted = JSONArray()
        val sites = (0 until entries.length()).mapNotNull { index ->
            try {
                val site = entries.optJSONObject(index) ?: error("站点不是对象")
                val rawApi = (site.opt("api") as? String)?.trim().orEmpty()
                require(rawApi.isNotBlank()) { "站点缺少api" }
                // py_xxx 形态：api 是类名、ext 才是 .py 脚本地址（ok线路等
                // 多仓常见）。不识别会整站 UNKNOWN 不可用；改写 api 为脚本
                // 地址并清空 ext（ext 原本不是 extend 参数）。
                val extText = (site.opt("ext") as? String)?.trim().orEmpty()
                val extPath = extText.substringBefore('?').substringBefore(';')
                val scriptExt = when {
                    rawApi.startsWith("py_") && extPath.endsWith(".py", true) -> extText
                    rawApi.startsWith("js_") && extPath.endsWith(".js", true) -> extText
                    else -> ""
                }
                if (scriptExt.isNotEmpty()) site.put("ext", "")
                // type=3 裸类名（含小写）是 JAR 类名，不能当相对 URL 解析。
                val bareClass = site.optInt("type", -1) == 3 && isBareClassName(rawApi)
                val api = when {
                    scriptExt.isNotEmpty() -> resolve(url, scriptExt)
                    isJarApi(rawApi) || bareClass || rawApi.startsWith("py_") || rawApi.startsWith("js_") -> rawApi
                    else -> resolve(url, rawApi)
                }
                val uri = URI(api)
                val protocol = uri.scheme?.lowercase()
                require((protocol in setOf("http", "https") && !uri.host.isNullOrBlank()) || protocol == "file" ||
                    isJarApi(api) || bareClass || api.startsWith("py_") || api.startsWith("js_") ||
                    protocol in setOf("emby", "idj", "rex")) { "站点地址协议无效" }
                var kind = recognize(site.optInt("type", -1), api)
                if (site.optString("yzLiveFormat") == "m3u") kind = AdapterKind.LIVE_M3U
                if (site.optString("yzLiveFormat") == "txt") kind = AdapterKind.LIVE_TXT
                // 内容识别的脚本源（地址无后缀）：识别层结论优先于后缀猜测，
                // 否则无后缀 py 源会被 type=3+http 误判 JS。
                if (site.optString("yzKind") == "python") kind = AdapterKind.REMOTE_PYTHON
                if (site.optString("yzKind") == "js") kind = AdapterKind.JAVASCRIPT
                when (site.optString("yzKind")) {
                    "emby" -> kind = AdapterKind.EMBY
                    "idj" -> kind = AdapterKind.IDJ_PLUGIN
                    "rex" -> kind = AdapterKind.REX_WIDGET
                }
                if (site.optString("type").equals("emby", true) ||
                    site.optString("kind").equals("emby", true)) kind = AdapterKind.EMBY
                if (site.optString("yzCatBundle").isNotBlank()) kind = AdapterKind.CAT_NODE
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
            } catch (e: Exception) {
                invalid++
                if (reasons.size < 5) isolationReason(e)?.let { if (it !in reasons) reasons += it }
                null
            }
        }
        require(sites.isNotEmpty()) { "未找到有效站点，原配置不会替换" }
        root.put("sites", accepted).put("yzInvalidCount", invalid)
            .put("yzInvalidReasons", JSONArray(reasons.take(5)))
        return SubscriptionConfig(group, url, label.ifBlank { runCatching { URI(SubscriptionUrls.normalize(url) ?: url).host }.getOrNull().orEmpty().ifBlank { "导入接口" } }, stamp, sites, root)
    }

    /** Sanitized one-line isolation reason: no URLs, bounded length. */
    fun isolationReason(error: Exception): String? {
        val message = error.message?.replace(Regex("https?://\\S+"), "地址")
            ?.replace(Regex("[\\r\\n]+"), " ")?.trim()?.take(60)
        return message?.takeIf { it.isNotBlank() }
    }
}
