package dev.yingzhou.app.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveMigrationRulesTest {
    @Test fun exploreDotStates() {
        assertEquals(ExploreDot.NONE, exploreDot(false, true, true))
        assertEquals(ExploreDot.ON, exploreDot(true, true, true))
        assertEquals(ExploreDot.OFF, exploreDot(true, false, true))
        assertEquals(ExploreDot.OFF, exploreDot(true, true, false))
    }
    @Test fun shelfIdentityMatching() {
        val shelf = listOf(ShelfIdentity("s1", "b1", "《斗破苍穹》", "天蚕土豆"))
        assertTrue(isOnShelf(ShelfIdentity("s1", "b1", "斗破苍穹", ""), shelf))
        assertTrue(isOnShelf(ShelfIdentity("s2", "x", "斗破苍穹", "天蚕土豆"), shelf))
        assertFalse(isOnShelf(ShelfIdentity("s2", "x", "斗破苍穹", "别人"), shelf))
        assertFalse(isOnShelf(ShelfIdentity("s2", "x", "斗破苍穹", ""), shelf))
    }
    @Test fun shelfIndexMatchesPairwiseSemantics() {
        val shelf = listOf(
            ShelfIdentity("s1", "b1", "同名书", "甲"),
            ShelfIdentity("s1", "b2", "无作者书", ""),
            ShelfIdentity("s2", "", "只有名字", "乙"),
            ShelfIdentity("", "", "", ""),
        )
        val index = ShelfIndex(shelf)
        val candidates = listOf(
            ShelfIdentity("s1", "b1", "同名书", "丙"),   // id 命中，作者冲突不挡
            ShelfIdentity("s1", "b9", "同名书", "丙"),   // 同源同名但作者冲突
            ShelfIdentity("s1", "b9", "同名书", ""),     // 同源同名，候选缺作者
            ShelfIdentity("s9", "b9", "同名书", "甲"),   // 书名+作者跨源
            ShelfIdentity("s1", "b9", "无作者书", "丁"), // 在架缺作者
            ShelfIdentity("s9", "b9", "无作者书", "丁"), // 异源且作者对不上
            ShelfIdentity("s2", "x", "只有名字", ""),    // 书名+同源
            ShelfIdentity("", "", "", ""),               // 空身份永不命中
            ShelfIdentity("s1", "b1", "", ""),           // 只靠 id
        )
        candidates.forEach { assertEquals("$it", isOnShelf(it, shelf), index.contains(it)) }
        assertTrue(index.contains(candidates[0]))
        assertFalse(index.contains(candidates[1]))
        assertTrue(index.contains(candidates[2]))
        assertTrue(index.contains(candidates[4]))
        assertFalse(index.contains(candidates[5]))
    }
    @Test fun validateSubtitleText() {
        assertEquals("校验通过 · 搜索返回 3 本", validateSubtitle(true, "搜索返回 3 本"))
        assertTrue(validateSubtitle(false, "x".repeat(200)).length <= 80)
        assertEquals("", validateSubtitle(true, "  "))
    }
}
