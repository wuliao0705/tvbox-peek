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
        val pos = positionMs.coerceAtLeast(0L)
        val hist = historyEpisode?.takeIf { it in urls.indices && urls[it].isNotBlank() }
            ?: return ResumeDecision(first, 0L, continuing = false, finishedAdvance = false)
        // 片尾窗与续播门槛按时长比例封顶：12 秒短视频进度 0 不能被固定
        // 「距结尾 15 秒」判完跳集，6 秒应能续播、11 秒才算看完。
        val tailWindowMs = if (durationMs > 0) minOf(15_000L, durationMs / 10) else 15_000L
        val resumeFloorMs = if (durationMs > 0) minOf(10_000L, durationMs / 10) else 10_000L
        val finished = durationMs > 0 && pos > resumeFloorMs &&
            pos >= durationMs - tailWindowMs
        return when {
            finished -> {
                val next = stepPlayable(urls, hist, 1)
                if (next != null) ResumeDecision(next, 0L, continuing = false, finishedAdvance = true)
                else ResumeDecision(hist, 0L, continuing = false, finishedAdvance = false)
            }
            pos > resumeFloorMs -> ResumeDecision(
                hist, if (durationMs > 0) pos.coerceAtMost(durationMs) else pos,
                continuing = true, finishedAdvance = false)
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

    // .ts/.m4s 是分片不是整片：当直链会只播几秒（与嗅探口径一致）。
    private val mediaExt = Regex(
        "(?i)\\.(m3u8|mpd|mp4|m4v|mkv|webm|mov|flv|mp3|m4a|aac|flac|ogg|wav)$")
    // 115/pan/jx 须独立成词：1150p、Japan、panel 不是网盘/解析线。
    private val panLine = Regex(
        "夸克|阿里云?盘|UC网盘|uc盘|(?<![0-9])115(?![0-9])|天翼|百度网盘|迅雷|网盘|(?<![a-z])pan(?![a-z])|quark|aliyundrive|baidupan|xunlei",
        RegexOption.IGNORE_CASE)
    private val parseLine = Regex("解析|(?<![a-z])jx(?![a-z])|(?<![a-z])parse(?![a-z])|网页解析|分享页", RegexOption.IGNORE_CASE)

    /** URL 的 host（小写、去端口/用户信息）；非 http(s) 返回空。 */
    fun hostOf(url: String): String {
        val m = Regex("(?i)^https?://(?:[^/@?#]+@)?(\\[[^\\]]+\\]|[^/:?#]+)").find(url.trim()) ?: return ""
        return m.groupValues[1].trim('[', ']').lowercase()
    }
    fun isLocalHost(url: String): Boolean =
        hostOf(url) in setOf("127.0.0.1", "localhost", "::1", "0.0.0.0")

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
        // 只认 host 是本机：query 里带 127.0.0.1 的远程分享页不是直链。
        if (isLocalHost(raw)) return true
        // 咕噜等 py 源的 HLS 端点伪装成 m.php?data=…（Content-Type 甚至是 image/png，
        // 分片是 .png 里的 TS）：本身就是清单，不是网页，绝不能送解析/嗅探。
        if (isPhpHlsEndpoint(raw)) return true
        // API 清单端点：/api/media/m3u8?path=...%2Findex.m3u8（Xzhan 实测，
        // PeekPro 可播映舟报容器不支持，根因 inferFormat 不认无点 m3u8 段）。
        if (inferFormat(raw) in setOf("m3u8", "mpd")) return true
        // 扩展名只看 path：?file=a.mp4 的网页不是直链。
        return mediaExt.containsMatchIn(raw.substringBefore('?').substringBefore('#'))
    }

    /** m.php?data=… 一类伪装 HLS 端点（咕噜新咕噜4K/讯飞奇趣实测）。 */
    fun isPhpHlsEndpoint(url: String): Boolean {
        val raw = url.trim().lowercase()
        val path = raw.substringBefore('?').substringBefore('#')
        if (!path.endsWith(".php")) return false
        val data = Regex("[?&]data=([^&#]*)").find(raw)?.groupValues?.get(1).orEmpty()
        return data.isNotBlank()
    }

    /** 看着像分享/播放网页（需解析或嗅探），不是媒体端点。 */
    fun looksLikeWebPage(url: String): Boolean {
        val raw = url.trim().substringBefore('|').lowercase()
        if (!raw.startsWith("http://") && !raw.startsWith("https://")) return false
        if (isDirectMediaUrl(raw)) return false
        val path = raw.substringBefore('?').substringBefore('#')
        return path.endsWith(".html") || path.endsWith(".htm") || path.endsWith(".shtml") ||
            path.endsWith(".php") || path.endsWith(".jsp") || path.endsWith(".asp") ||
            path.endsWith(".aspx") || "/share/" in path || "/vodplay/" in path ||
            ("/play/" in path && path.endsWith('/')) ||
            ("/video/" in path && '.' !in path.substringAfterLast('/'))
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
            url.startsWith("magnet:", true) -> 70
            panLine.containsMatchIn(name) -> 60
            isDirectMediaUrl(url) -> if (inferFormat(url) in setOf("m3u8", "mpd")) 0 else 5
            Regex("(?i)\\.(ts|m4s)(?:[?#]|$)").containsMatchIn(url) -> 55 // 单分片垫底
            parseLine.containsMatchIn(name) || looksLikeWebPage(url) -> 40
            url.startsWith("http://", true) || url.startsWith("https://", true) -> 20
            else -> 30 // py/jar 的不透明 token，要靠源 playerContent 还原
        }
    }

    /** 线路的人话标注（详情/播放页地址块用，不隐藏）。 */
    fun lineKindLabel(name: String, sampleUrl: String): String = when {
        sampleUrl.isBlank() -> "无地址"
        sampleUrl.startsWith("magnet:", true) -> "磁力线 · 需下载引擎"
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
                // URLDecoder 会把 + 变空格，UA/Referer 里的 + 就毁了；只做 % 解码。
                val value = percentDecode(pair.substring(eq + 1).trim())
                if (key.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) && value.isNotBlank() &&
                    '\r' !in value && '\n' !in value) headers[key] = value
            }
        }
        return if (headers.isEmpty()) text to emptyMap()
        else text.substring(0, cut).trim() to headers
    }

    /** 从地址推断容器格式（无扩展名 HLS 端点靠路径/query 里的 m3u8 痕迹）。 */
    fun inferFormat(url: String, declared: String = ""): String {
        val known = declared.trim().lowercase().removePrefix(".")
        // 源声明的别名归一；声明是 "video"/"auto" 等无信息值时不采信，继续推断。
        when (known) {
            "hls", "m3u8", "application/vnd.apple.mpegurl", "application/x-mpegurl" -> return "m3u8"
            "dash", "mpd", "application/dash+xml" -> return "mpd"
            "mp4", "video/mp4" -> return "mp4"
            "mkv", "webm", "mov", "flv" -> return known
        }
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
        val path = raw.substringBefore('?').substringBefore('#')
        val query = raw.substringAfter('?', "").substringBefore('#')
        return when {
            path.endsWith(".m3u8") || "/hls/" in path || isPhpHlsEndpoint(raw) ||
                path.split('/').any { it == "m3u8" || it == "hls" } ||
                Regex("(?:^|&)type=m3u8(?:&|$)").containsMatchIn(query) ||
                Regex("(?:^|&)format=hls(?:&|$)").containsMatchIn(query) ||
                queryParamEndsWith(query, "path", ".m3u8") -> "m3u8"
            path.endsWith(".mpd") || path.split('/').any { it == "mpd" || it == "dash" } ||
                Regex("(?:^|&)type=mpd(?:&|$)").containsMatchIn(query) ||
                Regex("(?:^|&)format=dash(?:&|$)").containsMatchIn(query) ||
                queryParamEndsWith(query, "path", ".mpd") -> "mpd"
            path.endsWith(".mp4") || path.endsWith(".m4v") -> "mp4"
            path.endsWith(".mkv") -> "mkv"
            path.endsWith(".webm") -> "webm"
            else -> ""
        }
    }

    /** query 指定参数解码后以某扩展名结尾（path=...%2Findex.m3u8）。 */
    fun queryParamEndsWith(query: String, name: String, suffix: String): Boolean {
        val v = Regex("(?:^|&)" + Regex.escape(name) + "=([^&#]*)").find(query)
            ?.groupValues?.get(1).orEmpty()
        return percentDecode(v).substringBefore('?').endsWith(suffix, true)
    }

    /** 只解 %XX，保留 +（pipe 头不是 form 编码）。非法 % 原样保留。 */
    fun percentDecode(value: String): String {
        if ('%' !in value) return value
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < value.length) {
            val hex = if (value[i] == '%' && i + 2 < value.length)
                value.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (hex != null) { bytes.write(hex); i += 3 }
            else { bytes.write(value[i].toString().toByteArray(Charsets.UTF_8)); i++ }
        }
        return bytes.toString("UTF-8")
    }

    /** 请求头归一：去空/Host/逐跳头、同名大小写去重（后到优先）、无 Referer 时补同源 Referer。
     * 源显式给空 Referer = 明确不要 Referer，不再兜底补（picovr 类带了反而 403）。 */
    fun normalizeHeaders(url: String, headers: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val seen = HashMap<String, String>()
        var refererSuppressed = false
        val hopByHop = setOf("host", "content-length", "connection", "range",
            "transfer-encoding", "keep-alive", "te", "trailer", "upgrade", "proxy-authorization")
        headers.forEach { (key, value) ->
            val name = key.trim()
            val v = value.trim()
            if (name.equals("referer", true) && v.isBlank()) refererSuppressed = true
            if (name.isBlank() || v.isBlank() || name.lowercase() in hopByHop) return@forEach
            if ('\r' in v || '\n' in v) return@forEach
            seen.put(name.lowercase(), name)?.let { out.remove(it) }
            out[name] = v
        }
        // picovr/ppvod/quark 带 Referer 反而 403（咕噜自建线实测：py 本想去 Referer
        // 但 _play_header 传的是选集 id 不是 url，没去掉，宿主兜底剥掉）。
        val lowerUrl = url.lowercase()
        if (listOf("picovr.com", "ppvod", "drive.quark.cn").any { it in lowerUrl })
            out.keys.filter { it.equals("referer", true) }.forEach { out.remove(it) }
        // 很多 CDN 防盗链只认同源 Referer；源没给时补 origin，比裸请求成功率高。
        if (!refererSuppressed && out.keys.none { it.equals("referer", true) } &&
            listOf("picovr.com", "ppvod", "drive.quark.cn").none { it in lowerUrl }) {
            val origin = Regex("(?i)^(https?://[^/?#]+)").find(url.trim())?.groupValues?.get(1)
            if (origin != null && !isLocalHost(url))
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
                val prefix = if (hostEnd >= 0) normalizedBase.substring(hostEnd) else ""
                // 候选只给 /api/v2/... 时补回 TOKEN 前缀，否则本机服务 401 无弹幕。
                if (prefix.isNotBlank() && raw.startsWith("/api/") && !raw.startsWith("$prefix/"))
                    host + prefix + raw else host + raw
            }
            else -> "$normalizedBase/$raw"
        }
    }
}
