package dev.yingzhou.app.player.advanced

/** App-wide rendering options. ARGB colors retain all 32 bits. */
data class PlaybackAdvancedOptions(
    val mirrorX: Boolean = false,
    val mirrorY: Boolean = false,
    val audioMode: Boolean = false,
    val subtitleSizeSp: Float = 18f,
    val subtitleBottomPadding: Float = .08f,
    val subtitleColor: Int = -1,
    val subtitleBackground: Int = 0,
    val progressAlwaysVisible: Boolean = false,
    /** 播放失败自动换线路/换源重试。 */
    val autoSwitchSource: Boolean = true,
    /** m3u8 广告段过滤（保守剔除异源短段）。 */
    val adFilter: Boolean = true,
    /** 切后台继续播放（迷你播放器）。 */
    val backgroundPlay: Boolean = false,
) {
    fun normalized(): PlaybackAdvancedOptions = copy(
        subtitleSizeSp = subtitleSizeSp.finiteOr(SubtitleSizeTiers.DEFAULT_SP).coerceIn(10f, 48f),
        subtitleBottomPadding = subtitleBottomPadding.finiteOr(.08f).coerceIn(0f, .5f),
    )
}

private fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback

/**
 * 字幕字号档位（思路学 xiugou-tv，GPL 只学思路自研）：以默认 18sp 为 100%，
 * 75/100/125/150/200% 五档一键选，仍可滑杆细调到档外值。
 * 存储仍是既有 subtitleSizeSp（偏好键 subtitle-size 不变，旧值直接兼容），
 * 档位只是 sp 的百分比视图；Exo 侧 PlaybackSubtitleStyle 按 sp 生效。
 */
object SubtitleSizeTiers {
    const val DEFAULT_SP = 18f
    const val DEFAULT_PERCENT = 100
    val percents: List<Int> = listOf(75, 100, 125, 150, 200)

    /** 档位百分比 -> sp；未知百分比按默认档处理，不产生档外怪值。 */
    fun spFor(percent: Int): Float =
        DEFAULT_SP * (if (percent in percents) percent else DEFAULT_PERCENT) / 100f

    /** 当前 sp 恰落在某档时返回该档百分比，滑杆细调的档外值返回 null。 */
    fun percentFor(sp: Float): Int? =
        percents.firstOrNull { kotlin.math.abs(spFor(it) - sp) < 0.01f }

    /** 功能面板等处的短标签：档内显示百分比，档外显示 sp。 */
    fun label(sp: Float): String = percentFor(sp)?.let { "$it%" }
        ?: "${spText(sp)} sp"

    /** sp 文本：整数不带小数，半档（13.5/22.5）保留一位。 */
    fun spText(sp: Float): String =
        if (sp == sp.toInt().toFloat()) sp.toInt().toString() else "%.1f".format(sp)
}

/** 网关等无 Context 组件读取的播放升级开关，由偏好读写同步。 */
object PlaybackUpgradeFlags {
    @Volatile var adFilter: Boolean = true
    @Volatile var autoSwitchSource: Boolean = true
    @Volatile var backgroundPlay: Boolean = false
    fun sync(options: PlaybackAdvancedOptions) {
        adFilter = options.adFilter
        autoSwitchSource = options.autoSwitchSource
        backgroundPlay = options.backgroundPlay
    }
}
