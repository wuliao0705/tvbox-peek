package dev.yingzhou.app.plugin.modules

// 作者：无聊
// 线路F：直播/音乐/短剧/阅读四模块拆分迁移执行器（未接线）。
// 依据：第一批报告未接线项「迁移执行器未真实落盘」；路D 规则层
// ModuleDataMigration（状态机/幂等合并/核对门禁）+ ModuleSplitSequence
// 顺序。本文件把规则真正执行到 ModuleMigrationStore 契约上：
// 盘点→预览→备份(读回校验)→写暂存→核对→切指针→观察→只清可再生缓存。
//
// 数据不丢保证（依赖存储契约的单步原子性，见 ModuleMigrationStore）：
// - 切指针前旧空间一字不写，任何失败/取消=丢弃暂存、继续读旧数据；
// - 切指针后观察核对失败=先复核备份校验和，再从备份恢复旧空间并切回指针，
//   备份也坏了则什么都不覆盖、如实报 RESTORE_FAILED，保住当前数据；
// - 每阶段先落日志（write-ahead），进程被杀后 resume 按日志续跑，
//   暂存整表替换+幂等合并保证重跑不重复、不复活用户已删记录
//   （已完成迁移直接 ALREADY_MIGRATED，不再拿旧空间覆盖新空间）；
// - 清理只删可再生缓存，旧空间与备份在迁移完成后仍保留（保留期另行拍板）。
//
// 未接线：真实存储实现、旧数据盘点来源（Archive/旧阅读/收藏等真实表）、
// 插件中心触发入口与进度 UI 均未接；不得声称四模块数据已迁移。

enum class ModuleMigrationStatus {
    /** 全流程走完，指针已切新空间，观察核对通过。 */
    COMPLETED,

    /** 该模块此前已完成迁移：直接返回，不重写、不复活已删记录（幂等）。 */
    ALREADY_MIGRATED,

    /** 切指针前失败/取消：旧指针未动，暂存已丢弃，用户继续用旧数据。 */
    ROLLED_BACK_KEEP_OLD,

    /** 切指针后观察失败，已从校验通过的备份恢复旧空间并切回指针。 */
    RESTORED_FROM_BACKUP,

    /** 切指针后出问题且备份校验不过：未覆盖任何数据，需人工处理。 */
    RESTORE_FAILED,

    /**
     * 观察期口径：期望迁入的每条记录都还在（完整身份按去重键、
     * 不完整身份按 recordId），且有进度的进度不丢；观察期用户新增
     * 记录不算核对失败（与切指针前的严格等量核对区分）。
     */
    private fun containsAllMigrated(
        expected: List<UserAssetRecord>,
        active: List<UserAssetRecord>,
    ): Boolean {
        fun keyOf(r: UserAssetRecord): String =
            if (r.identity.isComplete) r.identity.dedupeKey(r.collection)
            else "record|${r.recordId}"
        val activeByKey = active.associateBy { keyOf(it) }
        return expected.all { want ->
            val got = activeByKey[keyOf(want)] ?: return@all false
            want.progressRef.isBlank() || got.progressRef.isNotBlank()
        }
    }

    /** 盘点校验不过（模块/集合对不上等）：备份与暂存都没写，数据未触碰。 */
    ABORTED_BEFORE_TOUCH,

    /** 同模块已有迁移在跑：单飞拒绝，不并发写同一数据空间。 */
    BUSY,
}

data class ModuleMigrationResult(
    val module: BusinessModuleId,
    val runId: String,
    val status: ModuleMigrationStatus,
    val phase: MigrationPhase,
    val recordCount: Int = 0,
    val backupChecksum: String = "",
    val cleanedCacheCount: Int = 0,
    val detail: String = "",
)

