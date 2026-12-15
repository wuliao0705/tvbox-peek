package dev.yingzhou.app.gapfix

/**
 * 缓存预算与存储压力（纯逻辑）。
 *
 * 背景：Coil 无显式缓存上限，AppCacheManager 只清图片/阅读图，
 * 全 App 无 StatFs 可用空间检查。存储写满时 SharedPreferences/文件
 * 写入静默失败，表现为「收藏丢了/进度没存」且无提示。
 * 本对象根据可用空间与各缓存大小给出分级清理计划：
 * 只动可重建缓存，永不动收藏/历史/书架/登录态。
 */
object CacheBudget {

    enum class Pressure { NORMAL, TIGHT, CRITICAL }

    /** 可重建缓存类别，按清理优先级从先到后。 */
    enum class Category { IMAGE, READER_IMAGE, CHAPTER, HTTP, DANMAKU, EPG, TEMP }

    data class Plan(
        val pressure: Pressure,
        /** 需要释放的字节数（0 = 不用清）。 */
        val targetFreeBytes: Long,
        /** 按顺序清理的类别及各自最多释放量。 */
        val steps: List<Pair<Category, Long>>,
        /** 是否应提示用户存储不足。 */
        val warnUser: Boolean,
    )

    private const val MB = 1024L * 1024
    /** 可用空间低于此值视为紧张，低于 1/4 视为危急。 */
    const val TIGHT_FREE_BYTES = 500 * MB
    /** 正常情况下缓存总量软上限。 */
    const val SOFT_CAP_BYTES = 800 * MB

    fun pressure(freeBytes: Long): Pressure = when {
        freeBytes < TIGHT_FREE_BYTES / 4 -> Pressure.CRITICAL
        freeBytes < TIGHT_FREE_BYTES -> Pressure.TIGHT
        else -> Pressure.NORMAL
    }

    /**
     * @param freeBytes 设备可用空间（StatFs 取得后传入）。
     * @param sizes 各可重建缓存当前大小。
     */
    fun plan(freeBytes: Long, sizes: Map<Category, Long>): Plan {
        val p = pressure(freeBytes)
        val total = sizes.values.sumOf { it.coerceAtLeast(0) }
        val target = when (p) {
            Pressure.NORMAL -> (total - SOFT_CAP_BYTES).coerceAtLeast(0)
            Pressure.TIGHT -> maxOf(total / 2, TIGHT_FREE_BYTES - freeBytes)
            Pressure.CRITICAL -> total // 危急：可重建缓存全清
        }
        if (target <= 0) return Plan(p, 0, emptyList(), warnUser = false)
        var remaining = target
        val steps = mutableListOf<Pair<Category, Long>>()
        for (cat in Category.entries) {
            if (remaining <= 0) break
            val size = (sizes[cat] ?: 0).coerceAtLeast(0)
            if (size <= 0) continue
            val take = minOf(size, remaining)
            steps += cat to take
            remaining -= take
        }
        return Plan(p, target, steps, warnUser = p == Pressure.CRITICAL)
    }

    /** 写入前检查：预估写入量 + 安全余量是否放得下。 */
    fun canWrite(freeBytes: Long, estimatedBytes: Long): Boolean =
        freeBytes > estimatedBytes.coerceAtLeast(0) + 10 * MB
}
