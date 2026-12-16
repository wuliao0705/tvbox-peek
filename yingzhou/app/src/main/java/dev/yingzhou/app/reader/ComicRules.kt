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
        val delta = (if (mode == ComicMode.DOUBLE_PAGE) 2 else 1) *
            (if (forward) 1 else -1)
        return (page.coerceIn(0, total - 1) + delta).coerceIn(0, total - 1)
    }

    /** 预加载页集合（不含当前可见页），按距离排序。 */
    fun preloadPages(prefs: ComicPrefs, page: Int, total: Int): List<Int> {
        if (total <= 0) return emptyList()
        val p = prefs.normalized()
        val current = page.coerceIn(0, total - 1)
        val visible = visiblePages(p.mode, current, total).toSet()
        val range = (current - p.preloadBehind)..(current + p.preloadAhead)
        return range.filter { it in 0 until total && it !in visible }
            .sortedBy { kotlin.math.abs(it - current) }
    }

    /** 恢复页码：按已读比例锚定，总页数变化时不跳错。 */
    fun restorePage(savedPage: Int, savedTotal: Int, total: Int): Int {
        if (total <= 0) return 0
        if (savedTotal <= 0) return savedPage.coerceIn(0, total - 1)
        val ratio = savedPage.toDouble() / savedTotal
        return (ratio * total).toInt().coerceIn(0, total - 1)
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
