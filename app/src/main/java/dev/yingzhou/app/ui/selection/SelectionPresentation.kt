package dev.yingzhou.app.ui.selection

/** Presentation only: never changes source addresses or host content classification. */
internal object SelectionPresentation {

    /** 紧凑规格（2026-12-25）：集号大字收至 16、页标题 17（titleLarge 档），
     *  宫格格宽 84（小卡文字不压脸的前提下多露一列上下文）。 */
    const val EPISODE_CODE_SP = 16
    const val PAGE_TITLE_SP = 17
    const val GRID_CELL_DP = 84f
    /** 章节目录（2026-12-26 哥哥真机）：固定三列、格子等高，
     *  标题两行封顶省略、序号固定贴底，行高不再随标题长短跳。 */
    const val CHAPTER_GRID_COLUMNS = 3
    const val CELL_HEIGHT_DP = 76f
    fun displayUnit(unit: String, title: String): String =
        if (unit == "项" && (title.contains("漫画") || title.startsWith("话数"))) "话" else unit

    fun compactHeight(heightDp: Float, fontScale: Float): Boolean =
        heightDp < 360f || (fontScale >= 1.3f && heightDp < 480f)

    fun toolsBudget(heightDp: Float): Float = (heightDp * .26f).coerceIn(0f, 118f)

    fun preferTitleList(preferList: Boolean, names: List<String>, widthDp: Float, fontScale: Float): Boolean =
        preferList || (widthDp < 480f && names.take(24).count { it.length > if (fontScale >= 1.3f) 10 else 18 } >= 3)
}