class ModuleMigrationExecutor(
    private val store: ModuleMigrationStore,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private val running = mutableSetOf<BusinessModuleId>()
    private val runningLock = Any()

    /**
     * 执行（或续跑）某模块迁移。已有未完成日志时忽略传入 runId、
     * 按日志里的 runId 续跑，避免两个 run 交错写同一空间。
     * [isCancelled] 只在切指针前生效；切指针后由观察核对决定完成或恢复，
     * 不因取消把已切换数据硬拽回去。
     * [onPhase] 每阶段动作前回调（进度 UI/测试注入点）；抛 Exception 走
     * 失败回滚，抛 Error 视为进程被杀、原样上抛留日志待续跑。
     */
    fun execute(
        module: BusinessModuleId,
        runId: String,
        isCancelled: () -> Boolean = { false },
        onPhase: (MigrationPhase) -> Unit = {},
    ): ModuleMigrationResult {
        synchronized(runningLock) {
            if (!running.add(module)) {
                return ModuleMigrationResult(
                    module, runId, ModuleMigrationStatus.BUSY,
                    store.readJournal(module)?.phase ?: MigrationPhase.INVENTORY,
                    detail = "该模块迁移正在进行，未重复启动",
                )
            }
        }
        try {
            return executeLocked(module, runId, isCancelled, onPhase)
        } finally {
            synchronized(runningLock) { running.remove(module) }
        }
    }

    /** 断点续跑入口：无未完成日志时等价于报已完成/未开始，不擅自新开迁移。 */
    fun resume(
        module: BusinessModuleId,
        isCancelled: () -> Boolean = { false },
        onPhase: (MigrationPhase) -> Unit = {},
    ): ModuleMigrationResult {
        val journal = store.readJournal(module)
            ?: return ModuleMigrationResult(
                module, "", ModuleMigrationStatus.ABORTED_BEFORE_TOUCH,
                MigrationPhase.INVENTORY, detail = "没有未完成的迁移日志，未擅自新开迁移",
            )
        if (journal.outcome == MigrationOutcome.COMPLETED) {
            return ModuleMigrationResult(
                module, journal.runId, ModuleMigrationStatus.ALREADY_MIGRATED,
                journal.phase, journal.recordCount, journal.backupChecksum,
                detail = "迁移此前已完成",
            )
        }
        if (journal.outcome != MigrationOutcome.IN_PROGRESS) {
            return ModuleMigrationResult(
                module, journal.runId, ModuleMigrationStatus.ABORTED_BEFORE_TOUCH,
                journal.phase, journal.recordCount, journal.backupChecksum,
                detail = "上次迁移已结束（${journal.outcome}），续跑不重开；需重试请新开 runId",
            )
        }
        return execute(module, journal.runId, isCancelled, onPhase)
    }

    private fun executeLocked(
        module: BusinessModuleId,
        requestedRunId: String,
        isCancelled: () -> Boolean,
        onPhase: (MigrationPhase) -> Unit,
    ): ModuleMigrationResult {
        val prior = store.readJournal(module)
        val pointerAtStart = store.readPointer(module)

        // 幂等：已完成且指针在新空间，绝不拿旧空间再覆盖（防复活已删记录）。
        if (prior?.outcome == MigrationOutcome.COMPLETED &&
            pointerAtStart == MigrationPointer.NEW
        ) {
            return ModuleMigrationResult(
                module, prior.runId, ModuleMigrationStatus.ALREADY_MIGRATED,
                prior.phase, prior.recordCount, prior.backupChecksum,
                detail = "迁移此前已完成，未重复执行",
            )
        }
        // 指针在新空间却没有进行中/已完成日志：状态不一致，不猜、不覆盖。
        if (pointerAtStart == MigrationPointer.NEW &&
            prior?.outcome != MigrationOutcome.IN_PROGRESS
        ) {
            return ModuleMigrationResult(
                module, requestedRunId, ModuleMigrationStatus.ABORTED_BEFORE_TOUCH,
                prior?.phase ?: MigrationPhase.INVENTORY,
                detail = "读取指针已在新空间但无对应迁移日志，状态不一致，未触碰数据",
            )
        }

        val priorInProgress =
            prior?.takeIf { it.outcome == MigrationOutcome.IN_PROGRESS }
        val resuming = priorInProgress != null
        val runId = priorInProgress?.runId ?: requestedRunId
        var phase = priorInProgress?.phase ?: MigrationPhase.INVENTORY
        var sourceChecksum = priorInProgress?.sourceChecksum ?: ""
        var backupChecksum = priorInProgress?.backupChecksum ?: ""
        var expectedChecksum = priorInProgress?.expectedChecksum ?: ""
        var recordCount = priorInProgress?.recordCount ?: 0

        fun journal(outcome: MigrationOutcome, detail: String = "") {
            store.writeJournal(
                ModuleMigrationJournal(
                    module = module, runId = runId, phase = phase, outcome = outcome,
                    sourceChecksum = sourceChecksum, backupChecksum = backupChecksum,
                    expectedChecksum = expectedChecksum, recordCount = recordCount,
                    updatedAtEpochMs = nowMs(), detail = detail,
                ),
            )
        }

        fun result(status: ModuleMigrationStatus, detail: String, cleaned: Int = 0) =
            ModuleMigrationResult(
                module, runId, status, phase, recordCount, backupChecksum, cleaned, detail,
            )

        // 切指针前回滚：丢弃暂存、指针不动、旧空间原样。
        fun rollbackKeepOld(detail: String): ModuleMigrationResult {
            runCatching {
                store.writeNamespaceAtomically(module, MigrationNamespace.STAGING, emptyList())
            }
            journal(MigrationOutcome.ROLLED_BACK_KEEP_OLD, detail)
            return result(ModuleMigrationStatus.ROLLED_BACK_KEEP_OLD, detail)
        }

        // 切指针后恢复：备份校验通过才覆盖旧空间并切回；校验不过什么都不动。
        fun restoreFromBackup(detail: String): ModuleMigrationResult {
            val backup = store.readBackup(module, runId)
            if (backup == null || backup.checksum != backupChecksum ||
                ModuleMigrationSnapshotCodec.checksum(backup.records) != backup.checksum
            ) {
                journal(MigrationOutcome.RESTORE_FROM_BACKUP, "$detail；备份校验不过，未覆盖当前数据")
                return result(
                    ModuleMigrationStatus.RESTORE_FAILED,
                    "$detail；备份校验不过，未覆盖当前数据，需人工处理",
                )
            }
            store.writeNamespaceAtomically(
                module, MigrationNamespace.LEGACY, backup.records)
            store.switchPointerAtomically(module, MigrationPointer.LEGACY)
            journal(MigrationOutcome.RESTORE_FROM_BACKUP, detail)
            return result(ModuleMigrationStatus.RESTORED_FROM_BACKUP, detail)
        }

        try {
            // ---- 盘点（只读）+ 预览校验：不过关在写任何东西之前停下 ----
            phase = MigrationPhase.INVENTORY
            onPhase(phase)
            val source = store.readNamespace(module, MigrationNamespace.LEGACY)
            val inventoryIssues = inventoryIssues(module, source)
            if (inventoryIssues.isNotEmpty()) {
                journal(MigrationOutcome.ROLLED_BACK_KEEP_OLD, inventoryIssues.joinToString("；"))
                return result(
                    ModuleMigrationStatus.ABORTED_BEFORE_TOUCH,
                    inventoryIssues.joinToString("；"),
                )
            }
            val currentSourceChecksum = ModuleMigrationSnapshotCodec.checksum(source)
            if (resuming && sourceChecksum.isNotEmpty() &&
                sourceChecksum != currentSourceChecksum &&
                pointerAtStart == MigrationPointer.LEGACY
            ) {
                // 续跑时源数据变了：旧备份已对不上，停下保旧，换新 runId 重来。
                return rollbackKeepOld("续跑时旧数据已变化，旧备份失效；已保旧数据，请新开迁移")
            }
            sourceChecksum = currentSourceChecksum
            val expected = ModuleMigrationRules.mergeAssets(emptyList(), source)
            expectedChecksum = ModuleMigrationSnapshotCodec.checksum(expected)
            recordCount = expected.size
            journal(MigrationOutcome.IN_PROGRESS)

            phase = MigrationPhase.PREVIEW
            onPhase(phase)
            if (!ModuleMigrationRules.verifyPassed(source, expected)) {
                return rollbackKeepOld("迁移预览核对不过（数量/身份/进度对不上），已保旧数据")
            }
            journal(MigrationOutcome.IN_PROGRESS)
            if (isCancelled()) return rollbackKeepOld("用户取消，旧数据未动")

            // ---- 备份：先备份后写入；已有备份只复核、绝不覆盖冒充 ----
            phase = MigrationPhase.BACKUP
            onPhase(phase)
            val existingBackup = store.readBackup(module, runId)
            if (existingBackup != null) {
                val ok = existingBackup.checksum == sourceChecksum &&
                    ModuleMigrationSnapshotCodec.checksum(existingBackup.records) ==
                    existingBackup.checksum
                if (!ok) {
                    return rollbackKeepOld("已有备份校验不过，未覆盖备份、未触碰旧数据，请新开迁移")
                }
                backupChecksum = existingBackup.checksum
            } else {
                val backup = ModuleMigrationBackup(
                    module = module, runId = runId, records = source,
                    checksum = sourceChecksum, createdAtEpochMs = nowMs(),
                )
                store.writeBackup(backup)
                val readBack = store.readBackup(module, runId)
                if (readBack == null ||
                    ModuleMigrationSnapshotCodec.checksum(readBack.records) != sourceChecksum
                ) {
                    return rollbackKeepOld("备份写入后读回校验不过，未进入写入阶段，旧数据未动")
                }
                backupChecksum = sourceChecksum
            }
            journal(MigrationOutcome.IN_PROGRESS)
            if (isCancelled()) return rollbackKeepOld("用户取消，备份保留，旧数据未动")

            // ---- 写暂存（整表原子替换，重跑幂等；已切指针续跑时不重写）----
            phase = MigrationPhase.WRITE_NEW
            onPhase(phase)
            if (store.readPointer(module) == MigrationPointer.LEGACY) {
                store.writeNamespaceAtomically(module, MigrationNamespace.STAGING, expected)
            }
            journal(MigrationOutcome.IN_PROGRESS)
            if (store.readPointer(module) == MigrationPointer.LEGACY && isCancelled()) {
                return rollbackKeepOld("用户取消，暂存已丢弃，旧数据未动")
            }

            // ---- 核对：数量/身份/进度 + 校验和全对上才许切指针 ----
            phase = MigrationPhase.VERIFY
            onPhase(phase)
            val staged = store.readNamespace(module, MigrationNamespace.STAGING)
            val stagedOk = if (store.readPointer(module) == MigrationPointer.NEW) {
                // 已切指针续跑：新空间可能已有用户新增，只要求源记录一条不少。
                containsAllMigrated(expected, staged)
            } else {
                ModuleMigrationRules.verifyPassed(source, staged) &&
                    ModuleMigrationSnapshotCodec.checksum(staged) == expectedChecksum
            }
            if (!stagedOk) {
                return if (store.readPointer(module) == MigrationPointer.NEW) {
                    restoreFromBackup("切指针后核对不过")
                } else {
                    rollbackKeepOld("暂存核对不过（数量/身份/进度/校验和对不上），已保旧数据")
                }
            }
            journal(MigrationOutcome.IN_PROGRESS)

            // ---- 切指针：先落意图日志，再原子切换（唯一改变用户所见的动作）----
            phase = MigrationPhase.SWITCH_POINTER
            onPhase(phase)
            journal(MigrationOutcome.IN_PROGRESS)
            if (store.readPointer(module) == MigrationPointer.LEGACY) {
                if (isCancelled()) return rollbackKeepOld("用户取消，未切指针，旧数据未动")
                store.switchPointerAtomically(module, MigrationPointer.NEW)
            }

            // ---- 观察：按指针读回新空间复核；允许观察期新增记录，
            //      但源记录与进度一条不许少----
            phase = MigrationPhase.OBSERVE
            onPhase(phase)
            journal(MigrationOutcome.IN_PROGRESS)
            val active = store.readNamespace(module, MigrationNamespace.STAGING)
            if (!containsAllMigrated(expected, active)) {
                return restoreFromBackup("观察期核对不过，已从备份恢复")
            }

            // ---- 清理：只删可再生缓存；旧空间与备份保留 ----
            phase = MigrationPhase.CLEAN_REGENERABLE
            onPhase(phase)
            // 清缓存失败不回滚已验证的迁移：缓存可再生，下次再清。
            val cleaned = runCatching { store.deleteRegenerableCache(module) }
                .getOrDefault(0)
            journal(MigrationOutcome.COMPLETED, "迁移完成，旧空间与备份保留")
            return result(ModuleMigrationStatus.COMPLETED, "迁移完成", cleaned)
        } catch (e: Exception) {
            // Error 不在此捕获：视为进程被杀，日志已落盘，resume 续跑。
            val detail = "迁移失败（${e.javaClass.simpleName}），" +
                if (store.readPointer(module) == MigrationPointer.NEW) "尝试从备份恢复"
                else "已保旧数据"
            return if (store.readPointer(module) == MigrationPointer.NEW) {
                restoreFromBackup(detail)
            } else {
                rollbackKeepOld(detail)
            }
        }
    }

    /**
     * 观察期口径：期望迁入的每条记录都还在（完整身份按去重键、
     * 不完整身份按 recordId），且有进度的进度不丢；观察期用户新增
     * 记录不算核对失败（与切指针前的严格等量核对区分）。
     */
    private fun containsAllMigrated(
        expected: List<UserAssetRecord>,
        active: List<UserAssetRecord>,
    ): Boolean {
        fun keyOf(r: UserAssetRecord): String =
            if (r.identity.isComplete) r.identity.dedupeKey(r.collection)
            else "record|${r.recordId}"
        val activeByKey = active.associateBy { keyOf(it) }
        return expected.all { want ->
            val got = activeByKey[keyOf(want)] ?: return@all false
            want.progressRef.isBlank() || got.progressRef.isNotBlank()
        }
    }

    /** 盘点校验：模块/集合必须与描述符对账，记录 id 不许空白或一 id 多身份。 */
    private fun inventoryIssues(
        module: BusinessModuleId,
        source: List<UserAssetRecord>,
    ): List<String> {
        val issues = mutableListOf<String>()
        val required = ModuleMigrationRules.requiredCollections(module).toSet()
        val wrongModule = source.count { it.identity.module != module }
        if (wrongModule > 0) issues += "$wrongModule 条记录模块标识与 $module 对不上"
        val wrongCollection = source.filter { it.collection !in required }
            .map { it.collection }.distinct()
        if (wrongCollection.isNotEmpty()) {
            issues += "集合不在该模块迁移清单内: ${wrongCollection.joinToString()}"
        }
        val blankIds = source.count { it.recordId.isBlank() }
        if (blankIds > 0) issues += "$blankIds 条记录缺本地稳定 id"
        val conflictingIds = source.groupBy { it.recordId }
            .count { (_, records) ->
                records.map { it.collection to it.identity }.distinct().size > 1
            }
        if (conflictingIds > 0) issues += "$conflictingIds 个记录 id 对应多个身份，禁止自动合并"
        return issues
    }
}
