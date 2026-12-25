package dev.yingzhou.app.ui.home

// 作者：无聊
/**
 * 首页功能区（2026-12-25 哥哥发之前截图定稿恢复）：
 * 功能区不是三点弹层，而是主视觉轮播正下方直接摆在首页的
 * 右靠横滑条（2026-12-25 哥哥定：大部分往右边靠，左右滑动
 * 后使用更里面的功能，按使用频率排）：条子贴右、高频键先露
 * 出来，左滑露出低频键，边缘渐隐提示还能滑。2026-12-26
 * 哥哥重排频率顺序——筛选（有二级分类才显示，没有就不摆）
 * / 搜索 / 接口 / 书阁 / 历史 / 收藏 / 刷新 / 推送
 * （书阁即原 py 书架独立功能键，不放历史里，历史只管观看
 * 历史；推送沉到最里面，左滑才见）。
 * 点哪个进哪个功能页面；筛选键展开/收起
 * 功能区下方的一级分类之下的二级分类筛选行，选中态（截图里
 * 红底）表示二级分类已展开。
 * 分类轨三点点开全部大分类网格；分类显示不回三点，按默认固定。
 * 本文件只管纯排布裁决，渲染在 HomeControls.HomeFunctionRow。
 */
object HomeFunctionSheetRules {

    /** 功能键（顺序即频率顺序：高频在前先露，低频左滑才见）。 */
    enum class Action(val icon: String, val label: String, val a11y: String,
        val kind: dev.yingzhou.app.ui.YzIconKind) {
        // 图标语义对位 + 每键固定配色（2026-12-25 哥哥定：彩色渐变
        // 圆角图标块+白色图形）：漏斗/放大镜/投屏/网格/刷新/爱心/
        // 时钟/书架，配色走 YzIconKind 配色表，不借滑杆/节点凑数。
        // 接口键图形用网格（接口=多站源矩阵），配色取 INTERFACE。
        FILTER("funnel", "筛选", "筛选，展开或收起二级分类", dev.yingzhou.app.ui.YzIconKind.FILTER),
        SEARCH("search", "搜索", "搜索", dev.yingzhou.app.ui.YzIconKind.SEARCH),
        INTERFACE("grid", "接口", "切换接口", dev.yingzhou.app.ui.YzIconKind.INTERFACE),
        PY_SHELF("bookshelf", "书阁", "书阁，py 小说漫画独立书架", dev.yingzhou.app.ui.YzIconKind.PY_SHELF),
        HISTORY("timer", "历史", "观看历史", dev.yingzhou.app.ui.YzIconKind.HISTORY),
        FAVORITES("heart", "收藏", "收藏", dev.yingzhou.app.ui.YzIconKind.FAVORITES),
        REFRESH("refresh", "刷新", "刷新站源", dev.yingzhou.app.ui.YzIconKind.REFRESH),
        PUSH("push", "推送", "推送播放", dev.yingzhou.app.ui.YzIconKind.PUSH),
    }

    /** 功能行键数：八键横滑，不再一行挤满。 */
    const val ROW_KEYS = 8

    /** 右靠横滑条占宽上限比例：大部分往右边靠，整体收小一档。 */
    const val STRIP_WIDTH_FRACTION = 0.80f

    /**
     * 功能行左侧当前源槽宽（2026-12-25 哥哥定：左侧留空放现在
     * 使用的源显示，点击选择不同站源）：紧凑胶囊 88dp，
     * 源名/接口名长了省略，功能键槽宽不被挤小。
     */
    const val SOURCE_SLOT_DP = 88

    /** 当前源胶囊与功能条间距。 */
    const val SOURCE_GAP_DP = 8

    /**
     * 功能条实际宽：不超过内容八成，且给左侧当前源槽 + 间距
     * 留位；窄屏少露一键靠横滑，键槽恒 48 不挤压。
     */
    fun stripWidthDp(contentWidthDp: Int): Int {
        if (contentWidthDp <= 0) return 0
        val byFraction = (contentWidthDp * STRIP_WIDTH_FRACTION).toInt()
        val bySource = contentWidthDp - SOURCE_SLOT_DP - SOURCE_GAP_DP
        return minOf(byFraction, bySource).coerceAtLeast(0)
    }

    /** 单键槽宽 48dp：点按热区下限，八键总宽超条宽，低频键必须左滑才露。 */
    const val KEY_SLOT_DP = 48

    /** 边缘渐隐宽：提示还能左右滑，滑到头对应侧渐隐消失。 */
    const val EDGE_FADE_DP = 20

    /** 左边缘渐隐：已滑过高频区（能往回滑）时才显。 */
    fun showStartFade(canScrollBackward: Boolean): Boolean = canScrollBackward

    /** 右边缘渐隐：还有更里面的低频键没露时才显。 */
    fun showEndFade(canScrollForward: Boolean): Boolean = canScrollForward

    /** 图标适配规格：全行同一图标尺寸/键框，图标不拉伸不变形。 */
    const val ICON_SIZE_DP = 17
    const val KEY_TILE_DP = 32

    /**
     * 本次功能行要摆的键（2026-12-26 哥哥定）：筛选有二级
     * 分类才显示、没有就不摆（不留灰键占位），其余七键恒在，
     * 顺序即频率顺序，推送最末左滑才见。
     */
    fun rowActions(hasFilters: Boolean): List<Action> =
        if (hasFilters) Action.entries
        else Action.entries.filter { it != Action.FILTER }

    /** 筛选键选中态：有筛选维度且二级分类展开时选中（截图红底）。 */
    fun filterSelected(hasFilters: Boolean, filterVisible: Boolean): Boolean =
        hasFilters && filterVisible

    /** 筛选键可用态：有二级分类才摆键，摆了就恒可点展开/收起。 */
    fun filterEnabled(hasFilters: Boolean): Boolean = hasFilters
}
