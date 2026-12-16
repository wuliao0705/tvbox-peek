package dev.yingzhou.app.reader.bookshelf

import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.player.RecommendationSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingShelfRulesTest {
    private fun book(id: String, name: String, author: String = "", type: String = "",
        group: String = "默认", pinned: Boolean = false, lastRead: Long = 0, created: Long = 0) =
        ShelfBook(
            key = ReadingShelfRules.key("src", id),
            vod = Vod(vodId = id, vodName = name, author = author, typeName = type),
            origin = RecommendationSnapshot("src", "", "", "LEGADO", null),
            sourceName = "测试源", group = group, pinned = pinned,
            createdAt = created, updatedAt = created, lastReadAt = lastRead,
        )

    private val books = listOf(
        book("1", "斗破苍穹", "天蚕土豆", "玄幻·热血", group = "追更", lastRead = 10),
        book("2", "武动乾坤", "天蚕土豆", "玄幻", lastRead = 20),
        book("3", "某漫画", "画师", "漫画/热血", group = "追更", pinned = true),
    )

    @Test fun tagsDerivedFromKind() {
        // 同数按名称升序（Unicode 序：热血 < 玄幻）。
        assertEquals(listOf("热血" to 2, "玄幻" to 2, "漫画" to 1), ReadingShelfRules.shelfTags(books))
        assertEquals(listOf("玄幻", "热血"), ReadingShelfRules.bookTags(books[0]))
    }

    @Test fun groupTagQueryCombine() {
        assertEquals(listOf("1"), ReadingShelfRules.select(books, group = "追更", tag = "玄幻")
            .map { it.vod.vodId })
        assertEquals(listOf("2", "1"), ReadingShelfRules.select(books, query = "天蚕")
            .map { it.vod.vodId })
        assertEquals(listOf("3"), ReadingShelfRules.select(books, tag = "漫画").map { it.vod.vodId })
    }

    @Test fun pinnedFirstThenRecent() {
        assertEquals(listOf("3", "2", "1"), ReadingShelfRules.select(books).map { it.vod.vodId })
    }

    @Test fun queryMatchesAuthorAndTag() {
        assertEquals(2, ReadingShelfRules.select(books, query = "热血").size)
        assertEquals(1, ReadingShelfRules.select(books, query = "画师").size)
    }
}
