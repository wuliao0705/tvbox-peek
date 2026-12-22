package dev.yingzhou.app.ui.detail

import dev.yingzhou.app.ui.player.InlinePlaybackStatus

// 作者：无聊
/**
 * 优化04：详情页选集高亮/续播行/播放键与正在播放集的同步口径（纯规则，可单测）。
 *
 * 旧版三处都只认历史续播决策（resume），内联播放切集（点选集/上下集/
 * 自动下一集/换线）从不回写详情页，于是正在播第2集、高亮还停在
 * 续播的第1集。现口径：
 * - 正在播放集在本线路：高亮=正在播放集，标记「播放中」，
 *   定位行「正在播放 · 第N集」，不再显示历史续播进度；
 * - 正在播放集在其他线路（用户在详情里翻看别的线路）：本线路不亮
 *   任何一集，不拿续播集冒充；
 * - 未在播放：维持旧口径，高亮=续播/下一集/首集，续播进度照常显示。
 */
object DetailPlaybackSyncRules {

    data class Display(
        /** 本线路应高亮的集索引；null=不亮任何一集。 */
        val highlightEpisode: Int?,
        /** 高亮格标记文案（播放中/续播/下一集）；null=无标记。 */
        val tag: String?,
        /** 定位行前缀（正在播放/续播/下一集/定位）；null=不显示定位行文案。 */
        val locatorPrefix: String?,
        /** 是否显示历史续播进度时间（播放中不显示，避免与当前进度混淆）。 */
        val showResumeProgress: Boolean,
        /** 正在播放集就在当前选中的线路。 */
        val playingHere: Boolean,
        /** 正在播放集在其他线路。 */
        val playingElsewhere: Boolean,
        /** 内联集就在本线路时的真实状态（载入中/播放中/已暂停/失败）；null=不在本线路或未播放。 */
        val statusHere: InlinePlaybackStatus? = null,
    )

    fun resolve(
        playingGroup: Int?,
        playingEpisode: Int?,
        selectedGroup: Int,
        fallbackEpisode: Int?,
        episodeCount: Int,
        continuing: Boolean,
        advancing: Boolean,
        status: InlinePlaybackStatus = InlinePlaybackStatus.PLAYING,
    ): Display {
        val playing = playingGroup != null && playingEpisode != null &&
            playingGroup >= 0 && playingEpisode >= 0
        if (playing && playingGroup == selectedGroup &&
            playingEpisode!! in 0 until episodeCount
        ) {
            // 22轮1/3：取址未完成只标「载入中」、暂停标「已暂停」、
            // 取址/起播失败标「播放失败」，不再一律冒充「播放中」。
            val (tag, locator) = when (status) {
                InlinePlaybackStatus.PLAYING -> "播放中" to "正在播放"
                InlinePlaybackStatus.PAUSED -> "已暂停" to "已暂停"
                InlinePlaybackStatus.LOADING -> "载入中" to "正在载入"
                InlinePlaybackStatus.FAILED -> "播放失败" to "播放失败"
            }
            return Display(
                highlightEpisode = playingEpisode,
                tag = tag,
                locatorPrefix = locator,
                showResumeProgress = false,
                playingHere = status == InlinePlaybackStatus.PLAYING,
                playingElsewhere = false,
                statusHere = status,
            )
        }
        if (playing && playingGroup != selectedGroup) {
            return Display(
                highlightEpisode = null,
                tag = null,
                locatorPrefix = null,
                showResumeProgress = false,
                playingHere = false,
                playingElsewhere = true,
            )
        }
        val tag = when {
            continuing -> "续播"
            advancing -> "下一集"
            else -> null
        }
        return Display(
            highlightEpisode = fallbackEpisode?.takeIf { it in 0 until episodeCount },
            tag = tag,
            locatorPrefix = tag ?: "定位",
            showResumeProgress = continuing,
            playingHere = false,
            playingElsewhere = false,
        )
    }

    /**
     * 播放键文案：本线路播放中显示状态文案「正在播放 · 第N集」，
     * 不再显示历史续播集与旧进度；其余维持继续播放/播放下一集/立即播放。
     */
    fun buttonText(
        playingHere: Boolean,
        playingEpisodeName: String,
        action: String,
        playTitle: String,
        includeName: Boolean,
        status: InlinePlaybackStatus = InlinePlaybackStatus.PLAYING,
    ): String = when {
        playingHere && status == InlinePlaybackStatus.PAUSED &&
            playingEpisodeName.isNotBlank() -> "已暂停 · $playingEpisodeName"
        playingHere && status == InlinePlaybackStatus.PAUSED -> "已暂停，点击继续"
        playingHere && status == InlinePlaybackStatus.FAILED &&
            playingEpisodeName.isNotBlank() -> "重试 · $playingEpisodeName"
        playingHere && status == InlinePlaybackStatus.FAILED -> "播放失败，点击重试"
        playingHere && status == InlinePlaybackStatus.LOADING &&
            playingEpisodeName.isNotBlank() -> "正在载入 · $playingEpisodeName"
        playingHere && status == InlinePlaybackStatus.LOADING -> "正在载入"
        playingHere && playingEpisodeName.isNotBlank() ->
            "正在播放 · $playingEpisodeName"
        playingHere -> "正在播放"
        includeName -> "$action · $playTitle"
        else -> action
    }
}
