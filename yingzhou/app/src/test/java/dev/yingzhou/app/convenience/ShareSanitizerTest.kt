package dev.yingzhou.app.convenience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareSanitizerTest {

    @Test fun stripsSensitiveParamsUserinfoAndHeaders() {
        val result = ShareSanitizer.sanitize(
            "看这个 https://user:pass@example.com/play?id=7&token=abc&sign=xyz 好看\n" +
                "Cookie: session=secret",
        )
        assertFalse(result.text.contains("abc"))
        assertFalse(result.text.contains("pass"))
        assertFalse(result.text.contains("session=secret"))
        assertTrue(result.text.contains("id=7"))
        assertTrue(result.changed)
        assertTrue(result.previewNote().contains("已剥离"))
    }

    @Test fun cleanTextUnchanged() {
        val result = ShareSanitizer.sanitize("庆余年 更新至12集")
        assertEquals("庆余年 更新至12集", result.text)
        assertFalse(result.changed)
    }

    @Test fun deepLinkOnlyTitleAndCoordinates() {
        val link = ShareSanitizer.titleDeepLink("庆余年", episode = 12, positionMs = 193_000)
        assertTrue(link!!.startsWith("yingzhou://open/search?q="))
        assertTrue(link.contains("&ep=12"))
        assertTrue(link.contains("&pos=193000"))
        // 越界坐标不带、不编造
        val bad = ShareSanitizer.titleDeepLink("庆余年", episode = -1, positionMs = -5)
        assertFalse(bad!!.contains("ep="))
        assertEquals(null, ShareSanitizer.titleDeepLink("  "))
    }

    @Test fun titleShareContainsCodeAndLinkSanitized() {
        val result = ShareSanitizer.titleShareText(
            "庆余年", "更新至12集 https://example.com/x?token=leak", "电视剧")
        assertTrue(result.text.contains("YZ1.title."))
        assertTrue(result.text.contains("yingzhou://open/search?q="))
        assertFalse(result.text.contains("leak"))
    }
}
