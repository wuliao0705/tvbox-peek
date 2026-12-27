package dev.yingzhou.app

import dev.yingzhou.app.music.MusicLibraryMetadataAuditor
import dev.yingzhou.app.plugin.PluginCapabilityBroker
import dev.yingzhou.app.reader.EpubExportPlanBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubDistill20261225Test {

    @Test fun epubPlanBlocksUnknownRightsAndBadStructure() {
        val chapters = listOf(
            EpubExportPlanBuilder.Chapter("c2", 2, "二", listOf("img1", "http://x/y.png")),
            EpubExportPlanBuilder.Chapter("c1", 1, "一"),
        )
        val ok = EpubExportPlanBuilder.build(EpubExportPlanBuilder.Book(
            "书", EpubExportPlanBuilder.Rights.USER_OWNED, chapters,
            localResourceIds = setOf("img1")))
        assertTrue(ok.allowed)
        assertEquals(listOf("c1", "c2"), ok.spineChapterIds)
        assertEquals(listOf("img1"), ok.includedResourceIds)
        assertTrue(ok.warnings.any { it.startsWith("resource_not_local:") })
        assertTrue(ok.warnings.contains("cover_missing"))
        val unknown = EpubExportPlanBuilder.build(EpubExportPlanBuilder.Book(
            "书", EpubExportPlanBuilder.Rights.UNKNOWN, chapters))
        assertFalse(unknown.allowed)
        val dup = EpubExportPlanBuilder.build(EpubExportPlanBuilder.Book(
            "书", EpubExportPlanBuilder.Rights.PUBLIC_DOMAIN,
            listOf(EpubExportPlanBuilder.Chapter("c1", 1, "一"),
                   EpubExportPlanBuilder.Chapter("c1", 1, "一"))))
        assertFalse(dup.allowed)
        assertTrue(dup.blockers.contains("chapter_id_duplicate"))
    }

    @Test fun musicAuditSeparatesConfirmedAndSuspected() {
        fun track(id: String, disc: Int?, no: Int?, fp: String?) =
            MusicLibraryMetadataAuditor.Track(id, " Song ", "Artist", "Album",
                disc, no, 1000L, fp)
        val findings = MusicLibraryMetadataAuditor.audit(listOf(
            track("a", 1, 1, "fp1"), track("b", 1, 1, "fp1"),
            track("c", 2, 1, "fp2"), track("d", null, 1, null),
            MusicLibraryMetadataAuditor.Track("e", null, null, null, null, null, -1L, null),
        ))
        fun issues(id: String) = findings.filter { it.trackId == id }.map { it.issue }
        assertTrue(issues("a").contains(
            MusicLibraryMetadataAuditor.Issue.CONFIRMED_DUPLICATE))
        assertTrue(issues("a").contains(
            MusicLibraryMetadataAuditor.Issue.TRACK_ORDER_CONFLICT))
        // 不同碟号同曲序不冲突；仅元数据相似为疑似
        assertFalse(issues("c").contains(
            MusicLibraryMetadataAuditor.Issue.TRACK_ORDER_CONFLICT))
        assertTrue(issues("c").contains(
            MusicLibraryMetadataAuditor.Issue.SUSPECTED_DUPLICATE))
        assertTrue(issues("e").contains(
            MusicLibraryMetadataAuditor.Issue.MISSING_TITLE))
        assertTrue(issues("e").contains(
            MusicLibraryMetadataAuditor.Issue.INVALID_DURATION))
    }

    @Test fun pluginBrokerDeniesUndeclaredAndCircuits() {
        var s = PluginCapabilityBroker.PluginState(
            setOf(PluginCapabilityBroker.Capability.CATALOG_READ))
        assertTrue(PluginCapabilityBroker.admit(s,
            PluginCapabilityBroker.Capability.CATALOG_READ, 0L).allowed)
        assertEquals(PluginCapabilityBroker.Deny.NOT_DECLARED,
            PluginCapabilityBroker.admit(s,
                PluginCapabilityBroker.Capability.NETWORK_FETCH, 0L).deny)
        repeat(3) { s = PluginCapabilityBroker.onFailure(s, 1_000L) }
        assertEquals(PluginCapabilityBroker.Deny.CIRCUIT_OPEN,
            PluginCapabilityBroker.admit(s,
                PluginCapabilityBroker.Capability.CATALOG_READ, 2_000L).deny)
        // 冷却到期半开，成功清零
        val halfOpenAt = 1_000L + PluginCapabilityBroker.COOLDOWN_MS
        assertTrue(PluginCapabilityBroker.admit(s,
            PluginCapabilityBroker.Capability.CATALOG_READ, halfOpenAt).allowed)
        s = PluginCapabilityBroker.onSuccess(s)
        assertEquals(0, s.consecutiveFailures)
        // 并发上限
        val busy = s.copy(inFlight = s.budget.maxConcurrent)
        assertEquals(PluginCapabilityBroker.Deny.CONCURRENCY_LIMIT,
            PluginCapabilityBroker.admit(busy,
                PluginCapabilityBroker.Capability.CATALOG_READ, halfOpenAt).deny)
    }
}
