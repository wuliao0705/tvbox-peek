package dev.yingzhou.app.music

// 作者：无聊

/**
 * 音乐区块模型（纯逻辑）。兼容两种音源生态：
 * - MusicFree 插件（CommonJS，module.exports {platform,search,getMediaSource,getLyric...}）
 * - 洛雪 LX 音源脚本（注释头 @name/@author/@version，lx.on('request') 协议）
 * 及洛雪 musicSdk 平台模块（kw/kg/tx/wy/mg/bd/xm）。
 * 只导入用户自备脚本、只播公开免费内容，不内置侵权音源、不绕付费。
 */
data class MusicSong(
    val id: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val cover: String = "",
    val durationSec: Int = 0,
    /** 来源插件 platform / 平台 id。 */
    val source: String = "",
    val qualities: List<String> = emptyList(),
    /** 产生这首歌的音源插件 id（MusicStore.ImportedPlugin.id），取链/歌词回原插件。 */
    val pluginId: String = "",
    /** 插件返回的原始条目 JSON，getMediaSource/getLyric 必须原样传回。 */
    val raw: String = "",
) {
    /** 收藏/歌单去重键。 */
    val key: String get() = "$pluginId|$source|$id"
}

data class MusicPlaylist(
    val id: String,
    val title: String,
    val cover: String = "",
    val source: String = "",
    val songCount: Int = 0,
    val pluginId: String = "",
    /** 插件原始条目 JSON（榜单/歌单详情回传）。 */
    val raw: String = "",
    val description: String = "",
    val playCount: Long = 0L,
    /** true=排行榜条目（走 getTopListDetail），false=歌单（走 getMusicSheetInfo）。 */
    val isTopList: Boolean = false,
)

/** 排行榜分组（getTopLists 返回的 [{title, data:[...]}]）。 */
data class MusicTopGroup(val title: String, val items: List<MusicPlaylist>)

/** 取链结果。 */
data class MusicMedia(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val quality: String = "",
)

object MusicQuality {
    /** 音质从低到高排序键。洛雪声明里还有 24bit/master/atmos 等拼写。 */
    private val RANK = mapOf(
        "128k" to 1, "192k" to 2, "320k" to 3,
        "flac" to 4, "flac24bit" to 5, "hires" to 6,
        "atmos" to 7, "atmos_plus" to 8, "master" to 9, "dolby" to 7,
        "spatial" to 7,
    )

    /** 等价拼写归一：24bit == flac24bit（qdy 等源的声明拼写）。 */
    fun normalize(quality: String): String = when (quality.lowercase().trim()) {
        "24bit", "flac24", "24-bit" -> "flac24bit"
        else -> quality.lowercase().trim()
    }

    fun rank(quality: String): Int = RANK[normalize(quality)] ?: 0

    /**
     * 取链失败的降档重试链：从选定音质开始逐档往下（如 flac -> 320k ->
     * 192k -> 128k），只含歌曲声明过的档位（声明为空时用标准四档）。
     */
    fun downgradeChain(available: List<String>, preferred: String): List<String> {
        val ladder = listOf("128k", "192k", "320k", "flac", "flac24bit", "hires")
        val start = pick(available, preferred).ifBlank {
            normalize(preferred).takeIf { rank(it) > 0 } ?: "320k"
        }
        val declared = available.map { normalize(it) }.filter { rank(it) > 0 }.toSet()
        val chain = ladder.filter { rank(it) <= rank(start) }
            .filter { declared.isEmpty() || it in declared || it == start }
            .sortedByDescending { rank(it) }
        return chain.ifEmpty { listOf(start) }
    }

    /**
     * 按用户偏好选音质：偏好存在直接用；否则选不超过偏好的最高档；
     * 都超过偏好时选最低档（省流量）。无可用返回空串。
     */
    fun pick(available: List<String>, preferred: String): String {
        val sorted = available.map { normalize(it) }
            .filter { rank(it) > 0 }.distinct().sortedBy { rank(it) }
        if (sorted.isEmpty()) return ""
        val pref = normalize(preferred)
        if (pref in sorted) return pref
        val prefRank = rank(pref)
        if (prefRank == 0) return sorted.last()
        return sorted.lastOrNull { rank(it) <= prefRank } ?: sorted.first()
    }
}

/** LRC 歌词一行；translation 为同时间戳的翻译行（无翻译为空串）。 */
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val translation: String = "",
)

/** 一首歌的歌词原文 + 翻译（MusicFree translation / 洛雪 tlyric）。 */
data class MusicLyric(
    val raw: String = "",
    val translation: String = "",
) {
    val isBlank: Boolean get() = raw.isBlank()
}

/**
 * 歌词显示设置（详情页可调、MusicLibraryStore 持久化）。
 * fontSizeSp 为非当前行字号，当前行在此基础上放大；lineSpacing 为行高倍数。
 */
