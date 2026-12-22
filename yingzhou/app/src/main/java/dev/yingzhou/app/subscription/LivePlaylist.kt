package dev.yingzhou.app.subscription

import dev.yingzhou.app.data.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** One load per site at a time. Never hold the LRU lock over a download or parse. */
internal class LivePlaylistCache(private val download: (SubscriptionSite) -> SubscriptionDownload) {
    private class Slot {
        val mutex = Mutex()
        var snapshot: Snapshot? = null
        var users = 0 // Includes waiters; an in-flight slot cannot be evicted.
    }
    private class Snapshot(val site: SubscriptionSite, val text: String?, val list: LivePlaylist) {
        val loaded = System.nanoTime()
    }
    private val slots = LinkedHashMap<String, Slot>(4, 0.75f, true)
    private fun trim() {
        val iterator = slots.entries.iterator()
        while (slots.size > 3 && iterator.hasNext()) {
            if (iterator.next().value.users == 0) iterator.remove()
        }
    }

    /**
     * 失效某源缓存（直播专区「刷新」/源管理「测速」用）：下次 get 重新下载。
     * 在途加载可能回填旧快照，属可接受竞态（刷新后手动再点一次即新）。
     */
    fun invalidate(siteId: String) {
        synchronized(slots) { slots[siteId]?.snapshot = null }
    }

    suspend fun get(site: SubscriptionSite): LivePlaylist {
        val slot = synchronized(slots) {
            slots.getOrPut(site.id) { Slot() }.also { it.users++; trim() }
        }
        try { return slot.mutex.withLock {
            val text = (site.raw.opt("yzPlaylistText") as? String)?.takeIf { it.isNotBlank() }
            slot.snapshot?.let { cached ->
                val old = cached.site
                // Imported sites get new raw objects on refresh. LocalSourceStore rebuilds them on every read.
                if (old.api == site.api && old.headers == site.headers && cached.text == text &&
                    (text != null || ((old.raw === site.raw || site.groupId == "local") &&
                        System.nanoTime() - cached.loaded < 300_000_000_000L))) return@withLock cached.list
            }
            val list = if (text != null) LivePlaylist.parse(site.api, text) else {
                if (site.api.toHttpUrlOrNull() == null) throw YingzhouException("直播列表需要 HTTP(S) 地址或导入文本")
                val response = download(site)
                LivePlaylist.parse(response.url, response.text())
            }
            slot.snapshot = Snapshot(site, text, list)
            list
        } } finally {
            synchronized(slots) { slot.users--; trim() }
        }
    }
}

private const val LIMIT = 60
private const val DEFAULT_GROUP = "直播"
private data class Channel(val name: String, val url: String, val group: String, val logo: String,
    val headers: Map<String, String> = emptyMap(), val tvgId: String = "",
    val catchup: LiveCatchupResolver.Spec = LiveCatchupResolver.Spec()) {
    fun vod(): Vod {
        // PlayUrlParser treats # and $$$ as separators. Keep the display title intact.
        val label = name.replace('#', '＃').replace('$', '＄')
        val link = url.replace("$$$", "%24%24%24")
        // 频道 header 先存备注字段不丢失；播放走 LivePlaylist.player() 带上。
        val remarks = headers.entries.joinToString("; ") { (key, value) -> "$key=$value" }
        return Vod(vodId = url, vodName = name, vodPic = logo, vodRemarks = remarks, typeName = group,
            vodPlayFrom = DEFAULT_GROUP, vodPlayUrl = "$label\$$link", tvgId = tvgId)
    }

    /**
     * 已播节目的回看 Vod（节目单点播走现有 onPlay 快照通路）：vodId 用回看地址本身，
     * 与直播频道 id 不同——否则播放器会把正在播的同 id 条目当同一集恢复成直播。
     * 频道 header 以管道参数附在选集地址上，PlaybackSource.finish 拆出合并
     * （LIVE 快照通路只带站点 header，不附则回看丢 UA/Referer）。
     * 不可回看（不支持/超窗/模板坏）返回 null，原因口径见 LiveCatchupResolver。
     */
    fun catchupVod(title: String, startMs: Long, stopMs: Long, nowMs: Long): Vod? {
        val catchupUrl = LiveCatchupResolver.resolve(url, catchup, startMs, stopMs, nowMs).url
            ?: return null
        val label = title.replace('#', '＃').replace('$', '＄').ifBlank { "回看" }
        val pipe = headers.entries
            .filter { (key, value) -> key.isNotBlank() && value.isNotBlank() }
            .joinToString("&") { (key, value) -> "$key=${percentEncodeHeader(value)}" }
        val link = catchupUrl.replace("$$$", "%24%24%24") +
            if (pipe.isEmpty()) "" else "|$pipe"
        return Vod(vodId = catchupUrl, vodName = "$name · $title", vodPic = logo,
            vodRemarks = "回看", typeName = group,
            vodPlayFrom = "直播回看", vodPlayUrl = "$label\$$link", tvgId = tvgId)
    }
}

