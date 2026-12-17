package dev.yingzhou.app.player

// 作者：无聊
// 思路来源：跳片头类播放器（如 moying 的音频指纹跳片头，MIT 低星只借思路）。
// 本模块先做手动标记跨集复用：用户在一集标好片头/片尾，同剧后续集自动跳。

enum class SkipKind { INTRO, OUTRO }

/** 一段可跳区间（毫秒）。outro 的 endMs 可为 Long.MAX_VALUE 表示跳到结尾/下一集。 */
data class SkipSegment(val kind: SkipKind, val startMs: Long, val endMs: Long) {
    val isValid: Boolean get() = startMs >= 0 && endMs > startMs
}

/** 某部剧（seriesKey=源+剧名等稳定键）的跳过配置。 */
data class SeriesSkipConfig(
    val seriesKey: String,
    val intro: SkipSegment? = null,
    val outro: SkipSegment? = null,
    val autoSkip: Boolean = true,
) {
    fun segments(): List<SkipSegment> =
        listOfNotNull(intro, outro).filter { it.isValid }.sortedBy { it.startMs }
}

object SkipSegmentRules {
    /** 片头标记上限：超过 10 分钟多半标错，拒绝保存。 */
    const val MAX_INTRO_END_MS = 10 * 60_000L
    /** 最短可跳段：短于 3 秒不值得跳。 */
    const val MIN_SEGMENT_MS = 3_000L

    /** 从用户当前播放位置一键标记片头（0..position）或片尾（position..结尾）。 */
    fun markIntro(positionMs: Long): SkipSegment? =
        if (positionMs in MIN_SEGMENT_MS..MAX_INTRO_END_MS)
            SkipSegment(SkipKind.INTRO, 0, positionMs) else null

    fun markOutro(positionMs: Long, durationMs: Long): SkipSegment? =
        if (positionMs > 0 && durationMs > positionMs && durationMs != Long.MAX_VALUE &&
            durationMs - positionMs >= MIN_SEGMENT_MS)
            SkipSegment(SkipKind.OUTRO, positionMs, durationMs) else null

    /**
     * 当前位置是否应自动跳：返回要跳到的位置（段尾），不跳返回 null。
     * 防误跳：用户手动拖进段内后 2 秒内不重复触发由上层节流；此处只做纯判定。
     * 片尾段尾即时长时返回段尾，上层据此切下一集。
     */
    fun skipTarget(config: SeriesSkipConfig, positionMs: Long): Long? {
        if (!config.autoSkip) return null
        val marks = SegmentPlaybackPolicy.fromSkipConfig(config)
            .filter { it.endMs == Long.MAX_VALUE || it.endMs - it.startMs >= MIN_SEGMENT_MS }
        val action = SegmentPlaybackPolicy.decide(marks, positionMs)
        return (action as? SegmentPlaybackPolicy.Action.Seek)?.toMs
    }

    /** 配置序列化（单行，存 SharedPreferences 即可）：introStart-introEnd|outroStart-outroEnd|auto */
    fun encode(config: SeriesSkipConfig): String {
        fun seg(s: SkipSegment?) = if (s != null && s.isValid) "${s.startMs}-${s.endMs}" else ""
        return "${seg(config.intro)}|${seg(config.outro)}|${if (config.autoSkip) 1 else 0}"
    }

    fun decode(seriesKey: String, raw: String): SeriesSkipConfig {
        val parts = raw.split('|')
        fun seg(i: Int, kind: SkipKind): SkipSegment? {
            val p = parts.getOrNull(i)?.split('-') ?: return null
            if (p.size != 2) return null
            val a = p[0].toLongOrNull() ?: return null
            val b = p[1].toLongOrNull() ?: return null
            return SkipSegment(kind, a, b).takeIf { it.isValid }
        }
        return SeriesSkipConfig(
            seriesKey = seriesKey,
            intro = seg(0, SkipKind.INTRO),
            outro = seg(1, SkipKind.OUTRO),
            autoSkip = parts.getOrNull(2) != "0",
        )
    }
}
