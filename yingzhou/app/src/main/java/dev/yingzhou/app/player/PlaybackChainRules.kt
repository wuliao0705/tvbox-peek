package dev.yingzhou.app.player

// 作者：无聊
/**
 * 播放链路纯规则（无 Android 依赖，可单测）：选集/线路/续播/标注共用一套口径，
 * 避免详情页、播放页、自动下一集各写一份导致行为不一致。
 */
object PlaybackChainRules {

    /** 从 current 向 direction（+1/-1）找下一集可播（地址非空）序号；没有返回 null。 */
    fun stepPlayable(urls: List<String>, current: Int, direction: Int): Int? {
        if (direction == 0 || urls.isEmpty()) return null
        var i = current + if (direction > 0) 1 else -1
        while (i in urls.indices) {
            if (urls[i].isNotBlank()) return i
            i += if (direction > 0) 1 else -1
        }
        return null
    }

    /** 目标序号本身可播就用它，否则先向后、再向前找最近可播集；全空返回 null。 */
    fun nearestPlayable(urls: List<String>, target: Int): Int? {
        if (urls.isEmpty()) return null
        val start = target.coerceIn(0, urls.lastIndex)
        if (urls[start].isNotBlank()) return start
        return stepPlayable(urls, start, 1) ?: stepPlayable(urls, start, -1)
    }

    fun firstPlayable(urls: List<String>): Int? = urls.indexOfFirst { it.isNotBlank() }.takeIf { it >= 0 }

    /**
     * 续播决策：历史集在本线路内、进度超过 10 秒且未看完（距结尾 >15 秒）才算「继续播放」；
     * 已看完则指向下一集可播集（没有则回到本集重播）；无有效历史指向第一集可播集。
     */
    data class ResumeDecision(
        val episodeIndex: Int?,
        val positionMs: Long,
        val continuing: Boolean,
        val finishedAdvance: Boolean,
    )

    fun resumeDecision(
        urls: List<String>,
        historyEpisode: Int?,
        positionMs: Long,
        durationMs: Long,
    ): ResumeDecision {
        val first = firstPlayable(urls)
        val hist = historyEpisode?.takeIf { it in urls.indices && urls[it].isNotBlank() }
            ?: return ResumeDecision(first, 0L, continuing = false, finishedAdvance = false)
        val finished = durationMs > 0 && positionMs >= durationMs - 15_000L
        return when {
            finished -> {
                val next = stepPlayable(urls, hist, 1)
                if (next != null) ResumeDecision(next, 0L, continuing = false, finishedAdvance = true)
                else ResumeDecision(hist, 0L, continuing = false, finishedAdvance = false)
            }
            positionMs > 10_000L -> ResumeDecision(hist, positionMs, continuing = true, finishedAdvance = false)
            else -> ResumeDecision(hist, 0L, continuing = false, finishedAdvance = false)
        }
    }

    /** 播放时钟：不足一小时 mm:ss，满一小时 h:mm:ss（长片不再显示 125:30）。 */
    fun clock(ms: Long): String {
        val total = ms.coerceAtLeast(0L) / 1000L
        val h = total / 3600L
        val m = total % 3600L / 60L
        val s = total % 60L
        return if (h > 0) "%d:%02d:%02d".format(java.util.Locale.ROOT, h, m, s)
        else "%02d:%02d".format(java.util.Locale.ROOT, m, s)
    }

    /**
     * 站源徽标（选站器标注）：网盘 Guard 需登录优先标注，其次 CMS 直连，
     * 不支持的 JS/未知类型明说；普通 JAR/PY 不加徽标避免噪音。
     */
    fun siteBadge(kindName: String, needsPanConfig: Boolean): String = when {
        needsPanConfig -> "网盘 · 需登录"
        kindName == "CMS_JSON" || kindName == "CMS_XML" || kindName == "CMS" -> "CMS 直连"
        kindName == "T4" -> "T4 直连"
        kindName == "JAVASCRIPT" -> "JS 源 · 不支持"
        kindName == "UNKNOWN" -> "类型未知 · 不支持"
        kindName == "LIVE_M3U" || kindName == "LIVE_TXT" -> "直播"
        else -> ""
    }

    // ---------- 接口播放确定性规则（默认线路 / 直链判定 / pipe 头 / 格式推断） ----------

