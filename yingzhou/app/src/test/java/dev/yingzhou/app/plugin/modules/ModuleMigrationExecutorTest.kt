package dev.yingzhou.app.plugin.modules

import org.junit.Assert.*
import org.junit.Test

// 线路F：迁移执行器单测（数据不丢/备份/回滚/幂等/断点续跑）。
// 全部跑内存参考存储；真实存储接线后须以同一套用例对真实实现再跑。
class ModuleMigrationExecutorTest {

    private class SimulatedCrash : Error("simulated process death")

    /** 记录操作顺序 + 注入失败的存储包装。 */
    private class FaultStore(
        val delegate: InMemoryModuleMigrationStore = InMemoryModuleMigrationStore(),
    ) : ModuleMigrationStore by delegate {
        val ops = mutableListOf<String>()
        var failStagingWrites = 0
        var failSwitches = 0
        var failClean = false

        override fun writeNamespaceAtomically(
            module: BusinessModuleId,
            namespace: MigrationNamespace,
            records: List<UserAssetRecord>,
        ) {
            ops += "write:$namespace"
            if (namespace == MigrationNamespace.STAGING && failStagingWrites > 0) {
                failStagingWrites--
                throw IllegalStateException("injected staging write failure")
            }
            delegate.writeNamespaceAtomically(module, namespace, records)
        }

        override fun writeBackup(backup: ModuleMigrationBackup) {
            ops += "backup"
            delegate.writeBackup(backup)
        }

        override fun switchPointerAtomically(
            module: BusinessModuleId,
            pointer: MigrationPointer,
        ) {
            ops += "switch:$pointer"
            if (failSwitches > 0) {
                failSwitches--
                throw IllegalStateException("injected switch failure")
            }
            delegate.switchPointerAtomically(module, pointer)
        }

        override fun deleteRegenerableCache(module: BusinessModuleId): Int {
            if (failClean) throw IllegalStateException("injected clean failure")
            return delegate.deleteRegenerableCache(module)
        }
    }

    private fun record(
        module: BusinessModuleId,
        id: String = "r1",
        collection: String = ModuleMigrationRules.requiredCollections(module).first(),
        work: String = "work-1",
        title: String = "示例",
        progress: String = "",
        updated: Long = 1L,
    ) = UserAssetRecord(
        id, collection,
        StableContentIdentity(module, "com.example.source", "src-1", work),
        title, progress, updated,
    )

    private fun seed(
        store: ModuleMigrationStore,
        module: BusinessModuleId,
        records: List<UserAssetRecord>,
    ) {
        store.writeNamespaceAtomically(module, MigrationNamespace.LEGACY, records)
        store.writeNamespaceAtomically(
            module, MigrationNamespace.REGENERABLE_CACHE,
            listOf(record(module, id = "cache-1", work = "cache")),
        )
    }

    private fun executor(store: ModuleMigrationStore) =
        ModuleMigrationExecutor(store) { 1_000L }

    // ---------- 快照编解码 ----------

    @Test fun codecRoundTripsEscapedFields() {
        val tricky = record(
            BusinessModuleId.READING, title = "标题|含\n换行\\反斜杠\r回车",
            progress = "chapter:1|2")
        val decoded = ModuleMigrationSnapshotCodec.decode(
            ModuleMigrationSnapshotCodec.encode(listOf(tricky)))
        assertEquals(listOf(tricky), decoded)
        assertEquals(
            emptyList<UserAssetRecord>(),
            ModuleMigrationSnapshotCodec.decode(""))
    }

    @Test fun checksumIsOrderIndependentAndContentSensitive() {
        val a = record(BusinessModuleId.LIVE, id = "a", work = "w1")
        val b = record(BusinessModuleId.LIVE, id = "b", work = "w2")
        assertEquals(
            ModuleMigrationSnapshotCodec.checksum(listOf(a, b)),
            ModuleMigrationSnapshotCodec.checksum(listOf(b, a)))
        assertNotEquals(
            ModuleMigrationSnapshotCodec.checksum(listOf(a)),
            ModuleMigrationSnapshotCodec.checksum(
                listOf(a.copy(progressRef = "pos:9"))))
    }

    // ---------- 四模块主流程 ----------

