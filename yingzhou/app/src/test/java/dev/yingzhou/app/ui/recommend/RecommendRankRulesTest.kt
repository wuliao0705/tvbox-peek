package dev.yingzhou.app.ui.recommend

import org.junit.Assert.assertEquals
import org.junit.Test

class RecommendRankRulesTest {
    @Test fun `前三领奖台其余横滑`() {
        val (podium, rest) = RecommendRankRules.podiumSplit((1..10).toList())
        assertEquals(listOf(1, 2, 3), podium); assertEquals((4..10).toList(), rest)
    }
    @Test fun `不足四条不拆`() {
        val (podium, rest) = RecommendRankRules.podiumSplit(listOf(1, 2, 3))
        assertEquals(emptyList<Int>(), podium); assertEquals(listOf(1, 2, 3), rest)
        assertEquals("01", RecommendRankRules.rankLabel(1))
    }
}
