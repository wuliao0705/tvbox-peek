package dev.yingzhou.app.ui.drama

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DramaDetailRulesTest {
@Test fun preloadWindow() {
assertEquals(listOf(6, 7, 4), DramaDetailRules.preloadIndices(5, 20, metered = false))
assertEquals(listOf(6), DramaDetailRules.preloadIndices(5, 20, metered = true))
assertEquals(emptyList<Int>(), DramaDetailRules.preloadIndices(0, 0, metered = false))
}
@Test fun settleLoad() {
assertTrue(DramaDetailRules.shouldLoadOnSettle(500, 100f))
assertFalse(DramaDetailRules.shouldLoadOnSettle(100, 100f))
assertFalse(DramaDetailRules.shouldLoadOnSettle(500, 9000f))
}
@Test fun watchedThreshold() {
assertTrue(DramaDetailRules.countsAsWatched(3_500, 120_000))
assertTrue(DramaDetailRules.countsAsWatched(2_000, 3_000))
assertFalse(DramaDetailRules.countsAsWatched(1_000, 120_000))
}
@Test fun autoplayPick() {
assertEquals(1, DramaDetailRules.pickAutoplayIndex(listOf(0.2f, 0.9f, 0.7f)))
assertEquals(-1, DramaDetailRules.pickAutoplayIndex(listOf(0.2f, 0.5f)))
}
@Test fun parseEpisode() {
assertEquals(12, DramaDetailRules.parseEpisodeNumber("EP12"))
assertEquals(3, DramaDetailRules.parseEpisodeNumber("第3集"))
assertEquals(2, DramaDetailRules.parseEpisodeNumber("S01E02"))
assertEquals(8, DramaDetailRules.parseEpisodeNumber("８"))
assertNull(DramaDetailRules.parseEpisodeNumber("预告"))
}
@Test fun missingEpisodes() {
assertEquals(listOf(3, 5), DramaDetailRules.missingEpisodes(listOf(1, 2, 4, 6)))
assertEquals(emptyList<Int>(), DramaDetailRules.missingEpisodes(listOf(1)))
}
@Test fun episodeGroups() {
assertEquals(listOf(1 to 30, 31 to 60, 61 to 65), DramaDetailRules.episodeGroups(65))
}
@Test fun finished() {
assertTrue(DramaDetailRules.isFinished("全集完结", 80, 0))
assertTrue(DramaDetailRules.isFinished("", 80, 80))
assertFalse(DramaDetailRules.isFinished("更新中", 30, 80))
}
@Test fun updateBadge() {
assertEquals("全80集", DramaDetailRules.updateBadge(80, finished = true))
assertEquals("更至第30集", DramaDetailRules.updateBadge(30, finished = false))
assertEquals("", DramaDetailRules.updateBadge(0, finished = false))
}
@Test fun resume() {
assertEquals(0L, DramaDetailRules.resumePositionMs(2_000, 120_000))
assertEquals(-1L, DramaDetailRules.resumePositionMs(110_000, 120_000))
assertEquals(60_000L, DramaDetailRules.resumePositionMs(60_000, 120_000))
}
@Test fun historyPush() {
assertEquals(listOf("b", "a"), DramaDetailRules.pushHistory(listOf("a", "b"), "b"))
}
@Test fun hasUpdate() {
assertTrue(DramaDetailRules.hasUpdate(30, 32))
assertFalse(DramaDetailRules.hasUpdate(32, 32))
}
@Test fun paywallHint() {
assertTrue(DramaDetailRules.paywallHint("开通会员观看全集")!!.contains("官方渠道"))
assertNull(DramaDetailRules.paywallHint("免费观看"))
}
@Test fun decryptScriptBlocked() {
assertTrue(DramaDetailRules.isDecryptScript("# 红果解密脚本"))
assertFalse(DramaDetailRules.isDecryptScript("# 公开短剧源"))
}
@Test fun admissible() {
assertTrue(DramaDetailRules.isAdmissibleScript(50_000, hasHome = true, hasDetailOrPlayer = true))
assertFalse(DramaDetailRules.isAdmissibleScript(0, hasHome = true, hasDetailOrPlayer = true))
assertFalse(DramaDetailRules.isAdmissibleScript(50_000, hasHome = false, hasDetailOrPlayer = true))
}
@Test fun cooldown() {
assertEquals(0L, DramaDetailRules.sourceCooldownMs(0))
assertEquals(1_800_000L, DramaDetailRules.sourceCooldownMs(9))
}
@Test fun mergeKey() {
assertEquals(DramaDetailRules.mergeKey("霸道总裁爱上我 第2季"), DramaDetailRules.mergeKey("霸道总裁爱上我"))
}
@Test fun cleanTitle() {
assertEquals("未命名短剧", DramaDetailRules.cleanTitle(" "))
assertEquals("未命名短剧", DramaDetailRules.cleanTitle(""))
}
@Test fun emptyHint() {
assertTrue(DramaDetailRules.emptyHint(hasSource = false, hasFilter = false, keyword = "").contains("来源"))
assertTrue(DramaDetailRules.emptyHint(hasSource = true, hasFilter = false, keyword = "总裁").contains("总裁"))
}
@Test fun snapSpeed() {
assertEquals(1.5f, DramaDetailRules.snapSpeed(1.6f), 0.001f)
assertEquals(1.0f, DramaDetailRules.snapSpeed(Float.POSITIVE_INFINITY), 0.001f)
}
@Test fun seekPreview() {
assertEquals("1:30（+15秒）", DramaDetailRules.seekPreviewText(90_000, 15_000))
assertEquals("0:30（-10秒）", DramaDetailRules.seekPreviewText(30_000, -10_000))
}
@Test fun qualityCap() {
assertEquals(480, DramaDetailRules.qualityCapHeight(metered = true, dataSaver = true))
assertEquals(720, DramaDetailRules.qualityCapHeight(metered = true, dataSaver = false))
}
@Test fun stallHint() {
assertNull(DramaDetailRules.stallHint(1))
assertTrue(DramaDetailRules.stallHint(5)!!.contains("切换网络"))
}
@Test fun autoNext() {
assertTrue(DramaDetailRules.shouldAutoNext(hasNext = true, playing = true, userInteracted = false))
assertFalse(DramaDetailRules.shouldAutoNext(hasNext = true, playing = true, userInteracted = true))
assertFalse(DramaDetailRules.shouldAutoNext(hasNext = false, playing = true, userInteracted = false))
}
@Test fun sortFavorites() {
val items = listOf(
Triple("a", false, 300L), Triple("b", true, 100L), Triple("c", false, 200L),
)
assertEquals(listOf("b", "a", "c"), DramaDetailRules.sortFavorites(items))
}
}
