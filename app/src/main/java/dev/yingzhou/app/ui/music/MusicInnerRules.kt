package dev.yingzhou.app.ui.music

/**
 * 内页重设53·路C 音乐纯规则：横竖屏列数、详情双栏判定、空态文案。
 * 只决定排布与如实文案，不编造歌曲/歌单/播放量。
 */
internal const val MUSIC_INNER_MIN_TOUCH_DP = 48

/** 歌曲列表（歌单详情/收藏/历史/每日推荐）列数：竖屏单列，横屏/宽屏双列。 */
internal fun musicListColumns(widthDp: Int): Int =
    if (widthDp >= 720) 2 else 1

/** 专辑网格列数：竖屏双列，横屏三列，宽屏四列（旧版恒双列拉宽）。 */
internal fun musicAlbumColumns(widthDp: Int): Int = when {
    widthDp >= 900 -> 4
    widthDp >= 600 -> 3
    else -> 2
}

/** 歌曲详情横屏双栏：宽且横置才分栏，竖屏/窄屏保持单栏居中。 */
internal fun musicDetailTwoPane(widthDp: Int, heightDp: Int): Boolean =
    widthDp >= 720 && widthDp > heightDp

/**
 * 歌单详情空态标题：榜单与歌单分开说。
 * 旧版恒写「这个榜单暂时没有歌」，普通歌单空了也被叫成榜单。
 */
internal fun musicSheetEmptyTitle(isTopList: Boolean): String =
    if (isTopList) "这个榜单暂时没有歌" else "这个歌单暂时没有歌"

internal fun musicSheetEmptyHint(isTopList: Boolean): String =
    if (isTopList) "换个榜单看看，或稍后重试。" else "换个歌单看看，或稍后重试。"

/**
 * 优化55·路D 音乐层级动效纯规则（学 Spotify：页签淡入横滑、
 * 子页上推、迷你条点开播放页自下展开、底栏恒定不动）。
 * 只决定方向/时长/位移与列数，不编造歌曲/歌单；动效只动
 * graphicsLayer，不双组合页面、不碰播放器状态。
 */
internal const val MUSIC_TAB_ENTER_MS = 220
internal const val MUSIC_PUSH_ENTER_MS = 280
internal const val MUSIC_TAB_SLIDE_DP = 24
internal const val MUSIC_TAB_RISE_DP = 8
internal const val MUSIC_PUSH_RISE_DP = 28
internal const val MUSIC_PLAYER_EXPAND_MS = 300
internal const val MUSIC_PLAYER_EXPAND_RISE_DP = 56

/** 页签切换方向：向右切 +1（新页自右入）、向左切 -1、同页 0。 */
internal fun musicTabMotionDirection(fromOrdinal: Int, toOrdinal: Int): Int =
    toOrdinal.compareTo(fromOrdinal)

/**
 * 封面网格列数（推荐歌单/自建歌单）：竖屏双列、横屏三列、宽屏四列。
 * 旧版 chunked(2) 写死，横屏两张大卡拉满整宽。
 */
internal fun musicCoverGridColumns(widthDp: Int): Int =
    musicAlbumColumns(widthDp)

/** 紧凑令牌（与宿主 YzSpace/YzRadius 同值）：页边距16/卡内距12/卡距8，
 *  圆角阶梯 8/12/14/18，页题≤17、区块题15、主打/歌名≤20、歌词当前行18。 */
internal const val MUSIC_PAGE_MARGIN_DP = 16
internal const val MUSIC_CARD_PADDING_DP = 12
internal const val MUSIC_CARD_GAP_DP = 8
internal const val MUSIC_CARD_RADIUS_DP = 12
internal const val MUSIC_PAGE_TITLE_SP = 17f
internal const val MUSIC_SECTION_TITLE_SP = 15f
internal const val MUSIC_HERO_TITLE_SP = 20f
internal const val MUSIC_LYRIC_SP = 18f
internal fun musicRadiusDp(requestedDp: Int): Int =
    listOf(8, 12, 14, 18).minByOrNull { kotlin.math.abs(it - requestedDp) } ?: 12
internal fun musicTitleSp(requestedSp: Float, hero: Boolean = false): Float =
    requestedSp.coerceAtMost(if (hero) MUSIC_HERO_TITLE_SP else MUSIC_PAGE_TITLE_SP)

/** 音源专区/我的入口紧凑行高：默认只露一行摘要，详情点开才展开。 */
internal const val MUSIC_SOURCE_ROW_MIN_DP = 58
internal const val MUSIC_MINE_ENTRY_MIN_DP = 58
