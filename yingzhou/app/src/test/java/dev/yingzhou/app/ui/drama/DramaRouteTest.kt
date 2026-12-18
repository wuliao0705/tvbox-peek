package dev.yingzhou.app.ui.drama

import dev.yingzhou.app.data.Episode
import dev.yingzhou.app.data.PlayGroup
import org.junit.Assert.assertEquals
import org.junit.Test

class DramaRouteTest {
    private val groups = listOf(
        PlayGroup("🎬自动优选", listOf(Episode("第1集", "t-auto"))),
        PlayGroup("📺高清1080", listOf(Episode("第1集", "t-1080"))),
        PlayGroup("🪶省流480", listOf(Episode("第1集", ""))),
    )

    @Test fun preferredRouteFirstThenFallbacks() {
        assertEquals(listOf(1, 0), DramaRules.routeOrder(groups, 1))
        assertEquals(listOf(0, 1), DramaRules.routeOrder(groups, 0))
    }

    @Test fun routeRememberedByName() {
        assertEquals(1, DramaRules.routeIndexByName(groups, "📺高清1080"))
        assertEquals(-1, DramaRules.routeIndexByName(groups, "不存在"))
        assertEquals(-1, DramaRules.routeIndexByName(groups, ""))
    }
}
