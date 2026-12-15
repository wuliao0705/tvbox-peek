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

    /** 超配额时按最久未访问淘汰（pinned 不淘汰），返回要删的 id。 */
    fun evictions(entries: List<Entry>, quotaBytes: Long, incomingBytes: Long = 0): List<String> {
        var total = entries.sumOf { it.bytes } + incomingBytes
        if (total <= quotaBytes) return emptyList()
        val out = mutableListOf<String>()
        for (entry in entries.filter { !it.pinned }.sortedBy { it.lastAccessMillis }) {
            if (total <= quotaBytes) break
            out += entry.id
            total -= entry.bytes
        }
        return out
    }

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
