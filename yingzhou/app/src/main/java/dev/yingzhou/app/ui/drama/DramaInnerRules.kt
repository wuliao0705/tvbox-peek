package dev.yingzhou.app.ui.drama

/**
 * 内页重设53·路C 短剧纯规则：浏览网格列数与触控下限。
 * 列数由可用宽与源声明的格宽算（与旧 Adaptive 同口径但可单测、
 * 横屏必加列）；不编造剧目/分类。
 */
internal const val DRAMA_INNER_MIN_TOUCH_DP = 48

/**
 * 海报网格列数：按格宽+间距装箱，至少 2 列、至多 8 列。
 * cellDp<=0（源未声明）回落竖版默认格宽 108。
 */
internal fun dramaPosterColumns(widthDp: Int, cellDp: Int, gapDp: Int = 10): Int {
    val cell = if (cellDp > 0) cellDp else 108
    if (widthDp <= 0) return 2
    return ((widthDp + gapDp) / (cell + gapDp)).coerceIn(2, 8)
}
