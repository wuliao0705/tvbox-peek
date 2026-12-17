package dev.yingzhou.app.player

/**
 * 下载缓存配额纯逻辑：边下边播/离线缓存的容量上限、LRU 淘汰、WiFi 策略。
 * 参考 Media3 下载与 GSYVideoPlayer 边下边播的交互口径，只借鉴思路。
 */
object DownloadCachePolicy {
    data class Entry(val id: String, val bytes: Long, val lastAccessMillis: Long, val pinned: Boolean = false)

    /** 默认配额：可用空间的 20%，夹在 512MB~8GB。 */
    fun quotaBytes(availableBytes: Long): Long =
        (availableBytes / 5).coerceIn(512L * 1024 * 1024, 8L * 1024 * 1024 * 1024)

    data class EvictionPlan(
        val victims: List<String>,
        /** 淘汰全部可淘汰项后仍差多少字节；>0 时 victims 为空，禁止无效删除。 */
        val shortageBytes: Long,
        val pinnedBytes: Long,
    )

    fun evictionPlan(entries: List<Entry>, quotaBytes: Long, incomingBytes: Long = 0): EvictionPlan {
        val pinnedBytes = entries.filter { it.pinned }.sumOf { it.bytes.coerceAtLeast(0) }
        var total = entries.sumOf { it.bytes.coerceAtLeast(0) } + incomingBytes.coerceAtLeast(0)
        if (total <= quotaBytes) return EvictionPlan(emptyList(), 0L, pinnedBytes)
        val evictable = entries.filter { !it.pinned }.sortedBy { it.lastAccessMillis }
        val releasable = evictable.sumOf { it.bytes.coerceAtLeast(0) }
        if (total - releasable > quotaBytes) {
            // pinned 占用导致必然装不下：删光普通缓存也无济于事，别白删用户文件。
            return EvictionPlan(emptyList(), total - releasable - quotaBytes, pinnedBytes)
        }
        val out = mutableListOf<String>()
        for (entry in evictable) {
            if (total <= quotaBytes) break
            out += entry.id
            total -= entry.bytes.coerceAtLeast(0)
        }
        return EvictionPlan(out, 0L, pinnedBytes)
    }

    /** 超配额时按最久未访问淘汰（pinned 不淘汰），返回要删的 id；装不下时返回空。 */
    fun evictions(entries: List<Entry>, quotaBytes: Long, incomingBytes: Long = 0): List<String> =
        evictionPlan(entries, quotaBytes, incomingBytes).victims

    /** 仅 WiFi 下载开关 + 蜂窝网提醒阈值（200MB）。 */
    fun shouldDownload(onWifi: Boolean, wifiOnly: Boolean, bytes: Long): Decision = when {
        onWifi -> Decision.ALLOW
        wifiOnly -> Decision.WAIT_WIFI
        bytes > 200L * 1024 * 1024 -> Decision.CONFIRM_CELLULAR
        else -> Decision.ALLOW
    }

    enum class Decision { ALLOW, WAIT_WIFI, CONFIRM_CELLULAR }

    /** 画中画宽高比：按视频比例夹在 Android 允许的 1:2.39~2.39:1。 */
    fun pipAspect(width: Int, height: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 16 to 9
        val ratio = width.toDouble() / height
        return when {
            ratio > 2.39 -> 239 to 100
            ratio < 1 / 2.39 -> 100 to 239
            else -> width to height
        }
    }
}
