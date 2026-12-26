package dev.yingzhou.app.ui.medialist

/**
 * 货架层级统一规则（优化55 路B）：学 Netflix/B站/爱奇艺的货架节奏
 * （主打→分类轨→货架头→横滑卡→精选网格，货架间距大于卡间距、
 * 横屏增列且内容限宽居中、下一张卡露头暗示可滑），形态仍是映舟
 * 夜航，不照抄任何一家的版式。纯函数便于单测；宽度为窗口 dp。
 *
 * 与 InnerPageRules 分工：那套管内页弹层/选中标签/通用网格增列，
 * 这套管首页货架、搜索结果网格与详情阅读宽的层级数值。
 */
internal object ShelfLayoutRules {

    /** 首页/搜索网格内容最大宽：超宽屏不再整宽拉伸，居中收束。 */
    const val GRID_MAX_WIDTH_DP = 1240

    /** 详情下半区（行动/选集/演职）阅读最大宽；头图仍通栏出血。 */
    const val DETAIL_MAX_WIDTH_DP = 880

    /** 货架与货架之间额外上间距：叠加网格行距后明显大于卡行距。 */
    const val SHELF_TOP_GAP_DP = 8

    /** 货架头到卡行间距（标题层与内容层分开，不贴脸）。 */
    const val SHELF_HEADER_GAP_DP = 6

    /** 内容左右留白：窄屏用页面边距，宽屏收进最大宽并居中。 */
    fun sidePaddingDp(widthDp: Int, pagePaddingDp: Int, maxWidthDp: Int): Int {
        if (widthDp <= 0 || maxWidthDp <= 0) return pagePaddingDp
        if (widthDp <= maxWidthDp) return pagePaddingDp
        return maxOf(pagePaddingDp, (widthDp - maxWidthDp) / 2)
    }

    /**
     * 搜索结果列数：竖屏保持用户选的基准列（双列/三列），
     * 横屏（≥600dp）+1、宽屏（≥960dp）+2，列表恒 1 列靠限宽收束。
     * 旧版写死 2/3 列，横屏卡被拉到近 400dp 宽。
     */
    fun searchColumns(widthDp: Int, baseColumns: Int): Int =
        InnerPageRules.gridColumns(widthDp, baseColumns)

    /**
     * 货架海报卡宽：竖屏 92（首张领航 108，哥哥定明显收小），
     * 横屏/宽屏逐档放大，但不超过视口 34%，三张整卡外下一张露头。
     */
    fun railPosterWidthDp(widthDp: Int, lead: Boolean): Int {
        val base = when {
            widthDp >= 960 -> if (lead) 144 else 124
            widthDp >= 600 -> if (lead) 128 else 112
            else -> if (lead) 108 else 92
        }
        return peekCapped(widthDp, base, floorDp = 80)
    }

    /** 横卡货架卡宽（16:9）：竖屏 176，横屏/宽屏逐档放大，露头上限 56%。 */
    fun railLandscapeWidthDp(widthDp: Int): Int {
        val base = when {
            widthDp >= 960 -> 248
            widthDp >= 600 -> 216
            else -> 176
        }
        if (widthDp <= 0) return base
        return minOf(base, maxOf(152, widthDp * 56 / 100))
    }

    /** 榜单货架卡宽：名次+小海报+标题/简介，宽屏放宽给简介两行（同步收小）。 */
    fun railRankWidthDp(widthDp: Int): Int {
        val base = when {
            widthDp >= 960 -> 260
            widthDp >= 600 -> 232
            else -> 204
        }
        if (widthDp <= 0) return base
        return minOf(base, maxOf(184, widthDp * 64 / 100))
    }

    private fun peekCapped(widthDp: Int, base: Int, floorDp: Int): Int {
        if (widthDp <= 0) return base
        return minOf(base, maxOf(floorDp, widthDp * 34 / 100))
    }

    /**
     * 详情头图高：竖屏半屏（46% 钳 330–470）不变；横屏矮屏旧版
     * 钳底 330 几乎占满整屏，播放键被推到折叠线下——横屏改按
     * 屏高 72% 钳 240–420，标题/元信息仍在图内、行动区露头。
     */
    fun detailHeaderHeightDp(screenWidthDp: Int, screenHeightDp: Int): Int {
        if (screenHeightDp <= 0) return 330
        return if (screenWidthDp > screenHeightDp) {
            (screenHeightDp * 72 / 100).coerceIn(240, 420)
        } else {
            (screenHeightDp * 46 / 100).coerceIn(330, 470)
        }
    }

    /** 详情集卡宽：竖屏 TMDB 176/站源 156，横屏宽屏逐档放大露更多集。 */
    fun episodeCardWidthDp(widthDp: Int, tmdb: Boolean): Int = when {
        widthDp >= 960 -> if (tmdb) 232 else 208
        widthDp >= 600 -> if (tmdb) 208 else 188
        else -> if (tmdb) 176 else 156
    }

    /** 分类页货架头副文案：只报真实已加载数，未加载不编总数。 */
    fun categoryMeta(loadedCount: Int, hasMore: Boolean): String = when {
        loadedCount <= 0 -> ""
        hasMore -> "已加载 $loadedCount 部 · 下滑继续"
        else -> "共 $loadedCount 部"
    }
}
