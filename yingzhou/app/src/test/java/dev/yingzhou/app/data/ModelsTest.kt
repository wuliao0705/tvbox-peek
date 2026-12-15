package dev.yingzhou.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PageData / HomeData / FilterOption / VodFilter 的纯 JVM 单元测试。
 * 注意：仓库交付环境无 JDK，这些用例未实际执行（同 PlayUrlParserTest 说明）。
 */
class ModelsTest {

    @Test
    fun `pageCount 已知时按 page 与 pageCount 判断下一页`() {
        assertTrue(PageData(list = emptyList(), page = 1, pageCount = 3).hasNext())
        assertFalse(PageData(list = emptyList(), page = 3, pageCount = 3).hasNext())
        assertFalse(PageData(list = emptyList(), page = 4, pageCount = 3).hasNext())
    }

    @Test
    fun `pageCount 未知时用 limit 判断（列表满即可能还有下一页）`() {
        // limit=20 且列表满 20 视为可能还有下一页
        assertTrue(PageData(list = List(20) { Vod() }, page = 1, limit = 20).hasNext())
        // 列表不满 20 视为到底
        assertFalse(PageData(list = List(3) { Vod() }, page = 1, limit = 20).hasNext())
    }

    @Test
    fun `pageCount 与 limit 都未知时列表非空视为可能还有下一页`() {
        assertTrue(PageData(list = listOf(Vod()), page = 1).hasNext())
        assertFalse(PageData(list = emptyList(), page = 1).hasNext())
    }

    @Test
    fun `HomeData filters 默认空`() {
        val home = HomeData()
        assertTrue(home.filters.isEmpty())
    }

    @Test
    fun `FilterOption 与 VodFilter 默认值`() {
        val opt = FilterOption()
        assertEquals("", opt.name)
        assertEquals("", opt.value)
        val f = VodFilter()
        assertTrue(f.values.isEmpty())
    }
}
