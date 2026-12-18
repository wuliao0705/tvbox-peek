package dev.yingzhou.app.music

/**
 * 听歌统计（蒸馏自 rukamori/ArchiveTune 的听歌统计/记录备份思路，只学概念，GPL 不抄代码）。
 * 只累计实际播放区间（暂停/缓冲不计、跳播不虚增），事件 ID 去重，
 * 有效播放与完整听完分开算，备份恢复按事件 ID 幂等合并。只做纯逻辑。
 */
object ListeningStatsEngine {
    /** 一段实际出声区间：[startMs,endMs) 为曲内位置，wallStartMs 为墙钟起点。 */
    data class Interval(val eventId: String, val trackId: String,
        val startMs: Long, val endMs: Long, val wallStartMs: Long)
    data class TrackStats(val trackId: String, val listenedMs: Long,
        val effectivePlays: Int, val completedPlays: Int)
    data class Summary(val totalListenedMs: Long, val tracks: List<TrackStats>)

    const val EFFECTIVE_MIN_MS = 30_000L
    const val COMPLETE_RATIO = 0.9

    /** 同 eventId 只保留首条；非法区间（end<=start）丢弃。 */
    fun dedupe(intervals: List<Interval>): List<Interval> {
        val seen = HashSet<String>(); val out = mutableListOf<Interval>()
        for (iv in intervals) {
            if (iv.endMs <= iv.startMs || iv.trackId.isBlank()) continue
            if (iv.eventId.isNotEmpty() && !seen.add(iv.eventId)) continue
            out += iv
        }
        return out
    }

    /** 恢复合并：本机与备份按事件 ID 幂等合并，不重复计数。 */
    fun mergeRestore(local: List<Interval>, backup: List<Interval>): List<Interval> =
        dedupe(local + backup)

    /**
     * 按曲汇总。durations 给曲时长（未知为 0）：单次连续区间累计达
     * min(30s, 时长一半) 记一次有效播放；覆盖曲长 90% 记一次完整听完。
     * 以墙钟间隔 >5 分钟切分不同播放会话。
     */
    fun summarize(intervals: List<Interval>, durations: Map<String, Long>): Summary {
        val clean = dedupe(intervals)
        val byTrack = clean.groupBy { it.trackId }
        val tracks = byTrack.map { (trackId, list) ->
            val sorted = list.sortedBy { it.wallStartMs }
            val sessions = mutableListOf<MutableList<Interval>>()
            for (iv in sorted) {
                val last = sessions.lastOrNull()
                val lastEndWall = last?.maxOf { it.wallStartMs + (it.endMs - it.startMs) }
                if (last == null || iv.wallStartMs - (lastEndWall ?: 0L) > 300_000L)
                    sessions += mutableListOf(iv) else last += iv
            }
            val duration = durations[trackId] ?: 0L
            var effective = 0; var completed = 0
            for (session in sessions) {
                val covered = coveredMs(session)
                val threshold = if (duration > 0) minOf(EFFECTIVE_MIN_MS, duration / 2)
                    else EFFECTIVE_MIN_MS
                if (covered >= threshold) effective++
                if (duration > 0 && covered >= duration * COMPLETE_RATIO) completed++
            }
            TrackStats(trackId, sessions.sumOf { coveredMs(it) }, effective, completed)
        }.sortedByDescending { it.listenedMs }
        return Summary(tracks.sumOf { it.listenedMs }, tracks)
    }

    /** 区间并集长度：重叠/回放同一段不重复计时。 */
    fun coveredMs(intervals: List<Interval>): Long {
        val sorted = intervals.filter { it.endMs > it.startMs }.sortedBy { it.startMs }
        var total = 0L; var curStart = -1L; var curEnd = -1L
        for (iv in sorted) {
            if (curStart < 0) { curStart = iv.startMs; curEnd = iv.endMs }
            else if (iv.startMs <= curEnd) { curEnd = maxOf(curEnd, iv.endMs) }
            else { total += curEnd - curStart; curStart = iv.startMs; curEnd = iv.endMs }
        }
        if (curStart >= 0) total += curEnd - curStart
        return total
    }
}
