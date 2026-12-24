package dev.yingzhou.app.plugin.modules

import java.security.MessageDigest

// 作者：无聊
// 线路F：四模块拆分迁移执行器的存储层（纯逻辑+内存参考实现，未接线）。
// 依据：第一批报告未接线项「迁移执行器未真实落盘」+ 路D ModuleDataMigration
// 状态机（先备份后切换、失败回滚、幂等）。
//
// 本文件只定义执行器需要的最小存储契约与确定性快照编解码/校验和，
// 不绑定 Room/SharedPreferences/文件：接线时由真实存储实现同一接口，
// 且必须满足下面每条原子性契约，否则执行器的回滚/续跑保证不成立。

/** 数据空间：旧空间只读盘点、新空间先写暂存、指针决定当前读哪边。 */
enum class MigrationNamespace {
    /** 拆分前的旧数据空间；迁移全程不写它（回滚即继续读它）。 */
    LEGACY,

    /** 新数据空间的暂存区；核对通过切指针后才成为当前读空间。 */
    STAGING,

    /** 可再生缓存（封面/列表缓存等）；观察期后唯一允许清理的空间。 */
    REGENERABLE_CACHE,
}

/** 当前读取指针：切指针是迁移中唯一改变用户所见数据的动作。 */
enum class MigrationPointer { LEGACY, NEW }

/**
 * 一次迁移的持久日志（write-ahead）：每进一个阶段先落日志再做动作，
 * 进程被杀后靠它判断做到哪一步并续跑，而不是从头重迁或猜状态。
 */
data class ModuleMigrationJournal(
    val module: BusinessModuleId,
    val runId: String,
    val phase: MigrationPhase,
    val outcome: MigrationOutcome = MigrationOutcome.IN_PROGRESS,
    /** 盘点时旧空间的校验和；续跑时对不上说明源数据变了，须重新盘点。 */
    val sourceChecksum: String = "",
    /** 备份快照校验和；恢复前必须复核，对不上禁止覆盖当前数据。 */
    val backupChecksum: String = "",
    /** 暂存区期望校验和（幂等合并结果）；核对与观察期都与它对账。 */
    val expectedChecksum: String = "",
    val recordCount: Int = 0,
    val updatedAtEpochMs: Long = 0L,
    /** 失败/回滚原因（给用户看的大白话，不含记录内容）。 */
    val detail: String = "",
)

/** 备份快照：旧空间全量记录 + 校验和，切换后出问题时唯一的恢复来源。 */
data class ModuleMigrationBackup(
    val module: BusinessModuleId,
    val runId: String,
    val records: List<UserAssetRecord>,
    val checksum: String,
    val createdAtEpochMs: Long,
)

/**
 * 执行器存储契约。实现方（接线时）必须保证：
 * 1. [writeNamespaceAtomically] / [switchPointerAtomically] / [writeJournal] /
 *    [writeBackup] 单次调用要么全成要么全不成（事务或写临时文件+rename），
 *    进程中途被杀不得留下半份数据被读到。
 * 2. [readNamespace] 返回防御性副本，调用方改动不回写存储。
 * 3. 备份按 (module, runId) 寻址且不可被同 runId 覆盖改写后冒充原备份：
 *    执行器只在备份不存在时写入，恢复前复核校验和。
 * 4. [deleteRegenerableCache] 只能删可再生缓存，绝不触碰用户资产/旧空间/备份。
 */
interface ModuleMigrationStore {
    fun readNamespace(module: BusinessModuleId, namespace: MigrationNamespace): List<UserAssetRecord>
    fun writeNamespaceAtomically(
        module: BusinessModuleId,
        namespace: MigrationNamespace,
        records: List<UserAssetRecord>,
    )

    fun readPointer(module: BusinessModuleId): MigrationPointer
    fun switchPointerAtomically(module: BusinessModuleId, pointer: MigrationPointer)

    fun readBackup(module: BusinessModuleId, runId: String): ModuleMigrationBackup?
    fun writeBackup(backup: ModuleMigrationBackup)

    fun readJournal(module: BusinessModuleId): ModuleMigrationJournal?
    fun writeJournal(journal: ModuleMigrationJournal)

    /** 只清可再生缓存；返回清掉的条数。用户资产不在此列。 */
    fun deleteRegenerableCache(module: BusinessModuleId): Int
}

/**
 * 确定性快照编解码与校验和：同一组记录无论写入顺序如何，
 * 编码与 SHA-256 校验和恒定——幂等重跑/续跑靠它判断「已经迁好了」。
 * 字段转义覆盖分隔符、换行与反斜杠，标题含任意字符都不串行。
 */
object ModuleMigrationSnapshotCodec {

    private const val FIELD_SEP = '|'
    private const val RECORD_SEP = '\n'

