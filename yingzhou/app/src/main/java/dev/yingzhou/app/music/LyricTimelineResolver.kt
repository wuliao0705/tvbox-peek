package dev.yingzhou.app.music

/**
 * 同步歌词时间轴纯逻辑：把各格式适配器产出的统一行种子归一成 cue 列表。
 * 思路参考 knighthat/lyrics（LRC/TTML/LyricsPlus 多源解析）与逐字歌词项目，
 * 只借鉴口径，不复制代码。格式解析本身不在这里，这里只做时间轴裁决。
 */
object LyricTimelineResolver {

    const val DEFAULT_TAIL_MS = 4_000L
    const val MIN_CUE_MS = 300L

    enum class Source(val priority: Int) { TTML(0), LYRICS_PLUS(1), LRC(2), UNKNOWN(3) }

    data class Seed(val text: String, val startMs: Long?, val source: Source = Source.UNKNOWN, val order: Int = 0)

    data class Cue(val startMs: Long, val endMs: Long, val text: String)

    sealed interface Resolution {
        data class Timed(val cues: List<Cue>, val fallbackText: String) : Resolution
        data class Static(val text: String) : Resolution
    }

    /**
     * 规则：空文本丢弃；负/无效时间戳的行进 fallback；offset 安全加法钳制到 >=0；
     * 同一时刻同文本去重、不同文本按来源优先级合并成一行（避免零长度 cue）；
     * end 取下一行 start，末行取曲目时长或默认尾长，且保证 end>start。
     * 没有任何带时间行时返回 Static。
     */
    fun resolve(seeds: List<Seed>, trackDurationMs: Long? = null, offsetMs: Long = 0L): Resolution {
        val clean = seeds.filter { it.text.isNotBlank() }
        val untimed = clean.filter { it.startMs == null || it.startMs < 0 }
        val timed = clean.filter { it.startMs != null && it.startMs >= 0 }
        if (timed.isEmpty()) {
            return Resolution.Static(clean.sortedBy { it.order }.joinToString("\n") { it.text.trim() })
        }
        val shifted = timed.map {
            val s = (it.startMs!! + offsetMs).coerceAtLeast(0L)
            it.copy(startMs = s, text = it.text.trim())
        }
        val grouped = shifted.groupBy { it.startMs!! }.toSortedMap()
        val starts = grouped.keys.toList()
        val cues = starts.mapIndexed { i, start ->
            val texts = grouped[start]!!
                .sortedWith(compareBy<Seed> { it.source.priority }.thenBy { it.order })
                .map { it.text }.distinct()
            val next = starts.getOrNull(i + 1)
            val end = when {
                next != null -> next
                trackDurationMs != null && trackDurationMs > start -> trackDurationMs
                else -> start + DEFAULT_TAIL_MS
            }.coerceAtLeast(start + MIN_CUE_MS)
            Cue(start, end, texts.joinToString("\n"))
        }
        val fallback = untimed.sortedBy { it.order }.joinToString("\n") { it.text.trim() }
        return Resolution.Timed(cues, fallback)
    }

    /** 当前时刻应高亮的 cue 下标：start 含、end 不含；无命中返回 -1。 */
    fun activeIndex(cues: List<Cue>, positionMs: Long): Int {
        if (cues.isEmpty() || positionMs < cues.first().startMs) return -1
        var lo = 0; var hi = cues.size - 1; var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (cues[mid].startMs <= positionMs) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return if (ans >= 0 && positionMs < cues[ans].endMs) ans else -1
    }
}
