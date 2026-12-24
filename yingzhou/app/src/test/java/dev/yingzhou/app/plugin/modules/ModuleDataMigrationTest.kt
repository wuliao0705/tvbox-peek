package dev.yingzhou.app.plugin.modules

import org.junit.Assert.*
import org.junit.Test

// P0-5 路D：数据迁移规则单测（稳定身份/先备份后切换/失败回滚/幂等）。
class ModuleDataMigrationTest {

    private fun identity(
        module: BusinessModuleId = BusinessModuleId.READING,
        work: String = "book-1",
    ) = StableContentIdentity(module, "com.example.source", "src-1", work)

    private fun record(
        id: String = "r1", collection: String = "reading.bookshelf",
        work: String = "book-1", title: String = "示例书",
        progress: String = "", updated: Long = 1L,
        module: BusinessModuleId = BusinessModuleId.READING,
    ) = UserAssetRecord(id, collection, identity(module, work), title, progress, updated)

    @Test fun requiredCollectionsCoverFourModulesAssets() {
        assertTrue(ModuleMigrationRules.requiredCollections(BusinessModuleId.READING)
            .containsAll(listOf("reading.bookshelf", "reading.progress", "reading.bookmarks")))
        assertTrue("live.favorite_channels" in
            ModuleMigrationRules.requiredCollections(BusinessModuleId.LIVE))
        assertTrue(ModuleMigrationRules.requiredCollections(BusinessModuleId.MUSIC)
            .containsAll(listOf("music.playlists", "music.favorites")))
        assertTrue("drama.watch_history" in
            ModuleMigrationRules.requiredCollections(BusinessModuleId.SHORT_DRAMA))
    }

    @Test fun mergeIsIdempotent() {
        val source = listOf(record(), record(id = "r2", work = "book-2"))
        val once = ModuleMigrationRules.mergeAssets(emptyList(), source)
        val twice = ModuleMigrationRules.mergeAssets(once, source)
        assertEquals(2, once.size)
        assertEquals(once, twice)
    }

    @Test fun sameTitleDifferentIdentityNotMerged() {
        val a = record(id = "r1", work = "book-1", title = "同名书")
        val b = record(id = "r2", work = "book-2", title = "同名书")
        assertEquals(2, ModuleMigrationRules.mergeAssets(listOf(a), listOf(b)).size)
    }

    @Test fun mergePreservesProgress() {
        val shelf = record(progress = "", updated = 5L)
        val withProgress = record(progress = "chapter:12@0.5", updated = 1L)
        val merged = ModuleMigrationRules.mergeAssets(listOf(shelf), listOf(withProgress))
        assertEquals(1, merged.size)
        assertEquals("chapter:12@0.5", merged.single().progressRef)
        assertEquals("r1", merged.single().recordId)
    }

    @Test fun incompleteIdentityKeptNotDropped() {
        val broken = UserAssetRecord(
            "r9", "reading.bookshelf",
            StableContentIdentity(BusinessModuleId.READING, "", "", ""),
            "身份不完整的旧书")
        val merged = ModuleMigrationRules.mergeAssets(emptyList(), listOf(broken))
        assertEquals(listOf(broken), merged)
        // 重跑仍一份（按 recordId 去重）。
        assertEquals(1, ModuleMigrationRules.mergeAssets(merged, listOf(broken)).size)
    }

    @Test fun cannotWriteOrSwitchBeforeBackup() {
        val run = ModuleMigrationRun(BusinessModuleId.LIVE)
            .copy(phase = MigrationPhase.BACKUP)
        assertFalse(run.canAdvanceTo(MigrationPhase.WRITE_NEW))
        val backed = run.copy(backupCreated = true)
        assertTrue(backed.canAdvanceTo(MigrationPhase.WRITE_NEW))
    }

    @Test fun cannotSwitchBeforeVerifyPassed() {
        val run = ModuleMigrationRun(
            BusinessModuleId.MUSIC, phase = MigrationPhase.VERIFY,
            backupCreated = true, verifyPassed = false)
        assertFalse(run.canAdvanceTo(MigrationPhase.SWITCH_POINTER))
        assertTrue(run.copy(verifyPassed = true)
            .canAdvanceTo(MigrationPhase.SWITCH_POINTER))
    }

    @Test fun cannotSkipPhases() {
        val run = ModuleMigrationRun(BusinessModuleId.SHORT_DRAMA)
        assertFalse(run.canAdvanceTo(MigrationPhase.BACKUP))
        assertTrue(run.canAdvanceTo(MigrationPhase.PREVIEW))
        assertNull(run.advanceTo(MigrationPhase.SWITCH_POINTER))
    }

