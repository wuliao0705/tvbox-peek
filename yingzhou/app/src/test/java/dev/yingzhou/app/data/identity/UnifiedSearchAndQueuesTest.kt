package dev.yingzhou.app.data.identity

import org.junit.Assert.*
import org.junit.Test

/** 路E：联合搜索合并/失效过滤、稍后队列、想看上新监控。 */
class UnifiedSearchAndQueuesTest {

    private fun hit(
        title: String, src: String, year: Int? = 2019,
        kind: WorkKind = WorkKind.VIDEO, health: SourceHealth = SourceHealth.OK,
        rank: Int = 1,
    ) = UnifiedSearchHit(
        WorkCandidate(title, year, kind, ref = SourceRef(src, "$src-$title", kind)),
        src, health, rank,
    )

    @Test fun sameNameAcrossSourcesMerged() {
        val r = UnifiedSearchMerger.merge(
            listOf(hit("庆余年", "s1"), hit("庆余年", "s2"), hit("繁花", "s1", year = 2023)),
        )
        assertEquals(2, r.size)
        assertEquals(2, r.first().usableSources)
        assertEquals("庆余年", r.first().entity.title)
    }

    @Test fun deadSourceFiltered() {
        val r = UnifiedSearchMerger.merge(
            listOf(
                hit("庆余年", "dead", health = SourceHealth.DEAD),
                hit("庆余年", "alive"),
                hit("只有死源的剧", "dead", health = SourceHealth.DEAD),
            ),
        )
        assertEquals(1, r.size)
        assertEquals(1, r.first().usableSources)
    }

    @Test fun crossModuleSameNameStaysSeparate() {
        val r = UnifiedSearchMerger.merge(
            listOf(
                hit("庆余年", "s1", kind = WorkKind.VIDEO),
                hit("庆余年", "book", kind = WorkKind.NOVEL),
            ),
        )
        assertEquals(2, r.size)
    }

    @Test fun emptyAndAllDeadGiveEmpty() {
        assertTrue(UnifiedSearchMerger.merge(emptyList()).isEmpty())
        assertTrue(
            UnifiedSearchMerger.merge(listOf(hit("x", "d", health = SourceHealth.DEAD))).isEmpty(),
        )
    }

    private fun later(id: String, module: LaterModule, at: Long, entity: String? = null) =
        LaterItem(id, module, "标题$id", entity, at)

    @Test fun laterQueueDedupByEntity() {
        var q = LaterQueueRules.enqueue(emptyList(), later("1", LaterModule.WATCH, 100, "work:a"))
        q = LaterQueueRules.enqueue(q, later("2", LaterModule.WATCH, 200, "work:a"))
        assertEquals(1, q.size)
        q = LaterQueueRules.enqueue(q, later("3", LaterModule.READ, 300, "work:b"))
        assertEquals(2, q.size)
    }

    @Test fun laterQueueDoneAndNextPending() {
        var q = listOf(
            later("1", LaterModule.WATCH, 100),
            later("2", LaterModule.LISTEN, 50),
            later("3", LaterModule.READ, 200),
        )
        assertEquals("2", LaterQueueRules.nextPending(q)?.itemId)
        assertEquals("1", LaterQueueRules.nextPending(q, LaterModule.WATCH)?.itemId)
        q = LaterQueueRules.markDone(q, "2")
        assertEquals("1", LaterQueueRules.nextPending(q)?.itemId)
        val counts = LaterQueueRules.pendingCounts(q)
        assertEquals(0, counts[LaterModule.LISTEN])
        assertEquals(1, counts[LaterModule.READ])
    }

    @Test fun laterQueueMoveToFrontAndRemove() {
        val q = listOf(later("1", LaterModule.WATCH, 1), later("2", LaterModule.WATCH, 2))
        assertEquals("2", LaterQueueRules.moveToFront(q, "2").first().itemId)
        assertEquals(1, LaterQueueRules.remove(q, "1").size)
        assertEquals(q, LaterQueueRules.moveToFront(q, "missing"))
    }

    private fun eps(range: IntRange) =
        range.map { EpisodeMapping.refOf("s1", "e$it", "第${it}集") }

    @Test fun watchlistFirstCheckBuildsWatermarkNoNotify() {
        val u = WatchlistMonitor.check(
            WatchlistEntry("work:a", "庆余年"), eps(1..10), nowMs = 1_000L,
        )
        assertFalse(u.shouldNotify)
        assertEquals(EpisodeKey(1, 10), u.entry.knownLatest)
    }

    @Test fun watchlistNewEpisodesNotifyOnce() {
        val entry = WatchlistEntry("work:a", "庆余年", knownLatest = EpisodeKey(1, 10))
        val u = WatchlistMonitor.check(entry, eps(1..12), nowMs = 10_000_000L)
        assertTrue(u.shouldNotify)
        assertEquals(2, u.newEpisodes.size)
        // 水位推进后同集表再查不重复通知。
        val again = WatchlistMonitor.check(u.entry, eps(1..12), nowMs = 20_000_000L)
        assertFalse(again.shouldNotify)
        assertTrue(again.newEpisodes.isEmpty())
    }

    @Test fun watchlistMutedAndCooldownAdvanceWatermarkSilently() {
        val muted = WatchlistEntry("work:a", "庆余年", EpisodeKey(1, 10), muted = true)
        val u1 = WatchlistMonitor.check(muted, eps(1..11), nowMs = 1_000L)
        assertFalse(u1.shouldNotify)
        assertEquals(EpisodeKey(1, 11), u1.entry.knownLatest)

        val cooling = WatchlistEntry(
            "work:a", "庆余年", EpisodeKey(1, 10), lastNotifiedAtMs = 1_000_000L,
        )
        val u2 = WatchlistMonitor.check(cooling, eps(1..11), nowMs = 1_000_000L + 60_000L)
        assertFalse(u2.shouldNotify)
        assertEquals(1, u2.newEpisodes.size)
    }

    @Test fun watchlistSpecialDoesNotTrigger() {
        val entry = WatchlistEntry("work:a", "庆余年", knownLatest = EpisodeKey(1, 10))
        val withSpecial = eps(1..10) + EpisodeMapping.refOf("s1", "sp", "特别篇")
        val u = WatchlistMonitor.check(entry, withSpecial, nowMs = 10_000_000L)
        assertFalse(u.shouldNotify)
        assertTrue(u.newEpisodes.isEmpty())
    }

    @Test fun watchlistCheckAllOnlyChanges() {
        val entries = listOf(
            WatchlistEntry("work:a", "甲", EpisodeKey(1, 10)),
            WatchlistEntry("work:b", "乙", EpisodeKey(1, 10)),
            WatchlistEntry("work:c", "丙", EpisodeKey(1, 10)),
        )
        val updates = WatchlistMonitor.checkAll(
            entries,
            mapOf("work:a" to eps(1..11), "work:b" to eps(1..10)),
            nowMs = 10_000_000L,
        )
        assertEquals(1, updates.size)
        assertEquals("work:a", updates.first().entry.entityId)
    }
}