data class LyricSettings(
    val fontSizeSp: Float = DEFAULT_FONT_SP,
    val lineSpacing: Float = DEFAULT_LINE_SPACING,
    val autoScroll: Boolean = true,
    val showTranslation: Boolean = true,
) {
    fun clamped(): LyricSettings = copy(
        fontSizeSp = fontSizeSp.coerceIn(MIN_FONT_SP, MAX_FONT_SP),
        lineSpacing = lineSpacing.coerceIn(MIN_LINE_SPACING, MAX_LINE_SPACING),
    )

    companion object {
        const val MIN_FONT_SP = 14f
        const val MAX_FONT_SP = 28f
        const val DEFAULT_FONT_SP = 17f
        const val MIN_LINE_SPACING = 1.0f
        const val MAX_LINE_SPACING = 2.2f
        const val DEFAULT_LINE_SPACING = 1.45f
    }
}

object LrcParser {
    private val TIME_RE = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

    /** 解析 LRC：支持一行多时间戳、offset 标签；无时间戳行忽略。 */
    fun parse(lrc: String): List<LyricLine> {
        var offsetMs = 0L
        val out = ArrayList<LyricLine>()
        lrc.lineSequence().forEach { raw ->
            val line = raw.trim()
            Regex("""\[offset:([+-]?\d+)]""", RegexOption.IGNORE_CASE).find(line)
                ?.let { offsetMs = it.groupValues[1].toLongOrNull() ?: 0L }
            val times = TIME_RE.findAll(line).toList()
            if (times.isEmpty()) return@forEach
            val text = line.replace(TIME_RE, "").trim()
            times.forEach { m ->
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val frac = m.groupValues[3].padEnd(3, '0').take(3)
                    .toLongOrNull() ?: 0L
                out += LyricLine((min * 60 + sec) * 1000 + frac, text)
            }
        }
        // offset 异常大时钳制，避免整首歌词被推到天边。
        val safeOffset = offsetMs.coerceIn(-60_000L, 60_000L)
        return out.map { it.copy(timeMs = (it.timeMs + safeOffset).coerceAtLeast(0)) }
            .sortedBy { it.timeMs }
    }

    /**
     * 原文 + 翻译合并：翻译行按时间戳挂到原文行上（精确命中优先，
     * 否则取 1 秒内最近的一行；翻译与原文同文时不重复挂）。
     * 无翻译时等价于 parse(raw)。
     */
    fun merge(raw: String, translation: String): List<LyricLine> {
        val lines = parse(raw)
        if (lines.isEmpty() || translation.isBlank()) return lines
        val translated = parse(translation).filter { it.text.isNotBlank() }
        if (translated.isEmpty()) return lines
        val byTime = translated.associateBy { it.timeMs }
        return lines.map { line ->
            val hit = byTime[line.timeMs] ?: translated
                .minByOrNull { kotlin.math.abs(it.timeMs - line.timeMs) }
                ?.takeIf { kotlin.math.abs(it.timeMs - line.timeMs) <= 1000L }
            val text = hit?.text.orEmpty()
            if (text.isBlank() || text == line.text) line
            else line.copy(translation = text)
        }
    }

    /** 当前播放位置对应的歌词行下标，-1 表示还没到第一行。 */
    fun indexAt(lines: List<LyricLine>, positionMs: Long): Int {
        var lo = 0; var hi = lines.size - 1; var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (lines[mid].timeMs <= positionMs) { ans = mid; lo = mid + 1 }
            else hi = mid - 1
        }
        return ans
    }
}

/**
 * 发现页「为你推荐」本地合并（纯逻辑）：收藏 > 最近 > 自建歌单，
 * 按 key 去重、封顶。本地为空时 UI 再用榜单歌曲兜底，不在这里造假数据。
 */
object MusicRecommend {
    fun merge(
        favorites: List<MusicSong>,
        history: List<MusicSong>,
        playlistSongs: List<MusicSong>,
        limit: Int = 18,
    ): List<MusicSong> {
        if (limit <= 0) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<MusicSong>()
        for (song in favorites + history + playlistSongs) {
            if (seen.add(song.key)) {
                out += song
                if (out.size >= limit) break
            }
        }
        return out
    }

    /** 推荐区副标题口径：有本地数据说来源，没有就明说榜单兜底。 */
    fun subtitle(hasLocal: Boolean, chartTitle: String): String = when {
        hasLocal -> "来自你的收藏、最近播放与歌单"
        chartTitle.isNotBlank() -> "来自$chartTitle，听过收藏后会更懂你"
        else -> "榜单加载后这里会有歌"
    }
}

/** 队列切歌下标（纯逻辑，播放器与单测共用）。返回 -1 表示停在当前首。 */
object MusicQueueNav {
    fun nextIndex(
        queueSize: Int, index: Int, repeatMode: MusicRepeatMode,
        auto: Boolean, randomIndex: (Int) -> Int = { 0 },
    ): Int {
        if (queueSize <= 0) return -1
        if (repeatMode == MusicRepeatMode.SHUFFLE && queueSize > 1) {
            var candidate = randomIndex(queueSize).coerceIn(0, queueSize - 1)
            if (candidate == index) candidate = (candidate + 1) % queueSize
            return candidate
        }
        if (index + 1 < queueSize) return index + 1
        // 顺序自动播完停在最后一首；手动下一首绕回第一首。
        return if (auto) -1 else 0
    }

    fun previousIndex(queueSize: Int, index: Int): Int {
        if (queueSize <= 0) return -1
        return if (index - 1 >= 0) index - 1 else queueSize - 1
    }
}
