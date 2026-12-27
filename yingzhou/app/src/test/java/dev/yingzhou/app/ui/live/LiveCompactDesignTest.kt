package dev.yingzhou.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 全页设计升级：直播紧凑令牌。本机无 JDK，未运行。 */
class LiveCompactDesignTest {
    @Test fun compactTokens() {
        assertEquals(16, LIVE_PAGE_MARGIN_DP)
        assertEquals(12, LIVE_CARD_PADDING_DP)
        assertEquals(8, LIVE_CARD_GAP_DP)
        assertEquals(14, liveRadiusDp(16))
        assertEquals(18, liveRadiusDp(22))
        assertEquals(17f, liveTitleSp(22f), 0f)
        assertEquals(18f, liveTitleSp(22f, banner = true), 0f)
        assertEquals(15f, LIVE_CHANNEL_TITLE_SP, 0f)
        assertEquals(48, LIVE_INNER_MIN_TOUCH_DP)
    }

    /** 有源频道不显示回归：头部收起只裁头部，细条出现、列表恒可见。 */
    @Test fun collapsedHeaderKeepsChannelsVisible() {
        assertTrue(liveCollapsedStripVisible(0f))
        assertTrue(liveCollapsedStripVisible(0.01f))
        assertFalse(liveCollapsedStripVisible(0.5f))
        assertFalse(liveCollapsedStripVisible(1f))
        assertTrue(liveChannelListVisible(0f))
        assertTrue(liveChannelListVisible(1f))
    }
}
