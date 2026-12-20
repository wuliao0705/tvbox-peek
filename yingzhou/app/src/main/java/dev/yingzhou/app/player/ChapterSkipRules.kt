package dev.yingzhou.app.player

// 作者：无聊
// 学习 Jellyfin/Plex/Stremio 的章节感知跳过：媒体 chapters 元数据里标题
// 含 intro/recap/credits/片头/片尾等关键词的章节，转成可跳区间。
// 不另造判定：产物是 SegmentPlaybackPolicy.Mark，归一/判定/三档模式
// 全复用 SegmentPlaybackPolicy，与手动 SeriesSkipConfig 合并时手动优先。
// 纯规则层：chapters 的来源（容器元数据/服务端标记）由上层喂入，
// 本层只负责「标题+时间 -> 可信跳过区间」，宁可漏跳不可误跳正片。

/** 一条媒体章节。endMs<=0 表示未知，由下一章起点或总时长推导。 */
data class MediaChapter(val title: String, val startMs: Long, val endMs: Long = 0L)

object ChapterSkipRules {
    /** 与 SkipSegmentRules 同口径：短于 3 秒不值得跳。 */
    const val MIN_SEGMENT_MS = SkipSegmentRules.MIN_SEGMENT_MS
    /** 单段上限：超过 15 分钟多半是把正片章节误标，不跳。 */
    const val MAX_SEGMENT_MS = 15 * 60_000L

    // 拉丁词用词边界匹配，防 "introduction" 命中 intro、"creditless" 命中 credits。
    private val introWords = Regex(
        """(?i)\b(intro|opening(\s+credits?)?|title\s+sequence|op)\b""")
    private val recapWords = Regex(
        """(?i)\b(recap|previously\s+on|last\s+time)\b""")
    private val outroWords = Regex(
        """(?i)\b(outro|ending(\s+credits?)?|end\s+credits?|credits?|ed)\b""")
    private val previewWords = Regex(
        """(?i)\b(preview|next\s+episode|coming\s+up)\b""")

    /**
     * 只按标题分类，不看位置。顺序有讲究：
     * "opening credits" 是片头不是片尾，"previously on" 是回顾不是片头，
     * 故 recap/intro 先于 outro 判定；中文关键词为子串匹配。
     * 返回 null = 普通章节，不跳。
     */
    fun classify(title: String): SegmentPlaybackPolicy.Category? {
        val text = title.trim()
        if (text.isEmpty()) return null
        return when {
            recapWords.containsMatchIn(text) ||
                listOf("前情提要", "上集回顾", "剧情回顾", "回顾").any { text.contains(it) } ->
                SegmentPlaybackPolicy.Category.RECAP
            introWords.containsMatchIn(text) ||
                listOf("片头", "开场", "主题曲").any { text.contains(it) } ->
                SegmentPlaybackPolicy.Category.INTRO
            previewWords.containsMatchIn(text) ||
                listOf("下集预告", "预告").any { text.contains(it) } ->
                SegmentPlaybackPolicy.Category.PREVIEW
            outroWords.containsMatchIn(text) ||
                listOf("片尾", "演职员", "尾曲").any { text.contains(it) } ->
                SegmentPlaybackPolicy.Category.OUTRO
            else -> null
        }
    }

    /**
     * 章节表 -> 可跳区间。位置合理性把关（防标题巧合误跳正片）：
     * 片头/回顾须在前段（起点 <= max(10 分钟, 时长 25%)），
     * 片尾/预告须在后段（起点 >= 时长 50%，时长未知时不设此限但须有明确终点）；
     * 段长须在 [3 秒, 15 分钟] 且不超过时长一半。终点推导：
     * 显式 endMs > 下一章起点 > 总时长；推不出终点的段丢弃（跳向未知位置不可接受）。
     */
    fun marks(chapters: List<MediaChapter>, durationMs: Long = 0L): List<SegmentPlaybackPolicy.Mark> {
        val sorted = chapters.filter { it.startMs >= 0 }.sortedBy { it.startMs }
        val out = mutableListOf<SegmentPlaybackPolicy.Mark>()
        sorted.forEachIndexed { index, chapter ->
            val category = classify(chapter.title) ?: return@forEachIndexed
            val nextStart = sorted.getOrNull(index + 1)?.startMs ?: 0L
            val end = when {
                chapter.endMs > chapter.startMs -> chapter.endMs
                nextStart > chapter.startMs -> nextStart
                durationMs > chapter.startMs -> durationMs
                else -> return@forEachIndexed
            }
            val length = end - chapter.startMs
            if (length < MIN_SEGMENT_MS || length > MAX_SEGMENT_MS) return@forEachIndexed
            if (durationMs > 0L) {
                if (length > durationMs / 2) return@forEachIndexed
                when (category) {
                    SegmentPlaybackPolicy.Category.INTRO,
                    SegmentPlaybackPolicy.Category.RECAP ->
                        if (chapter.startMs > maxOf(SkipSegmentRules.MAX_INTRO_END_MS, durationMs / 4))
                            return@forEachIndexed
                    SegmentPlaybackPolicy.Category.OUTRO,
                    SegmentPlaybackPolicy.Category.PREVIEW ->
                        if (chapter.startMs < durationMs / 2) return@forEachIndexed
                    else -> Unit
                }
            }
            out += SegmentPlaybackPolicy.Mark(category, chapter.startMs, end)
        }
        return SegmentPlaybackPolicy.normalize(
            out, if (durationMs > 0L) durationMs else Long.MAX_VALUE)
    }

    /**
     * 手动配置 + 章节标记合并：同类重叠时手动优先（用户亲手标的比元数据可信），
     * 章节段被丢弃而非与手动段合并延长；不同类共存，判定仍走 SegmentPlaybackPolicy.decide。
     */
    fun combinedMarks(
        config: SeriesSkipConfig?,
        chapters: List<MediaChapter>,
        durationMs: Long = 0L,
    ): List<SegmentPlaybackPolicy.Mark> {
        val manual = config?.let { SegmentPlaybackPolicy.fromSkipConfig(it) }.orEmpty()
        val fromChapters = marks(chapters, durationMs).filter { chapterMark ->
            manual.none { it.category == chapterMark.category &&
                chapterMark.startMs < it.endMs && it.startMs < chapterMark.endMs }
        }
        return SegmentPlaybackPolicy.normalize(
            manual + fromChapters, if (durationMs > 0L) durationMs else Long.MAX_VALUE)
    }
}
