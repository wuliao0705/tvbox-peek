package dev.yingzhou.app.sleep

// 作者：无聊
// 助眠音频策略：番茄助眠类插件的宿主侧能力——定时关闭、音量渐弱、循环、分类。
// 插件只给音频列表（search/play 能力），定时与渐弱由宿主原生执行，不进播放热路径。

enum class SleepCategory { WHITE_NOISE, RAIN, OCEAN, STORY, MUSIC, MEDITATION }

data class SleepTimerPlan(
    val totalMinutes: Int,
    val fadeMinutes: Int,
    val loop: Boolean = true,
) {
    val totalMs: Long get() = totalMinutes * 60_000L
    val fadeStartMs: Long get() = totalMs - fadeMinutes * 60_000L
}

object SleepAidPolicy {
    val TIMER_PRESETS_MINUTES = listOf(15, 30, 45, 60, 90, 120)

    fun plan(totalMinutes: Int, fadeMinutes: Int = 5, loop: Boolean = true): SleepTimerPlan {
        val total = totalMinutes.coerceIn(1, 12 * 60)
        val fade = fadeMinutes.coerceIn(0, total)
        return SleepTimerPlan(total, fade, loop)
    }

    /** 渐弱曲线：fade 区间内线性降到 0，之前保持 1。 */
    fun volumeAt(plan: SleepTimerPlan, elapsedMs: Long): Float = when {
        elapsedMs <= 0L || plan.fadeMinutes <= 0 && elapsedMs < plan.totalMs -> 1f
        elapsedMs <= plan.fadeStartMs -> 1f
        elapsedMs >= plan.totalMs -> 0f
        else -> 1f - (elapsedMs - plan.fadeStartMs).toFloat() /
            (plan.totalMs - plan.fadeStartMs).coerceAtLeast(1)
    }

    fun shouldStop(plan: SleepTimerPlan, elapsedMs: Long): Boolean =
        elapsedMs >= plan.totalMs
}
