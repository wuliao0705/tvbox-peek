package dev.yingzhou.app.ui

import dev.yingzhou.app.player.PreloadPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 离线横幅规则：只确证无网才提示，未知不误报，文案带下一步。 */
class OfflineRulesTest {
    @Test fun onlyOfflineShows() {
        assertTrue(OfflineRules.shouldShow(PreloadPolicy.Network.OFFLINE))
        assertFalse(OfflineRules.shouldShow(PreloadPolicy.Network.WIFI))
        assertFalse(OfflineRules.shouldShow(PreloadPolicy.Network.METERED))
        assertFalse(OfflineRules.shouldShow(PreloadPolicy.Network.UNKNOWN))
    }

    @Test fun bannerTextHasRecoveryAction() {
        val text = OfflineRules.bannerText()
        assertTrue(text.contains("无网络"))
        assertTrue(text.contains("重试") || text.contains("刷新"))
        assertEquals(text, OfflineRules.bannerText())
    }
}
