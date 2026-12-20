package dev.yingzhou.app

import dev.yingzhou.app.music.EqualizerPresetPolicy
import dev.yingzhou.app.reader.ComicPageIndexer
import dev.yingzhou.app.reader.ProgressSyncConflictResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubDistill20261220Test {
    @Test fun progressSyncDecisions() {
        val local = ProgressSyncConflictResolver.Progress("b1", 0.50, 10, 1_000_000)
        // 位置一致
        assertEquals(ProgressSyncConflictResolver.Decision.ALREADY_SAME,
            ProgressSyncConflictResolver.resolve(local, local.copy(updatedAtMillis = 1_100_000)).decision)
        // 远端明显更新
        assertEquals(ProgressSyncConflictResolver.Decision.TAKE_REMOTE,
            ProgressSyncConflictResolver.resolve(local,
                local.copy(fraction = 0.60, updatedAtMillis = 1_000_000 + 3_600_000)).decision)
        // 已读完不被旧进度覆盖
        val finished = local.copy(fraction = 1.0, finished = true, updatedAtMillis = 2_000_000)
        assertEquals(ProgressSyncConflictResolver.Decision.KEEP_LOCAL,
            ProgressSyncConflictResolver.resolve(finished,
                local.copy(fraction = 0.30, updatedAtMillis = 2_100_000)).decision)
        // 明确重读（时间明显更新+比例低）跟随重读
        assertEquals(ProgressSyncConflictResolver.Decision.TAKE_REMOTE,
            ProgressSyncConflictResolver.resolve(finished,
                local.copy(fraction = 0.05, updatedAtMillis = 2_000_000 + 3_600_000)).decision)
        // 时间接近但差距大 -> 问用户；串书不合并
        assertEquals(ProgressSyncConflictResolver.Decision.ASK_USER,
            ProgressSyncConflictResolver.resolve(local, local.copy(fraction = 0.80)).decision)
        assertEquals(ProgressSyncConflictResolver.Decision.KEEP_LOCAL,
            ProgressSyncConflictResolver.resolve(local, local.copy(itemKey = "other", fraction = 0.9)).decision)
    }

    @Test fun equalizerResampleAndPreamp() {
        val preset = EqualizerPresetPolicy.Preset("bass",
            listOf(60.0, 1000.0, 8000.0), listOf(6.0, 0.0, -3.0))
        val applied = EqualizerPresetPolicy.apply(preset, listOf(60.0, 250.0, 1000.0, 8000.0, 16000.0))
        assertEquals(6.0, applied.gainsDb[0], 0.001)
        assertTrue(applied.gainsDb[1] in 0.0..6.0) // 对数插值在两端之间
        assertEquals(0.0, applied.gainsDb[2], 0.001)
        assertEquals(-3.0, applied.gainsDb[4], 0.001) // 端点外取端点
        assertEquals(-6.0, applied.preampDb, 0.001) // 峰值正增益全额衰减防削波
        // 空预设/空设备不报错
        assertEquals(listOf(0.0, 0.0),
            EqualizerPresetPolicy.resample(EqualizerPresetPolicy.Preset("x", emptyList(), emptyList()),
                listOf(100.0, 1000.0)))
        assertTrue(EqualizerPresetPolicy.resample(preset, emptyList()).isEmpty())
        // 越界增益钳制、微调容差
        assertEquals(12.0, EqualizerPresetPolicy.clampGain(99.0), 0.001)
        assertTrue(EqualizerPresetPolicy.isStillPreset(preset, listOf(60.0, 1000.0),
            listOf(6.3, -0.4)))
        assertFalse(EqualizerPresetPolicy.isStillPreset(preset, listOf(60.0, 1000.0),
            listOf(2.0, 0.0)))
    }

    @Test fun comicPageNaturalOrderAndFiltering() {
        val pages = ComicPageIndexer.index(listOf(
            "vol1/page10.jpg", "vol1/page2.jpg", "vol1/page1.png",
            "vol1/notes.txt", "__MACOSX/._page1.jpg", "vol1/.hidden.jpg",
            "../evil.jpg", "/abs.jpg", "vol1/", "vol1/page2.jpg",
        ))
        assertEquals(listOf("vol1/page1.png", "vol1/page2.jpg", "vol1/page10.jpg"),
            pages.map { it.path })
        assertEquals(listOf(0, 1, 2), pages.map { it.index })
        assertTrue(ComicPageIndexer.compareNatural("p02", "p2") == 0 ||
            ComicPageIndexer.compareNatural("p2", "p10") < 0)
        assertTrue(ComicPageIndexer.index(emptyList()).isEmpty())
    }
}
