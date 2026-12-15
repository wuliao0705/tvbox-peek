package dev.yingzhou.app.cloudpan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudPanLoginTest {

    @Test
    fun `十家网盘加服务都有登录规格`() {
        val providers = CloudPanLoginSpecs.all.map { it.provider }
        assertEquals(12, providers.size)
        listOf(CloudPanProvider.QUARK, CloudPanProvider.UC, CloudPanProvider.BAIDU,
            CloudPanProvider.XUNLEI, CloudPanProvider.MOBILE139, CloudPanProvider.PAN115,
            CloudPanProvider.PAN123, CloudPanProvider.TIANYI, CloudPanProvider.ALIYUN,
            CloudPanProvider.GUANGYA, CloudPanProvider.ALIST, CloudPanProvider.WEBDAV)
            .forEach { assertTrue(it in providers) }
        // 网页/扫码登录指向官方入口
        assertEquals("https://pan.quark.cn", CloudPanLoginSpecs.of(CloudPanProvider.QUARK)!!.webUrl)
        assertTrue(CloudPanLoginMethod.SCAN in CloudPanLoginSpecs.of(CloudPanProvider.QUARK)!!.methods)
        assertEquals(listOf(CloudPanLoginMethod.SERVICE),
            CloudPanLoginSpecs.of(CloudPanProvider.ALIST)!!.methods)
    }

    @Test
    fun `凭据格式校验`() {
        assertNull(CloudPanCredentialCheck.check(CloudPanProvider.QUARK,
            mapOf("quark_cookie" to "__puus=abc123; __uid=xyz789; other=value123456")))
        assertNotNull(CloudPanCredentialCheck.check(CloudPanProvider.QUARK,
            mapOf("quark_cookie" to "没有等号的一串文字没有等号的一串文字")))
        assertNotNull(CloudPanCredentialCheck.check(CloudPanProvider.QUARK,
            mapOf("quark_cookie" to "")))
        assertNotNull(CloudPanCredentialCheck.check(CloudPanProvider.ALIST,
            mapOf("alist_server" to "192.168.1.2:5244", "alist_token" to "t")))
        assertNull(CloudPanCredentialCheck.check(CloudPanProvider.ALIST,
            mapOf("alist_server" to "http://192.168.1.2:5244", "alist_token" to "t")))
        assertNull(CloudPanCredentialCheck.check(CloudPanProvider.WEBDAV,
            mapOf("webdav_server" to "https://dav.example.com",
                "webdav_username" to "u", "webdav_password" to "")))
    }

    @Test
    fun `源名识别需要分发的网盘`() {
        assertEquals(listOf(CloudPanProvider.QUARK),
            CloudPanCredentialDistributor.providersForSource("夸克影视"))
        assertTrue(CloudPanProvider.PAN115 in
            CloudPanCredentialDistributor.providersForSource("115资源站"))
        assertTrue(CloudPanCredentialDistributor.providersForSource("普通采集站").isEmpty())
    }

    @Test
    fun `每日测试到期判定`() {
        val now = 1_700_000_000_000L
        val fresh = CloudPanLoginState(CloudPanProvider.QUARK,
            CloudPanLoginStatus.LOGGED_IN, lastTestAt = now - 1000)
        assertFalse(fresh.testDue(now))
        val stale = fresh.copy(lastTestAt = now - CloudPanLoginState.DAY_MS - 1)
        assertTrue(stale.testDue(now))
        val never = fresh.copy(lastTestAt = 0)
        assertTrue(never.testDue(now))
        val loggedOut = CloudPanLoginState(CloudPanProvider.QUARK,
            CloudPanLoginStatus.NOT_LOGGED_IN)
        assertFalse(loggedOut.testDue(now))
    }

    @Test
    fun `光鸭别名归一`() {
        assertEquals("guangya_cookie", CloudPanProvider.canonicalCredentialKey("guangya_token"))
        assertEquals(CloudPanProvider.GUANGYA,
            CloudPanProvider.credentialKeyToProvider["guangya_cookie"])
    }
}
