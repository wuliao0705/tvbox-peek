package dev.yingzhou.app.demand

import org.junit.Assert.*
import org.junit.Test

class DemandBoardTest {
    @Test fun submitLocksAuthorVoteAndDailyLimit() {
        val items = (1..3).map {
            DemandBoardRules.newItem("$it", "需求$it", "u1", "2026-12-16")
        }
        assertEquals(setOf("u1"), items[0].votes)
        assertEquals(0, DemandBoardRules.remainingToday(items, "u1", "2026-12-16"))
        assertNotNull(DemandBoardRules.submitError(items, "u1", "2026-12-16", "新需求"))
        assertNull(DemandBoardRules.submitError(items, "u2", "2026-12-16", "新需求"))
    }

    @Test fun duplicateTitleBlockedUntilClosed() {
        val open = DemandBoardRules.newItem("1", "加 助眠!", "u1", "2026-12-16")
        assertNotNull(DemandBoardRules.submitError(listOf(open), "u2", "2026-12-16", "加助眠"))
        val done = open.copy(status = DemandStatus.DONE)
        assertNull(DemandBoardRules.submitError(listOf(done), "u2", "2026-12-16", "加助眠"))
    }

    @Test fun authorVoteCannotBeCancelled() {
        val item = DemandBoardRules.newItem("1", "x", "u1", "2026-12-16")
        assertEquals(item, DemandBoardRules.toggleVote(item, "u1"))
        val voted = DemandBoardRules.toggleVote(item, "u2")
        assertEquals(2, voted.votes.size)
        assertEquals(1, DemandBoardRules.toggleVote(voted, "u2").votes.size)
    }

    @Test fun patrolTakesTopVotedPublishedOnly() {
        val items = listOf(
            DemandBoardRules.newItem("1", "a", "u1", "d"),
            DemandBoardRules.newItem("2", "b", "u2", "d")
                .copy(votes = setOf("u2", "u3", "u4")),
            DemandBoardRules.newItem("3", "c", "u3", "d")
                .copy(votes = setOf("u3", "u4"), status = DemandStatus.WORKING),
        )
        assertEquals(listOf("2", "1"), DemandBoardRules.patrol(items).map { it.id })
    }

    @Test fun statusTransitionsLegalOnly() {
        assertTrue(DemandBoardRules.canTransition(
            DemandStatus.PUBLISHED, DemandStatus.EVALUATING))
        assertFalse(DemandBoardRules.canTransition(
            DemandStatus.PUBLISHED, DemandStatus.DONE))
        assertFalse(DemandBoardRules.canTransition(
            DemandStatus.DONE, DemandStatus.WORKING))
    }
}
