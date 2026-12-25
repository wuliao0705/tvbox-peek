package dev.yingzhou.app.ui.player

import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.player.PlaybackChainRules

/**
 * 点集到出画的内部加载阶段：只用于决定遮罩显隐与换线/取消入口，
 * 不向用户展示取址/解析/缓冲/出画流程（哥哥定：起播只简洁加载）。
 */
enum class PlaybackLoadStage {
    DETAIL, RESOLVE, SWITCH_LINE, STARTING, BUFFERING, WAITING_FRAME,
}

/**
 * 加载呈现形态（哥哥定：点视频直接进播放界面，不要中间加载过程）：
 * 加载中只在视频区内小指示，海报/当前画面与下方标题选集照常在；
 * 只有真失败才在视频区内出问题面板。永不整页转圈、永不片名+线路黑区。
 */
enum class PlaybackLoadingPresentation { SMALL_INDICATOR, PROBLEM_PANEL }

/** 纯函数：加载阶段推导、备选线路、亮度/音量手势换算（可单测）。 */
object PlaybackLoadingRules {

    /**
     * 由当前状态推导展示阶段。resolving（取址/解析）优先于缓冲；
     * 已出画且不在解析时返回 null（不显示加载遮罩）。
     */
    fun stage(
        resolving: Boolean,
        vmStage: PlaybackLoadStage?,
        buffering: Boolean,
        renderedFrame: Boolean,
        ended: Boolean,
        audioOnly: Boolean,
        playing: Boolean = true,
    ): PlaybackLoadStage? = when {
        resolving -> vmStage ?: PlaybackLoadStage.RESOLVE
        ended || audioOnly || !playing -> null
        // 已出画后的中途缓冲不盖海报遮罩，交给小提示条，避免画面被反复盖住。
        renderedFrame -> null
        buffering -> PlaybackLoadStage.BUFFERING
        else -> PlaybackLoadStage.WAITING_FRAME
    }

    /** 同集可播的其他线路，按直链优先排序（一键换线取第一个）。 */
    fun alternativeLines(groups: List<PlayGroup>, currentGroup: Int, episodeIndex: Int): List<Int> =
        groups.indices
            .filter { it != currentGroup &&
                groups[it].episodes.getOrNull(episodeIndex)?.url?.isNotBlank() == true }
            .sortedBy { PlaybackChainRules.lineRank(
                groups[it].name, groups[it].episodes[episodeIndex].url) }

    /**
     * 起播遮罩唯一文案：普通起播一律「正在加载…」，不分阶段；
     * 只有带真实进度的覆盖文案（磁力下载进度/自动重试）才原样显示。
     */
    /** 加载中恒小指示；problem 非空才问题面板。stage 不影响形态。 */
    fun presentation(problem: String?): PlaybackLoadingPresentation =
        if (problem.isNullOrBlank()) PlaybackLoadingPresentation.SMALL_INDICATOR
        else PlaybackLoadingPresentation.PROBLEM_PANEL

    fun loadingLabel(stage: PlaybackLoadStage?, override: String?): String =
        override?.takeIf { it.isNotBlank() } ?: "正在加载…"

    /**
     * 竖滑手势换算：上滑（dragPx 为负）增大。整屏高度滑满约等于全量程，
     * 结果钳制 0..1。heightPx<=0 或非有限输入时保持原值。
     */
    fun adjustFraction(current: Float, dragPx: Float, heightPx: Float): Float {
        if (!current.isFinite() || !dragPx.isFinite() || !heightPx.isFinite() || heightPx <= 0f)
            return current.coerceIn(0f, 1f)
        return (current - dragPx / heightPx).coerceIn(0f, 1f)
    }

    /** 音量档位换算：fraction -> 0..maxVolume 整数档。 */
    fun volumeIndex(fraction: Float, maxVolume: Int): Int {
        if (maxVolume <= 0) return 0
        val safe = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f
        return (safe * maxVolume + 0.5f).toInt().coerceIn(0, maxVolume)
    }

    fun percentLabel(fraction: Float): String {
        val safe = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f
        return "${(safe * 100 + 0.5f).toInt()}%"
    }
}
