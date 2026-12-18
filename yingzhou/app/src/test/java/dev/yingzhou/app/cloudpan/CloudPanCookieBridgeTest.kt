package dev.yingzhou.app.cloudpan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CloudPanCookieBridgeTest {
    private val values = mapOf("baidu_cookie" to "BDUSS=x", "quark_cookie" to "q=y")

    @Test fun baiduHostGetsBaiduCookie() {
        assertEquals("BDUSS=x", CloudPanCookieBridge.cookieForHost("pan.baidu.com", values))
        assertEquals("BDUSS=x", CloudPanCookieBridge.cookieForHost("yun.baidu.com", values))
    }

    @Test fun quarkHostGetsQuarkCookie() {
        assertEquals("q=y", CloudPanCookieBridge.cookieForHost("drive.quark.cn", values))
    }

    @Test fun thirdPartyHostGetsNothing() {
        assertNull(CloudPanCookieBridge.cookieForHost("example.com", values))
        assertNull(CloudPanCookieBridge.cookieForHost("pan.baidu.com.evil.com", values))
    }
}
