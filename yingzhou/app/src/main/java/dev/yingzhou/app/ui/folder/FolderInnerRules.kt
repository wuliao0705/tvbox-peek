package dev.yingzhou.app.ui.folder

/**
 * 内页重设53·路C 文件夹纯规则：网格列数。
 * 与旧 GridCells.Adaptive(104.dp) 同口径但可单测：竖屏约三列、
 * 横屏随宽加列，至少 2 列、至多 8 列。不编造子条目。
 */
internal fun folderColumns(widthDp: Int, cellDp: Int = 104, gapDp: Int = 10): Int {
    val cell = if (cellDp > 0) cellDp else 104
    if (widthDp <= 0) return 2
    return ((widthDp + gapDp) / (cell + gapDp)).coerceIn(2, 8)
}
