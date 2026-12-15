package dev.yingzhou.app.subscription

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI

/** Pure import adapter. Never fetches a URL or executes a source while recognizing it. */
internal object SubscriptionFormats {
    fun normalize(origin: String, text: String): JSONObject {
        val trimmed = text.trimStart().removePrefix("\uFEFF").trim()
        require(trimmed.isNotEmpty()) { "配置正文为空" }
        require(!trimmed.startsWith("<!doctype html", true) && !trimmed.startsWith("<html", true)) { "返回的是HTML网页" }
        val clean = if (trimmed.startsWith("{") || trimmed.startsWith("[") || trimmed.startsWith("//") || trimmed.startsWith("/*"))
            SubscriptionDocument.clean(trimmed) else trimmed
        val value = if (clean.startsWith("{") || clean.startsWith("[")) JSONTokener(clean).nextValue() else null
        var invalid = 0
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
                        is String -> when (val parsed = JSONTokener(SubscriptionDocument.clean(data)).nextValue()) {
                            is JSONObject -> parsed
                            is JSONArray -> arrayDocument(parsed)
                            else -> error("data不是配置对象或数组")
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
                } catch (_: Exception) { invalid++; null }
            }
            require(lines.isNotEmpty()) { "多线路配置没有有效HTTP(S)线路" }
            throw SubscriptionLineSelection(lines, invalid, origin)
        }
        // Re-parse the immutable normalized snapshot without expanding lives again.
        if (root.optBoolean("yzNormalized")) return root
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
                            for (k in 0 until minOf(urls.length(), 20000)) {
                                try {
                                    val raw = (urls.opt(k) as? String)?.trim().orEmpty()
                                    require(raw.isNotBlank())
                                    val url = SubscriptionParser.resolve(origin, raw)
                                    val uri = URI(url)
                                    require(uri.scheme == "file" || (uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank()))
                                    val title = display(channel.optString("name").ifBlank { "频道${j + 1}" })
                                    playlist.append("#EXTINF:-1 group-title=\"").append(attribute(live.optString("name")))
                                        .append("\",").append(title).append('\n').append(url).append('\n')
                                    count++
                                } catch (_: Exception) { invalid++ }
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
                } catch (_: Exception) { invalid++ }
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
            val path = URI(origin).path.orEmpty().lowercase()
            val site = when {
                m3u || txt -> {
                    validatePlaylist(origin, clean)
                    JSONObject().put("key", "live").put("name", "直播").put("api", origin).put("type", 99)
                        .put("yzLiveFormat", if (m3u) "m3u" else "txt").put("yzPlaylistText", clean)
                }
                cms -> JSONObject().put("key", "api").put("name", "CMS JSON").put("api", origin).put("type", 1)
                clean.startsWith("<") -> JSONObject().put("key", "xml").put("name", "CMS XML").put("api", origin).put("type", 0)
                clean.contains("class Spider") || path.endsWith(".py") -> JSONObject().put("key", "python").put("name", "Python").put("api", origin).put("type", 3)
                path.endsWith(".js") -> JSONObject().put("key", "js").put("name", "JavaScript").put("api", origin).put("type", 3)
                else -> error("未识别的订阅或接口：需要TVBox站点、CMS列表或直播M3U/TXT")
            }
            entries.put(site)
        }
        return root.put("sites", entries).put("yzInvalidCount", invalid).put("yzNormalized", true)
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
