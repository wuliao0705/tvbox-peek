package dev.yingzhou.app.data
import org.junit.Assert.assertEquals
import org.junit.Test
class FriendlySourceNameTest {
    @Test fun hidesCustomUuid() {
        assertEquals("自定义源", FriendlySourceName.of("custom_cd27d585-c43d-49aa-bbbb-cccccccccccc.py"))
        assertEquals("自定义源", FriendlySourceName.of("/data/custom_cd27d585-c43d-49aa.py"))
        assertEquals("红果短剧", FriendlySourceName.of("红果短剧.py"))
        assertEquals("当前接口 · 自定义源", FriendlySourceName.label("当前接口 · custom_cd27d585-c43d-49aa"))
    }
}
