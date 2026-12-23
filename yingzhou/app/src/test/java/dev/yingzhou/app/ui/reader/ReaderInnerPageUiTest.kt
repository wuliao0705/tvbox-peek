package dev.yingzhou.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 53路D 阅读内页统一规则：选中✓、横屏双列/限宽、正文最大宽。未运行（本机无 Java）。 */
class ReaderInnerPageUiTest {
    @Test fun choiceLabelAddsCheckOnceOnlyWhenSelected() {
        assertEquals("✓ 玄幻", readerChoiceLabel("玄幻", true))
        assertEquals("✓ 玄幻", readerChoiceLabel("✓ 玄幻", true))
        assertEquals("玄幻", readerChoiceLabel("玄幻", false))
    }

    @Test fun shelfListIsTwoColumnsInLandscapeWidthOnly() {
        assertEquals(1, readerShelfListColumns(360, 1f))
        assertEquals(1, readerShelfListColumns(599, 1f))
        assertEquals(2, readerShelfListColumns(600, 1f))
        assertEquals(2, readerShelfListColumns(900, 1.29f))
        // 大字体回单列，保书名/章节可读
        assertEquals(1, readerShelfListColumns(900, 1.3f))
    }

    @Test fun discoveryColumnsRespectUserChoiceAndWideScreen() {
        assertEquals(1, readerDiscoveryColumns(1200, twoColumns = false, fontScale = 1f))
        assertEquals(2, readerDiscoveryColumns(360, twoColumns = true, fontScale = 1f))
        assertEquals(2, readerDiscoveryColumns(899, twoColumns = true, fontScale = 1f))
        assertEquals(3, readerDiscoveryColumns(900, twoColumns = true, fontScale = 1f))
        assertEquals(2, readerDiscoveryColumns(1200, twoColumns = true, fontScale = 1.3f))
    }

    @Test fun innerAndPanelWidthsAreCappedInLandscape() {
        assertEquals(360, readerInnerMaxWidthDp(360))
        assertEquals(760, readerInnerMaxWidthDp(1280))
        assertEquals(360, readerPanelMaxWidthDp(360))
        assertEquals(640, readerPanelMaxWidthDp(1280))
    }

    @Test fun bodyMaxWidthMatchesPaginationCaps() {
        assertEquals(960, readerBodyMaxWidthDp(landscape = true))
        assertEquals(670, readerBodyMaxWidthDp(landscape = false))
        assertTrue(readerIsLandscape(900, 400))
        assertFalse(readerIsLandscape(400, 900))
        assertFalse(readerIsLandscape(600, 600))
    }
}
