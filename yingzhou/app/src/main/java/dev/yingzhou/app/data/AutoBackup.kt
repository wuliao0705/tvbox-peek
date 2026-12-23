package dev.yingzhou.app.data

import android.content.Context
import java.io.File

/**
 * 本地自动备份（优化26/27 待拍板项落地，2026-12-23）。
 *
 * 口径：只存本机私有目录、不上云不外发；每 24 小时最多一份，
 * 保留最近 [KEEP] 份轮转；内容与手动导出完全同一份 DataBackup
 * （历史/收藏/追剧/接口链接/白名单设置，无凭据）。恢复走设置页
 * 「恢复最近自动备份」→ 既有预览确认链，不静默覆盖。
 * 历史与收藏都空时不写（防空档把好档轮转挤掉）。
 */
object AutoBackup {
    const val INTERVAL_MS = 24L * 3600 * 1000
    const val KEEP = 3
    const val DIR_NAME = "auto-backup"
    private const val PREFIX = "yingzhou-auto-"
    private const val SUFFIX = ".json"

    /** 是否到点：无备份或距上次 ≥ 间隔（时钟回拨按到点处理，避免永不备份）。 */
    fun isDue(lastBackupMs: Long, nowMs: Long): Boolean =
        lastBackupMs <= 0 || nowMs < lastBackupMs || nowMs - lastBackupMs >= INTERVAL_MS

    fun fileName(nowMs: Long): String = "$PREFIX$nowMs$SUFFIX"

    /** 从文件名解析备份时刻；非自动备份文件回 null。 */
    fun parseStamp(name: String): Long? =
        name.removePrefix(PREFIX).removeSuffix(SUFFIX).toLongOrNull()
            ?.takeIf { name.startsWith(PREFIX) && name.endsWith(SUFFIX) && it > 0 }

    /** 轮转要删的文件名：只认自动备份文件，保留最新 [keep] 份。 */
    fun filesToPrune(names: List<String>, keep: Int = KEEP): List<String> {
        val stamped = names.mapNotNull { name -> parseStamp(name)?.let { name to it } }
            .sortedByDescending { it.second }
        return stamped.drop(keep.coerceAtLeast(0)).map { it.first }
    }

    private fun dir(context: Context): File =
        File(context.applicationContext.filesDir, DIR_NAME)

    /** 最近一份自动备份（文件+时刻），无则 null。 */
    fun latest(context: Context): Pair<File, Long>? {
        val files = dir(context).listFiles()?.toList().orEmpty()
        return files.mapNotNull { f -> parseStamp(f.name)?.let { f to it } }
            .maxByOrNull { it.second }
    }

    fun latestText(context: Context): String? =
        latest(context)?.first?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }

    /**
     * 到点才写。调用方须在后台线程调（读历史+序列化+落盘）。
     * 接口捕获依赖 AppGraph 已初始化，未就绪时该分区为空、其余照常，
     * 不因接口分区失败丢掉整份备份。返回是否写了新备份。
     */
    fun maybeRun(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val app = context.applicationContext
        if (!isDue(latest(app)?.second ?: 0L, nowMs)) return false
        val library = LibraryStore(app)
        val history = library.history()
        val favorites = library.favorites()
        if (history.isEmpty() && favorites.isEmpty()) return false
        val text = DataBackup.export(
            history, favorites,
            runCatching { dev.yingzhou.app.follow.FollowStore(app).list() }
                .getOrDefault(emptyList()),
            nowMs,
            runCatching { BackupRestore.captureInterfaces() }.getOrDefault(emptyList()),
            runCatching { BackupRestore.captureSettings(app) }.getOrNull(),
        )
        val targetDir = dir(app).apply { mkdirs() }
        // 先写临时文件再改名：写一半进程被杀不留半截备份冒充最新。
        val tmp = File(targetDir, fileName(nowMs) + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        val target = File(targetDir, fileName(nowMs))
        if (!tmp.renameTo(target)) {
            tmp.delete()
            return false
        }
        val names = targetDir.list()?.toList().orEmpty()
        filesToPrune(names).forEach { runCatching { File(targetDir, it).delete() } }
        return true
    }
}