/** 管道头值百分号编码：PlaybackSource.splitPipeHeaders 以 & 切分、% 解码，值里的分隔符必须编码。 */
private fun percentEncodeHeader(value: String): String {
    val safe = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~:/?@!$'()*+,;=[]"
    val out = StringBuilder(value.length)
    for (byte in value.toByteArray(Charsets.UTF_8)) {
        val ch = (byte.toInt() and 0xFF).toChar()
        if (ch in safe) out.append(ch)
        else out.append('%').append("%02X".format(byte.toInt() and 0xFF))
    }
    return out.toString()
}

internal class LivePlaylist private constructor(private val byUrl: Map<String, Channel>,
    val epgUrl: String = "") {
    val channelCount: Int get() = byUrl.size
    val groupCount: Int get() = groups.size
    private val groups = byUrl.values.groupBy { it.group }
    private val classes = groups.keys.map { VodClass(it, it) }
    /** 分组 -> 频道数（直播专区分组条显示计数，不用逐组加载）。 */
    fun groupCounts(): Map<String, Int> = groups.mapValues { it.value.size }
    /** 全部频道分页（「全部」分组用，区别于 home 的推荐前 60）。 */
    fun all(page: Int) = byUrl.values.toList().page(page)
    fun home() = HomeData(classes, byUrl.values.take(LIMIT).map { it.vod() })
    fun detail(id: String) = byUrl[id]?.vod()
    /** 播放通路：站点 header 打底，频道自己的 UA/Referer 覆盖。 */
    fun player(id: String, siteHeaders: Map<String, String>): PlayerData? =
        byUrl[id]?.let { PlayerData(url = it.url, header = siteHeaders + it.headers) }
    /** 直播回看地址（源声明 catchup 时）；不可回看返回 null，原因见 LiveCatchupResolver。 */
    fun catchupUrl(id: String, startMs: Long, stopMs: Long, nowMs: Long): String? =
        byUrl[id]?.let { LiveCatchupResolver.resolve(it.url, it.catchup, startMs, stopMs, nowMs).url }
    fun hasCatchup(id: String): Boolean = byUrl[id]?.catchup?.capable == true
    /** 有效回看天数（节目单放宽窗口与明示用）；不支持/频道不存在为 0。 */
    fun catchupDays(id: String): Int = byUrl[id]?.catchup?.effectiveDays ?: 0
    /** 已播节目回看 Vod；不可回看返回 null（见 Channel.catchupVod）。 */
    fun catchupVod(id: String, title: String, startMs: Long, stopMs: Long, nowMs: Long): Vod? =
        byUrl[id]?.catchupVod(title, startMs, stopMs, nowMs)
    fun category(group: String, page: Int) = groups[group].orEmpty().page(page)
    fun search(key: String, page: Int) = byUrl.values.filter {
        dev.yingzhou.app.ui.live.LiveRules.matchesQuery(it.name, it.group, it.tvgId, key)
    }.page(page)

    private fun List<Channel>.page(requested: Int): PageData {
        val page = requested.coerceAtLeast(1)
        val start = ((page - 1L) * LIMIT).coerceAtMost(size.toLong()).toInt()
        val items = subList(start, minOf(start + LIMIT, size)).map { it.vod() }
        // 空结果 pageCount 至少 1，UI 不显示「1/0」这种假页码。
        return PageData(items, page, maxOf(1, (size + LIMIT - 1) / LIMIT), size, LIMIT)
    }

    companion object {
        suspend fun parse(origin: String, text: String): LivePlaylist {
            val base = origin.toHttpUrlOrNull()
            val out = linkedMapOf<String, Channel>()
            var group = DEFAULT_GROUP
            var pendingGroup = ""
            var info: Info? = null
            var pendingHeaders = linkedMapOf<String, String>()
            var m3u = false
            var epg = ""
            val context = currentCoroutineContext()
            for ((index, raw) in text.lineSequence().withIndex()) {
                if (index % 256 == 0) context.ensureActive()
                val line = raw.trim().removePrefix("\uFEFF").trimStart()
                when {
                    line.isEmpty() -> continue
                    line.startsWith("#EXTM3U", true) -> { m3u = true
                        // #EXTM3U x-tvg-url="https://…/epg.xml" 节目单地址
                        Regex("""(?:x-tvg-url|url-tvg|tvg-url)\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
                            .find(line)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
                            ?.let { epg = resolve(base, it).orEmpty() }
                    }
                    line.startsWith("#EXTINF:", true) -> {
                        m3u = true
                        info = metadata(line)
                    }
                    line.startsWith("#EXTGRP:", true) -> {
                        // EXTGRP 在 EXTINF 之前出现的写法：先记下，下一频道采用，
                        // 此前被随后的 EXTINF 覆盖丢失分组。
                        val grp = line.substringAfter(':').trim()
                        val current = info
                        if (current != null && current.group.isBlank()) info = current.copy(group = grp)
                        else if (current == null) pendingGroup = grp
                    }
                    line.startsWith("#EXTVLCOPT:", true) -> {
                        // #EXTVLCOPT:http-user-agent=.. / http-referrer=..
                        val option = line.substringAfter(':')
                        val key = option.substringBefore('=').trim().lowercase()
                        val value = option.substringAfter('=', "").trim()
                        val header = when (key) {
                            "http-user-agent" -> "User-Agent"
                            "http-referrer", "http-referer" -> "Referer"
                            else -> null
                        }
                        if (header != null && value.isNotBlank()) pendingHeaders[header] = value
                    }
                    line.startsWith("#EXTHTTP:", true) -> {
                        // #EXTHTTP:{"User-Agent":"..","Referer":".."}
                        SubscriptionParser.headers(
                            runCatching { org.json.JSONObject(line.substringAfter(':').trim()) }.getOrNull()
                        ).forEach { (key, value) -> pendingHeaders[canonicalHeader(key)] = value }
                    }
                    line.startsWith('#') -> continue // No includes or scripts.
                    else -> {
                        val pending = info
                        info = null // Even a malformed URL consumes its EXTINF.
                        val vlcHeaders = pendingHeaders
                        pendingHeaders = linkedMapOf()
                        // 全角冒号分组行：央视：#genre# / 央视：频道名,url
                        val genreColon = Regex("^(.+?)[:：]\\s*#genre#\\s*$", RegexOption.IGNORE_CASE).find(line)
                        if (pending == null && genreColon != null) {
                            group = genreColon.groupValues[1].trim().ifBlank { DEFAULT_GROUP }
                            continue
                        }
                        val split = txtNameValue(line)
                        val txt = pending == null && split != null && !line.startsWith("http://", true) &&
                            !line.startsWith("https://", true) && !line.startsWith("//")
                        val value = if (txt) split!!.second else line
                        var title = if (txt) split!!.first else pending?.name.orEmpty()
                        // 分组：频道名,url —— 全角冒号前为分组
                        if (txt && '：' in title) {
                            val g = title.substringBefore('：').trim()
                            val n = title.substringAfter('：').trim()
                            if (g.isNotEmpty() && n.isNotEmpty()) { group = g; title = n }
                        }
                        if (txt && value.equals("#genre#", true)) {
                            group = title.ifBlank { DEFAULT_GROUP }
                            continue
                        }
                        if (!txt && !m3u && !line.startsWith('/') && !line.startsWith('.') &&
                            !line.contains("://") && !line.endsWith(".m3u8", true)) continue
                        // TXT 多地址：频道名,url1#url2#url3（# 分隔备用线路，
                        // 此前只留第一条、其余静默丢失）。M3U 行不拆 #（片段合法）。
                        val values = if (txt) value.split('#').map { it.trim() }
                            .filter { it.isNotEmpty() } else listOf(value)
                        for (single in values) {
                            // 管道参数：url|User-Agent=..|Referer=..
                            val pipeHeaders = pipeHeaders(single)
                            val url = resolve(base, single.substringBefore('|')) ?: continue
                            if (url in out) continue
                            val headers = vlcHeaders + pending?.headers.orEmpty() + pipeHeaders
                            out[url] = Channel(title.ifBlank { "频道${out.size + 1}" }, url,
                                pending?.group.orEmpty().ifBlank { pendingGroup }.ifBlank { group },
                                resolve(base, pending?.logo.orEmpty()).orEmpty(), headers,
                                pending?.tvgId.orEmpty(),
                                pending?.catchup ?: LiveCatchupResolver.Spec())
                            if (out.size >= 20_000) break
                        }
                        pendingGroup = ""
                        if (out.size >= 20_000) break
                    }
                }
            }
            return LivePlaylist(out, epg)
        }
    }
}

private data class Info(val name: String = "", val group: String = "", val logo: String = "", val tvgId: String = "",
    val headers: Map<String, String> = emptyMap(),
    val catchup: LiveCatchupResolver.Spec = LiveCatchupResolver.Spec())

/**
 * TXT 直播行「频道名,地址」拆分：频道名本身含逗号时（CCTV-1,综合,http://…）
 * 按首个逗号切会把「综合,http://…」当地址整频道丢失。优先找其后是
 * scheme/#genre# 的逗号；都找不到（相对地址）回退首个逗号。
 */
internal fun txtNameValue(line: String): Pair<String, String>? {
    var first = -1
    for (i in line.indices) {
        if (line[i] != ',' && line[i] != '，') continue
        if (first < 0) first = i
        val rest = line.substring(i + 1).trim()
        if (rest.equals("#genre#", true) || rest.startsWith("//") ||
            Regex("(?i)^(https?|rtsp|rtmp|udp|rtp)://").containsMatchIn(rest))
            return line.take(i).trim() to rest
    }
    return if (first >= 0) line.take(first).trim() to line.substring(first + 1).trim() else null
}

internal fun canonicalHeader(key: String): String = when (key.trim().lowercase()) {
    "user-agent", "ua" -> "User-Agent"
    "referer", "referrer" -> "Referer"
    "origin" -> "Origin"
    "cookie" -> "Cookie"
    else -> key.trim()
}

/** 解析 URL 管道参数 |Key=Value|Key=Value，值做百分号解码（+ 保持原样）。 */
internal fun pipeHeaders(value: String): Map<String, String> {
    val pipe = value.substringAfter('|', "")
    if (pipe.isBlank()) return emptyMap()
    val out = linkedMapOf<String, String>()
    for (part in pipe.split('|')) {
        val key = part.substringBefore('=', "").trim()
        val raw = part.substringAfter('=', "").trim()
        if (key.isEmpty() || raw.isEmpty()) continue
        if (!key.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+"))) continue
        out[canonicalHeader(key)] = percentDecode(raw)
    }
    return out
}

private fun percentDecode(value: String): String {
    if ('%' !in value) return value
    val bytes = java.io.ByteArrayOutputStream(value.length)
    var i = 0
    while (i < value.length) {
        if (value[i] == '%' && i + 2 < value.length) {
            val hex = value.substring(i + 1, i + 3).toIntOrNull(16)
            if (hex != null) { bytes.write(hex); i += 3; continue }
        }
        bytes.write(value[i].toString().toByteArray(Charsets.UTF_8)); i++
    }
    return String(bytes.toByteArray(), Charsets.UTF_8)
}

// Consume whole attribute values so commas in quoted names or logos are not title delimiters.
private val token = Regex("""\b([\w-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s,]+))|,""")
private fun metadata(line: String): Info {
    var name = ""
    var group = ""
    var logo = ""
    var tvgId = ""
    val catchupAttrs = linkedMapOf<String, String>()
    val headers = linkedMapOf<String, String>()
    for (match in token.findAll(line)) {
        if (match.value == ",") {
            name = line.substring(match.range.last + 1).trim().ifBlank { name }
            break
        }
        val value = (match.groups[2] ?: match.groups[3] ?: match.groups[4])?.value?.trim().orEmpty()
        when (match.groupValues[1].lowercase()) {
            "tvg-name" -> name = value
            "group-title" -> group = value
            "tvg-logo" -> logo = value
            "tvg-id" -> tvgId = value
            "catchup", "catchup-days", "catchup_days", "catchup-source",
            "catchup_source", "timeshift" ->
                catchupAttrs[match.groupValues[1].lowercase()] = value
            "http-user-agent", "user-agent" -> if (value.isNotBlank()) headers["User-Agent"] = value
            "http-referrer", "http-referer", "referer" -> if (value.isNotBlank()) headers["Referer"] = value
        }
    }
    return Info(name, group, logo, tvgId, headers, LiveCatchupResolver.parseSpec(catchupAttrs))
}

private fun resolve(base: HttpUrl?, value: String): String? {
    // Fragments are not part of the HTTP request. Pipe headers are parsed by the caller.
    val path = SubscriptionUrls.encodeLoose(value.substringBefore('#').substringBefore('|').trim())
    if (path.isEmpty() || path.any { it.isISOControl() || it == '\\' }) return null
    // rtsp/rtmp/udp/rtp 直播源真实存在（组播 IPTV 常用 udp://@239.x），
    // OkHttp 解析不了但播放器可播，原样放行；此前 udp/rtp 频道被静默丢弃。
    if (path.startsWith("rtsp://", true) || path.startsWith("rtmp://", true) ||
        path.startsWith("udp://", true) || path.startsWith("rtp://", true)) return path
    val url = when {
        path.startsWith("http://", true) || path.startsWith("https://", true) -> path.toHttpUrlOrNull()
        path.startsWith("//") -> "https:$path".toHttpUrlOrNull()
        ':' in path.substringBefore('/').substringBefore('?') -> null
        else -> base?.resolve(path)
    }
    return url?.toString()
}
