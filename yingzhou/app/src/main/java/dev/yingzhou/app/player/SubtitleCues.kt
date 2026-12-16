package dev.yingzhou.app.player

// 作者：无聊
// 思路来源：外挂字幕同步类项目（如 wan3/koebox，MIT）的格式覆盖面，只学思路自研解析。

/** 一条字幕：起止毫秒 + 文本（多行以 \n 连接）。 */
data class SubtitleCue(val startMs: Long, val endMs: Long, val text: String)

/**
 * 外挂字幕解析（纯逻辑，可单测）：SRT / WebVTT / ASS(SSA) 三格式统一成 cue 列表。
 * 容错口径：坏块跳过不整表失败；时间倒挂（end<=start）丢弃；按 start 排序；
 * ASS 只取 Dialogue 行、剥离 {\...} 特效标签与 \N 换行；VTT 跳过 NOTE/STYLE 块与 cue 设置。
 */
object SubtitleCues {

    private const val MAX_CUES = 20_000

    fun parse(content: String): List<SubtitleCue> {
        val text = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val cues = when {
            text.trimStart().startsWith("WEBVTT") -> parseVtt(text)
            text.contains("[Events]") || text.lineSequence().any { it.startsWith("Dialogue:") } -> parseAss(text)
            text.lineSequence().any { lrcTag.containsMatchIn(it) } &&
                !text.contains("-->") -> parseLrc(text)
            else -> parseSrt(text)
        }
        // 外挂字幕不可信：条数封顶，防超大文件解析出几十万条拖垮播放页。
        return cues.filter { it.endMs > it.startMs && it.text.isNotBlank() }
            .sortedBy { it.startMs }.take(MAX_CUES)
    }

    /** 当前时刻应显示的字幕；无则 null。offsetMs 为用户字幕偏移（正=字幕延后）。 */
    fun cueAt(cues: List<SubtitleCue>, positionMs: Long, offsetMs: Long = 0): SubtitleCue? {
        val t = positionMs - offsetMs
        return cues.lastOrNull { t >= it.startMs && t < it.endMs }
    }

    private val srtTime = Regex("""(\d{1,6}):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,6}):(\d{2}):(\d{2})[,.](\d{1,3})""")
    private val vttTime = Regex("""(?:(\d{1,6}):)?(\d{2}):(\d{2})\.(\d{1,3})\s*-->\s*(?:(\d{1,6}):)?(\d{2}):(\d{2})\.(\d{1,3})""")

    private fun parseSrt(text: String): List<SubtitleCue> =
        text.split(Regex("""\n\s*\n""")).mapNotNull { block ->
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val idx = lines.indexOfFirst { srtTime.containsMatchIn(it) }
            if (idx < 0) return@mapNotNull null
            val m = srtTime.find(lines[idx])!!.groupValues
            val body = lines.drop(idx + 1).joinToString("\n") { stripTags(it) }.trim()
            SubtitleCue(hms(m[1], m[2], m[3], m[4]), hms(m[5], m[6], m[7], m[8]), body)
        }

    private fun parseVtt(text: String): List<SubtitleCue> =
        text.split(Regex("""\n\s*\n""")).mapNotNull { block ->
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty() || lines[0].startsWith("WEBVTT") ||
                lines[0].startsWith("NOTE") || lines[0].startsWith("STYLE") || lines[0].startsWith("REGION")
            ) return@mapNotNull null
            val idx = lines.indexOfFirst { vttTime.containsMatchIn(it) }
            if (idx < 0) return@mapNotNull null
            val m = vttTime.find(lines[idx])!!.groupValues
            val body = lines.drop(idx + 1).joinToString("\n") { stripTags(it) }.trim()
            SubtitleCue(
                hms(m[1].ifBlank { "0" }, m[2], m[3], m[4]),
                hms(m[5].ifBlank { "0" }, m[6], m[7], m[8]),
                body,
            )
        }

    private fun parseAss(text: String): List<SubtitleCue> {
        var format: List<String>? = null
        val out = mutableListOf<SubtitleCue>()
        for (raw in text.lines()) {
            val line = raw.trim()
            when {
                line.startsWith("Format:") && format == null ->
                    format = line.removePrefix("Format:").split(',').map { it.trim().lowercase() }
                line.startsWith("Dialogue:") -> {
                    val cols = format ?: listOf(
                        "layer", "start", "end", "style", "name",
                        "marginl", "marginr", "marginv", "effect", "text",
                    )
                    // Text 列可能含逗号：按列数-1 切分，余下全归最后一列
                    val parts = line.removePrefix("Dialogue:").trim()
                        .split(',', limit = cols.size)
                    if (parts.size < cols.size) continue
                    val startCol = cols.indexOf("start")
                    val endCol = cols.indexOf("end")
                    val textCol = cols.indexOf("text")
                    if (startCol < 0 || endCol < 0 || textCol < 0) continue
                    val start = assTime(parts[startCol].trim()) ?: continue
                    val end = assTime(parts[endCol].trim()) ?: continue
                    val body = parts[textCol]
                        .replace(Regex("""\{[^}]*\}"""), "")
                        .replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
                        .trim()
                    out += SubtitleCue(start, end, body)
                }
            }
        }
        return out
    }

    private val lrcTag = Regex("""\[(\d{1,6}):(\d{2})(?:\.(\d{1,3}))?]""")

    /** LRC：多时间标签展开、[offset:] 叠加、结束时间取下一条开始（末条 +5 秒）。 */
    private fun parseLrc(text: String): List<SubtitleCue> {
        val offset = Regex("""\[offset:\s*([+-]?\d+)]""").find(text)
            ?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val points = mutableListOf<Pair<Long, String>>()
        for (line in text.lines()) {
            val tags = lrcTag.findAll(line).toList()
            if (tags.isEmpty()) continue
            val body = line.replace(lrcTag, "").trim()
            if (body.isBlank()) continue
            for (t in tags) {
                val g = t.groupValues
                val ms = g[1].toLong() * 60_000 + g[2].toLong() * 1_000 +
                    g[3].padEnd(3, '0').take(3).toLong() + offset
                points += ms.coerceAtLeast(0) to body
            }
        }
        val sorted = points.sortedBy { it.first }
        return sorted.mapIndexed { i, (start, body) ->
            val end = sorted.getOrNull(i + 1)?.first ?: (start + 5_000)
            SubtitleCue(start, maxOf(end, start + 1), body)
        }
    }

    private fun assTime(s: String): Long? {
        val m = Regex("""(\d{1,6}):(\d{2}):(\d{2})\.(\d{1,2})""").matchEntire(s) ?: return null
        val g = m.groupValues
        // ASS 小数是百分秒
        return g[1].toLong() * 3_600_000 + g[2].toLong() * 60_000 +
            g[3].toLong() * 1_000 + g[4].padEnd(2, '0').toLong() * 10
    }

    private fun hms(h: String, m: String, s: String, ms: String): Long =
        h.toLong() * 3_600_000 + m.toLong() * 60_000 + s.toLong() * 1_000 +
            ms.padEnd(3, '0').take(3).toLong()

    private fun stripTags(s: String): String =
        s.replace(Regex("""<[^>]+>"""), "").trim()
}