    private val mediaExt = Regex(
        "(?i)\\.(m3u8|mpd|mp4|m4v|mkv|webm|mov|ts|flv|mp3|m4a|aac|flac|ogg|wav)(?:[?#]|$)")
    private val panLine = Regex(
        "夸克|阿里|UC网盘|uc盘|115|天翼|百度|迅雷|磁力|网盘|pan|quark|aliyun|baidu|xunlei|magnet",
        RegexOption.IGNORE_CASE)
    private val parseLine = Regex("解析|jx|parse|网页|分享", RegexOption.IGNORE_CASE)

    /** 地址本身就是媒体直链（带媒体扩展名、本机代理/网关地址，或 data: 媒体清单）。 */
    fun isDirectMediaUrl(url: String): Boolean {
        val raw = url.trim().substringBefore('|')
        if (raw.isBlank()) return false
        if (raw.startsWith("content://") || raw.startsWith("file://")) return true
        // HTML 专区自拼清单（bilibili/youtube 的 data: MPD/HLS）：本身就是可播清单，
        // 不是网页，不能送去解析/嗅探。
        if (raw.startsWith("data:", true)) {
            val mime = raw.lowercase().substringAfter("data:")
                .substringBefore(';').substringBefore(',')
            return mime.startsWith("video/") || mime.startsWith("audio/") ||
                "dash+xml" in mime || "mpegurl" in mime
        }
        if (raw.contains("127.0.0.1") || raw.contains("localhost")) return true
        return mediaExt.containsMatchIn(raw)
    }

    /** 看着像分享/播放网页（需解析或嗅探），不是媒体端点。 */
    fun looksLikeWebPage(url: String): Boolean {
        val raw = url.trim().substringBefore('|').lowercase()
        if (!raw.startsWith("http://") && !raw.startsWith("https://")) return false
        if (isDirectMediaUrl(raw)) return false
        val path = raw.substringBefore('?').substringBefore('#')
        return path.endsWith(".html") || path.endsWith(".htm") || path.endsWith(".php") ||
            "/share/" in path || "/play/" in path && path.endsWith('/') ||
            "/vodplay/" in path || "/video/" in path && '.' !in path.substringAfterLast('/')
    }

    /**
     * 线路质量分（越小越优先）：直链 m3u8/mp4 线最稳，普通 http 次之，
     * 解析/分享线要过解析服务，网盘线没登录基本播不了排最后。
     * 旧逻辑默认第一条，第一条常是夸克/解析线，是「接口播放不了」主因之一。
     */
    fun lineRank(name: String, sampleUrl: String): Int {
        val url = sampleUrl.trim()
        return when {
            url.isBlank() -> 90
            panLine.containsMatchIn(name) -> 60
            isDirectMediaUrl(url) -> if (url.contains(".m3u8", true)) 0 else 5
            url.startsWith("magnet:", true) -> 70
            parseLine.containsMatchIn(name) || looksLikeWebPage(url) -> 40
            url.startsWith("http://", true) || url.startsWith("https://", true) -> 20
            else -> 30 // py/jar 的不透明 token，要靠源 playerContent 还原
        }
    }

    /** 线路的人话标注（详情/播放页地址块用，不隐藏）。 */
    fun lineKindLabel(name: String, sampleUrl: String): String = when {
        sampleUrl.isBlank() -> "无地址"
        panLine.containsMatchIn(name) -> "网盘线 · 需登录对应网盘"
        isDirectMediaUrl(sampleUrl) -> "直链线"
        parseLine.containsMatchIn(name) || looksLikeWebPage(sampleUrl) -> "解析线 · 自动走订阅解析/嗅探"
        sampleUrl.startsWith("http", true) -> "网络线"
        else -> "源内线 · 由站源还原地址"
    }

    /**
     * 默认选哪条线路：优先在目标集有地址的线路里按 lineRank 取最优；
     * 目标集没地址时退到任意集可播的最优线路。全空返回 -1。
     */
    fun bestGroupIndex(groups: List<Pair<String, List<String>>>, episodeIndex: Int = 0): Int {
        if (groups.isEmpty()) return -1
        fun rankOf(index: Int): Int {
            val (name, urls) = groups[index]
            val sample = urls.getOrNull(episodeIndex)?.takeIf { it.isNotBlank() }
                ?: urls.firstOrNull { it.isNotBlank() }.orEmpty()
            return lineRank(name, sample)
        }
        val atEpisode = groups.indices.filter {
            groups[it].second.getOrNull(episodeIndex)?.isNotBlank() == true
        }
        val pool = atEpisode.ifEmpty {
            groups.indices.filter { i -> groups[i].second.any { it.isNotBlank() } }
        }
        if (pool.isEmpty()) return -1
        return pool.minWithOrNull(compareBy<Int> { rankOf(it) }.thenBy { it }) ?: -1
    }

