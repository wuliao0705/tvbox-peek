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

/**
 * 优化55·路D 直播层级动效纯规则（学直播平台：页签横滑方向感、
 * 子页上推、底栏恒定不动）。只决定方向/时长/位移，不编造数据；
 * 动效只动 graphicsLayer（alpha/translation），不双组合列表、
 * 不重组频道墙，播放通路 onPlay 不变。
 */
internal const val LIVE_TAB_ENTER_MS = 220
internal const val LIVE_TAB_SLIDE_DP = 24
internal const val LIVE_TAB_RISE_DP = 8

/** 页签切换方向：向右切 +1（新页自右入）、向左切 -1、同页 0。 */
internal fun liveTabMotionDirection(fromOrdinal: Int, toOrdinal: Int): Int =
    toOrdinal.compareTo(fromOrdinal)

/** 源管理卡片列数：竖屏单列、横屏/宽屏双列（与频道列表同断点）。 */
internal fun liveSourceColumns(widthDp: Int): Int = liveListColumns(widthDp)

/** 紧凑令牌（与宿主 YzSpace/YzRadius 同值）：页边距16/卡内距12/卡距8，
 *  圆角阶梯 8/12/14/18，页题≤17、横幅台名≤18、频道名15、元信息12。 */
internal const val LIVE_PAGE_MARGIN_DP = 16
internal const val LIVE_CARD_PADDING_DP = 12
internal const val LIVE_CARD_GAP_DP = 8
internal const val LIVE_CARD_RADIUS_DP = 12
internal const val LIVE_PAGE_TITLE_SP = 17f
internal const val LIVE_BANNER_TITLE_SP = 18f
internal const val LIVE_CHANNEL_TITLE_SP = 15f
internal const val LIVE_META_SP = 12f
internal fun liveRadiusDp(requestedDp: Int): Int =
    listOf(8, 12, 14, 18).minByOrNull { kotlin.math.abs(it - requestedDp) } ?: 12
internal fun liveTitleSp(requestedSp: Float, banner: Boolean = false): Float =
    requestedSp.coerceAtMost(if (banner) LIVE_BANNER_TITLE_SP else LIVE_PAGE_TITLE_SP)

/**
 * 头部收起口径（哥哥 2026-12-26「有直播源显示不了各个频道」根因）：
 * 可收起头部只包横幅/状态条/搜索/排序，收起细条与频道列表恒在
 * 头部外——收起只裁头部本身，频道列表与展开入口永远看得见；
 * 收起态不跨次保存，进专区恒展开。旧版整页内容都在裁剪容器里，
 * 收起的 0 被保存后整页空白且无路展开。
 */
internal fun liveCollapsedStripVisible(headerFraction: Float): Boolean =
    headerFraction < 0.02f

/** 频道列表不随头部收起隐藏（列表在可收起头部之外）。 */
internal fun liveChannelListVisible(headerFraction: Float): Boolean = true
