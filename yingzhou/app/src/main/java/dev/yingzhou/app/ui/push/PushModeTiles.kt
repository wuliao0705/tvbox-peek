package dev.yingzhou.app.ui.push

/**
 * 推送模式瓷砖纯逻辑（大升级骨架）：五模式由横滑 chips 改 3+2 瓷砖宫格，
 * 一屏看全不用滑；行拆分保模式原序。
 */
internal fun <T> pushModeRows(modes: List<T>): List<List<T>> =
    if (modes.size <= 3) listOf(modes) else listOf(modes.take(3), modes.drop(3))