    @Test fun allFourModulesMigrateKeepingLegacyAndBackup() {
        for (module in BusinessModuleId.entries) {
            val store = FaultStore()
            val records = ModuleMigrationRules.requiredCollections(module)
                .mapIndexed { i, collection ->
                    record(module, id = "r$i", collection = collection,
                        work = "work-$i", progress = "pos:$i")
                }
            seed(store, module, records)
            val result = executor(store).execute(module, "run-1")
            assertEquals("$module", ModuleMigrationStatus.COMPLETED, result.status)
            assertEquals(MigrationPointer.NEW, store.readPointer(module))
            assertEquals(
                records.toSet(),
                store.readNamespace(module, MigrationNamespace.STAGING).toSet())
            // 旧空间与备份保留，缓存清掉。
            assertEquals(
                records.toSet(),
                store.readNamespace(module, MigrationNamespace.LEGACY).toSet())
            assertNotNull(store.readBackup(module, "run-1"))
            assertTrue(store.readNamespace(
                module, MigrationNamespace.REGENERABLE_CACHE).isEmpty())
            assertEquals(1, result.cleanedCacheCount)
            assertEquals(
                MigrationOutcome.COMPLETED, store.readJournal(module)?.outcome)
        }
    }

    @Test fun emptyModuleCompletes() {
        val store = FaultStore()
        seed(store, BusinessModuleId.MUSIC, emptyList())
        val result = executor(store).execute(BusinessModuleId.MUSIC, "run-1")
        assertEquals(ModuleMigrationStatus.COMPLETED, result.status)
        assertEquals(0, result.recordCount)
        assertEquals(MigrationPointer.NEW, store.readPointer(BusinessModuleId.MUSIC))
    }

    @Test fun incompleteIdentityAndProgressPreserved() {
        val store = FaultStore()
        val broken = UserAssetRecord(
            "r9", "reading.bookshelf",
            StableContentIdentity(BusinessModuleId.READING, "", "", ""),
            "身份不完整的旧书", "chapter:7", 3L)
        val normal = record(
            BusinessModuleId.READING, progress = "chapter:12@0.5")
        seed(store, BusinessModuleId.READING, listOf(broken, normal))
        val result = executor(store).execute(BusinessModuleId.READING, "run-1")
        assertEquals(ModuleMigrationStatus.COMPLETED, result.status)
        val staged = store.readNamespace(
            BusinessModuleId.READING, MigrationNamespace.STAGING)
        assertEquals(setOf(broken, normal), staged.toSet())
    }

    @Test fun duplicateIdentityDedupedKeepingProgress() {
        val store = FaultStore()
        val a = record(BusinessModuleId.SHORT_DRAMA, id = "a", updated = 5L)
        val b = record(
            BusinessModuleId.SHORT_DRAMA, id = "b",
            progress = "ep:8@120", updated = 1L)
        seed(store, BusinessModuleId.SHORT_DRAMA, listOf(a, b))
        val result = executor(store).execute(BusinessModuleId.SHORT_DRAMA, "run-1")
        assertEquals(ModuleMigrationStatus.COMPLETED, result.status)
        val staged = store.readNamespace(
            BusinessModuleId.SHORT_DRAMA, MigrationNamespace.STAGING)
        assertEquals(1, staged.size)
        assertEquals("ep:8@120", staged.single().progressRef)
    }

    @Test fun backupWrittenBeforeStagingAndSwitch() {
        val store = FaultStore()
        seed(store, BusinessModuleId.LIVE,
            listOf(record(BusinessModuleId.LIVE)))
        store.ops.clear()
        executor(store).execute(BusinessModuleId.LIVE, "run-1")
        val backupAt = store.ops.indexOf("backup")
        val stagingAt = store.ops.indexOf("write:STAGING")
        val switchAt = store.ops.indexOf("switch:NEW")
        assertTrue(backupAt in 0 until stagingAt)
        assertTrue(stagingAt < switchAt)
        // 迁移全程不写旧空间（seed 的那次不算，执行器 ops 里不应再出现）。
        assertEquals(0, store.ops.count { it == "write:LEGACY" })
    }

    // ---------- 幂等 ----------

