package dev.yingzhou.app.ui.home

import dev.yingzhou.app.data.LibraryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 继续观看取材与货架卡形轮换（大升级 32）纯规则。
 * 本地无 Java 工具链，未运行，随攒版打包跑全量。
 */
class HomeContinueRulesTest {

    private fun entry(
        vodId: String,
        sourceId: String = "site-a",
        positionMs: Long = 60_000,
        durationMs: Long = 600_000,
        updatedAt: Long = 0,
        episodeName: String = "",
        episodeUrl: String = "https://example.invalid/play",
    ) = LibraryStore.HistoryEntry(
        sourceId = sourceId, vodId = vodId, vodName = "片$vodId",
        episodeName = episodeName, episodeUrl = episodeUrl,
        positionMs = positionMs, durationMs = durationMs, updatedAt = updatedAt,
    )

    @Test
    fun `只收当前源真播过未看完`() {
        val history = listOf(
            entry("keep", updatedAt = 30),
            entry("other-source", sourceId = "site-b", updatedAt = 40),
            // 只打开过详情没播过（metadata only）。
            entry("metadata", positionMs = 0, durationMs = 0, episodeUrl = "", updatedAt = 50),
            // 已看完（≥95%）。
            entry("finished", positionMs = 580_000, durationMs = 600_000, updatedAt = 60),
            // 时长未知但真播过：保留，进度条不画假条。
            entry("unknown-duration", durationMs = 0, updatedAt = 20),
        )
        val result = HomeRules.continueWatching(history, "site-a")
        assertEquals(listOf("keep", "unknown-duration"), result.map { it.vodId })
    }

    @Test
    fun `同片去重取最近且封顶`() {
        val history = listOf(
            entry("same", updatedAt = 10),
            entry("same", updatedAt = 99),
            entry("b", updatedAt = 50),
            entry("c", updatedAt = 40),
        )
        val result = HomeRules.continueWatching(history, "site-a", max = 2)
        assertEquals(listOf("same", "b"), result.map { it.vodId })
        assertEquals(99L, result[0].updatedAt)
    }

    @Test
    fun `当前源为空不显继续观看`() {
        assertTrue(HomeRules.continueWatching(listOf(entry("a")), "").isEmpty())
        assertTrue(HomeRules.continueWatching(emptyList(), "site-a").isEmpty())
    }

    @Test
    fun `进度比例真实计算`() {
        assertEquals(0.5f, HomeRules.continueProgress(entry("a", positionMs = 300_000)), 0.001f)
        assertEquals(0f, HomeRules.continueProgress(entry("a", durationMs = 0)), 0.001f)
        assertEquals(0f, HomeRules.continueProgress(entry("a", positionMs = 0)), 0.001f)
    }

    @Test
    fun `货架卡形按序号轮换`() {
        assertEquals(HomeRules.RailVariant.POSTER, HomeRules.railVariant(0))
        assertEquals(HomeRules.RailVariant.LANDSCAPE, HomeRules.railVariant(1))
        assertEquals(HomeRules.RailVariant.RANK, HomeRules.railVariant(2))
        assertEquals(HomeRules.RailVariant.POSTER, HomeRules.railVariant(3))
        assertEquals(HomeRules.RailVariant.POSTER, HomeRules.railVariant(-1))
    }
}
