package dev.yingzhou.app.ui.medialist

/**
 * 全页设计升级统一规格（2026-12-25 哥哥定稿一路）：首页/分类/搜索/
 * 收藏历史/推荐/文件夹共用一套紧凑尺寸，与父级令牌同值——
 * 页边 14、区块 16、卡距 7、圆角主视觉 14 / 卡片与控件 12、
 * 图标行内 18 / 标准 22、触控下限 48。主题先一种（深黑深蓝 +
 * 暖金橙），页面不再各写大字号/大内边距/怪圆角。
 *
 * 纯数值规则无 Compose 依赖，单测锁定；组件只消费结果。
 * 导入主题的旧数值不改校验范围（免旧主题导入失败），渲染时
 * 经这里钳制到令牌上限，布局不为多主题妥协。
 */
internal object PageDesignRules {
    const val PAGE_DP = 12
    const val SECTION_DP = 16
    const val CARD_GAP_DP = 7
    const val ROW_GAP_DP = 7
    const val CHIP_GAP_DP = 6

    const val RADIUS_HERO_DP = 14
    const val RADIUS_CARD_DP = 12
    const val RADIUS_CONTROL_DP = 12
    const val RADIUS_BADGE_DP = 8

    const val ICON_INLINE_DP = 18
    const val ICON_STANDARD_DP = 22
    const val TOUCH_DP = 48

    /** 主视觉标题上限：只有主视觉可过 20，非主视觉标题封顶 17。 */
    const val HERO_TITLE_MAX_SP = 38f
    const val NON_HERO_TITLE_MAX_SP = 17f
    const val SECTION_TITLE_SP = 16f
    const val SECTION_INDEX_SP = 18f
    const val CARD_TITLE_MAX_SP = 14f
    const val CARD_META_MAX_SP = 11.5f
    const val RANK_NUMBER_SP = 20f

    /** 空/错状态块高：旧 240 占大半屏，收紧后仍留呼吸且行动键可达。 */
    const val EMPTY_STATE_DP = 168
    const val LOADING_BLOCK_DP = 56

    /** 网格卡片静态错落：归零对齐，上下滑动动态走入场/视差，不靠歪排。 */
    const val GRID_STAGGER_DP = 0

    /** 圆角钳制：主题给再大也不过令牌档（默认卡片/控件 12）。 */
    fun radiusDp(requested: Float, maxDp: Int = RADIUS_CARD_DP): Float =
        if (requested.isFinite()) requested.coerceIn(0f, maxDp.toFloat()) else maxDp.toFloat()

    /** 网格卡距钳制：主题可更密，不可宽过卡距令牌 7（哥哥定卡片收小、间距收窄，旧主题大间距渲染时一并压下）。 */
    fun cardGapDp(requested: Float): Float =
        if (requested.isFinite()) requested.coerceIn(4f, CARD_GAP_DP.toFloat())
        else CARD_GAP_DP.toFloat()

    /** 页边距钳制：窄屏恒 12 一档，主题只许 10–14 内微调不破左缘对齐。 */
    fun pageInsetDp(requested: Float): Int =
        if (requested.isFinite()) requested.toInt().coerceIn(PAGE_DP - 2, PAGE_DP + 2)
        else PAGE_DP

    fun heroTitleSp(requested: Float): Float =
        if (requested.isFinite()) requested.coerceIn(20f, HERO_TITLE_MAX_SP) else 34f

    fun cardTitleSp(requested: Float, featured: Boolean = false): Float {
        val cap = if (featured) NON_HERO_TITLE_MAX_SP else CARD_TITLE_MAX_SP
        return if (requested.isFinite()) requested.coerceIn(12f, cap) else 13f
    }

    fun cardMetaSp(requested: Float): Float =
        if (requested.isFinite()) requested.coerceIn(10f, CARD_META_MAX_SP) else 11f

    /** 触控目标：视觉可收小，触控永不低于 48（拇指热区下限）。 */
    fun touchDp(visualDp: Int): Int = maxOf(TOUCH_DP, visualDp)

    /** 列表行最小高：单行 52、带副题 60，不再 72/76/92 大行。 */
    fun rowMinHeightDp(hasSubtitle: Boolean): Int = if (hasSubtitle) 60 else 52
}
