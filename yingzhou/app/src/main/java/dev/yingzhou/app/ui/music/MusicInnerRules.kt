package dev.yingzhou.app.ui.music

/**
 * 内页重设53·路C 音乐纯规则：横竖屏列数、详情双栏判定、空态文案。
 * 只决定排布与如实文案，不编造歌曲/歌单/播放量。
 */
internal const val MUSIC_INNER_MIN_TOUCH_DP = 48

/** 歌曲列表（歌单详情/收藏/历史/每日推荐）列数：竖屏单列，横屏/宽屏双列。 */
internal fun musicListColumns(widthDp: Int): Int =
    if (widthDp >= 720) 2 else 1

/** NAS 专辑网格列数：竖屏双列，横屏三列，宽屏四列（旧版恒双列拉宽）。 */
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
