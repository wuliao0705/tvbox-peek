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
    @Test fun validateSubtitleText() {
        assertEquals("校验通过 · 搜索返回 3 本", validateSubtitle(true, "搜索返回 3 本"))
        assertTrue(validateSubtitle(false, "x".repeat(200)).length <= 80)
        assertEquals("", validateSubtitle(true, "  "))
    }
}
