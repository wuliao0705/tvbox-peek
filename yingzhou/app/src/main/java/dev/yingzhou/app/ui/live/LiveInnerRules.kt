package dev.yingzhou.app.ui.live

/**
 * 内页重设53·路C 直播纯规则：横竖屏列数与触控下限。
 * 竖屏网格恒双列（窄机不退化单列大卡）；横屏/宽屏逐档加列，
 * 列表布局横屏双列并排（不再一列拉满宽屏）。真实数据口径不变，
 * 本文件只决定排布，不编造频道/分组/节目单。
 */
internal const val LIVE_INNER_MIN_TOUCH_DP = 48

/** 网格布局列数：<600 双列，600–899 三列，≥900 四列。 */
internal fun liveGridColumns(widthDp: Int): Int = when {
    widthDp >= 900 -> 4
    widthDp >= 600 -> 3
    else -> 2
}

/** 列表布局列数：竖屏单列，横屏/宽屏（≥720）双列。 */
internal fun liveListColumns(widthDp: Int): Int =
    if (widthDp >= 720) 2 else 1
