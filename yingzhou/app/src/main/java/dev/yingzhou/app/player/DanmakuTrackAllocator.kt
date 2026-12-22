package dev.yingzhou.app.player

/**
 * 弹幕轨道防重叠分配（蒸馏自 bilibili/DanmakuFlameMaster 的轨道思路，只学算法不抄代码）。
 *
 * 旧逻辑只保证「上一条尾巴已进屏」就放行下一条；但本 App 速度与文本宽度成正比
 * （越长越快，lifespan 固定），长弹幕会追尾同轨道的短弹幕并重叠。
 * 这里同时满足两个条件才放行：
 * 1. 上一条尾巴已完全进屏并留出 gap；
 * 2. 新弹幕在上一条退场前追不上它（退场时刻新弹幕头部仍在 gap 之外）。
 * 顶部/底部固定弹幕按固定时长占轨。无可用轨道时返回 -1（丢弃优于重叠）。
 */
object DanmakuTrackAllocator {

    /** 一条已占轨弹幕：入场时刻（播放位置 ms）、文本宽 px、是否固定（顶/底）。 */
    data class Flight(val startMs: Long, val widthPx: Float, val fixed: Boolean = false)

    /**
     * 计算新弹幕在某轨道最早可入场的时刻。
     * @param prev 该轨道上一条，null 表示空轨（立即可入场，返回 [nowMs]）。
     */
    fun earliestStart(
        prev: Flight?,
        nowMs: Long,
        widthPx: Float,
        screenWidthPx: Float,
        lifespanMs: Long,
        fixedDurationMs: Long = 3_000L,
        gapPx: Float = 48f,
    ): Long {
        if (prev == null) return nowMs
        if (prev.fixed) return prev.startMs + fixedDurationMs.coerceAtLeast(0L)
        val screen = screenWidthPx.coerceAtLeast(1f)
        val life = lifespanMs.coerceAtLeast(1L).toDouble()
        val gap = gapPx.coerceAtLeast(0f).toDouble()
        // 条件 1：上一条尾巴进屏 + gap。尾巴位置 = screen + wPrev - (screen + wPrev) * dt / life
        val enter = life * (prev.widthPx + gap) / (screen + prev.widthPx)
        // 条件 2：上一条退场（startPrev + life）时，新头部位置 >= gap。
        // 头部位置 = screen - (screen + wNew) * (t - startNew) / life
        val noCatchUp = life - life * (screen - gap).coerceAtLeast(0.0) / (screen + widthPx.coerceAtLeast(0f))
        val wait = maxOf(enter, noCatchUp, 0.0)
        return prev.startMs + wait.toLong().coerceAtLeast(0L)
    }

    /**
     * 在 [lanes] 条轨道中选一条现在可入场的：优先最早可用的，同一时刻选最靠上的，
     * 让弹幕尽量从顶部铺开。全部未就绪返回 -1。
     */
    fun chooseLane(
        flights: List<Flight?>,
        nowMs: Long,
        widthPx: Float,
        screenWidthPx: Float,
        lifespanMs: Long,
        fixed: Boolean = false,
        fixedDurationMs: Long = 3_000L,
        gapPx: Float = 48f,
        // 只看前 laneCount 条轨：调用方传数组 backed list + 轨数，
        // 不为每条新弹幕 take() 拷贝一份轨道表（onDraw 热路径）。
        laneCount: Int = flights.size,
    ): Int {
        var best = -1
        var bestEarliest = Long.MAX_VALUE
        for (lane in 0 until laneCount.coerceIn(0, flights.size)) {
            val earliest = if (fixed) {
                val prev = flights[lane]
                if (prev == null) nowMs else prev.startMs + fixedDurationMs.coerceAtLeast(0L)
            } else {
                earliestStart(flights[lane], nowMs, widthPx, screenWidthPx, lifespanMs, fixedDurationMs, gapPx)
            }
            if (earliest <= nowMs && earliest < bestEarliest) {
                best = lane
                bestEarliest = earliest
            }
        }
        return best
    }
}
