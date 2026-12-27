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

    /**
     * 自动轮播间隔（秒）：主题没写 heroIntervalSec 时默认 6 秒自动滑
     * （哥哥口径：首页有滑动效果，三形态一致）；主题显式写 0 = 手动，
     * 返回 null 停自动、手滑不受影响；写了正数钳到 2..15 秒。
     */
    fun autoIntervalSec(configured: Boolean, value: Float): Long? = when {
        !configured -> 6L
        !value.isFinite() || value <= 0f -> null
        else -> value.toLong().coerceIn(2L, 15L)
    }
}
