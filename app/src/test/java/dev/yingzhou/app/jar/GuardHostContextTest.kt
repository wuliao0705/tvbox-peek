package dev.yingzhou.app.jar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * aiwex Guard 回归：其 Init.init(Context) 强转 Application，
 * 浏览路径的 ContextWrapper 传进去必 ClassCastException。
 * Guard 站必须拿到真 Application，普通站保留 NEW_TASK 包装层。
 */
class GuardHostContextTest {

    @Test fun guardApisDetected() {
        assertTrue(GuardHostContext.isGuardApi("csp_NewDouBanGuard"))
        assertTrue(GuardHostContext.isGuardApi("csp_PanConfigGuard"))
        assertTrue(GuardHostContext.isGuardApi("csp_wexguard"))
        assertFalse(GuardHostContext.isGuardApi("csp_Douban"))
        assertFalse(GuardHostContext.isGuardApi("csp_XBPQ"))
    }

    @Test fun guardSpiderGetsApplicationOrdinaryGetsWrapper() {
        assertEquals("app", GuardHostContext.spiderContext("wrapped", "app", "csp_NewDouBanGuard"))
        assertEquals("wrapped", GuardHostContext.spiderContext("wrapped", "app", "csp_Douban"))
    }
}
