package dev.yingzhou.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryHistoryCapTest {

    @Test fun defaultIs500AndOptionsAre200300500() {
        assertEquals(500, LibraryStore.DEFAULT_HISTORY_CAP)
        assertEquals(listOf(200, 300, 500), LibraryStore.HISTORY_CAP_OPTIONS)
        // 备份天花板与默认上限一致，导入不把 500 条历史截回旧档。
        assertEquals(500, dev.yingzhou.app.gapfix.BackupGuard.MAX_HISTORY)
    }

    @Test fun normalizeSnapsToOptions() {
        assertEquals(200, LibraryStore.normalizeHistoryCap(200))
        assertEquals(300, LibraryStore.normalizeHistoryCap(300))
        assertEquals(500, LibraryStore.normalizeHistoryCap(500))
        assertEquals(500, LibraryStore.normalizeHistoryCap(10_000))
        assertEquals(300, LibraryStore.normalizeHistoryCap(499))
        assertEquals(200, LibraryStore.normalizeHistoryCap(299))
        // 旧值/非法小值不静默缩小历史，落默认 500。
        assertEquals(500, LibraryStore.normalizeHistoryCap(100))
        assertEquals(500, LibraryStore.normalizeHistoryCap(0))
        assertEquals(500, LibraryStore.normalizeHistoryCap(-1))
    }
}