    @Test fun rerunIsAlreadyMigratedAndDoesNotResurrectDeleted() {
        val store = FaultStore()
        val keep = record(BusinessModuleId.MUSIC, id = "keep", work = "w1")
        val deleted = record(BusinessModuleId.MUSIC, id = "del", work = "w2")
        seed(store, BusinessModuleId.MUSIC, listOf(keep, deleted))
        val exec = executor(store)
        assertEquals(
            ModuleMigrationStatus.COMPLETED,
            exec.execute(BusinessModuleId.MUSIC, "run-1").status)
        // 用户在新空间删掉一条后重跑（甚至换 runId）不得复活。
        store.writeNamespaceAtomically(
            BusinessModuleId.MUSIC, MigrationNamespace.STAGING, listOf(keep))
        val again = exec.execute(BusinessModuleId.MUSIC, "run-2")
        assertEquals(ModuleMigrationStatus.ALREADY_MIGRATED, again.status)
        assertEquals(
            listOf(keep),
            store.readNamespace(BusinessModuleId.MUSIC, MigrationNamespace.STAGING))
    }

    @Test fun sameModuleConcurrentRunIsBusyOtherModuleNot() {
        val store = FaultStore()
        seed(store, BusinessModuleId.LIVE, listOf(record(BusinessModuleId.LIVE)))
        seed(store, BusinessModuleId.MUSIC, listOf(record(BusinessModuleId.MUSIC)))
        val exec = executor(store)
        var nestedSame: ModuleMigrationResult? = null
        var nestedOther: ModuleMigrationResult? = null
        val result = exec.execute(BusinessModuleId.LIVE, "run-1", onPhase = { phase ->
            if (phase == MigrationPhase.PREVIEW) {
                nestedSame = exec.execute(BusinessModuleId.LIVE, "run-x")
                nestedOther = exec.execute(BusinessModuleId.MUSIC, "run-m")
            }
        })
        assertEquals(ModuleMigrationStatus.COMPLETED, result.status)
        assertEquals(ModuleMigrationStatus.BUSY, nestedSame?.status)
        assertEquals(ModuleMigrationStatus.COMPLETED, nestedOther?.status)
    }

    // ---------- 盘点拦截（未触碰数据）----------

    @Test fun wrongCollectionAbortsBeforeTouch() {
        val store = FaultStore()
        val bad = record(
            BusinessModuleId.LIVE, collection = "reading.bookshelf")
        seed(store, BusinessModuleId.LIVE, listOf(bad))
        val result = executor(store).execute(BusinessModuleId.LIVE, "run-1")
        assertEquals(ModuleMigrationStatus.ABORTED_BEFORE_TOUCH, result.status)
        assertEquals(MigrationPointer.LEGACY, store.readPointer(BusinessModuleId.LIVE))
        assertNull(store.readBackup(BusinessModuleId.LIVE, "run-1"))
        assertTrue(store.readNamespace(
            BusinessModuleId.LIVE, MigrationNamespace.STAGING).isEmpty())
        assertEquals(listOf(bad),
            store.readNamespace(BusinessModuleId.LIVE, MigrationNamespace.LEGACY))
    }

    @Test fun wrongModuleAndConflictingRecordIdAbort() {
        val store = FaultStore()
        seed(store, BusinessModuleId.MUSIC, listOf(
            record(BusinessModuleId.LIVE,
                collection = "music.playlists")))
        assertEquals(
            ModuleMigrationStatus.ABORTED_BEFORE_TOUCH,
            executor(store).execute(BusinessModuleId.MUSIC, "run-1").status)

        val store2 = FaultStore()
        seed(store2, BusinessModuleId.READING, listOf(
            record(BusinessModuleId.READING, id = "same", work = "w1"),
            record(BusinessModuleId.READING, id = "same", work = "w2"),
        ))
        assertEquals(
            ModuleMigrationStatus.ABORTED_BEFORE_TOUCH,
            executor(store2).execute(BusinessModuleId.READING, "run-1").status)
        assertEquals(
            MigrationPointer.LEGACY, store2.readPointer(BusinessModuleId.READING))
    }

    @Test fun pointerNewWithoutJournalAborts() {
        val store = FaultStore()
        seed(store, BusinessModuleId.LIVE, listOf(record(BusinessModuleId.LIVE)))
        store.switchPointerAtomically(BusinessModuleId.LIVE, MigrationPointer.NEW)
        val result = executor(store).execute(BusinessModuleId.LIVE, "run-1")
        assertEquals(ModuleMigrationStatus.ABORTED_BEFORE_TOUCH, result.status)
        assertEquals(MigrationPointer.NEW, store.readPointer(BusinessModuleId.LIVE))
    }

    // ---------- 切指针前失败/取消：回滚保旧 ----------

