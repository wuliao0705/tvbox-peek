package dev.yingzhou.app.player

/**
 * 列表/短剧预加载决策（蒸馏自 Doikki/DKVideoPlayer 的预加载与抖音式列表思路，只学调度）。
 *
 * 只做决策不做 IO：调用方把网络、省流、电量、剩余时长、缓存空间喂进来，
 * 拿到「预载几集、每集最多多少字节、为什么」。宁可少预载也不偷流量：
 * 计量网络默认不预载，用户显式允许才预载 1 集；省流模式一律不预载。
 */
object PreloadPolicy {

    enum class Network { WIFI, METERED, OFFLINE, UNKNOWN }

    data class Input(
        val network: Network,
        /** 用户是否允许计量网络预载。 */
        val allowMetered: Boolean = false,
        /** 系统/应用省流模式。 */
        val dataSaver: Boolean = false,
        /** 电量百分比 0..100，-1=未知。 */
        val batteryPercent: Int = -1,
        /** 是否正在充电。 */
        val charging: Boolean = false,
        /** 当前集剩余毫秒，<=0=未知。 */
        val remainingMs: Long = 0L,
        /** 后面还有几集可预载。 */
        val upcomingCount: Int = 0,
        /** 预载缓存可用字节，<=0=未知/无空间。 */
        val cacheFreeBytes: Long = 0L,
        /** 短剧模式（单集短、滑动切换）：预载窗口更大、单集配额更小。 */
        val shortDrama: Boolean = false,
    )

    data class Decision(val count: Int, val maxBytesEach: Long, val reason: String) {
        val enabled: Boolean get() = count > 0 && maxBytesEach > 0L
    }

    private const val MB = 1024L * 1024L

    fun decide(input: Input): Decision {
        if (input.upcomingCount <= 0) return Decision(0, 0, "后面没有可预载的集")
        if (input.dataSaver) return Decision(0, 0, "省流模式已开启，不预载")
        if (input.network == Network.OFFLINE) return Decision(0, 0, "当前无网络，不预载")
        if (input.cacheFreeBytes in 1 until 8 * MB) return Decision(0, 0, "预载缓存空间不足")
        if (!input.charging && input.batteryPercent in 0..15) {
            return Decision(0, 0, "电量低，不预载")
        }
        // 还剩很久才播完时预载纯属浪费带宽，等接近结尾再说（短剧集短，放宽）。
        val windowMs = if (input.shortDrama) 120_000L else 180_000L
        if (input.remainingMs > windowMs) return Decision(0, 0, "当前集还长，稍后再预载")

        val (count, each, reason) = when (input.network) {
            Network.WIFI ->
                if (input.shortDrama) Triple(3, 24 * MB, "Wi-Fi 短剧预载下 3 集")
                else Triple(1, 64 * MB, "Wi-Fi 预载下一集")
            Network.METERED ->
                if (input.allowMetered) Triple(1, 12 * MB, "计量网络已允许，只预载 1 集小配额")
                else return Decision(0, 0, "计量网络未允许预载")
            Network.UNKNOWN -> Triple(1, 16 * MB, "网络类型未知，保守预载 1 集")
            Network.OFFLINE -> return Decision(0, 0, "当前无网络，不预载")
        }
        val cappedCount = count.coerceAtMost(input.upcomingCount)
        val cappedEach = if (input.cacheFreeBytes > 0) {
            minOf(each, input.cacheFreeBytes / cappedCount.coerceAtLeast(1))
        } else each
        if (cappedEach < 2 * MB) return Decision(0, 0, "预载缓存空间不足")
        return Decision(cappedCount, cappedEach, reason)
    }
}
