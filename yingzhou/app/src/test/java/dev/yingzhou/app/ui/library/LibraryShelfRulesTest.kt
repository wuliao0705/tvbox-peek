package dev.yingzhou.app.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryShelfRulesTest {
    @Test fun `功能页默认三卡一行且卡片固定区`() {
        assertEquals(3, LibraryShelfRules.DEFAULT_COLUMNS)
        assertEquals(40, LibraryShelfRules.CARD_TITLE_HEIGHT_DP)
        assertEquals(32, LibraryShelfRules.CARD_CAPTION_HEIGHT_DP)
        assertEquals(24, LibraryShelfRules.CARD_PROGRESS_ZONE_DP)
    }
    @Test fun `继续观看优先可续播`() {
        assertEquals(1, LibraryShelfRules.continueHeroIndex(
            listOf(0L, 500L, 900L), listOf(1000L, 1000L, 1000L)))
        assertEquals(0, LibraryShelfRules.continueHeroIndex(
            listOf(990L), listOf(1000L)))
        assertEquals(-1, LibraryShelfRules.continueHeroIndex(emptyList(), emptyList()))
    }
    @Test fun `收藏分类计数与筛选`() {
        val types = listOf("电影", "剧集", "电影", "", "剧集", "电影")
        assertEquals(listOf("电影" to 3, "剧集" to 2, "未分类" to 1),
            LibraryShelfRules.favoriteCategories(types))
        assertEquals(listOf("a"), LibraryShelfRules.filterFavorites(
            listOf("a", "b"), "电影") { if (it == "a") "电影" else "" })
        assertEquals(emptyList<Pair<String, Int>>(),
            LibraryShelfRules.favoriteCategories(listOf("电影", "电影")))
    }
    @org.junit.Test fun `收藏分类失效回落全部`() {
        assertEquals("电影", LibraryShelfRules
            .effectiveFavoriteCategory("电影", listOf("电影", "剧集")))
        assertEquals(null, LibraryShelfRules
            .effectiveFavoriteCategory("电影", listOf("剧集")))
        assertEquals(null, LibraryShelfRules
            .effectiveFavoriteCategory("电影", emptyList()))
        assertEquals(null, LibraryShelfRules
            .effectiveFavoriteCategory(null, listOf("电影")))
    }
}
