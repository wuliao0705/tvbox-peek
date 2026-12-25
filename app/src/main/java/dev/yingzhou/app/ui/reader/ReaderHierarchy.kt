package dev.yingzhou.app.ui.reader

/**
 * 阅读字阶（优化55 路E，学微信读书层级排版，去 Archive 化）：
 * 与 archive 阅读 UI 的 YingzhouReaderType 同一套数值，两边同改。
 * 页题 > 详情书名 > 大卡书名 > 分节头 > 书名行 > 简介 > 元信息 > 角标；
 * 正文章名安静左对齐，不再居中红字大标题。纯逻辑可单测。
 */
internal object ReaderHierarchy {
    const val PAGE_TITLE_SP = 17f
    const val DETAIL_TITLE_SP = 20f
    const val DETAIL_TITLE_LINE_SP = 26f
    const val HERO_TITLE_SP = 16f
    const val HERO_TITLE_LINE_SP = 22f
    const val MENU_TITLE_SP = 15f
    const val SECTION_SP = 14f
    const val BOOK_TITLE_SP = 13.5f
    const val BOOK_TITLE_LINE_SP = 19f
    const val GRID_TITLE_SP = 13f
    const val INTRO_SP = 12.5f
    const val INTRO_LINE_SP = 18f
    const val META_SP = 11.5f
    const val CAPTION_SP = 10.5f
    /** 正文章名（紧凑/展开两档）。 */
    const val CHAPTER_TITLE_COMPACT_SP = 17f
    const val CHAPTER_TITLE_SP = 19f
    const val CHAPTER_TITLE_LINE_SP = 26f

    // 紧凑令牌（与宿主 YzSpace/YzRadius 同值）：页边距16/卡内距12/卡距8，
    // 圆角只取阶梯 8/12/14/18，阶梯外数值吸附到最近档，不再各页自绘。
    const val PAGE_MARGIN_DP = 16
    const val CARD_PADDING_DP = 12
    const val CARD_GAP_DP = 8
    const val CARD_RADIUS_DP = 12
    const val POSTER_RADIUS_DP = 12
    const val SHEET_RADIUS_DP = 18
    fun radiusDp(requestedDp: Int): Int =
        listOf(8, 12, 14, 18).minByOrNull { kotlin.math.abs(it - requestedDp) } ?: 12
    /** 页题/卡题字号上限：详情书名20、其余标题17，不再大字压页。 */
    fun titleSp(requestedSp: Float, detail: Boolean = false): Float =
        requestedSp.coerceAtMost(if (detail) DETAIL_TITLE_SP else PAGE_TITLE_SP)

    fun hierarchyOrdered(): Boolean {
        val scale = listOf(
            DETAIL_TITLE_SP, PAGE_TITLE_SP, HERO_TITLE_SP, MENU_TITLE_SP,
            SECTION_SP, BOOK_TITLE_SP, GRID_TITLE_SP, INTRO_SP, META_SP, CAPTION_SP
        )
        return scale.zipWithNext().all { (a, b) -> a > b } &&
            CHAPTER_TITLE_SP > CHAPTER_TITLE_COMPACT_SP &&
            CHAPTER_TITLE_COMPACT_SP > HERO_TITLE_SP
    }

    /** 元信息一行：去空白、去重、按原序连接；源没给的不占位。 */
    fun metaLine(parts: List<String?>): String = parts
        .map { it?.trim().orEmpty() }
        .filter { it.isNotEmpty() }
        .distinct()
        .joinToString(" · ")

    /** 简介预览清洗：折叠连续空白，卡内行数不被空行吃掉。 */
    fun cleanIntro(raw: String?): String = raw.orEmpty()
        .replace(Regex("\\s+"), " ")
        .trim()
}
