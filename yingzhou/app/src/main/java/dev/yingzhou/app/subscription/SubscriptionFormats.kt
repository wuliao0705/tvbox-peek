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
        require(!trimmed.startsWith("<!doctype html", true) && !trimmed.startsWith("<html", true)) { "返回的是HTML网页" }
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
        root.optJSONArray("urls")?.let { urls ->
            require(urls.length() in 1..5000) { "线路数须为1至5000" }
            val lines = (0 until urls.length()).mapNotNull { i ->
                try {
                    val item = urls.optJSONObject(i) ?: error("线路不是对象")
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
                    val live = array.optJSONObject(i) ?: error("直播站点不是对象")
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
                val split = line.indexOfAny(charArrayOf(',', '，'))
                split > 0 && line.substring(split + 1).trim().let { it.equals("#genre#", true) || it.startsWith("http://", true) || it.startsWith("https://", true) }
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
                pyContent || path.endsWith(".py") -> JSONObject().put("key", "python").put("name", "Python").put("api", origin).put("type", 3).put("yzKind", "python")
                jsContent || path.endsWith(".js") -> JSONObject().put("key", "js").put("name", "JavaScript").put("api", origin).put("type", 3).put("yzKind", "js")
                else -> error("未识别的订阅或接口：需要TVBox站点、CMS列表或直播M3U/TXT")
            }
            entries.put(site)
        }
        require(entries.length() > 0) { "配置里没有站点（sites 为空且无直播站点），原配置不会替换" }
        return root.put("sites", entries).put("yzInvalidCount", invalid)
            .put("yzInvalidReasons", JSONArray(reasons.take(5))).put("yzNormalized", true)
    }

    /** Prevent importing an empty list or silently losing relative file channels. */
    fun validatePlaylist(origin: String, text: String) {
        var valid = 0
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith('#')) continue
            val comma = line.indexOfAny(charArrayOf(',', '，'))
            val value = if (comma >= 0 && !line.startsWith("http://", true) && !line.startsWith("https://", true)) line.substring(comma + 1).trim() else line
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
        return JSONObject().put(if (cms) "list" else "sites", array)
    }

    private fun display(value: String) = value.replace('\r', ' ').replace('\n', ' ')
    private fun attribute(value: String) = display(value).replace('"', '＂')
}