    @Test fun stagingWriteFailureRollsBackKeepingOld() {
        val store = FaultStore()
        val records = listOf(record(BusinessModuleId.LIVE))
        seed(store, BusinessModuleId.LIVE, records)
        store.failStagingWrites = 1
        val result = executor(store).execute(BusinessModuleId.LIVE, "run-1")
        assertEquals(ModuleMigrationStatus.ROLLED_BACK_KEEP_OLD, result.status)
        assertEquals(MigrationPointer.LEGACY, store.readPointer(BusinessModuleId.LIVE))
        assertEquals(records,
            store.readNamespace(BusinessModuleId.LIVE, MigrationNamespace.LEGACY))
        assertTrue(store.readNamespace(
            BusinessModuleId.LIVE, MigrationNamespace.STAGING).isEmpty())
        // 备份已建且保留，可供排查/重试。
        assertNotNull(store.readBackup(BusinessModuleId.LIVE, "run-1"))
    }

    @Test fun verifyFailureRollsBackKeepingOld() {
        val store = FaultStore()
        val records = listOf(record(BusinessModuleId.MUSIC, progress = "pos:1"))
        seed(store, BusinessModuleId.MUSIC, records)
        val result = executor(store).execute(
            BusinessModuleId.MUSIC, "run-1", onPhase = { phase ->
                if (phase == MigrationPhase.VERIFY) {
                    // 模拟暂存被写坏：进度丢了。
                    store.delegate.writeNamespaceAtomically(
                        BusinessModuleId.MUSIC, MigrationNamespace.STAGING,
                        records.map { it.copy(progressRef = "") })
                }
            })
        assertEquals(ModuleMigrationStatus.ROLLED_BACK_KEEP_OLD, result.status)
        assertEquals(MigrationPointer.LEGACY, store.readPointer(BusinessModuleId.MUSIC))
        assertEquals(records,
            store.readNamespace(BusinessModuleId.MUSIC, MigrationNamespace.LEGACY))
    }

    @Test fun switchFailureRollsBackKeepingOld() {
        val store = FaultStore()
        val records = listOf(record(BusinessModuleId.SHORT_DRAMA))
        seed(store, BusinessModuleId.SHORT_DRAMA, records)
        store.failSwitches = 1
        val result = executor(store).execute(BusinessModuleId.SHORT_DRAMA, "run-1")
        assertEquals(ModuleMigrationStatus.ROLLED_BACK_KEEP_OLD, result.status)
        assertEquals(
            MigrationPointer.LEGACY, store.readPointer(BusinessModuleId.SHORT_DRAMA))
        assertEquals(records, store.readNamespace(
            BusinessModuleId.SHORT_DRAMA, MigrationNamespace.LEGACY))
    }

    @Test fun cancelBeforeSwitchKeepsOldAndRetryWithNewRunSucceeds() {
        val store = FaultStore()
        val records = listOf(record(BusinessModuleId.READING))
        seed(store, BusinessModuleId.READING, records)
        val exec = executor(store)
        val cancelled = exec.execute(
            BusinessModuleId.READING, "run-1", isCancelled = { true })
        assertEquals(ModuleMigrationStatus.ROLLED_BACK_KEEP_OLD, cancelled.status)
        assertEquals(
            MigrationPointer.LEGACY, store.readPointer(BusinessModuleId.READING))
        assertEquals(records, store.readNamespace(
            BusinessModuleId.READING, MigrationNamespace.LEGACY))
        assertEquals(
            ModuleMigrationStatus.COMPLETED,
            exec.execute(BusinessModuleId.READING, "run-2").status)
    }

    @Test fun corruptExistingBackupAbortsWithoutOverwriting() {
        val store = FaultStore()
        val records = listOf(record(BusinessModuleId.LIVE))
        seed(store, BusinessModuleId.LIVE, records)
        val corrupt = ModuleMigrationBackup(
            BusinessModuleId.LIVE, "run-1", emptyList(), "deadbeef", 1L)
        store.delegate.writeBackup(corrupt)
        val result = executor(store).execute(BusinessModuleId.LIVE, "run-1")
        assertEquals(ModuleMigrationStatus.ROLLED_BACK_KEEP_OLD, result.status)
        assertEquals(corrupt, store.readBackup(BusinessModuleId.LIVE, "run-1"))
        assertEquals(MigrationPointer.LEGACY, store.readPointer(BusinessModuleId.LIVE))
        assertTrue(store.readNamespace(
            BusinessModuleId.LIVE, MigrationNamespace.STAGING).isEmpty())
    }

    // ---------- 切指针后：观察/恢复 ----------

