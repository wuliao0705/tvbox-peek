package dev.yingzhou.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import kotlin.math.ceil

internal const val NavLift = 12

/** A single shared height and bottom inset for root, reader and drama rails. */
internal fun navigationHeight(fontScale: Float): Int =
    62 + ceil((fontScale.coerceAtLeast(1.25f) - 1.25f) * 22f).toInt()

@Composable
internal fun bottomBarClearance(): Dp =
    (navigationHeight(LocalDensity.current.fontScale) + NavLift).dp +
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/** Extra scrollable tail space, never a separate painted bottom slot. */
val LocalBottomBarClearance = staticCompositionLocalOf { 0.dp }

/**
 * 右靠紧凑 dock 的格宽（纯逻辑，可单测）。
 * 底栏不再整宽平铺：每格取自然宽度并靠右聚簇，左侧留给内容透气。
 * 自然格宽随字号略涨（标签不截断），但总宽不超屏宽减两侧边距；
 * 窄屏（折叠屏外屏等）时等比收窄，格宽下限 40dp 保证仍可点。
 */
internal fun navDockCellDp(maxWidthDp: Float, count: Int, fontScale: Float): Float {
    if (count <= 0) return 0f
    val natural = 54f + (fontScale.coerceIn(1f, 1.6f) - 1f) * 16f
    val available = (maxWidthDp - 24f - 8f).coerceAtLeast(0f) / count
    return minOf(natural, available).coerceAtLeast(minOf(40f, available))
}

/** dock 总宽 = 格宽 × 项数 + 内边距 8dp；靠右锚定时左缘随项数自然内收。 */
internal fun navDockWidthDp(maxWidthDp: Float, count: Int, fontScale: Float): Float =
    if (count <= 0) 0f else navDockCellDp(maxWidthDp, count, fontScale) * count + 8f
