package dev.yingzhou.app.reader

/**
 * 漫画单双页编排纯逻辑。
 * 思路参考 DokiTeam/Doki（GPL-3.0，漫画阅读器）与 mgmourad/FlowFolio（MIT，翻页阅读），只借鉴概念，不复制代码。
 * 不改变原始页序，进度仍用原始页索引。
 */
object ComicSpreadPlanner {
    data class Page(val index: Int, val width: Int?, val height: Int?)
    data class Spread(val pageIndices: List<Int>, val visualOrder: List<Int>)

    private fun isWide(p: Page): Boolean {
        val w = p.width; val h = p.height
        return w != null && h != null && w > 0 && h > 0 && w.toDouble() / h >= 1.2
    }
    private fun hasValidSize(p: Page): Boolean =
        (p.width ?: 0) > 0 && (p.height ?: 0) > 0

    /**
     * 规则：封面（首个有效页）单独展示；宽页/尺寸无效页独立成跨页不与邻页拼；
     * 其余相邻两页配对，落单页独立；RTL 只交换双页视觉位置、不改逻辑顺序；
     * 输入须按 index 升序且不重复，否则返回空计划表示不可编排。
     */
    fun plan(pages: List<Page>, doublePage: Boolean, rtl: Boolean): List<Spread> {
        if (pages.isEmpty()) return emptyList()
        if (pages.map { it.index } != pages.map { it.index }.sorted() ||
            pages.map { it.index }.distinct().size != pages.size) return emptyList()
        if (!doublePage) return pages.map { Spread(listOf(it.index), listOf(it.index)) }
        val spreads = mutableListOf<Spread>()
        var i = 0
        // 封面单独
        spreads += Spread(listOf(pages[0].index), listOf(pages[0].index)); i = 1
        while (i < pages.size) {
            val cur = pages[i]
            if (isWide(cur) || !hasValidSize(cur)) {
                spreads += Spread(listOf(cur.index), listOf(cur.index)); i++
            } else if (i + 1 < pages.size && !isWide(pages[i + 1]) && hasValidSize(pages[i + 1])) {
                val pair = listOf(cur.index, pages[i + 1].index)
                spreads += Spread(pair, if (rtl) pair.reversed() else pair); i += 2
            } else {
                spreads += Spread(listOf(cur.index), listOf(cur.index)); i++
            }
        }
        return spreads
    }
}
