package dev.yingzhou.app.subscription

// 作者：无聊
// 蒸馏思路：IPTV catch-up/archive（patina-iptv AGPL-3.0、opentv GPL-3.0、
// xtivio GPL-3.0、telly/OwnTV 的 catch-up 形态，只学公开 M3U catchup
// 属性协议与 Xtream timeshift 地址约定不抄代码）。
// 白名单模板：未知占位符直接拒绝，绝不把模板当任意 URL 拼接执行。

object LiveCatchupResolver {
    data class Spec(val type: String = "", val days: Int = 0, val source: String = "") {
        /**
         * 是否真能生成回看地址（UI 据此明示「不支持回看」，口径须与 resolve 一致）：
         * 有模板恒可；无模板只认已知类型（或未声明类型但声明了天数，走 append 约定）；
         * 未知类型+无模板即使声明天数也生成不了，不算支持。
         */
        val capable: Boolean
            get() = source.isNotBlank() || type in KNOWN_TYPES ||
                (type.isEmpty() && days > 0)

        /** 有效回看天数：声明值优先；能回看但未声明天数按常见默认 7 天；不支持为 0。 */
        val effectiveDays: Int
            get() = if (!capable) 0 else if (days > 0) days else DEFAULT_DAYS
    }
    enum class Reject { NO_CATCHUP, EXPIRED, LIVE_NOW, NOT_YET, INVALID_WINDOW, BAD_TEMPLATE }
    data class Decision(val url: String? = null, val reject: Reject? = null)

    private const val DEFAULT_DAYS = 7
    /** 无模板时靠直播地址派生的类型：append 系加 utc/lutc，xtream 系拼 timeshift 路径。 */
    private val APPEND_TYPES = setOf("", "default", "append", "shift",
        "flussonic", "flussonic-ts", "flussonic-hls")
    private val XTREAM_TYPES = setOf("xtream-codes", "xtream")
    private val KNOWN_TYPES = (APPEND_TYPES + XTREAM_TYPES) - ""

    private val placeholders = setOf("utc", "utcend", "duration", "timestamp", "endtimestamp", "lutc")
    private val placeholderRe = Regex("""\{([A-Za-z]+)\}""")

    /** 从 EXTINF 属性表解析；days 钳到 0..30，非法值按无回看处理。 */
    fun parseSpec(attrs: Map<String, String>): Spec {
        // timeshift="7" 是部分源只声明天数的写法，与 catchup-days 等价。
        var days = (attrs["catchup-days"] ?: attrs["catchup_days"] ?: attrs["timeshift"])
            ?.trim()?.toIntOrNull()?.coerceIn(0, 30) ?: 0
        var type = attrs["catchup"]?.trim()?.lowercase().orEmpty()
        // catchup="7"（纯数字）是把天数写进 catchup 的野写法，按天数收、类型留空走 append。
        type.toIntOrNull()?.let { if (days <= 0) days = it.coerceIn(0, 30); type = "" }
        return Spec(
            type = type,
            days = days,
            source = (attrs["catchup-source"] ?: attrs["catchup_source"])?.trim().orEmpty(),
        )
    }

    /**
     * 已播节目（stop<=now）的回看地址；正在播/未播/超窗/不支持分别给 Reject，
     * UI 据此决定可点与明示文案。zone 只影响 xtream timeshift 的开始时刻格式
     * （面板按服务器本地时区理解，客户端无从得知，默认用设备时区）。
     */
    fun resolve(liveUrl: String, spec: Spec, startMs: Long, stopMs: Long, nowMs: Long,
        zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Decision {
        if (!spec.capable) return Decision(reject = Reject.NO_CATCHUP)
        if (stopMs <= startMs || startMs <= 0) return Decision(reject = Reject.INVALID_WINDOW)
        if (startMs > nowMs) return Decision(reject = Reject.NOT_YET)
        if (stopMs > nowMs) return Decision(reject = Reject.LIVE_NOW)
        val windowMs = spec.effectiveDays.toLong() * 86_400_000L
        if (startMs < nowMs - windowMs) return Decision(reject = Reject.EXPIRED)
        val startSec = startMs / 1000
        val stopSec = stopMs / 1000
        val values = mapOf(
            "utc" to startSec.toString(), "timestamp" to startSec.toString(),
            "utcend" to stopSec.toString(), "endtimestamp" to stopSec.toString(),
            "duration" to (stopSec - startSec).toString(),
            "lutc" to (nowMs / 1000).toString(),
        )
        val url = when {
            spec.source.isNotBlank() -> {
                val unknown = placeholderRe.findAll(spec.source)
                    .map { it.groupValues[1].lowercase() }.any { it !in placeholders }
                if (unknown) return Decision(reject = Reject.BAD_TEMPLATE)
                placeholderRe.replace(spec.source) { values[it.groupValues[1].lowercase()] ?: it.value }
            }
            spec.type in XTREAM_TYPES ->
                xtreamTimeshiftUrl(liveUrl, startMs, stopMs, zone)
                    ?: return Decision(reject = Reject.BAD_TEMPLATE)
            spec.type in APPEND_TYPES -> {
                // shift/default/flussonic 约定：直播地址加 utc（节目开始）/lutc（当前）查询参数。
                val sep = if ('?' in liveUrl) "&" else "?"
                "$liveUrl${sep}utc=$startSec&lutc=${nowMs / 1000}"
            }
            else -> return Decision(reject = Reject.BAD_TEMPLATE)
        }
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true))
            return Decision(reject = Reject.BAD_TEMPLATE)
        if (url.any { it.isISOControl() || it.isWhitespace() }) return Decision(reject = Reject.BAD_TEMPLATE)
        return Decision(url = url)
    }

    /**
     * Xtream Codes timeshift 派生：直播地址形如
     * http://host[:port]/live/{user}/{pass}/{streamId}.{ext}（或省 /live 前缀），
     * 回看为 /timeshift/{user}/{pass}/{时长分钟}/{yyyy-MM-dd:HH-mm}/{streamId}.{ext}。
     * 形态对不上（无账号段/多余路径）返回 null，不猜。凭据段原样保留编码。
     */
    internal fun xtreamTimeshiftUrl(liveUrl: String, startMs: Long, stopMs: Long,
        zone: java.util.TimeZone): String? {
        val uri = runCatching { java.net.URI(liveUrl.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()?.takeIf { it == "http" || it == "https" } ?: return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        val segments = (uri.rawPath ?: return null).split('/').filter { it.isNotEmpty() }
        val parts = if (segments.firstOrNull()?.equals("live", true) == true)
            segments.drop(1) else segments
        if (parts.size != 3) return null
        val (user, pass, file) = parts
        if (user.isBlank() || pass.isBlank()) return null
        val dot = file.lastIndexOf('.')
        val streamId = if (dot > 0) file.substring(0, dot) else file
        val ext = if (dot > 0) file.substring(dot + 1) else "ts"
        if (streamId.isBlank() || ext.isBlank() ||
            !ext.all { it.isLetterOrDigit() }) return null
        val minutes = maxOf(1L, (stopMs - startMs + 59_999L) / 60_000L)
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm", java.util.Locale.US)
            .apply { timeZone = zone }.format(java.util.Date(startMs))
        val port = if (uri.port > 0) ":${uri.port}" else ""
        return "$scheme://$host$port/timeshift/$user/$pass/$minutes/$stamp/$streamId.$ext"
    }
}
