package dev.yingzhou.app.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化09：找源与直达进播放后同一套呈现，路径只认内联开关。 */
class DetailPlaybackRouteRulesTest {

    @Test fun `cross source result plays inline when inline enabled`() {
        // 录屏场景：榜单找源结果点播放，不再被赶去独立播放页换一套页面。
        assertEquals(
            DetailPlaybackRouteRules.Route.INLINE,
            DetailPlaybackRouteRules.route(inlinePlayEnabled = true, crossSource = true),
        )
    }

    @Test fun `direct source plays inline when inline enabled`() {
        assertEquals(
            DetailPlaybackRouteRules.Route.INLINE,
            DetailPlaybackRouteRules.route(inlinePlayEnabled = true, crossSource = false),
        )
    }

    @Test fun `both paths standalone when inline disabled`() {
        assertEquals(
            DetailPlaybackRouteRules.Route.STANDALONE,
            DetailPlaybackRouteRules.route(inlinePlayEnabled = false, crossSource = true),
        )
        assertEquals(
            DetailPlaybackRouteRules.Route.STANDALONE,
            DetailPlaybackRouteRules.route(inlinePlayEnabled = false, crossSource = false),
        )
    }

    @Test fun `auto inline only for direct entry`() {
        assertTrue(DetailPlaybackRouteRules.autoInlineOnEnter(true, crossSource = false))
        assertFalse(DetailPlaybackRouteRules.autoInlineOnEnter(true, crossSource = true))
        assertFalse(DetailPlaybackRouteRules.autoInlineOnEnter(false, crossSource = false))
    }
}