    fun encode(records: List<UserAssetRecord>): String =
        records.sortedWith(
            compareBy<UserAssetRecord> { it.collection }
                .thenBy { it.identity.sourcePluginId }
                .thenBy { it.identity.sourceId }
                .thenBy { it.identity.workId }
                .thenBy { it.recordId },
        ).joinToString(RECORD_SEP.toString()) { r ->
            listOf(
                r.recordId, r.collection, r.identity.module.name,
                r.identity.sourcePluginId, r.identity.sourceId, r.identity.workId,
                r.displayTitle, r.progressRef, r.updatedAtEpochMs.toString(),
            ).joinToString(FIELD_SEP.toString()) { escape(it) }
        }

    fun decode(text: String): List<UserAssetRecord> {
        if (text.isEmpty()) return emptyList()
        return text.split(RECORD_SEP).filter { it.isNotEmpty() }.map { line ->
            val f = splitEscaped(line)
            require(f.size == 9) { "迁移快照字段数异常: ${f.size}" }
            UserAssetRecord(
                recordId = f[0],
                collection = f[1],
                identity = StableContentIdentity(
                    module = BusinessModuleId.valueOf(f[2]),
                    sourcePluginId = f[3], sourceId = f[4], workId = f[5],
                ),
                displayTitle = f[6],
                progressRef = f[7],
                updatedAtEpochMs = f[8].toLong(),
            )
        }
    }

    fun checksum(records: List<UserAssetRecord>): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(encode(records).toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    private fun escape(raw: String): String = buildString {
        for (c in raw) when (c) {
            '\\' -> append("\\\\")
            FIELD_SEP -> append("\\|")
            RECORD_SEP -> append("\\n")
            '\r' -> append("\\r")
            else -> append(c)
        }
    }

    private fun splitEscaped(line: String): List<String> {
        val fields = mutableListOf<String>()
        val current = StringBuilder()
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '\\' && i + 1 < line.length -> {
                    when (line[i + 1]) {
                        'n' -> current.append('\n')
                        'r' -> current.append('\r')
                        else -> current.append(line[i + 1])
                    }
                    i += 2
                }
                c == FIELD_SEP -> {
                    fields += current.toString()
                    current.clear()
                    i++
                }
                else -> {
                    current.append(c)
                    i++
                }
            }
        }
        fields += current.toString()
        return fields
    }
}

/**
 * 内存参考实现：给单测与接线对照语义用（同步互斥+防御性副本+
 * 整表替换模拟原子写）。不是生产存储，进程重启即丢，接线时换真实实现。
 */
class InMemoryModuleMigrationStore : ModuleMigrationStore {

    private val lock = Any()
    private val namespaces =
        mutableMapOf<Pair<BusinessModuleId, MigrationNamespace>, List<UserAssetRecord>>()
    private val pointers = mutableMapOf<BusinessModuleId, MigrationPointer>()
    private val backups = mutableMapOf<Pair<BusinessModuleId, String>, ModuleMigrationBackup>()
    private val journals = mutableMapOf<BusinessModuleId, ModuleMigrationJournal>()

    override fun readNamespace(
        module: BusinessModuleId,
        namespace: MigrationNamespace,
    ): List<UserAssetRecord> = synchronized(lock) {
        namespaces[module to namespace]?.toList() ?: emptyList()
    }

    override fun writeNamespaceAtomically(
        module: BusinessModuleId,
        namespace: MigrationNamespace,
        records: List<UserAssetRecord>,
    ) {
        synchronized(lock) { namespaces[module to namespace] = records.toList() }
    }

    override fun readPointer(module: BusinessModuleId): MigrationPointer =
        synchronized(lock) { pointers[module] ?: MigrationPointer.LEGACY }

    override fun switchPointerAtomically(module: BusinessModuleId, pointer: MigrationPointer) {
        synchronized(lock) { pointers[module] = pointer }
    }

    override fun readBackup(module: BusinessModuleId, runId: String): ModuleMigrationBackup? =
        synchronized(lock) {
            backups[module to runId]?.let { it.copy(records = it.records.toList()) }
        }

    override fun writeBackup(backup: ModuleMigrationBackup) {
        synchronized(lock) {
            backups[backup.module to backup.runId] =
                backup.copy(records = backup.records.toList())
        }
    }

    override fun readJournal(module: BusinessModuleId): ModuleMigrationJournal? =
        synchronized(lock) { journals[module] }

    override fun writeJournal(journal: ModuleMigrationJournal) {
        synchronized(lock) { journals[journal.module] = journal }
    }

    override fun deleteRegenerableCache(module: BusinessModuleId): Int = synchronized(lock) {
        val key = module to MigrationNamespace.REGENERABLE_CACHE
        val count = namespaces[key]?.size ?: 0
        namespaces.remove(key)
        count
    }
}
