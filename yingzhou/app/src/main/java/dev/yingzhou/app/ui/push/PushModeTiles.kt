package dev.yingzhou.app.ui.push

/**
 * 推送模式瓷砖纯逻辑（大升级骨架）：五模式由横滑 chips 改 3+2 瓷砖宫格，
 * 一屏看全不用滑；行拆分保模式原序。
 */
internal fun <T> pushModeRows(modes: List<T>): List<List<T>> =
    if (modes.size <= 3) listOf(modes) else listOf(modes.take(3), modes.drop(3))

/**
 * 内页重设53·路C：横屏/宽屏五模式一排看全（不再 3+2 两行占高），
 * 竖屏保持 3+2。返回每行模式数。
 */
internal fun pushModeRowSize(widthDp: Int): Int =
    if (widthDp >= 720) 5 else 3

internal fun <T> pushModeRowsForWidth(modes: List<T>, widthDp: Int): List<List<T>> =
    modes.chunked(pushModeRowSize(widthDp))

/** 推送弹层内容限宽：横屏/宽屏不再整宽拉伸，居中限 760dp。 */
internal fun pushContentMaxWidthDp(widthDp: Int): Int =
    if (widthDp <= 0) 760 else minOf(widthDp, 760)
