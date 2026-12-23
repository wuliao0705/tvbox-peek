package dev.yingzhou.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossSourceHistoryTest {

    private fun entry(
        source: String, id: String, name: String, type: String = "电视剧",
        episode: String = "第12集", episodeIndex: Int = 11,
        position: Long = 193_000, duration: Long = 2_700_000, updated: Long = 100,
    ) = LibraryStore.HistoryEntry(
        sourceId = source, vodId = id, vodName = name, typeName = type,
        episodeName = episode, episodeIndex = episodeIndex,
        episodeUrl = "https://example.invalid/$id",
        positionMs = position, durationMs = duration, updatedAt = updated,
    )

    @Test fun mergesSameShowAcrossSourcesOnly() {
        val groups = CrossSourceHistory.groupAll(listOf(
            entry("s1", "1", "庆余年第二季", updated = 200),
            entry("s2", "9", "庆余年 第2季", updated = 100),
            entry("s1", "2", "庆余年第一季", updated = 300),
            entry("s3", "3", "庆余年第二季", type = "电影", updated = 400),
        ))
        // 第二季两源合并；第一季独立；同名电影类型冲突拆出不丢
        assertEquals(3, groups.size)
        assertTrue(groups.any { it.sourceCount == 2 })
        assertEquals(4, groups.sumOf { it.variants.size })
    }

    @Test fun migrateExactEpisodeCarriesPosition() {
        val from = entry("s1", "1", "庆余年")
        val target = (1..20).map { "第${it}集" }
        val result = CrossSourceHistory.migrate(from, target)
        assertEquals(CrossSourceHistory.MigrationKind.EXACT_EPISODE, result.kind)
        assertEquals(11, result.targetEpisodeIndex)
        assertEquals(193_000L, result.positionMs)
    }

    @Test fun migrateUntrustedEpisodeNamesIndexOnlyNoPosition() {
        val from = entry("s1", "1", "庆余年")
        val result = CrossSourceHistory.migrate(
            from, listOf("上", "中", "下") + List(15) { "片段$it" })
        assertEquals(CrossSourceHistory.MigrationKind.INDEX_ONLY, result.kind)
        assertEquals(0L, result.positionMs)
    }

    @Test fun migrateMissingEpisodeAndFinished() {
        val from = entry("s1", "1", "庆余年")
        assertEquals(CrossSourceHistory.MigrationKind.NONE,
            CrossSourceHistory.migrate(from, (1..5).map { "第${it}集" }).kind)
        val finished = entry("s1", "1", "庆余年",
            position = 2_690_000, duration = 2_700_000)
        val result = CrossSourceHistory.migrate(
            finished, (1..20).map { "第${it}集" })
        assertEquals(CrossSourceHistory.MigrationKind.EXACT_EPISODE, result.kind)
        assertEquals(0L, result.positionMs)
    }
}
