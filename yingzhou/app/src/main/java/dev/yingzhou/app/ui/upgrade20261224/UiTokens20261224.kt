package dev.yingzhou.app.ui.upgrade20261224

/**
 * 映舟 UI 大升级（2026-12-24）尺寸令牌与面板限高规则。
 * 依据《映舟UI大升级总案》及四包报告（report-A/B/C/D）：
 * 48dp 最小触控、主操作 56–64dp、底栏 64dp、顶栏 56dp、面板限高不顶满屏。
 * 纯规则层：不依赖 Android/Compose，接线时由各页面读取。
 */
object UiTokens20261224 {
    /** 最小触控区域边长（dp），任何可点元素不得小于此值。 */
    const val MIN_TOUCH_DP = 48

    /** 顶栏（标题栏）高度（dp）。 */
    const val TOP_BAR_DP = 56

    /** 模块底栏高度（dp），不含系统底部安全区；各模块统一。 */
    const val BOTTOM_BAR_DP = 64

    /** 主操作区高度下限（dp）。 */
    const val PRIMARY_ACTION_MIN_DP = 56

    /** 主操作区高度上限（dp）。 */
    const val PRIMARY_ACTION_MAX_DP = 64

    /** 竖屏上下集大按钮高度（dp）。 */
    const val PREV_NEXT_PORTRAIT_DP = 80

    /** 横屏全屏上下集可触控区域高度（dp）。 */
    const val PREV_NEXT_LANDSCAPE_DP = 92

    /** 普通选集单元最小高度（dp）。 */
    const val EPISODE_CELL_MIN_DP = 56

    /** 短剧数字选集单元最小高度（dp），密集排布但仍高于 48dp 触控线。 */
    const val DRAMA_EPISODE_CELL_MIN_DP = 52

    /** 页面左右边距（dp）。 */
    const val PAGE_MARGIN_DP = 16

    /** 小屏页面左右边距（dp）。 */
    const val PAGE_MARGIN_SMALL_DP = 12

    /** 判定小屏的宽度阈值（dp）：窄于此值用小边距。 */
    const val SMALL_SCREEN_WIDTH_DP = 360

    /** 简介最多行数（优化定稿：简介两行，不回退）。 */
    const val SYNOPSIS_MAX_LINES = 2

    /** 详情/资料面板高度上限占可用高度比例：不顶满屏，保留画布可见。 */
    const val PANEL_MAX_HEIGHT_FRACTION = 0.72f

    /** 简单选择面板默认高度比例下限（report-D：约可用高度 45%–56%）。 */
    const val PANEL_SIMPLE_MIN_FRACTION = 0.45f

    /** 简单选择面板默认高度比例上限。 */
    const val PANEL_SIMPLE_MAX_FRACTION = 0.56f

    /** 搜索区高度（dp），内含输入框。 */
    const val SEARCH_ZONE_DP = 64

    /** 大型搜索输入框高度（dp）。 */
    const val SEARCH_INPUT_DP = 52

    /** 一级分类行高度（dp）。 */
    const val CATEGORY_ROW_DP = 48

    /** 区块标题行高度（dp）。 */
    const val SECTION_HEADER_DP = 48

    /** 把任意请求的触控边长抬到 48dp 下限以上。 */
    fun touchTargetDp(requestedDp: Int): Int = maxOf(requestedDp, MIN_TOUCH_DP)

    /** 主操作高度钳制在 56–64dp 区间内。 */
    fun primaryActionHeightDp(requestedDp: Int): Int =
        requestedDp.coerceIn(PRIMARY_ACTION_MIN_DP, PRIMARY_ACTION_MAX_DP)

    /** 按屏幕宽度取页面边距。 */
    fun pageMarginDp(screenWidthDp: Int): Int =
        if (screenWidthDp in 1 until SMALL_SCREEN_WIDTH_DP) PAGE_MARGIN_SMALL_DP else PAGE_MARGIN_DP

    /**
     * 面板限高：实际高度 = min(请求高度, 可用高度 × 比例上限)，且不为负。
     * 请求高度 <= 0 表示面板不展示，返回 0；可用高度 <= 0 同样返回 0。
     */
    fun clampPanelHeightDp(
        requestedDp: Int,
        availableDp: Int,
        fractionCap: Float = PANEL_MAX_HEIGHT_FRACTION,
    ): Int {
        if (requestedDp <= 0 || availableDp <= 0) return 0
        val cap = (availableDp * fractionCap.coerceIn(0f, 1f)).toInt()
        return minOf(requestedDp, cap)
    }

    /** 简单选择面板的默认高度（dp）：落在可用高度 45%–56% 区间内。 */
    fun simplePanelHeightDp(availableDp: Int): Int {
        if (availableDp <= 0) return 0
        return (availableDp * PANEL_SIMPLE_MAX_FRACTION).toInt()
    }

    /** 面板是否顶满屏（违规）：高度达到或超过可用高度即违规。 */
    fun panelTopsFullScreen(panelDp: Int, availableDp: Int): Boolean =
        availableDp > 0 && panelDp >= availableDp
}
