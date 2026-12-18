package dev.yingzhou.app.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ArchiveDefaultSourcesTest {

    @Test fun newSourceAdds() {
        assertEquals(ArchiveDefaultSources.Action.ADD,
            ArchiveDefaultSources.plan(emptyMap(), "https://a", 100, allowUpdate = false))
    }

    @Test fun defaultImportNeverOverwritesExisting() {
        // 老用户已导入/改过的源：默认导入一律跳过，哪怕资产版更新
        assertEquals(ArchiveDefaultSources.Action.SKIP,
            ArchiveDefaultSources.plan(mapOf("https://a" to 1L), "https://a", 999, allowUpdate = false))
    }

    @Test fun quickImportUpdatesOnlyWhenNewer() {
        assertEquals(ArchiveDefaultSources.Action.UPDATE,
            ArchiveDefaultSources.plan(mapOf("https://a" to 1L), "https://a", 999, allowUpdate = true))
        assertEquals(ArchiveDefaultSources.Action.SKIP,
            ArchiveDefaultSources.plan(mapOf("https://a" to 999L), "https://a", 1, allowUpdate = true))
        assertEquals(ArchiveDefaultSources.Action.SKIP,
            ArchiveDefaultSources.plan(mapOf("https://a" to 5L), "https://a", 5, allowUpdate = true))
    }
}
