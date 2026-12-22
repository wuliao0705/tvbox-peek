package dev.yingzhou.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化23 稳定性：自定义源单条损坏隔离，其余可用、原文不被覆盖丢失。 */
class LocalSourceIsolationTest {

    private fun entry(id: String, kind: String = "HTTP") = """
        {"id":"$id","name":"源$id","kind":"$kind","path":"","url":"https://example.com/api",
         "extString":"","headerJSON":"{}","createdAt":1,"updatedAt":2,
         "sourceKey":"key-$id","httpKind":"CMS_JSON","scriptMeta":""}
    """.trimIndent()

    private fun doc(vararg entries: String) =
        """{"version":1,"groupName":"我的自定义源","selectedId":"a","entries":[${entries.joinToString(",")}],"tombstones":[]}"""

    @Test fun oneCorruptEntryDoesNotKillAllSources() {
        val meta = LocalSourceMetadata()
        // 未知 kind（新版枚举）+ 非对象条目 + 正常条目混排。
        meta.read(doc(entry("a"), entry("b", kind = "FUTURE_KIND"), "\"garbage\"", entry("c")))
        assertEquals(listOf("a", "c"), meta.state.entries.map { it.id })
        assertEquals(2, meta.quarantinedCount)
        assertTrue(meta.state.warning.contains("2 条"))
        assertEquals("a", meta.state.selectedId)
        assertEquals("", meta.state.error) // 非阻塞：增删改不被禁用
    }

    @Test fun quarantinedRawSurvivesRewriteAndReread() {
        val meta = LocalSourceMetadata()
        meta.read(doc(entry("a"), entry("b", kind = "FUTURE_KIND")))
        // 正常写入（json 落盘）后坏条原文仍在，再读仍隔离不增殖。
        val written = meta.json()
        assertTrue(written.contains("FUTURE_KIND"))
        val reread = LocalSourceMetadata()
        reread.read(written)
        assertEquals(listOf("a"), reread.state.entries.map { it.id })
        assertEquals(1, reread.quarantinedCount)
    }

    @Test fun duplicateIdKeepsFirstAndQuarantinesRest() {
        val meta = LocalSourceMetadata()
        meta.read(doc(entry("a"), entry("a")))
        assertEquals(1, meta.state.entries.size)
        assertEquals(1, meta.quarantinedCount)
    }

    @Test fun cleanDocumentHasNoWarning() {
        val meta = LocalSourceMetadata()
        meta.read(doc(entry("a"), entry("c")))
        assertEquals(2, meta.state.entries.size)
        assertEquals(0, meta.quarantinedCount)
        assertEquals("", meta.state.warning)
    }
}
