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
    /** 音质从低到高排序键。 */
    private val RANK = mapOf(
        "128k" to 1, "192k" to 2, "320k" to 3,
        "flac" to 4, "flac24bit" to 5, "hires" to 6, "dolby" to 7,
    )

    fun rank(quality: String): Int = RANK[quality.lowercase()] ?: 0

    /**
     * 按用户偏好选音质：偏好存在直接用；否则选不超过偏好的最高档；
     * 都超过偏好时选最低档（省流量）。无可用返回空串。
     */
    fun pick(available: List<String>, preferred: String): String {
        val sorted = available.map { it.lowercase() }
            .filter { rank(it) > 0 }.distinct().sortedBy { rank(it) }
        if (sorted.isEmpty()) return ""
        val pref = preferred.lowercase()
        if (pref in sorted) return pref
        val prefRank = rank(pref)
        if (prefRank == 0) return sorted.last()
        return sorted.lastOrNull { rank(it) <= prefRank } ?: sorted.first()
    }
}

/** LRC 歌词一行。 */
data class LyricLine(val timeMs: Long, val text: String)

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
