package dev.yingzhou.app.data

import java.util.Locale

/**
 * 全 App 统一展示格式化（小细节一致性：此前文件页/磁力缓存/音乐各写一份，
 * 负数、Locale 小数点、单位上限都不一致）。纯逻辑，可单测。
 * 所有数字强制 Locale.US，避免部分系统语言下小数点变逗号、数字变本地字形。
 */
object DisplayFormat {

    /** 字节数：0 B / 1.5 KB / 2.0 MB / 3.25 GB / 1.50 TB；负数按 0。 */
    fun bytes(value: Long): String {
        val bytes = value.coerceAtLeast(0)
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024L * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
            bytes < 1024L * 1024 * 1024 * 1024 ->
                String.format(Locale.US, "%.2f GB", bytes / 1073741824.0)
            else -> String.format(Locale.US, "%.2f TB", bytes / 1099511627776.0)
        }
    }

    /** 速率：12.3 MB/s。 */
    fun rate(bytesPerSecond: Long): String = bytes(bytesPerSecond) + "/s"

    /** 时长时钟：小于 1 小时 m:ss，否则 h:mm:ss；负数按 0。 */
    fun clock(durationMs: Long): String {
        val totalSec = (durationMs.coerceAtLeast(0)) / 1000
        val h = totalSec / 3600
        val m = totalSec % 3600 / 60
        val s = totalSec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    /** 计数：999 / 1.2万 / 3.4亿；负数按 0。 */
    fun count(value: Long): String {
        val count = value.coerceAtLeast(0)
        return when {
            count < 10_000 -> count.toString()
            count < 100_000_000 -> trimZero(String.format(Locale.US, "%.1f", count / 10_000.0)) + "万"
            else -> trimZero(String.format(Locale.US, "%.1f", count / 100_000_000.0)) + "亿"
        }
    }

    /** 评分：一位小数，<=0 显示空串（无评分不占位）。 */
    fun rating(value: Double): String =
        if (value > 0 && value.isFinite()) String.format(Locale.US, "%.1f", value) else ""

    private fun trimZero(text: String): String = text.removeSuffix(".0")
}
