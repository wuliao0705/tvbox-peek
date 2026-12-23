package dev.yingzhou.app.ui.medialist

/**
 * 内页统一规则（优化53路B）：首页分类/筛选、站点选择、搜索、片库共用一套
 * 横竖屏列数、内容最大宽与选中标签口径，不再各页写死 2 列/整宽拉伸。
 * 纯函数便于单测；宽度为窗口 dp（LocalConfiguration.screenWidthDp）。
 */
internal object InnerPageRules {
    /** 单列/表单类内容最大宽：横屏/平板不再整宽拉成一条。 */
    const val CONTENT_MAX_WIDTH_DP = 880

    /** 弹层（筛选全选/站源/数据源）最大宽。 */
    const val SHEET_MAX_WIDTH_DP = 880

    /**
     * 网格列数随宽度增列：竖屏保持用户选的基准列数（双列/三列），
     * 横屏（≥600dp）+1、宽屏（≥960dp）+2，上限 6；列表（基准 1）恒 1，
     * 靠最大宽收束而不是把列表拆成多列打乱阅读顺序。
     */
    fun gridColumns(widthDp: Int, baseColumns: Int): Int {
        val base = baseColumns.coerceIn(1, 6)
        if (base == 1) return 1
        val extra = when {
            widthDp >= 960 -> 2
            widthDp >= 600 -> 1
            else -> 0
        }
        return (base + extra).coerceAtMost(6)
    }

    /** 选择弹层网格列数：竖屏 2、横屏 3、宽屏 4。 */
    fun sheetColumns(widthDp: Int): Int = when {
        widthDp >= 960 -> 4
        widthDp >= 600 -> 3
        else -> 2
    }

    /** 内容左右留白：窄屏用页面边距，宽屏把内容收进最大宽并居中。 */
    fun sidePaddingDp(widthDp: Int, pagePaddingDp: Int, maxWidthDp: Int = CONTENT_MAX_WIDTH_DP): Int {
        if (widthDp <= maxWidthDp) return pagePaddingDp
        return maxOf(pagePaddingDp, (widthDp - maxWidthDp) / 2)
    }

    /** 筛选/页签选中标签：实心面之外再带 ✓，不只靠颜色区分；已带 ✓ 不重复加。 */
    fun selectedLabel(label: String, selected: Boolean): String {
        val text = label.trim()
        if (!selected || text.isEmpty() || text.startsWith("✓")) return label
        return "✓ $text"
    }
}
