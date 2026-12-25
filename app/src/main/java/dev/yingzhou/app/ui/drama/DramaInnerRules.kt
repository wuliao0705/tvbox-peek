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

/**
 * 优化55·路D 短剧层级动效纯规则（学短视频/直播平台：页签横滑
 * 方向感、进详情舞台上推、播放层底栏退场）。只决定方向/时长/
 * 位移与底栏可见性，不编造剧目；动效只动 graphicsLayer，
 * 不双组合舞台（不双播放器），返回分层不变。
 */
internal const val DRAMA_TAB_ENTER_MS = 220
internal const val DRAMA_PUSH_ENTER_MS = 280
internal const val DRAMA_TAB_SLIDE_DP = 24
internal const val DRAMA_TAB_RISE_DP = 8
internal const val DRAMA_PUSH_RISE_DP = 28

/** 页签切换方向：向右切 +1（新页自右入）、向左切 -1、同页 0。 */
internal fun dramaTabMotionDirection(fromIndex: Int, toIndex: Int): Int =
    toIndex.compareTo(fromIndex)

/**
 * 区块底栏（含末位返回主页）可见性：浏览层常驻；进详情播放层
 * 或清屏沉浸时退场，退出靠舞台返回键/系统返回分层（不叠底栏
 * 压播放画面）。推荐流（无详情）保留底栏，与短视频平台同口径。
 */
internal fun dramaBottomBarVisible(hasDetail: Boolean, clean: Boolean): Boolean =
    !hasDetail && !clean

/**
 * 导入源底栏点按去向（精选0/浏览1/收藏2/返回主页3）：
 * 无源时浏览/收藏没有内容可进，不假跳选中态，改打开源列表
 * 弹层（导入/切换都在里面）；有源才真切页签。
 */
internal enum class DramaTabDestination { EXIT_HOME, OPEN_SOURCES, SWITCH_TAB }

internal fun dramaTabDestination(index: Int, hasSite: Boolean): DramaTabDestination =
    when {
        index == 3 -> DramaTabDestination.EXIT_HOME
        !hasSite && index in 1..2 -> DramaTabDestination.OPEN_SOURCES
        else -> DramaTabDestination.SWITCH_TAB
    }

/** 紧凑令牌（与宿主一种主题同值）：底121110/面1D1B18/暖金F2C572，
 *  页边距16/卡内距12/卡距8，圆角阶梯 8/12/14/18 对称，页题≤17、舞台题≤20。 */
internal const val DRAMA_STAGE_ARGB = 0xFF121110L
internal const val DRAMA_SURFACE_ARGB = 0xFF1D1B18L
internal const val DRAMA_SPARK_ARGB = 0xFFF2C572L
internal const val DRAMA_PAGE_MARGIN_DP = 16
internal const val DRAMA_CARD_PADDING_DP = 12
internal const val DRAMA_CARD_GAP_DP = 8
internal const val DRAMA_CARD_RADIUS_DP = 12
internal const val DRAMA_PAGE_TITLE_SP = 17f
internal const val DRAMA_STAGE_TITLE_SP = 20f
internal fun dramaRadiusDp(requestedDp: Int): Int =
    listOf(8, 12, 14, 18).minByOrNull { kotlin.math.abs(it - requestedDp) } ?: 12
internal fun dramaTitleSp(requestedSp: Float, stage: Boolean = false): Float =
    requestedSp.coerceAtMost(if (stage) DRAMA_STAGE_TITLE_SP else DRAMA_PAGE_TITLE_SP)
