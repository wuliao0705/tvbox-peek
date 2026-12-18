package dev.yingzhou.app.ui.player

import dev.yingzhou.app.recommendation.TmdbEpisodeInfo

/**
 * 每集信息卡数据（详情内嵌播放 / 加载画面 / 选集区共用）。
 * 兼容兜底链：TMDB 单集（剧照/集名/简介/时长/播出日）
 * → 源站集名解析（「第3集 标题」「E03·标题」「20261218期」）
 * → 影片简介节选 → 通用文案。任何一层缺失都不空白、不编造。
 */
data class EpisodeCardInfo(
    val label: String,          // E03 / 第 3 集 / 期号
    val title: String,          // 本集标题（可空）
    val overview: String,       // 本集介绍（可空）
    val stillUrl: String,       // 本集剧照（可空，UI 回退海报/渐变）
    val runtimeLabel: String,   // 42 分钟（可空）
    val airDateLabel: String,   // 2026-12-18 播出（可空）
    val hasRichInfo: Boolean,   // 是否有真单集资料（决定卡片展开程度）
)

object EpisodeInfoRules {
    private val epTitle = Regex(
        """^\s*(?:第\s*(\d{1,4})\s*[集话回期]|EP?\s*(\d{1,4}))\s*[·:：\-—\s]*\s*(.*)$""",
        RegexOption.IGNORE_CASE)
    private val dateName = Regex("""^\s*(\d{4})[-/]?(\d{2})[-/]?(\d{2})\s*(?:期)?\s*[·:：\-—\s]*\s*(.*)$""")

    fun card(
        episodeName: String,
        episodeIndex: Int,
        tmdb: TmdbEpisodeInfo? = null,
        vodOverview: String = "",
        vodDuration: String = "",
        stillFallback: String = "",
    ): EpisodeCardInfo {
        val parsed = parseName(episodeName, episodeIndex)
        val title = tmdb?.name?.trim().orEmpty().ifBlank { parsed.second }
        val overview = tmdb?.overview?.trim().orEmpty()
            .ifBlank { vodOverview.trim().take(120) }
        val runtime = when {
            (tmdb?.runtime ?: 0) > 0 -> "${tmdb!!.runtime} 分钟"
            vodDuration.isNotBlank() -> vodDuration.trim()
            else -> ""
        }
        return EpisodeCardInfo(
            label = parsed.first,
            title = title,
            overview = overview,
            stillUrl = tmdb?.still?.trim().orEmpty().ifBlank { stillFallback },
            runtimeLabel = runtime,
            airDateLabel = tmdb?.airDate?.trim().orEmpty()
                .let { if (it.isBlank()) "" else "$it 播出" },
            hasRichInfo = tmdb != null && (tmdb.overview.isNotBlank() || tmdb.still.isNotBlank()),
        )
    }

    /** 集名解析：返回 (标签, 标题)。认不出时标签回退序号、标题用原名（与标签重复则空）。 */
    fun parseName(name: String, index: Int): Pair<String, String> {
        val raw = name.trim()
        epTitle.find(raw)?.let { m ->
            val num = (m.groupValues[1].ifBlank { m.groupValues[2] }).toIntOrNull()
            if (num != null) return "E" + num.toString().padStart(2, '0') to m.groupValues[3].trim()
        }
        dateName.find(raw)?.let { m ->
            val label = "${m.groupValues[1]}-${m.groupValues[2]}-${m.groupValues[3]}"
            return label to m.groupValues[4].trim()
        }
        val fallback = "E" + (index + 1).toString().padStart(2, '0')
        val title = raw.takeIf { it.isNotBlank() && it != fallback && it != "第${index + 1}集" }.orEmpty()
        return fallback to title
    }

    /** 加载阶段步进：取址→解析→缓冲→出画，返回 (当前步 0..3, 进度 0..1)。 */
    fun stageStep(stage: PlaybackLoadStage?): Pair<Int, Float> = when (stage) {
        PlaybackLoadStage.DETAIL -> 0 to .18f
        PlaybackLoadStage.RESOLVE, PlaybackLoadStage.SWITCH_LINE -> 1 to .45f
        PlaybackLoadStage.STARTING -> 2 to .68f
        PlaybackLoadStage.BUFFERING -> 2 to .82f
        PlaybackLoadStage.WAITING_FRAME -> 3 to .94f
        null -> 3 to 1f
    }

    val stageLabels = listOf("取址", "解析", "缓冲", "出画")
}
