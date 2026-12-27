package dev.yingzhou.app.subscription

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI

/** Pure import adapter. Never fetches a URL or executes a source while recognizing it. */
internal object SubscriptionFormats {
    fun normalize(origin: String, text: String): JSONObject {
        // 猫源 nodejs 地址直接导入：md5 正文生成单站配置，bundle 地址存 spider
        if (SubscriptionParser.isCatSourceUrl(origin) && !text.trimStart().startsWith("{")) {
            return CatNodeSource.importDocument(origin, text)
                ?: throw SubscriptionFailure("格式", "CAT_NODEJS", "猫源 index.js.md5 正文不是32位MD5，请确认链接有效")
        }
        // 文本层封装（文件导入/已下载文本）：base64/hex/242x 先解开，解不开明确诊断
        val unwrapped = SubscriptionCodec.unwrap(text)
        val trimmed = unwrapped.trimStart().removePrefix("\uFEFF").trim()
        require(trimmed.isNotEmpty()) { "配置正文为空" }
        if (trimmed.matches(Regex("[0-9a-fA-F]{32}")) && origin.contains("md5", true))
            return CatNodeSource.importDocument(origin, trimmed)
                ?: throw SubscriptionFailure("格式", "CAT_NODEJS", "猫源 index.js.md5 正文不是32位MD5，请确认链接有效")
        if (trimmed.startsWith("<!doctype html", true) || trimmed.startsWith("<html", true)) {
            // 验证码/人机挑战页（Cloudflare 等）：不是官网落地页，页内链接
            // 多是挑战脚本，抽候选只会让用户白点；明示过盾路径，不假装候选。
            if (isChallengePage(trimmed)) throw SubscriptionFailure("格式", "HTML_CHALLENGE",
                "该地址返回的是验证码/人机验证页，站方拦截了本次请求；请换网络重试，或在浏览器打开该地址完成验证后换用真实接口直链导入")
            // 落地页（嗷呜/星河/饭太硬/菜妮丝/肥猫实测）：正文是官网页不是配置。
            // 页内若有真实配置候选（./jm/、IP/tv 等）抛线路选择让用户点选，
            // 不假装导入成功；没有候选给人话原因（白名单/特定路径/官网）。
            val candidates = landingCandidates(origin, trimmed)
            if (candidates.isNotEmpty()) throw SubscriptionLineSelection(candidates, 0, origin)
            throw SubscriptionFailure("格式", "HTML_LANDING",
                "该地址返回的是官网落地页，不是接口配置；可能需要白名单、特定路径（如 /tv、/jm）或在官网获取真实接口地址后再导入")
        }
        // XMLTV 是节目单不是频道流：明确识别，直播专区会存为备用 EPG，不误判加密/CMS。
        if (EpgGuide.isXmltv(trimmed))
            throw SubscriptionFailure("格式", "EPG_XMLTV",
                "这是 EPG 节目单（XMLTV），不是直播频道源；已可作为节目单使用，频道请导入 M3U/TXT 直播源")
        // JSONP 回调 / JS 赋值封装：callback({...})、var config = {...};
        // 不剥壳整份配置会被判未识别。
        val unwrappedJson = Regex(
            "(?s)^(?:[A-Za-z_$][\\w$]*\\s*\\(\\s*|(?:var|let|const)\\s+[A-Za-z_$][\\w$]*\\s*=\\s*)(\\{.*\\}|\\[.*\\])\\s*\\)?\\s*;?$")
            .matchEntire(trimmed)?.groupValues?.get(1) ?: trimmed
        val clean = if (unwrappedJson.startsWith("{") || unwrappedJson.startsWith("[") || unwrappedJson.startsWith("//") || unwrappedJson.startsWith("/*"))
            SubscriptionDocument.clean(unwrappedJson) else unwrappedJson
        val value = if (clean.startsWith("{") || clean.startsWith("["))
            runCatching { JSONTokener(clean).nextValue() }.getOrNull() else null
        var invalid = 0
        val reasons = mutableListOf<String>()
        fun note(error: Exception) {
            if (reasons.size < 5) SubscriptionParser.isolationReason(error)
                ?.let { if (it !in reasons) reasons += it }
        }
        // 多仓形态：{"storeHouse":[{"sourceName":..,"sourceUrl":..}]}（猫影视系）
        // 与纯线路数组 [{"name":..,"url":..}]（无 api）：都是选仓后下载，
        // 与 urls 多线路同走线路选择，不当站点硬解析。
        (value as? JSONObject)?.optJSONArray("storeHouse")?.let { houses ->
            val lines = (0 until houses.length()).mapNotNull { i ->
                val item = houses.optJSONObject(i) ?: return@mapNotNull null
                val raw = item.optString("sourceUrl").ifBlank { item.optString("url") }.trim()
                if (raw.isBlank()) null else SubscriptionLine(
                    item.optString("sourceName").ifBlank { item.optString("name") }.ifBlank { "仓库${i + 1}" },
                    SubscriptionParser.resolve(origin, raw))
            }.filter { runCatching { URI(it.url).scheme in setOf("http", "https") }.getOrDefault(false) }
            if (lines.isNotEmpty()) throw SubscriptionLineSelection(lines, houses.length() - lines.size, origin)
        }
        if (value is JSONArray && value.length() in 1..5000 &&
            (0 until value.length()).all { value.optJSONObject(it)?.optString("api").isNullOrBlank() } &&
            (0 until value.length()).any { value.optJSONObject(it)?.optString("url")?.isNotBlank() == true }) {
            val lines = (0 until value.length()).mapNotNull { i ->
                val item = value.optJSONObject(i) ?: return@mapNotNull null
                val raw = item.optString("url").trim()
                if (raw.isBlank()) null else SubscriptionLine(
                    item.optString("name").ifBlank { "线路${i + 1}" },
                    SubscriptionParser.resolve(origin, raw))
            }.filter { runCatching { URI(it.url).scheme in setOf("http", "https") }.getOrDefault(false) }
            if (lines.isNotEmpty()) throw SubscriptionLineSelection(lines, value.length() - lines.size, origin)
        }
        val root = when (value) {
            is JSONArray -> arrayDocument(value)
            is JSONObject -> {
                var current: JSONObject = value
                var depth = 0
                while (!current.has("sites") && !current.has("lives") && !current.has("urls") && !current.has("api") && !current.has("list") && current.has("data")) {
                    require(depth++ < 8) { "data包裹层数过多" }
                    val nested = when (val data = current.opt("data")) {
                        is JSONObject -> JSONObject(data.toString())
                        is JSONArray -> arrayDocument(data)
                        is String -> {
                            // data 可能是 JSON 字符串，也可能是 base64/hex 封装的配置正文。
                            val inner = SubscriptionCodec.decodeText(data)
                                ?: data
                            when (val parsed = JSONTokener(SubscriptionDocument.clean(inner)).nextValue()) {
                                is JSONObject -> parsed
                                is JSONArray -> arrayDocument(parsed)
                                else -> error("data不是配置对象或数组")
                            }
                        }
                        else -> error("data不是配置对象或数组")
                    }
                    // Parent resource metadata survives common API envelopes.
                    for (key in listOf("spider", "header", "headers")) if (!nested.has(key) && current.has(key)) nested.put(key, current.opt(key))
                    current = nested
                }
                current
            }
            else -> JSONObject()
        }
        // Emby/Jellyfin：{"type":"emby","server":..,"apiKey":..} 或 System/Info 响应
        run {
            val declared = listOf(root.optString("type"), root.optString("kind"))
                .any { it.equals("emby", true) || it.equals("jellyfin", true) }
            val server = listOf("server", "serverUrl", "host", "url", "api")
                .firstNotNullOfOrNull { root.optString(it).takeIf { v -> v.startsWith("http") } }
            val systemInfo = root.has("ServerName") && root.has("Version") && root.has("Id")
            if ((declared && server != null) || systemInfo) {
                val api = server ?: origin
                val site = JSONObject().put("key", "emby")
                    .put("name", root.optString("name").ifBlank { root.optString("ServerName") }.ifBlank { "Emby" })
                    .put("api", SubscriptionParser.resolve(origin, api)).put("type", 4)
                    .put("yzKind", "emby").put("ext", root.toString())
                return JSONObject().put("sites", JSONArray().put(site))
                    .put("yzInvalidCount", 0).put("yzNormalized", true)
            }
        }
        root.optJSONArray("urls")?.let { urls ->
            require(urls.length() in 1..5000) { "线路数须为1至5000" }
            val lines = (0 until urls.length()).mapNotNull { i ->
                try {
                    // 线路条目字符串形态 {"urls":["https://…"]} 同样打捞。
                    val item = urls.optJSONObject(i)
                        ?: (urls.opt(i) as? String)?.let { JSONObject().put("url", it) }
                        ?: error("线路不是对象")
                    val raw = (item.opt("url") as? String)?.trim().orEmpty()
                    require(raw.isNotBlank())
                    val url = SubscriptionParser.resolve(origin, raw)
                    val uri = URI(url)
                    require(uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank())
                    SubscriptionLine(item.optString("name").ifBlank { "线路${i + 1}" }, url)
                } catch (e: Exception) { invalid++; note(e); null }
            }
            require(lines.isNotEmpty()) { "多线路配置没有有效HTTP(S)线路" }
            throw SubscriptionLineSelection(lines, invalid, origin)
        }
        // Re-parse the immutable normalized snapshot without expanding lives again.
        if (root.optBoolean("yzNormalized")) return root
        // sites 键值对象形态 {"sites":{"a":{...},"b":{...}}}：打捞为数组，
        // 键名补作 key；此前整份导入直接报错。
        (root.opt("sites") as? JSONObject)?.let { keyed ->
            val array = JSONArray()
            keyed.keys().forEach { name ->
                keyed.optJSONObject(name)?.let { site ->
                    if (!site.has("key")) site.put("key", name)
                    array.put(site)
                }
            }
            root.put("sites", array)
        }
        val entries = root.optJSONArray("sites") ?: JSONArray()
        if (root.has("sites")) require(root.opt("sites") is JSONArray) { "sites须为站点数组" }
        if (!root.has("sites") && root.opt("api") is String) entries.put(JSONObject(root.toString()))
        root.opt("lives")?.let { lives ->
            val array = when (lives) { is JSONArray -> lives; is JSONObject -> JSONArray().put(lives); else -> { invalid++; JSONArray() } }
            require(array.length() <= 5000) { "直播站点过多" }
            for (i in 0 until array.length()) {
                try {
                    // 直播条目字符串形态 {"lives":["https://…m3u"]} 同样打捞。
                    val live = array.optJSONObject(i)
                        ?: (array.opt(i) as? String)?.let { JSONObject().put("url", it) }
                        ?: error("直播站点不是对象")
                    val channels = live.optJSONArray("channels")
                    val site = JSONObject(live.toString()).put("key", "live-$i").put("type", 99)
                        .put("name", live.optString("name").ifBlank { "直播${i + 1}" })
                    if (channels != null) {
                        require(channels.length() <= 20000) { "直播频道过多" }
                        val playlist = StringBuilder("#EXTM3U\n")
                        var count = 0
                        for (j in 0 until channels.length()) {
                            val channel = channels.optJSONObject(j)
                            if (channel == null) { invalid++; continue }
                            val urls = channel.optJSONArray("urls") ?: JSONArray().apply {
                                channel.opt("url")?.let { put(it) }
                            }
                            if (urls.length() == 0) invalid++
                            val channelGroup = channel.optString("group").ifBlank {
                                channel.optString("group-title") }.ifBlank { live.optString("name") }
                            val channelLogo = channel.optString("logo").ifBlank {
                                channel.optString("pic") }.ifBlank { channel.optString("tvg-logo") }
                            val channelHeaders = SubscriptionParser.headers(channel.opt("headers")) +
                                SubscriptionParser.headers(channel.opt("header")) +
                                listOf("User-Agent" to channel.optString("ua").ifBlank { channel.optString("userAgent") },
                                    "Referer" to channel.optString("referer").ifBlank { channel.optString("referrer") })
                                    .filter { it.second.isNotBlank() }.toMap()
                            for (k in 0 until minOf(urls.length(), 20000)) {
                                try {
                                    val raw = (urls.opt(k) as? String)?.trim().orEmpty()
                                    require(raw.isNotBlank())
                                    // 管道参数 |User-Agent=..|Referer=.. 原样保留给播放层解析
                                    val pipe = raw.substringAfter('|', "")
                                    val url = SubscriptionParser.resolve(origin, raw.substringBefore('|'))
                                    val uri = URI(url)
                                    require(uri.scheme == "file" || (uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank()))
                                    val title = display(channel.optString("name").ifBlank { "频道${j + 1}" })
                                    playlist.append("#EXTINF:-1 group-title=\"").append(attribute(channelGroup)).append("\"")
                                    if (channelLogo.isNotBlank()) playlist.append(" tvg-logo=\"")
                                        .append(attribute(SubscriptionParser.resolve(origin, channelLogo))).append("\"")
                                    playlist.append(',').append(title).append('\n')
                                    channelHeaders.forEach { (key, value) ->
                                        val option = when (key.lowercase()) {
                                            "user-agent" -> "http-user-agent"
                                            "referer", "referrer" -> "http-referrer"
                                            else -> null
                                        }
                                        if (option != null && '\n' !in value && '\r' !in value)
                                            playlist.append("#EXTVLCOPT:").append(option).append('=')
                                                .append(value).append('\n')
                                    }
                                    playlist.append(url)
                                    if (pipe.isNotBlank()) playlist.append('|').append(pipe)
                                    playlist.append('\n')
                                    count++
                                } catch (e: Exception) { invalid++; note(e) }
                            }
                        }
                        require(count > 0) { "直播频道为空" }
                        site.put("api", origin).put("yzLiveFormat", "m3u").put("yzPlaylistText", playlist.toString())
                    } else {
                        val raw = (live.opt("url") as? String)?.trim().orEmpty()
                        require(raw.isNotBlank()) { "直播缺少url或channels" }
                        site.put("api", raw).put("yzLiveFormat", if (raw.substringBefore('?').endsWith(".txt", true)) "txt" else "m3u")
                    }
                    entries.put(site)
                } catch (e: Exception) { invalid++; note(e) }
            }
        }
        if (entries.length() == 0 && !root.has("sites") && !root.has("lives")) {
            val cmsList = root.optJSONArray("list")
            val cms = cmsList != null && (root.has("class") || root.has("page") || root.has("pagecount") || root.has("total") ||
                (0 until cmsList.length()).any { cmsList.optJSONObject(it)?.has("vod_id") == true })
            val m3u = clean.startsWith("#EXTM3U", true) || clean.startsWith("#EXTINF:", true)
            val txt = !m3u && clean.lineSequence().any { line ->
                // 频道名含逗号时按 txtNameValue 口径找地址逗号。
                txtNameValue(line)?.second?.let { it.equals("#genre#", true) || it.startsWith("http://", true) || it.startsWith("https://", true) } == true
            }
            val path = runCatching { URI(SubscriptionUrls.normalize(origin) ?: origin).path }
                .getOrNull().orEmpty().lowercase()
            // 纯地址逐行直播表（无 #EXTM3U、无频道名逗号）：LivePlaylist 能播，
            // 此前识别层直接拒。
            val plainUrls = !m3u && !txt && clean.lineSequence()
                .map { it.trim() }.filter { it.isNotEmpty() }
                .let { lines -> lines.any() && lines.all {
                    it.startsWith("http://", true) || it.startsWith("https://", true) ||
                        it.startsWith("rtsp://", true) || it.startsWith("rtmp://", true) } }
            // 脚本内容识别（地址无后缀时）：类名不叫 Spider 的 py 源、drpy 规则。
            val head = clean.take(8192)
            val pyContent = "class Spider" in clean || "from base.spider" in head || "(Spider)" in head ||
                Regex("(?m)^\\s*def\\s+(homeContent|categoryContent|detailContent|playerContent|searchContent)\\s*\\(")
                    .containsMatchIn(head)
            val idjContent = path.endsWith(".idjplugin") || "idj1" in head ||
                Regex("(?m)manifest\\s*[:=].{0,200}(shortdrama|video|live)").containsMatchIn(head)
            val rexContent = path.endsWith(".rex") || "WidgetMetadata" in head
            val jsContent = "var rule" in head || "var rule" in trimmed.take(8192) || "__jsEvalReturn" in head ||
                Regex("(?m)^\\s*rule\\s*=\\s*\\{").containsMatchIn(head)
            // 单直播对象 {"name":"..","url":"..m3u"}（无 sites/lives 包裹）。
            val singleLiveUrl = (root.opt("url") as? String)?.trim().orEmpty()
            val site = when {
                m3u || txt || plainUrls -> {
                    validatePlaylist(origin, clean)
                    JSONObject().put("key", "live").put("name", "直播").put("api", origin).put("type", 99)
                        .put("yzLiveFormat", if (m3u) "m3u" else "txt").put("yzPlaylistText", clean)
                }
                (singleLiveUrl.startsWith("http://", true) || singleLiveUrl.startsWith("https://", true)) &&
                    (root.optInt("type", -1) == 99 ||
                        singleLiveUrl.substringBefore('?').lowercase()
                            .let { it.endsWith(".m3u") || it.endsWith(".m3u8") || it.endsWith(".txt") }) ->
                    JSONObject().put("key", "live")
                        .put("name", root.optString("name").ifBlank { "直播" })
                        .put("api", SubscriptionParser.resolve(origin, singleLiveUrl)).put("type", 99)
                        .put("yzLiveFormat",
                            if (singleLiveUrl.substringBefore('?').endsWith(".txt", true)) "txt" else "m3u")
                cms -> JSONObject().put("key", "api").put("name", "CMS JSON").put("api", origin).put("type", 1)
                clean.startsWith("<") -> JSONObject().put("key", "xml").put("name", "CMS XML").put("api", origin).put("type", 0)
                idjContent -> JSONObject().put("key", "idj").put("name", "iDuanju 插件").put("api", origin).put("type", 3).put("yzKind", "idj")
                rexContent -> JSONObject().put("key", "rex").put("name", "Rex JS 模块").put("api", origin).put("type", 3).put("yzKind", "rex")
                pyContent || path.endsWith(".py") -> JSONObject().put("key", "python").put("name", "Python").put("api", origin).put("type", 3).put("yzKind", "python")
                jsContent || path.endsWith(".js") -> JSONObject().put("key", "js").put("name", "JavaScript").put("api", origin).put("type", 3).put("yzKind", "js")
                else -> {
                    // 白名单提示文本（easy单仓实测）：正文是说明文字+真实接口
                    // 地址，提取候选让用户点选；无候选才报未识别。
                    val candidates = landingCandidates(origin, clean)
                    if (candidates.isNotEmpty()) throw SubscriptionLineSelection(candidates, 0, origin)
                    error("未识别的订阅或接口：需要TVBox站点、CMS列表或直播M3U/TXT")
                }
            }
            entries.put(site)
        }
        require(entries.length() > 0) { "配置里没有站点（sites 为空且无直播站点），原配置不会替换" }
        // 配置自带 hosts 映射（FongMi 形态 ["host=ip", ...]）：登记给 DNS
        // 兜底层，导入与播放取链共用；只登记不落盘，重启后随接口更新恢复。
        root.optJSONArray("hosts")?.let { hosts ->
            dev.yingzhou.app.net.HostsRegistry.register(
                (0 until hosts.length()).map { hosts.optString(it) })
        }
        return root.put("sites", entries).put("yzInvalidCount", invalid)
            .put("yzInvalidReasons", JSONArray(reasons.take(5))).put("yzNormalized", true)
    }

