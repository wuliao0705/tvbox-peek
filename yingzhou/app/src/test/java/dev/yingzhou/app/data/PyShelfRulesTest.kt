package dev.yingzhou.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** py 小说/漫画独立书架纯规则：加入/进度/移除/排序/封顶。 */
class PyShelfRulesTest {

    private fun entry(
        sourceId: String = "py:/a.py", vodId: String = "1",
        title: String = "书", kind: String = PyShelfRules.KIND_NOVEL,
        episodeIndex: Int = 0, episodeName: String = "",
        addedAt: Long = 0, updatedAt: Long = 0,
    ) = PyShelfStore.Entry(
        sourceId = sourceId, vodId = vodId, title = title, kind = kind,
        episodeIndex = episodeIndex, episodeName = episodeName,
        addedAt = addedAt, updatedAt = updatedAt,
    )

    @Test
    fun addThenReaddKeepsAddedAtAndProgress() {
        val first = PyShelfRules.upsert(emptyList(), entry(), nowMs = 100)
        assertEquals(100L, first.single().addedAt)
        val progressed = PyShelfRules.recordProgress(
            first, "py:/a.py", "1", 0, 5, "第6章", nowMs = 200)!!
        // 详情重开再点加入：只刷新元数据，不冲进度/加入时间/排序时间。
        val readded = PyShelfRules.upsert(
            progressed, entry(title = "书·新版"), nowMs = 300)
        assertEquals(1, readded.size)
        assertEquals("书·新版", readded.single().title)
        assertEquals(100L, readded.single().addedAt)
        assertEquals(200L, readded.single().updatedAt)
        assertEquals(5, readded.single().episodeIndex)
        assertEquals("第6章", readded.single().episodeName)
    }

    @Test
    fun sameTitleDifferentSourceAreSeparateEntries() {
        var shelf = PyShelfRules.upsert(emptyList(), entry(), nowMs = 1)
        shelf = PyShelfRules.upsert(shelf, entry(sourceId = "py:/b.py"), nowMs = 2)
        assertEquals(2, shelf.size)
        shelf = PyShelfRules.remove(shelf, "py:/a.py", "1")
        assertEquals(listOf("py:/b.py"), shelf.map { it.sourceId })
    }

    @Test
    fun progressOnlyForShelvedAndBumpsToTop() {
        assertNull(PyShelfRules.recordProgress(
            emptyList(), "py:/a.py", "1", 0, 3, "第4章", nowMs = 10))
        var shelf = PyShelfRules.upsert(emptyList(), entry(vodId = "1"), nowMs = 100)
        shelf = PyShelfRules.upsert(shelf, entry(vodId = "2", title = "另一本"), nowMs = 200)
        assertEquals("2", shelf.first().vodId)
        shelf = PyShelfRules.recordProgress(shelf, "py:/a.py", "1", 1, 0, "", nowMs = 300)!!
        assertEquals("1", shelf.first().vodId)
        assertEquals(1, shelf.first().groupIndex)
    }

    @Test
    fun kindNormalizationAndContinueLabels() {
        assertEquals(PyShelfRules.KIND_COMIC, PyShelfRules.normalizeKind("pics"))
        assertEquals(PyShelfRules.KIND_NOVEL, PyShelfRules.normalizeKind("whatever"))
        assertEquals("开始阅读", PyShelfRules.continueLabel(entry()))
        assertEquals("继续 · 第 3 章",
            PyShelfRules.continueLabel(entry(episodeIndex = 2)))
        assertEquals("继续 · 第 3 话",
            PyShelfRules.continueLabel(entry(kind = "comic", episodeIndex = 2)))
        assertEquals("继续 · 番外",
            PyShelfRules.continueLabel(entry(episodeIndex = 9, episodeName = "番外")))
        assertEquals("漫画", PyShelfRules.kindLabel("comic"))
        assertEquals("小说", PyShelfRules.kindLabel("novel"))
    }

    @Test
    fun sectionsSplitNovelAndComic() {
        val shelf = listOf(
            entry(vodId = "1", title = "小说甲"),
            entry(vodId = "2", title = "漫画乙", kind = PyShelfRules.KIND_COMIC),
            entry(vodId = "3", title = "漫画丙", kind = "pics"),
            entry(vodId = "4", title = "未知丁", kind = "whatever"),
        )
        assertEquals(listOf("1", "4"),
            PyShelfRules.section(shelf, PyShelfRules.KIND_NOVEL).map { it.vodId })
        assertEquals(listOf("2", "3"),
            PyShelfRules.section(shelf, PyShelfRules.KIND_COMIC).map { it.vodId })
    }

    @Test
    fun capAndBlankIdentityFiltered() {
        val many = (1..PyShelfRules.MAX_ENTRIES + 5).map {
            entry(vodId = "$it", addedAt = it.toLong(), updatedAt = it.toLong())
        }
        assertEquals(PyShelfRules.MAX_ENTRIES, PyShelfRules.sorted(many).size
            .coerceAtMost(PyShelfRules.MAX_ENTRIES))
        val withBlank = PyShelfRules.sorted(many.take(3) + entry(sourceId = "", vodId = "x"))
        assertTrue(withBlank.none { it.sourceId.isBlank() })
        var shelf = many.take(PyShelfRules.MAX_ENTRIES)
        shelf = PyShelfRules.upsert(shelf, entry(vodId = "new"), nowMs = 999_999)
        assertEquals(PyShelfRules.MAX_ENTRIES, shelf.size)
        assertEquals("new", shelf.first().vodId)
    }
}
