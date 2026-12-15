package dev.yingzhou.app.push

import dev.yingzhou.app.player.DownloadCachePolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * 磁力缓存管理：下载目录按 infohash 命名，关播后保留、重开复用已下载 piece
 * （断点续播）；超配额按最久未访问淘汰，正在播放的租约目录永不淘汰。
 * 配额口径复用 [DownloadCachePolicy]（可用空间 20%，512MB~8GB）。
 */
object TorrentCacheManager {
    data class Entry(val name: String, val bytes: Long, val lastModified: Long)

    fun entries(root: File): List<Entry> =
        root.listFiles()?.filter { it.isDirectory }?.map { dir ->
            Entry(dir.name, dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }, dir.lastModified())
        }?.sortedByDescending { it.lastModified } ?: emptyList()

    fun totalBytes(root: File): Long = entries(root).sumOf { it.bytes }

    /** 清理全部非活动缓存，返回释放字节数。 */
    fun clear(root: File, activeNames: Set<String>): Long {
        var freed = 0L
        entries(root).filter { it.name !in activeNames }.forEach { entry ->
            val dir = File(root, entry.name)
            if (dir.deleteRecursively()) freed += entry.bytes
        }
        return freed
    }

    /** 超配额淘汰（活动目录 pinned），返回被删目录名。 */
    fun evict(root: File, activeNames: Set<String>): List<String> {
        val quota = DownloadCachePolicy.quotaBytes(root.usableSpace)
        val policyEntries = entries(root).map {
            DownloadCachePolicy.Entry(it.name, it.bytes, it.lastModified, pinned = it.name in activeNames)
        }
        val victims = DownloadCachePolicy.evictions(policyEntries, quota)
        victims.forEach { File(root, it).deleteRecursively() }
        return victims
    }

    fun formatBytes(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024)
        else -> "%.2f GB".format(bytes / 1024.0 / 1024 / 1024)
    }

    fun formatRate(bytesPerSecond: Long): String = formatBytes(bytesPerSecond) + "/s"
}

/** 播放中磁力状态（进度/速度/peers），由活动租约轮询发布，播放页订阅显示。 */
object TorrentStatusBus {
    private val _status = MutableStateFlow<String?>(null)
    val status = _status.asStateFlow()
    fun publish(text: String) { _status.value = text }
    fun clear() { _status.value = null }
}

data class TorrentStatus(
    val progress: Float = 0f,
    val downloadRate: Long = 0,
    val peers: Int = 0,
    val seeds: Int = 0,
    val finished: Boolean = false,
) {
    fun text(): String {
        val pct = (progress.coerceIn(0f, 1f) * 100).toInt()
        val head = if (finished || pct >= 100) "磁力已下载完成（缓存保留，可续播）" else "磁力已下载 $pct%"
        return "$head · ${TorrentCacheManager.formatRate(downloadRate)} · $peers 个连接" +
            if (seeds > 0) "（$seeds 做种）" else ""
    }
}
