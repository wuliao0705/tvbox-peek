package dev.yingzhou.app.ui.floating

// 作者：无聊
// 听书/听歌退出专区后的悬浮小圆框：纯逻辑（显隐判定、拖拽吸附、进度、
// 双圆框堆叠、展开面板朝向）。UI 在 FloatingAudioOrb.kt，规则可单测。

/** 小圆框承载的音频种类：听歌（音乐专区）/ 听书（阅读朗读）。 */
enum class AudioOrbKind(val zoneLabel: String) {
    MUSIC("音乐专区"),
    SPEECH("阅读专区"),
}

/**
 * 小圆框显隐判定，逐条对应按键语义：
 * - 没有正在/暂停中的内容（hasContent=false）不显示；
 * - 还在自己专区里（inOwnZone=true）不显示，专区内已有迷你条/听书面板；
 * - 视频播放页（onPlayerRoute=true）不显示，避免压住画面与播放控件，
 *   退出播放页后自动回来（播放本身不中断）。
 */
object AudioOrbRules {

    /** 紧凑规格（2026-12-25）：圆框 52（触控仍 >48）、面板 248 宽，
     *  双框堆叠步距 = 圆框 + 8 间距，与卡片间距令牌同档。 */
    const val ORB_DP = 52
    const val PANEL_WIDTH_DP = 248
    const val PANEL_EST_HEIGHT_DP = 216
    const val STACK_GAP_DP = 8

    fun visible(hasContent: Boolean, inOwnZone: Boolean, onPlayerRoute: Boolean): Boolean =
        hasContent && !inOwnZone && !onPlayerRoute

    /** 播放进度 0..1；时长未知（0）时返回 0，不画假进度。 */
    fun progress(position: Long, duration: Long): Float =
        if (duration <= 0L) 0f else (position.toFloat() / duration).coerceIn(0f, 1f)

    /** 听书按字符进度，口径同上。 */
    fun speechProgress(position: Int, length: Int): Float =
        if (length <= 0) 0f else (position.toFloat() / length).coerceIn(0f, 1f)

    /**
     * 拖拽位置以「可用区域分数」保存（0..1），换屏/旋转不丢位。
     * 输入是圆框左上角像素坐标与可用宽高（已扣圆框自身尺寸），输出钳制后的分数。
     */
    fun fraction(xPx: Float, yPx: Float, availWidthPx: Float, availHeightPx: Float): Pair<Float, Float> {
        val fx = if (availWidthPx <= 0f) 1f else (xPx / availWidthPx).coerceIn(0f, 1f)
        val fy = if (availHeightPx <= 0f) 1f else (yPx / availHeightPx).coerceIn(0f, 1f)
        return fx to fy
    }

    /** 松手吸附到最近的左右边缘（贴边不挡内容），纵向保持原位。 */
    fun snapToEdge(fx: Float, fy: Float): Pair<Float, Float> =
        (if (fx < 0.5f) 0f else 1f) to fy.coerceIn(0f, 1f)

    /** 展开面板朝向：圆框在右半屏时面板向左展开，反之向右。 */
    fun panelOpensLeft(fx: Float): Boolean = fx >= 0.5f

    /** 面板纵向：圆框在下半屏时面板向上展开，避免出屏。 */
    fun panelOpensUp(fy: Float): Boolean = fy >= 0.5f

    /**
     * 双圆框同时存在（听歌+听书）时的纵向错位（dp）：第二个圆框在
     * 第一个上方错开一个圆框高+间距；贴顶时改向下错开，不出屏。
     */
    fun stackOffsetDp(index: Int, fy: Float, orbDp: Int = ORB_DP, gapDp: Int = STACK_GAP_DP): Int {
        if (index <= 0) return 0
        val step = orbDp + gapDp
        return if (fy < 0.25f) index * step else -index * step
    }

    /** 展开面板主按钮文案：播放中给「暂停」，暂停/加载完给「继续播放」。 */
    fun toggleLabel(playing: Boolean): String = if (playing) "暂停" else "继续播放"

    fun shuffleLabel(enabled: Boolean): String =
        if (enabled) "随机播放已开" else "随机播放已关"

    /**
     * 小圆框该显示「播放中」还是「已暂停」：以用户意图 wantPlay 为准。
     * 取链/缓冲期实际 isPlaying=false，但用户没按暂停，显示已暂停会
     * 让他以为暂停生效、再点又变成继续播放（暂停点击无效的观感来源）。
     * 听书没有 wantPlay 概念时传 wantPlay=playing 即可。
     */
    fun effectivePlaying(isPlaying: Boolean, wantPlay: Boolean): Boolean =
        isPlaying || wantPlay

    /** 时长文案 mm:ss；小时以上 h:mm:ss。负数按 0。 */
    fun timeLabel(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}
