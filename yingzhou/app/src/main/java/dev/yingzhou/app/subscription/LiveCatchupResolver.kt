package dev.yingzhou.app.subscription

// 作者：无聊
// 蒸馏思路：IPTV catch-up/archive（patina-iptv AGPL-3.0、opentv GPL-3.0、
// xtivio GPL-3.0，只学公开 M3U catchup 属性协议不抄代码）。
// 白名单模板：未知占位符直接拒绝，绝不把模板当任意 URL 拼接执行。

object LiveCatchupResolver {
    data class Spec(val type: String = "", val days: Int = 0, val source: String = "")
    enum class Reject { NO_CATCHUP, EXPIRED, LIVE_NOW, NOT_YET, INVALID_WINDOW, BAD_TEMPLATE }
    data class Decision(val url: String? = null, val reject: Reject? = null)

    private val placeholders = setOf("utc", "utcend", "duration", "timestamp", "endtimestamp")
    private val placeholderRe = Regex("""\{([A-Za-z]+)\}""")

    /** 从 EXTINF 属性表解析；days 钳到 0..30，非法值按无回看处理。 */
    fun parseSpec(attrs: Map<String, String>): Spec {
        val days = (attrs["catchup-days"] ?: attrs["catchup_days"])
            ?.trim()?.toIntOrNull()?.coerceIn(0, 30) ?: 0
        return Spec(
            type = attrs["catchup"]?.trim()?.lowercase().orEmpty(),
            days = days,
            source = (attrs["catchup-source"] ?: attrs["catchup_source"])?.trim().orEmpty(),
        )
    }

    fun resolve(liveUrl: String, spec: Spec, startMs: Long, stopMs: Long, nowMs: Long): Decision {
        if (spec.days <= 0 && spec.source.isBlank()) return Decision(reject = Reject.NO_CATCHUP)
        if (stopMs <= startMs || startMs <= 0) return Decision(reject = Reject.INVALID_WINDOW)
        if (startMs > nowMs) return Decision(reject = Reject.NOT_YET)
        if (stopMs > nowMs) return Decision(reject = Reject.LIVE_NOW)
        val windowMs = (if (spec.days > 0) spec.days else 7).toLong() * 86_400_000L
        if (startMs < nowMs - windowMs) return Decision(reject = Reject.EXPIRED)
        val startSec = startMs / 1000
        val stopSec = stopMs / 1000
        val values = mapOf(
            "utc" to startSec.toString(), "timestamp" to startSec.toString(),
            "utcend" to stopSec.toString(), "endtimestamp" to stopSec.toString(),
            "duration" to (stopSec - startSec).toString(),
        )
        val url = if (spec.source.isNotBlank()) {
            val unknown = placeholderRe.findAll(spec.source)
                .map { it.groupValues[1].lowercase() }.any { it !in placeholders }
            if (unknown) return Decision(reject = Reject.BAD_TEMPLATE)
            placeholderRe.replace(spec.source) { values[it.groupValues[1].lowercase()] ?: it.value }
        } else {
            // 无模板的常见约定（flussonic/default）：直播地址加 utc/lutc 查询参数。
            if (spec.type.isNotEmpty() && spec.type !in setOf("default", "flussonic", "append"))
                return Decision(reject = Reject.BAD_TEMPLATE)
            val sep = if ('?' in liveUrl) "&" else "?"
            "$liveUrl${sep}utc=$startSec&lutc=${nowMs / 1000}"
        }
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true))
            return Decision(reject = Reject.BAD_TEMPLATE)
        if (url.any { it.isISOControl() || it.isWhitespace() }) return Decision(reject = Reject.BAD_TEMPLATE)
        return Decision(url = url)
    }
}
