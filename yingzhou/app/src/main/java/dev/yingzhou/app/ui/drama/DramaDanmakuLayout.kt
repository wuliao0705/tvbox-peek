package dev.yingzhou.app.ui.drama

import dev.yingzhou.app.player.PlaybackDisplayOptions

/** Geometry depends on the viewport; the safe inset is outside the configurable area. */
internal data class DramaDanmakuLayout(val topInsetDp: Float, val display: PlaybackDisplayOptions)

internal fun dramaDanmakuLayout(widthDp: Float, heightDp: Float, options: PlaybackDisplayOptions,
    fontScale: Float = 1f): DramaDanmakuLayout {
    val portrait = heightDp >= widthDp
    val requested = options.danmakuTextSp.takeIf { it.isFinite() } ?: 17f
    val area = options.danmakuArea.takeIf { it.isFinite() } ?: .5f
    return DramaDanmakuLayout(
        topInsetDp = if (portrait) 62f else 52f,
        display = options.copy(showDanmaku = true, danmakuBehindControls = true,
            danmakuTextSp = requested.coerceIn(10f, 36f),
            // The DanmakuView fills this already inset safe area, so height is user-selected.
            danmakuArea = area.coerceIn(.15f, 1f),
            danmakuDensity = options.danmakuDensity.coerceIn(4, 80)),
    )
}

internal fun dramaDanmakuVisible(enabled: Boolean, sourceHasComments: Boolean): Boolean = enabled && sourceHasComments
