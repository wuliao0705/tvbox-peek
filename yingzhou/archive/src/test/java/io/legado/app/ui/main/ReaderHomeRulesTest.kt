package io.legado.app.ui.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderHomeRulesTest {

    @Test
    fun `bottom bar is fixed four keys with return home last`() {
        assertEquals(
            listOf(
                ReaderHomeRules.BottomKey.BOOKSHELF,
                ReaderHomeRules.BottomKey.DISCOVERY,
                ReaderHomeRules.BottomKey.BOOK_SOURCE,
                ReaderHomeRules.BottomKey.RETURN_HOME
            ),
            ReaderHomeRules.bottomKeys
        )
        assertEquals(2, ReaderHomeRules.pagerKeys.size)
        assertTrue(ReaderHomeRules.isPagerKey(ReaderHomeRules.BottomKey.BOOKSHELF))
        assertTrue(ReaderHomeRules.isPagerKey(ReaderHomeRules.BottomKey.DISCOVERY))
        assertTrue(ReaderHomeRules.isActionKey(ReaderHomeRules.BottomKey.BOOK_SOURCE))
        assertTrue(ReaderHomeRules.isActionKey(ReaderHomeRules.BottomKey.RETURN_HOME))
        assertEquals(0, ReaderHomeRules.pagerPosition(ReaderHomeRules.BottomKey.BOOKSHELF))
        assertEquals(1, ReaderHomeRules.pagerPosition(ReaderHomeRules.BottomKey.DISCOVERY))
        assertEquals(-1, ReaderHomeRules.pagerPosition(ReaderHomeRules.BottomKey.RETURN_HOME))
        assertEquals(
            ReaderHomeRules.BottomKey.BOOKSHELF,
            ReaderHomeRules.keyAtPagerPosition(99)
        )
    }

    @Test
    fun `dock cluster matches main interface formula`() {
        // 54 * 4.36 / 4 * 4 + 8 = 243.44
        assertEquals(243.44f, ReaderHomeRules.dockClusterWidthDp(4), 0.01f)
        // 360dp 屏：(360-243.44)/2 = 58.28
        assertEquals(58.28f, ReaderHomeRules.dockSidePaddingDp(360f, 4), 0.01f)
        // 窄屏不低于最小留边
        assertEquals(12f, ReaderHomeRules.dockSidePaddingDp(240f, 4), 0.01f)
        assertEquals(12f, ReaderHomeRules.dockSidePaddingDp(0f, 4), 0.01f)
    }

    @Test
    fun `legacy discovery normalizes to modern suite kept`() {
        assertEquals("modern", ReaderHomeRules.normalizeDiscoveryMode("legacy"))
        assertEquals("modern", ReaderHomeRules.normalizeDiscoveryMode("modern"))
        assertEquals("modern", ReaderHomeRules.normalizeDiscoveryMode(null))
        assertEquals("modern", ReaderHomeRules.normalizeDiscoveryMode(""))
        assertEquals("modern", ReaderHomeRules.normalizeDiscoveryMode("unknown"))
        assertEquals("suite", ReaderHomeRules.normalizeDiscoveryMode("suite"))
    }

    @Test
    fun `bookshelf single skeleton regardless of stored style`() {
        assertEquals(0, ReaderHomeRules.normalizeBookshelfGroupStyle(0))
        assertEquals(0, ReaderHomeRules.normalizeBookshelfGroupStyle(1))
        assertEquals(0, ReaderHomeRules.normalizeBookshelfGroupStyle(-1))
        assertEquals(0, ReaderHomeRules.normalizeBookshelfGroupStyle(99))
    }

    @Test
    fun `section headers depend on content not hero`() {
        assertFalse(ReaderHomeRules.shelfSectionHeaderVisible(0, 0))
        assertTrue(ReaderHomeRules.shelfSectionHeaderVisible(1, 0))
        assertTrue(ReaderHomeRules.shelfSectionHeaderVisible(0, 2))
        assertFalse(ReaderHomeRules.discoverSectionHeaderVisible(0))
        assertTrue(ReaderHomeRules.discoverSectionHeaderVisible(1))
    }

    @Test
    fun `empty actions and login visibility`() {
        assertEquals(
            ReaderHomeRules.EmptyAction.SEARCH_BOOK,
            ReaderHomeRules.emptyAction(isBookshelf = true)
        )
        assertEquals(
            ReaderHomeRules.EmptyAction.MANAGE_BOOK_SOURCE,
            ReaderHomeRules.emptyAction(isBookshelf = false)
        )
        assertTrue(ReaderHomeRules.loginButtonVisible(hasLoginUrl = true))
        assertFalse(ReaderHomeRules.loginButtonVisible(hasLoginUrl = false))
    }

    @Test
    fun `bottom design matches main interface`() {
        assertEquals(24f, ReaderHomeRules.bottomBarRadiusDp("glass"), 0.01f)
        assertEquals(18f, ReaderHomeRules.bottomBarRadiusDp("frosted"), 0.01f)
        assertEquals(14f, ReaderHomeRules.bottomBarRadiusDp("solid"), 0.01f)
        assertEquals(24, ReaderHomeRules.bottomBarIconSlotDp("small"))
        assertEquals(30, ReaderHomeRules.bottomBarIconSlotDp("normal"))
        assertEquals(34, ReaderHomeRules.bottomBarIconSlotDp("large"))
        assertEquals(24, ReaderHomeRules.bottomBarGlyphDp("normal"))
        assertTrue(ReaderHomeRules.bottomIndicatorPersistent("glass"))
        assertTrue(ReaderHomeRules.bottomIndicatorIsLine("solid"))
        assertFalse(ReaderHomeRules.bottomIndicatorIsLine("glass"))
    }
}