    @Test fun failureBeforeSwitchRollsBackKeepingOld() {
        val run = ModuleMigrationRun(
            BusinessModuleId.READING, phase = MigrationPhase.WRITE_NEW,
            backupCreated = true, pointerSwitched = false)
        assertEquals(MigrationOutcome.ROLLED_BACK_KEEP_OLD,
            run.onFailureOrCancel().outcome)
    }

    @Test fun failureAfterSwitchRestoresFromBackup() {
        val run = ModuleMigrationRun(
            BusinessModuleId.READING, phase = MigrationPhase.OBSERVE,
            backupCreated = true, verifyPassed = true, pointerSwitched = true)
        assertEquals(MigrationOutcome.RESTORE_FROM_BACKUP,
            run.onFailureOrCancel().outcome)
    }

    @Test fun completeOnlyAfterObserveAndClean() {
        val early = ModuleMigrationRun(
            BusinessModuleId.LIVE, phase = MigrationPhase.OBSERVE,
            backupCreated = true, verifyPassed = true, pointerSwitched = true)
        assertNull(early.complete())
        val done = early.copy(phase = MigrationPhase.CLEAN_REGENERABLE)
        assertEquals(MigrationOutcome.COMPLETED, done.complete()?.outcome)
    }

    @Test fun ownershipFatesProtectUserAssets() {
        assertEquals(ModuleDataFate.KEEP,
            ModuleDataOwnership.onDisable(ModuleDataLayer.USER_ASSET))
        assertEquals(ModuleDataFate.KEEP,
            ModuleDataOwnership.onUninstall(ModuleDataLayer.USER_ASSET))
        assertEquals(ModuleDataFate.DELETE,
            ModuleDataOwnership.onUninstall(ModuleDataLayer.PLUGIN_TEMP))
        assertEquals("对应功能未安装", ModuleDataOwnership.unavailableLabel(false))
    }

    @Test fun reassociationTitleOnlyNeedsConfirmation() {
        val decision = ModuleMigrationRules.reassociationDecision(
            original = identity(work = "book-1"),
            candidates = listOf(identity(work = "book-9")),
            trustedMapping = false, catalogSnapshotTrusted = true,
            titleOnlyMatch = true)
        assertEquals(
            ModuleMigrationRules.ReassociationDecision.NEEDS_CONFIRMATION, decision)
    }

    @Test fun reassociationTrustedSingleRelinksAndEmptyNotFound() {
        assertEquals(
            ModuleMigrationRules.ReassociationDecision.TRUSTED_RELINK,
            ModuleMigrationRules.reassociationDecision(
                identity(work = "book-1"), listOf(identity(work = "book-9")),
                trustedMapping = true, catalogSnapshotTrusted = true,
                titleOnlyMatch = false))
        assertEquals(
            ModuleMigrationRules.ReassociationDecision.NOT_FOUND,
            ModuleMigrationRules.reassociationDecision(
                identity(work = "book-1"), emptyList(),
                trustedMapping = true, catalogSnapshotTrusted = true,
                titleOnlyMatch = false))
        assertEquals(
            ModuleMigrationRules.ReassociationDecision.KEEP_ORIGINAL,
            ModuleMigrationRules.reassociationDecision(
                identity(work = "book-1"), listOf(identity(work = "book-1")),
                trustedMapping = false, catalogSnapshotTrusted = false,
                titleOnlyMatch = false))
    }

    @Test fun previewIssuesFlagSilentLossAndDuplicates() {
        val source = listOf(record(), record(id = "r2", work = "book-2"))
        assertTrue(ModuleMigrationRules.previewIssues(source, source.take(1))
            .any { it.contains("禁止静默丢弃") })
        val dup = listOf(record(), record(id = "rX"))
        assertTrue(ModuleMigrationRules.previewIssues(dup, dup)
            .any { it.contains("重复稳定身份") })
    }

    @Test fun verifyPassedChecksCountIdentityAndProgress() {
        val source = listOf(
            record(progress = "chapter:3"),
            record(id = "r2", work = "book-2"))
        val migrated = ModuleMigrationRules.mergeAssets(emptyList(), source)
        assertTrue(ModuleMigrationRules.verifyPassed(source, migrated))
        val lostProgress = migrated.map { it.copy(progressRef = "") }
        assertFalse(ModuleMigrationRules.verifyPassed(source, lostProgress))
        assertFalse(ModuleMigrationRules.verifyPassed(source, migrated.take(1)))
    }
}
