package dev.yingzhou.app.ui.player

import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.player.PlaybackChainRules

/** 点集到出画的加载阶段：每阶段都有人话文案，加载态不白屏不黑屏干等。 */
enum class PlaybackLoadStage(val label: String, val hint: String) {
    DETAIL("正在读取影片详情…", "向源站取选集与线路"),
    RESOLVE("正在解析播放地址…", "取址/解析中，网盘与解析线可能较慢"),
    SWITCH_LINE("正在换线路取址…", "当前线路不行，换一条同集线路"),
    STARTING("正在启动播放器…", "地址已拿到，正在打开媒体"),
    BUFFERING("正在缓冲…", "已连上源站，等数据够播"),
    WAITING_FRAME("正在等待视频画面…", "声音/数据已到，等第一帧画面"),
}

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

    /** 等太久时给换线提示的门槛（秒）。 */
    fun slowHint(elapsedSeconds: Long, hasAlternative: Boolean): String? = when {
        elapsedSeconds < 12 -> null
        hasAlternative -> "等得有点久，可点「换线」换一条线路试试"
        else -> "等得有点久，源站可能较慢，可取消后重试"
    }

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
