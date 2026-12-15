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
        subtitleSizeSp = subtitleSizeSp.finiteOr(18f).coerceIn(10f, 48f),
        subtitleBottomPadding = subtitleBottomPadding.finiteOr(.08f).coerceIn(0f, .5f),
    )
}

private fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback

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