    /**
     * CMS/直播常见的 pipe 头：`https://…/a.m3u8|Referer=https://…&User-Agent=…`。
     * 不拆的话 Exo 会把 `|Referer=…` 当路径请求，必 404。值做 URL 解码。
     */
    fun splitPipeHeaders(raw: String): Pair<String, Map<String, String>> {
        val text = raw.trim()
        val cut = text.indexOf('|')
        if (cut <= 0) return text to emptyMap()
        val tail = text.substring(cut + 1)
        if ('=' !in tail) return text to emptyMap()
        val headers = LinkedHashMap<String, String>()
        tail.split('&').forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val key = pair.substring(0, eq).trim()
                val value = runCatching {
                    java.net.URLDecoder.decode(pair.substring(eq + 1).trim(), "UTF-8")
                }.getOrDefault(pair.substring(eq + 1).trim())
                if (key.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) && value.isNotBlank() &&
                    '\r' !in value && '\n' !in value) headers[key] = value
            }
        }
        return if (headers.isEmpty()) text to emptyMap()
        else text.substring(0, cut).trim() to headers
    }

    /** 从地址推断容器格式（无扩展名 HLS 端点靠路径/query 里的 m3u8 痕迹）。 */
    fun inferFormat(url: String, declared: String = ""): String {
        val known = declared.trim().lowercase()
        if (known.isNotBlank()) return known
        val raw = url.lowercase()
        // data: 清单靠 mime 定容器（此前 852P 的 data MPD 无格式被 Exo 判容器不支持）。
        if (raw.startsWith("data:")) {
            val mime = raw.substringAfter("data:").substringBefore(';').substringBefore(',')
            return when {
                "dash+xml" in mime -> "application/dash+xml"
                "mpegurl" in mime -> "application/x-mpegurl"
                mime.startsWith("video/") || mime.startsWith("audio/") -> mime
                else -> ""
            }
        }
        return when {
            ".m3u8" in raw || "/hls/" in raw || "type=m3u8" in raw ||
                "format=hls" in raw -> "m3u8"
            ".mpd" in raw || "type=mpd" in raw || "format=dash" in raw -> "mpd"
            ".mp4" in raw || ".m4v" in raw -> "mp4"
            else -> ""
        }
    }

    /** 请求头归一：去空/Host、同名大小写去重（后到优先）、无 Referer 时补同源 Referer。 */
    fun normalizeHeaders(url: String, headers: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val seen = HashMap<String, String>()
        headers.forEach { (key, value) ->
            val name = key.trim()
            val v = value.trim()
            if (name.isBlank() || v.isBlank() || name.equals("host", true)) return@forEach
            if ('\r' in v || '\n' in v) return@forEach
            seen.put(name.lowercase(), name)?.let { out.remove(it) }
            out[name] = v
        }
        // 很多 CDN 防盗链只认同源 Referer；源没给时补 origin，比裸请求成功率高。
        if (out.keys.none { it.equals("referer", true) }) {
            val origin = Regex("(?i)^(https?://[^/?#]+)").find(url.trim())?.groupValues?.get(1)
            if (origin != null && !origin.contains("127.0.0.1") && !origin.contains("localhost"))
                out["Referer"] = "$origin/"
        }
        return out
    }

    /** danmu_api 候选 url 可能是相对路径，按服务 base 归一为绝对地址；非法返回空。 */
    fun resolveCandidateUrl(base: String, url: String): String {
        val raw = url.trim()
        if (raw.isBlank()) return ""
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        val normalizedBase = DanmuApi.normalizeBase(base)
        if (normalizedBase.isBlank()) return ""
        return when {
            raw.startsWith("//") -> normalizedBase.substringBefore("://") + ":" + raw
            raw.startsWith("/") -> {
                // normalizedBase 形如 scheme://host[/prefix]，根相对路径挂到 scheme://host
                val schemeEnd = normalizedBase.indexOf("://")
                val hostEnd = if (schemeEnd >= 0) normalizedBase.indexOf('/', schemeEnd + 3) else -1
                val host = if (hostEnd >= 0) normalizedBase.substring(0, hostEnd) else normalizedBase
                host + raw
            }
            else -> "$normalizedBase/$raw"
        }
    }
}