    /** Prevent importing an empty list or silently losing relative file channels. */
    fun validatePlaylist(origin: String, text: String) {
        var valid = 0
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith('#')) continue
            val split = txtNameValue(line)
            val value = if (split != null && !line.startsWith("http://", true) && !line.startsWith("https://", true)) split.second else line
            if (value.equals("#genre#", true)) continue
            val link = value.substringBefore('|').substringBefore('#')
            val uri = runCatching { URI(SubscriptionParser.resolve(origin, link)) }.getOrNull() ?: continue
            require(uri.scheme != "file") { "直播文件含相对频道地址，请填写原配置HTTP(S)资源基址" }
            if (uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank()) valid++
        }
        require(valid > 0) { "直播列表没有有效HTTP(S)频道" }
    }

    private fun arrayDocument(array: JSONArray): JSONObject {
        val cms = (0 until array.length()).any { array.optJSONObject(it)?.has("vod_id") == true } &&
            (0 until array.length()).none { array.optJSONObject(it)?.has("api") == true }
        // 多仓 data 包裹形态 {"data":[{"name":..,"url":..}]}：条目全是
        // 线路（有 url、无 api、无 vod_id）时归一为 urls 走线路选择，
        // 此前被当 sites 硬解析、全员缺 api 整仓报错。
        val lines = array.length() in 1..5000 &&
            (0 until array.length()).all { i ->
                val item = array.optJSONObject(i)
                item != null && item.optString("url").isNotBlank() &&
                    item.optString("api").isBlank() && !item.has("vod_id")
            }
        return JSONObject().put(when { cms -> "list"; lines -> "urls"; else -> "sites" }, array)
    }

    /**
     * 验证码/人机挑战页强标记。只认挑战页独有串（Cloudflare 挑战脚本、
     * Just a moment、明确的验证文案），普通官网带登录验证码字样不误判，
     * 避免把真落地页的配置候选吞掉。
     */
    internal fun isChallengePage(html: String): Boolean {
        val head = html.take(16384).lowercase()
        return listOf("cf-challenge", "challenge-platform", "__cf_chl",
            "just a moment", "attention required", "checking your browser",
            "verify you are human", "人机验证", "滑动完成验证", "请完成安全验证",
            "请输入验证码").any { it in head }
    }

    /**
     * 落地页/提示文本里的真实配置候选：绝对 URL + HTML 相对 href。
     * 只收配置形态（.json/.txt/.jpg伪装/.m3u 或 /tv /stv /jm /api 等路径、
     * IP 主机），排除网盘分享/社交/统计/CDN 静态资源，避免把官网链接
     * 当接口让用户白点。候选经线路选择 UI 由用户确认，不自动跟随。
     */
    internal fun landingCandidates(origin: String, text: String): List<SubscriptionLine> {
        val excludedHosts = listOf("pan.quark.cn", "pan.baidu.com", "qm.qq.com", "cdnjs.cloudflare.com",
            "googletagmanager.com", "google-analytics.com", "gstatic.com", "googleapis.com",
            "qlogo.cn", "xiaomark.com", "github.com")
        val excludedExt = listOf(".apk", ".css", ".js", ".gif", ".svg", ".ico",
            ".woff", ".woff2", ".mp4", ".webp", ".jpeg")
        val configExt = listOf(".json", ".txt", ".jpg", ".png", ".m3u", ".zip")
        val configPaths = setOf("tv", "stv", "jm", "api", "config", "tvbox", "jk")
        val found = LinkedHashMap<String, SubscriptionLine>()
        fun consider(raw: String) {
            val cleaned = raw.replace("&amp;", "&").trim().trimEnd('.', ',', ';', ')', ']', '。', '，')
            if (cleaned.isBlank() || cleaned.startsWith("#")) return
            val url = SubscriptionParser.resolve(origin, cleaned)
            val uri = runCatching { URI(url) }.getOrNull() ?: return
            if (uri.scheme !in setOf("http", "https") || uri.host.isNullOrBlank()) return
            val host = uri.host.lowercase()
            val path = uri.path.orEmpty().lowercase()
            // github.com 仓库页不是接口，但 /raw/ 直链与 .json/.txt 文件链
            // 是常见配置托管形态，放行后仍须过下面的 configLike 判定。
            val githubConfig = host == "github.com" &&
                ("/raw/" in path || path.endsWith(".json") || path.endsWith(".txt"))
            if (!githubConfig && excludedHosts.any { host == it || host.endsWith(".$it") }) return
            if (excludedExt.any { path.endsWith(it) }) return
            val ipHost = host.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}"))
            val lastSegment = path.trimEnd('/').substringAfterLast('/')
            // .jpg 多半是收款码/头像/配图（菜妮丝 alipay.jpg、肥猫 avatar.jpg
            // 实测），只有文件名像接口（tv/config/api/jk）或托管在代码/网盘
            // 直链域时才算伪装配置候选。
            val jpgConfigLike = !(path.endsWith(".jpg") || path.endsWith(".png")) ||
                listOf("tv", "config", "api", "jk", "interface").any { it in lastSegment } ||
                host.contains("kstore") || host.contains("githubusercontent") ||
                host.startsWith("gh-proxy") || host.startsWith("ghproxy")
            val configLike = jpgConfigLike &&
                (configExt.any { path.endsWith(it) } || lastSegment in configPaths ||
                    (ipHost && path.isNotBlank() && path != "/"))
            if (!configLike) return
            if (SubscriptionLineSelection.identity(url) ==
                SubscriptionLineSelection.identity(origin)) return
            found.putIfAbsent(SubscriptionLineSelection.identity(url),
                SubscriptionLine("$host$path".take(60), url))
        }
        Regex("(?i)https?://[^\\s\"'<>]+").findAll(text).forEach { consider(it.value) }
        Regex("(?i)(?:href|src)\\s*=\\s*[\"']([^\"']+)[\"']").findAll(text).forEach { consider(it.groupValues[1]) }
        // 高置信候选排前再截断，页面资源不挤掉真实线路（评审 P3-01）。
        fun score(line: SubscriptionLine): Int {
            val path = runCatching { URI(line.url).path.orEmpty().lowercase() }.getOrDefault("")
            return when {
                path.endsWith(".json") || path.endsWith(".txt") -> 0
                path.trimEnd('/').substringAfterLast('/') in configPaths -> 1
                else -> 2
            }
        }
        return found.values.sortedBy(::score).take(20)
    }

    private fun display(value: String) = value.replace('\r', ' ').replace('\n', ' ')
    private fun attribute(value: String) = display(value).replace('"', '＂')
}
