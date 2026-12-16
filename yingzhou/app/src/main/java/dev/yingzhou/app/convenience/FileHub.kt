package dev.yingzhou.app.convenience

import java.io.File
import java.util.Locale

// 作者：无聊
// 文件管理纯逻辑：分类、大小格式化、排序。只管 App 私有目录与缓存，
// 不扫全盘、不碰用户相册文件。

enum class FileKind(val label: String) {
    SCRIPT("脚本"), SOURCE("书源/接口"), BACKUP("备份"), MEDIA("媒体"),
    CACHE("缓存"), OTHER("其他"),
}

data class FileEntry(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val kind: FileKind,
    val deletable: Boolean,
)

object FileHub {
    fun kindOf(name: String, inCache: Boolean = false): FileKind {
        if (inCache) return FileKind.CACHE
        val lower = name.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".js") || lower.endsWith(".py") -> FileKind.SCRIPT
            lower.endsWith(".json") && ("backup" in lower || "yingzhou" in lower) -> FileKind.BACKUP
            lower.endsWith(".json") || lower.endsWith(".txt") || lower.endsWith(".m3u") ||
                lower.endsWith(".m3u8") -> FileKind.SOURCE
            listOf(".mp4", ".mkv", ".mp3", ".flac", ".jpg", ".png", ".webp")
                .any { lower.endsWith(it) } -> FileKind.MEDIA
            else -> FileKind.OTHER
        }
    }

    fun formatSize(bytes: Long): String = when {
        bytes < 0 -> "0 B"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        else -> String.format(Locale.US, "%.2f GB", bytes / 1073741824.0)
    }

    fun sort(entries: List<FileEntry>): List<FileEntry> =
        entries.sortedWith(compareBy<FileEntry> { it.kind.ordinal }
            .thenByDescending { it.modifiedAt })

    fun totalSize(entries: List<FileEntry>): Long = entries.sumOf { it.sizeBytes.coerceAtLeast(0) }

    /** 递归列文件（限深限量），缓存目录标记可删，私有数据目录只列不默认可删。 */
    fun scan(root: File, inCache: Boolean, maxFiles: Int = 300): List<FileEntry> {
        if (!root.exists()) return emptyList()
        val out = ArrayList<FileEntry>()
        fun walk(dir: File, depth: Int) {
            if (depth > 4 || out.size >= maxFiles) return
            val children = runCatching { dir.listFiles() }.getOrNull() ?: return
            for (child in children) {
                if (out.size >= maxFiles) return
                if (child.isDirectory) walk(child, depth + 1)
                else out += FileEntry(
                    name = child.name, path = child.absolutePath,
                    sizeBytes = runCatching { child.length() }.getOrDefault(0L),
                    modifiedAt = runCatching { child.lastModified() }.getOrDefault(0L),
                    kind = kindOf(child.name, inCache),
                    deletable = inCache,
                )
            }
        }
        walk(root, 0)
        return sort(out)
    }
}