    @Test fun observeFailureRestoresFromBackup() {
        val store = FaultStore()
        val records = listOf(
            record(BusinessModuleId.READING, id = "a", work = "w1",
                progress = "chapter:3"),
            record(BusinessModuleId.READING, id = "b", work = "w2"),
        )
        seed(store, BusinessModuleId.READING, records)
        val result = executor(store).execute(
            BusinessModuleId.READING, "run-1", onPhase = { phase ->
                if (phase == MigrationPhase.OBSERVE) {
                    // 模拟切指针后新空间丢了一条。
                    store.delegate.writeNamespaceAtomically(
                        BusinessModuleId.READING, MigrationNamespace.STAGING,
                        records.take(1))
                }
            })
        assertEquals(ModuleMigrationStatus.RESTORED_FROM_BACKUP, result.status)
        assertEquals(
            MigrationPointer.LEGACY, store.readPointer(BusinessModuleId.READING))
        assertEquals(records.toSet(), store.readNamespace(
            BusinessModuleId.READING, MigrationNamespace.LEGACY).toSet())
    }

    @Test fun observeAllowsUserAdditions() {
        val store = FaultStore()
        val records = listOf(record(BusinessModuleId.MUSIC, id = "a", work = "w1"))
        val added = record(BusinessModuleId.MUSIC, id = "new", work = "w9")
        seed(store, BusinessModuleId.MUSIC, records)
        val result = executor(store).execute(
            BusinessModuleId.MUSIC, "run-1", onPhase = { phase ->
                if (phase == MigrationPhase.OBSERVE) {
                    store.delegate.writeNamespaceAtomically(
                        BusinessModuleId.MUSIC, MigrationNamespace.STAGING,
                        records + added)
                }
            })
        assertEquals(ModuleMigrationStatus.COMPLETED, result.status)
        assertEquals((records + added).toSet(), store.readNamespace(
            BusinessModuleId.MUSIC, MigrationNamespace.STAGING).toSet())
    }

    @Test fun corruptBackupOnRestoreKeepsCurrentData() {
        val store = FaultStore()
        val records = listOf(record(BusinessModuleId.LIVE, id = "a", work = "w1"))
        seed(store, BusinessModuleId.LIVE, records)
        val result = executor(store).execute(
            BusinessModuleId.LIVE, "run-1", onPhase = { phase ->
                if (phase == MigrationPhase.OBSERVE) {
                    store.delegate.writeNamespaceAtomically(
                        BusinessModuleId.LIVE, MigrationNamespace.STAGING,
                        emptyList())
                    store.delegate.writeBackup(ModuleMigrationBackup(
                        BusinessModuleId.LIVE, "run-1", emptyList(), "bad", 1L))
                }
            })
        assertEquals(ModuleMigrationStatus.RESTORE_FAILED, result.status)
        // 什么都不覆盖：指针仍在新空间，旧空间原样。
        assertEquals(MigrationPointer.NEW, store.readPointer(BusinessModuleId.LIVE))
        assertEquals(records,
            store.readNamespace(BusinessModuleId.LIVE, MigrationNamespace.LEGACY))
    }

    @Test fun cleanFailureDoesNotRollBackCompletedMigration() {
        val store = FaultStore()
        seed(store, BusinessModuleId.MUSIC, listOf(record(BusinessModuleId.MUSIC)))
        store.failClean = true
        val result = executor(store).execute(BusinessModuleId.MUSIC, "run-1")
        assertEquals(ModuleMigrationStatus.COMPLETED, result.status)
        assertEquals(0, result.cleanedCacheCount)
        assertEquals(MigrationPointer.NEW, store.readPointer(BusinessModuleId.MUSIC))
    }

    // ---------- 断点续跑 ----------

    @Test fun crashBeforeWriteThenResumeCompletesWithoutDuplicates() {
        val store = FaultStore()
        val records = listOf(
            record(BusinessModuleId.LIVE, id = "a", work = "w1"),
            record(BusinessModuleId.LIVE, id = "b", work = "w2"),
        )
        seed(store, BusinessModuleId.LIVE, records)
        val exec = executor(store)
        try {
            exec.execute(BusinessModuleId.LIVE, "run-1", onPhase = { phase ->
                if (phase == MigrationPhase.WRITE_NEW) throw SimulatedCrash()
            })
            fail("应抛出模拟崩溃")
        } catch (expected: SimulatedCrash) {
            // 进程被杀：日志停在进行中，指针未动。
        }
        assertEquals(MigrationPointer.LEGACY, store.readPointer(BusinessModuleId.LIVE))
        assertEquals(
            MigrationOutcome.IN_PROGRESS, store.readJournal(BusinessModuleId.LIVE)?.outcome)
        val resumed = exec.resume(BusinessModuleId.LIVE)
        assertEquals(ModuleMigrationStatus.COMPLETED, resumed.status)
        assertEquals(records.toSet(), store.readNamespace(
            BusinessModuleId.LIVE, MigrationNamespace.STAGING).toSet())
    }

