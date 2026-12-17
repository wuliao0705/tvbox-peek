package dev.yingzhou.app.reader

// 作者：无聊

/** 漫画模式纯逻辑：翻页/条漫/双页、预加载窗口、页码恢复、图片去重。 */
enum class ComicMode { PAGED, SCROLL, DOUBLE_PAGE }

data class ComicPrefs(
    val mode: ComicMode = ComicMode.PAGED,
    val rightToLeft: Boolean = false,
    val preloadAhead: Int = 3,
    val preloadBehind: Int = 1,
) {
    fun normalized(): ComicPrefs = copy(
        preloadAhead = preloadAhead.coerceIn(0, 10),
        preloadBehind = preloadBehind.coerceIn(0, 5),
    )
}

object ComicRules {

    /** 当前页可见页集合：双页模式一次两页（奇数页对齐），其余单页。 */
    fun visiblePages(mode: ComicMode, page: Int, total: Int): List<Int> {
        if (total <= 0) return emptyList()
        val p = page.coerceIn(0, total - 1)
        return when (mode) {
            ComicMode.DOUBLE_PAGE -> {
                val start = if (p % 2 == 0) p else p - 1
                listOf(start, start + 1).filter { it in 0 until total }
            }
            else -> listOf(p)
        }
    }

    /** 翻页步进后的页码（双页一次翻两页），封顶封底。 */
    fun step(mode: ComicMode, page: Int, total: Int, forward: Boolean): Int {
        if (total <= 0) return 0
        val current = page.coerceIn(0, total - 1)
        if (mode != ComicMode.DOUBLE_PAGE)
            return if (forward) minOf(current + 1, total - 1) else maxOf(current - 1, 0)
        // 双页先对齐到所在跨页首页再步进：奇数页前进不再只挪一页露出半跨页。
        val spreadStart = if (current % 2 == 0) current else current - 1
        val lastSpreadStart = if ((total - 1) % 2 == 0) total - 1 else total - 2
        return if (forward) minOf(spreadStart + 2, lastSpreadStart)
        else maxOf(spreadStart - 2, 0)
    }

    /** 预加载页集合（不含当前可见页），按距离排序。 */
    fun preloadPages(prefs: ComicPrefs, page: Int, total: Int): List<Int> {
        if (total <= 0) return emptyList()
        val p = prefs.normalized()
        val current = page.coerceIn(0, total - 1)
        val visible = visiblePages(p.mode, current, total)
        val first = visible.first(); val last = visible.last()
        // 以可见区间为中心向外扩：双页从左页/右页算预加载结果一致。
        val candidates = (last + 1..last + p.preloadAhead).map { it to it - last } +
            (first - p.preloadBehind until first).map { it to first - it }
        return candidates.filter { it.first in 0 until total }
            .sortedWith(compareBy({ it.second }, { -it.first })).map { it.first }
    }

    /** 恢复页码：按已读比例锚定，总页数变化时不跳错。 */
    fun restorePage(savedPage: Int, savedTotal: Int, total: Int): Int {
        if (total <= 0) return 0
        if (savedTotal <= 0 || savedTotal == total) return savedPage.coerceIn(0, total - 1)
        if (savedPage >= savedTotal - 1) return total - 1
        val ratio = savedPage.toDouble() / savedTotal
        return kotlin.math.round(ratio * total).toInt().coerceIn(0, total - 1)
    }

    /**
     * 图片 URL 去重：只剔除时效/签名参数后比对，保留首个原始地址与顺序。
     * 不能整段去掉 query——有些图床靠 ?page= 区分页码，全去掉会误删整章。
     */
    fun dedupeImages(urls: List<String>): List<String> {
        val volatile = setOf("token", "expires", "expire", "sign", "signature",
            "auth", "auth_key", "key", "t", "ts", "timestamp", "rand", "random")
        fun key(url: String): String {
            val base = url.substringBefore('#')
            val query = base.substringAfter('?', "")
            if (query.isEmpty()) return base.substringBefore('?')
            val kept = query.split('&').filter { part ->
                part.substringBefore('=').lowercase() !in volatile
            }
            return base.substringBefore('?') +
                if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
        }
        val seen = HashSet<String>()
        return urls.map { it.trim() }.filter { it.isNotBlank() }
            .filter { seen.add(key(it)) }
    }

    /** 是否接近章末（触发预加载下一章）。 */
    fun nearEnd(page: Int, total: Int, threshold: Int = 3): Boolean =
        total > 0 && page >= total - 1 - threshold.coerceAtLeast(0)
}
