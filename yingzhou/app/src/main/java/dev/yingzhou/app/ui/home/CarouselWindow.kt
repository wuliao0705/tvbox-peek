package dev.yingzhou.app.ui.home

/** Virtual pages always start away from either edge, including the first logical poster. */
object CarouselWindow {
    // pages/initial/index must share one effective count: capping only the
    // virtual page count while taking modulo by the full count made the
    // logical index jump at the wrap point whenever count exceeded the cap.
    private fun effective(count: Int): Int = count.coerceIn(0, 1000)
    fun pages(count: Int): Int = effective(count).let { if (it <= 1) 1 else it * 20001 }
    fun initial(count: Int): Int = effective(count).let { if (it <= 1) 0 else it * 10000 }
    fun index(page: Int, count: Int): Int = effective(count).let {
        if (it <= 1) 0 else Math.floorMod(page, it)
    }
}