    @Test fun crashAfterSwitchThenResumeCompletes() {
        val store = FaultStore()
        val records = listOf(record(BusinessModuleId.READING, progress = "chapter:9"))
        seed(store, BusinessModuleId.READING, records)
        val exec = executor(store)
        try {
            exec.execute(BusinessModuleId.READING, "run-1", onPhase = { phase ->
                if (phase == MigrationPhase.OBSERVE) throw SimulatedCrash()
            })
            fail("应抛出模拟崩溃")
        } catch (expected: SimulatedCrash) {
        }
        assertEquals(MigrationPointer.NEW, store.readPointer(BusinessModuleId.READING))
        val resumed = exec.resume(BusinessModuleId.READING)
        assertEquals(ModuleMigrationStatus.COMPLETED, resumed.status)
        assertEquals(records, store.readNamespace(
            BusinessModuleId.READING, MigrationNamespace.STAGING))
    }

    @Test fun sourceChangedBeforeResumeKeepsOldAndAborts() {
        val store = FaultStore()
        val records = listOf(record(BusinessModuleId.MUSIC, id = "a", work = "w1"))
        seed(store, BusinessModuleId.MUSIC, records)
        val exec = executor(store)
        try {
            exec.execute(BusinessModuleId.MUSIC, "run-1", onPhase = { phase ->
                if (phase == MigrationPhase.WRITE_NEW) throw SimulatedCrash()
            })
            fail("应抛出模拟崩溃")
        } catch (expected: SimulatedCrash) {
        }
        // 崩溃期间旧数据被改：旧备份失效，续跑必须停下保旧而不是硬迁。
        val changed = records + record(BusinessModuleId.MUSIC, id = "b", work = "w2")
        store.delegate.writeNamespaceAtomically(
            BusinessModuleId.MUSIC, MigrationNamespace.LEGACY, changed)
        val resumed = exec.resume(BusinessModuleId.MUSIC)
        assertEquals(ModuleMigrationStatus.ROLLED_BACK_KEEP_OLD, resumed.status)
        assertEquals(MigrationPointer.LEGACY, store.readPointer(BusinessModuleId.MUSIC))
        assertEquals(changed,
            store.readNamespace(BusinessModuleId.MUSIC, MigrationNamespace.LEGACY))
        // 新开一轮可把变化后的数据完整迁过去。
        assertEquals(
            ModuleMigrationStatus.COMPLETED,
            exec.execute(BusinessModuleId.MUSIC, "run-2").status)
        assertEquals(changed.toSet(), store.readNamespace(
            BusinessModuleId.MUSIC, MigrationNamespace.STAGING).toSet())
    }

    @Test fun resumeWithoutJournalDoesNotStartMigration() {
        val store = FaultStore()
        seed(store, BusinessModuleId.LIVE, listOf(record(BusinessModuleId.LIVE)))
        val result = executor(store).resume(BusinessModuleId.LIVE)
        assertEquals(ModuleMigrationStatus.ABORTED_BEFORE_TOUCH, result.status)
        assertEquals(MigrationPointer.LEGACY, store.readPointer(BusinessModuleId.LIVE))
        assertNull(store.readBackup(BusinessModuleId.LIVE, "run-1"))
    }

    @Test fun resumeAfterRollbackDoesNotReopen() {
        val store = FaultStore()
        seed(store, BusinessModuleId.LIVE, listOf(record(BusinessModuleId.LIVE)))
        val exec = executor(store)
        exec.execute(BusinessModuleId.LIVE, "run-1", isCancelled = { true })
        val result = exec.resume(BusinessModuleId.LIVE)
        assertEquals(ModuleMigrationStatus.ABORTED_BEFORE_TOUCH, result.status)
        assertEquals(MigrationPointer.LEGACY, store.readPointer(BusinessModuleId.LIVE))
    }
}
