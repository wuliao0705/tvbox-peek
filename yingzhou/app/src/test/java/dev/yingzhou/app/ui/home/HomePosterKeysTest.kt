package dev.yingzhou.app.ui.home

import dev.yingzhou.app.data.Vod
import org.junit.Assert.assertEquals
import org.junit.Test

/** 优化17：首页海报稳定 key——不带 index，重复条目去重保唯一。 */
class HomePosterKeysTest {

    @Test
    fun `以vodId为身份且不带index`() {
        val keys = homePosterKeys(listOf(
            Vod(vodId = "a", vodName = "甲"),
            Vod(vodId = "b", vodName = "乙"),
        ))
        assertEquals(listOf("vod:a", "vod:b"), keys)
    }

    @Test
    fun `重复条目按出现次序加后缀`() {
        val keys = homePosterKeys(listOf(
            Vod(vodId = "a"), Vod(vodId = "a"), Vod(vodId = "a"),
        ))
        assertEquals(listOf("vod:a", "vod:a#1", "vod:a#2"), keys)
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `vodId为空时用片名`() {
        val keys = homePosterKeys(listOf(
            Vod(vodName = "无名片"), Vod(vodName = "无名片"),
        ))
        assertEquals(listOf("vod:无名片", "vod:无名片#1"), keys)
    }

    @Test
    fun `分页追加不改变已有key`() {
        val first = homePosterKeys(listOf(Vod(vodId = "a"), Vod(vodId = "b")))
        val appended = homePosterKeys(listOf(
            Vod(vodId = "a"), Vod(vodId = "b"), Vod(vodId = "c")))
        assertEquals(first, appended.take(2))
    }
}
