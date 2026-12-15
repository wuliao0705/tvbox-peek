package dev.yingzhou.app.ui.home

/** Virtual pages always start away from either edge, including the first logical poster. */
object CarouselWindow {
    fun pages(count: Int): Int = if (count <= 1) 1 else count.coerceAtMost(100) * 20001
    fun initial(count: Int): Int = if (count <= 1) 0 else count.coerceAtMost(100) * 10000
    fun index(page: Int, count: Int): Int = if (count <= 1) 0 else Math.floorMod(page, count)
}
