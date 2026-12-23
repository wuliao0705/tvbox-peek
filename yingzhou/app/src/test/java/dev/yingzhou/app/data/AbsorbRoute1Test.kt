package dev.yingzhou.app.data

import dev.yingzhou.app.convenience.ContinueWidgetProvider
import org.junit.Assert.*
import org.junit.Test

/**
 * 路1 吸收待拍板施工单测（2026-12-23，未本地运行随打包跑）：
 * 直播健康存储/选线、自动备份轮转、小组件进度文案。
 */
class AbsorbRoute1Test {

    @Test fun liveHealthKeyHidesStreamUrl() {
        val key = LiveHealthStore.key("site1", "https://example.com/live.m3u8?token=secret")
        assertFalse(key.contains("example"))
        assertFalse(key.contains("secret"))
        assertEquals(key, LiveHealthStore.key("site1",
            "https://example.com/live.m3u8?token=secret"))
        assertNotEquals(key, LiveHealthStore.key("site2",
            "https://example.com/live.m3u8?token=secret"))
    }

    @Test fun liveHealthSampleRoundTripAndExpiry() {
        val now = 1_800_000_000_000L
        val sample = LiveHealthStore.Sample(
            attempts = 4, successes = 1, failures = 3,
            lastOkMs = now - 1000, lastFailMs = now, updatedMs = now)
        assertEquals(sample, LiveHealthStore.decode(LiveHealthStore.encode(sample)))
        assertNull(LiveHealthStore.decode("not json"))
        assertNull(LiveHealthStore.decode(null))
        // 坏线样本分低；过期样本回中性分，不永久拉黑。
        assertTrue(sample.score(now) < LiveHealthStore.BAD_SCORE)
        assertEquals(LiveHealthStore.NEUTRAL_SCORE,
            sample.score(now + LiveHealthStore.WINDOW_MS + 1))
        assertEquals(LiveHealthStore.NEUTRAL_SCORE,
            LiveHealthStore.Sample().score(now))
    }

    @Test fun liveHealthPickLineRespectsUserUnlessKnownBad() {
        val ids = listOf("a", "b", "c")
        // 上次线路不坏：尊重用户，哪怕别的分更高。
        assertEquals("a", LiveHealthStore.pickLine(
            ids, listOf(60, 95, 50), listOf(false, false, false), "a"))
        // 上次线路已知坏且有明显更好候选：换线。
        assertEquals("b", LiveHealthStore.pickLine(
            ids, listOf(10, 50, 20), listOf(true, false, false), "a"))
        // 坏线但候选没明显更好：不乱换。
        assertEquals("a", LiveHealthStore.pickLine(
            ids, listOf(30, 40, 35), listOf(true, false, false), "a"))
        // 首选不在候选里：回首条；空候选回 null。
        assertEquals("a", LiveHealthStore.pickLine(
            ids, listOf(50, 50, 50), listOf(false, false, false), "gone"))
        assertNull(LiveHealthStore.pickLine(
            emptyList(), emptyList(), emptyList(), "a"))
    }

    @Test fun liveHealthPruneKeepsNewest() {
        val stamps = mapOf("k1" to 100L, "k2" to 300L, "k3" to 200L)
        assertEquals(listOf("k1"), LiveHealthStore.keysToPrune(stamps, keep = 2))
        assertTrue(LiveHealthStore.keysToPrune(stamps, keep = 3).isEmpty())
    }

    @Test fun autoBackupDueAndRotation() {
        val now = 1_800_000_000_000L
        assertTrue(AutoBackup.isDue(0, now))
        assertFalse(AutoBackup.isDue(now - 3600_000, now))
        assertTrue(AutoBackup.isDue(now - AutoBackup.INTERVAL_MS, now))
        // 时钟回拨按到点，避免永不备份。
        assertTrue(AutoBackup.isDue(now + 3600_000, now))

        val names = listOf(
            AutoBackup.fileName(now),
            AutoBackup.fileName(now - AutoBackup.INTERVAL_MS),
            AutoBackup.fileName(now - 2 * AutoBackup.INTERVAL_MS),
            AutoBackup.fileName(now - 3 * AutoBackup.INTERVAL_MS),
            "manual-backup.json",
            AutoBackup.fileName(now) + ".tmp",
        )
        assertEquals(
            listOf(AutoBackup.fileName(now - 3 * AutoBackup.INTERVAL_MS)),
            AutoBackup.filesToPrune(names, keep = 3))
        assertEquals(now, AutoBackup.parseStamp(AutoBackup.fileName(now)))
        assertNull(AutoBackup.parseStamp("manual-backup.json"))
    }

    @Test fun widgetProgressNeverFakes() {
        assertNull(ContinueWidgetProvider.progressPercent(0, 100_000))
        assertNull(ContinueWidgetProvider.progressPercent(50_000, 0))
        assertEquals(50, ContinueWidgetProvider.progressPercent(50_000, 100_000))
        // 接近看完也不显 100（续播口径未看完）。
        assertEquals(99, ContinueWidgetProvider.progressPercent(99_900, 100_000))
        assertEquals("第3集 · 已看 50%",
            ContinueWidgetProvider.subtitle("第3集", 50_000, 100_000))
        assertEquals("点按继续播放",
            ContinueWidgetProvider.subtitle("", 0, 0))
    }
}
