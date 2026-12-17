package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicDetailRulesTest {
@Test fun insertNextMovesExisting() {
assertEquals(listOf("a", "c", "b"), MusicDetailRules.insertNext(listOf("a", "b", "c"), 0, "c"))
assertEquals(listOf("a", "b"), MusicDetailRules.insertNext(listOf("a", "b"), 0, "a"))
}
@Test fun shuffleKeepsCurrentFirstAndReproducible() {
val a = MusicDetailRules.shuffleOrder(10, 3, 42L)
assertEquals(3, a.first()); assertEquals((0..9).toSet(), a.toSet())
assertEquals(a, MusicDetailRules.shuffleOrder(10, 3, 42L))
}
@Test fun historyDedupesTailAndCaps() {
assertEquals(listOf("a", "b"), MusicDetailRules.pushHistory(listOf("a", "b"), "b"))
assertEquals(listOf("b", "c"), MusicDetailRules.pushHistory(listOf("a", "b"), "c", cap = 2))
}
@Test fun trimQueueKeepsCurrent() {
val (q, cur) = MusicDetailRules.trimQueue(listOf("a", "b", "c", "d", "e"), 3, 3)
assertEquals(listOf("c", "d", "e"), q); assertEquals(1, cur)
}
@Test fun failureCircuitBreaker() {
assertTrue(MusicDetailRules.shouldStopAfterFailures(5, 20))
assertTrue(MusicDetailRules.shouldStopAfterFailures(3, 3))
assertFalse(MusicDetailRules.shouldStopAfterFailures(2, 20))
}
@Test fun retryBackoffCaps() {
assertEquals(1_000L, MusicDetailRules.retryDelayMs(0))
assertEquals(30_000L, MusicDetailRules.retryDelayMs(99))
}
@Test fun resumeThresholds() {
assertEquals(0L, MusicDetailRules.resumePositionMs(3_000, 200_000))
assertEquals(0L, MusicDetailRules.resumePositionMs(195_000, 200_000))
assertEquals(60_000L, MusicDetailRules.resumePositionMs(60_000, 200_000))
}
@Test fun snapSpeed() {
assertEquals(1.25f, MusicDetailRules.snapSpeed(1.3f), 0.001f)
assertEquals(1.0f, MusicDetailRules.snapSpeed(Float.NaN), 0.001f)
}
@Test fun sleepFade() {
assertEquals(1f, MusicDetailRules.sleepVolumeFactor(60_000), 0.001f)
assertEquals(0.5f, MusicDetailRules.sleepVolumeFactor(15_000), 0.001f)
assertEquals(0f, MusicDetailRules.sleepVolumeFactor(0), 0.001f)
}
@Test fun sleepMinutesClamp() {
assertEquals(0, MusicDetailRules.normalizeSleepMinutes(0))
assertEquals(180, MusicDetailRules.normalizeSleepMinutes(999))
}
@Test fun qualityCaps() {
assertEquals(2, MusicDetailRules.qualityCapRank(metered = true, dataSaver = true))
assertEquals(3, MusicDetailRules.qualityCapRank(metered = true, dataSaver = false))
assertEquals(Int.MAX_VALUE, MusicDetailRules.qualityCapRank(metered = false, dataSaver = false))
}
@Test fun downgradeSuggestion() {
assertEquals(3, MusicDetailRules.suggestDowngrade(4, 3))
assertEquals(1, MusicDetailRules.suggestDowngrade(1, 9))
assertEquals(4, MusicDetailRules.suggestDowngrade(4, 1))
}
@Test fun sizeEstimate() {
assertEquals(7.5, MusicDetailRules.estimateSizeMb(192, 320), 0.001)
assertEquals(0.0, MusicDetailRules.estimateSizeMb(0, 320), 0.001)
}
@Test fun lyricProgress() {
assertEquals(0f, MusicDetailRules.lyricLineProgress(0, 1_000, 5_000), 0.001f)
assertEquals(0.5f, MusicDetailRules.lyricLineProgress(3_000, 1_000, 5_000), 0.001f)
assertEquals(1f, MusicDetailRules.lyricLineProgress(9_000, 1_000, 5_000), 0.001f)
}
@Test fun interlude() {
assertTrue(MusicDetailRules.isInterlude(10_000, 30_000, 20_000))
assertFalse(MusicDetailRules.isInterlude(10_000, 14_000, 12_000))
}
@Test fun instrumental() {
assertTrue(MusicDetailRules.isInstrumental(emptyList()))
assertTrue(MusicDetailRules.isInstrumental(listOf("纯音乐，请欣赏")))
assertFalse(MusicDetailRules.isInstrumental(listOf("夜空中最亮的星")))
}
@Test fun lyricOffsetClamp() {
assertEquals(1_500L, MusicDetailRules.clampLyricOffset(1_300))
assertEquals(5_000L, MusicDetailRules.clampLyricOffset(99_000))
}
@Test fun keywordNormalize() {
assertEquals("周 杰伦", MusicDetailRules.normalizeKeyword(" 周　 杰伦 "))
assertEquals("", MusicDetailRules.normalizeKeyword(" "))
}
@Test fun dedupeSearch() {
val out = MusicDetailRules.dedupeSearchKeys(listOf("晴天" to "周杰伦", "晴天 " to "周杰伦", "稻香" to "周杰伦"))
assertEquals(2, out.size)
}
@Test fun favoriteKey() {
assertEquals(MusicDetailRules.favoriteKey("晴天", "Jay"), MusicDetailRules.favoriteKey(" 晴天 ", "jay"))
}
@Test fun recentPush() {
assertEquals(listOf("b", "a", "c"), MusicDetailRules.pushRecent(listOf("a", "b", "c"), "b"))
}
@Test fun cleanTitle() {
assertEquals("晴天", MusicDetailRules.cleanTitle("晴天"))
}
@Test fun displayArtist() {
assertEquals("未知艺人", MusicDetailRules.displayArtist(""))
assertEquals("未知艺人", MusicDetailRules.displayArtist("null"))
assertEquals("周杰伦", MusicDetailRules.displayArtist(" 周杰伦 "))
}
@Test fun formatDuration() {
assertEquals("--:--", MusicDetailRules.formatDuration(0))
assertEquals("3:05", MusicDetailRules.formatDuration(185))
assertEquals("1:02:03", MusicDetailRules.formatDuration(3723))
}
@Test fun sourceCooldown() {
assertEquals(0L, MusicDetailRules.sourceCooldownMs(0))
assertEquals(600_000L, MusicDetailRules.sourceCooldownMs(5))
}
@Test fun playableUrl() {
assertTrue(MusicDetailRules.isPlayableUrl("https://example.com/a.mp3"))
assertFalse(MusicDetailRules.isPlayableUrl(""))
assertFalse(MusicDetailRules.isPlayableUrl("ftp://example.com/a.mp3"))
}
@Test fun queuePositionText() {
assertEquals("第 3 首，共 20 首", MusicDetailRules.queuePositionText(2, 20))
assertEquals("队列为空", MusicDetailRules.queuePositionText(0, 0))
}
@Test fun upgradeCover() {
assertEquals("https://x.com/c.jpg?w=800", MusicDetailRules.upgradeCoverUrl("https://x.com/c.jpg?w=100"))
assertEquals("", MusicDetailRules.upgradeCoverUrl(""))
}
}
