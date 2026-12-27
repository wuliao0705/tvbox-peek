package dev.yingzhou.app

import dev.yingzhou.app.player.ImmersiveEntryPlanner
import dev.yingzhou.app.reader.ComicSpreadPlanner
import dev.yingzhou.app.reader.StoryPreferenceEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubDistill20261226Test {

    @Test fun preferenceProtectsPinnedAndConflict() {
        val rules = StoryPreferenceEvaluator.Rules(
            likedFeeds = setOf("f1"), dislikedTags = setOf("广告"),
            mutedKeywords = listOf("震惊"))
        val pinned = StoryPreferenceEvaluator.evaluate(
            StoryPreferenceEvaluator.Story("1", "f9", null, listOf("广告"), "震惊标题", pinned = true), rules)
        assertEquals(StoryPreferenceEvaluator.Verdict.PROTECTED, pinned.verdict)
        val conflict = StoryPreferenceEvaluator.evaluate(
            StoryPreferenceEvaluator.Story("2", "f1", null, listOf("广告"), "普通"), rules)
        assertEquals(StoryPreferenceEvaluator.Verdict.PROTECTED, conflict.verdict)
        val demoted = StoryPreferenceEvaluator.evaluate(
            StoryPreferenceEvaluator.Story("3", "f9", null, emptyList(), "震惊！"), rules)
        assertEquals(StoryPreferenceEvaluator.Verdict.DEMOTED, demoted.verdict)
        val neutral = StoryPreferenceEvaluator.evaluate(
            StoryPreferenceEvaluator.Story("4", "f9", null, emptyList(), "普通"),
            StoryPreferenceEvaluator.Rules())
        assertEquals(StoryPreferenceEvaluator.Verdict.NEUTRAL, neutral.verdict)
    }

    @Test fun spreadKeepsOrderCoverAndWideAlone() {
        fun p(i: Int, w: Int? = 800, h: Int? = 1200) = ComicSpreadPlanner.Page(i, w, h)
        val spreads = ComicSpreadPlanner.plan(
            listOf(p(0), p(1), p(2), p(3, 1600, 900), p(4), p(5, null, null)),
            doublePage = true, rtl = true)
        assertEquals(listOf(0), spreads[0].pageIndices)
        assertEquals(listOf(1, 2), spreads[1].pageIndices)
        assertEquals(listOf(2, 1), spreads[1].visualOrder)
        assertEquals(listOf(3), spreads[2].pageIndices)
        assertEquals(listOf(4), spreads[3].pageIndices)
        assertEquals(listOf(5), spreads[4].pageIndices)
        assertEquals((0..5).toList(), spreads.flatMap { it.pageIndices })
        assertTrue(ComicSpreadPlanner.plan(listOf(p(1), p(0)), true, false).isEmpty())
    }

    @Test fun immersiveNeverAutoPlaysAndRejectsExpired() {
        val plan = ImmersiveEntryPlanner.plan(7L, listOf(
            ImmersiveEntryPlanner.Option("a", "线路A", ImmersiveEntryPlanner.OptionState.READY),
            ImmersiveEntryPlanner.Option("b", "线路B", ImmersiveEntryPlanner.OptionState.DISABLED, "暂不可用"),
            ImmersiveEntryPlanner.Option("c", "线路C", ImmersiveEntryPlanner.OptionState.REJECTED),
            ImmersiveEntryPlanner.Option("d", "线路D", ImmersiveEntryPlanner.OptionState.READY,
                expiresAtMs = 100L),
        ))
        assertEquals(listOf("a", "b", "d"), plan.options.map { it.id })
        val ok = ImmersiveEntryPlanner.choose(plan, "a", 7L, nowMs = 50L)
        assertTrue(ok is ImmersiveEntryPlanner.ChoiceResult.Accepted)
        val expired = ImmersiveEntryPlanner.choose(plan, "d", 7L, nowMs = 200L)
        assertEquals("option_expired",
            (expired as ImmersiveEntryPlanner.ChoiceResult.Rejected).reason)
        val stale = ImmersiveEntryPlanner.choose(plan, "a", 6L, nowMs = 50L)
        assertEquals("stale_plan",
            (stale as ImmersiveEntryPlanner.ChoiceResult.Rejected).reason)
        assertTrue(ImmersiveEntryPlanner.plan(1L, emptyList()).empty)
    }
}
