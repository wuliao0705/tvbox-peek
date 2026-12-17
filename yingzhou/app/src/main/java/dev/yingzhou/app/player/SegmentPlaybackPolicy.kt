package dev.yingzhou.app.player

// 作者：无聊
// 蒸馏思路：SponsorBlock 分类分段（ajayyy/SponsorBlock GPL-3.0、
// jaival-11/Sponsor-Skip 许可证未核，只学类别/三档思路不抄代码、不接众包库）。
// 本地标记版：每类可设自动跳/手动按钮/仅提示/关；区间左闭右开。

object SegmentPlaybackPolicy {
    enum class Category { INTRO, OUTRO, RECAP, PREVIEW, SPONSOR, SELF_PROMO, INTERACTION, FILLER }
    enum class Mode { AUTO, MANUAL, NOTICE, OFF }
    data class Mark(val category: Category, val startMs: Long, val endMs: Long,
        val mediaKey: String = "")
    sealed interface Action {
        data class Seek(val toMs: Long, val category: Category) : Action
        data class Prompt(val mark: Mark) : Action
        data class Notice(val mark: Mark) : Action
        data object None : Action
    }

    val defaultModes: Map<Category, Mode> = mapOf(
        Category.INTRO to Mode.AUTO, Category.OUTRO to Mode.AUTO,
        Category.RECAP to Mode.MANUAL, Category.PREVIEW to Mode.MANUAL,
        Category.SPONSOR to Mode.NOTICE, Category.SELF_PROMO to Mode.NOTICE,
        Category.INTERACTION to Mode.OFF, Category.FILLER to Mode.OFF,
    )

    /** 清洗：丢倒置/负起点、钳到时长、同类重叠合并；不同类保留（判定取最早结束者）。 */
    fun normalize(marks: List<Mark>, durationMs: Long = Long.MAX_VALUE): List<Mark> {
        val clean = marks.filter { it.startMs >= 0 && it.endMs > it.startMs }
            .map { if (durationMs in 1 until it.endMs) it.copy(endMs = durationMs) else it }
            .filter { it.endMs > it.startMs }
        val out = mutableListOf<Mark>()
        for (mark in clean.sortedWith(compareBy<Mark> { it.category }.thenBy { it.startMs })) {
            val last = out.lastOrNull()
            if (last != null && last.category == mark.category && mark.startMs <= last.endMs) {
                out[out.lastIndex] = last.copy(endMs = maxOf(last.endMs, mark.endMs))
            } else out += mark
        }
        return out.sortedBy { it.startMs }
    }

    /**
     * 当前位置判定。suppressed 为用户拖回段内后抑制自动跳的段键（startMs），
     * 离开该段后上层清除；mediaKey 不一致（换源/换版本时间轴）只提示不自动跳。
     */
    fun decide(marks: List<Mark>, positionMs: Long, modes: Map<Category, Mode> = defaultModes,
        mediaKey: String = "", suppressedStarts: Set<Long> = emptySet()): Action {
        val hit = marks.filter { positionMs >= it.startMs && positionMs < it.endMs }
            .minByOrNull { it.endMs } ?: return Action.None
        val mode = modes[hit.category] ?: Mode.OFF
        val versionMismatch = hit.mediaKey.isNotEmpty() && mediaKey.isNotEmpty() &&
            hit.mediaKey != mediaKey
        return when {
            mode == Mode.OFF -> Action.None
            mode == Mode.NOTICE || versionMismatch -> Action.Notice(hit)
            mode == Mode.MANUAL -> Action.Prompt(hit)
            hit.startMs in suppressedStarts -> Action.Prompt(hit)
            else -> Action.Seek(hit.endMs, hit.category)
        }
    }

    /** 现有手动片头/片尾配置转统一模型（接线 SkipSegmentRules）。 */
    fun fromSkipConfig(config: SeriesSkipConfig): List<Mark> = config.segments().map {
        Mark(if (it.kind == SkipKind.INTRO) Category.INTRO else Category.OUTRO,
            it.startMs, it.endMs)
    }
}
