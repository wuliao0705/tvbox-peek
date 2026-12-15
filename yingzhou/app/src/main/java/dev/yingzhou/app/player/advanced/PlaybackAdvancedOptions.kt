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
) {
    fun normalized(): PlaybackAdvancedOptions = copy(
        subtitleSizeSp = subtitleSizeSp.finiteOr(18f).coerceIn(10f, 48f),
        subtitleBottomPadding = subtitleBottomPadding.finiteOr(.08f).coerceIn(0f, .5f),
    )
}

private fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback
