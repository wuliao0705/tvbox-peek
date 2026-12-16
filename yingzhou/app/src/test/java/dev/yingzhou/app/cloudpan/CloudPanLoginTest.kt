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

class CloudPanWebLoginTest {

    @Test
    fun `十家网盘都有App内登录规格`() {
        assertEquals(10, CloudPanWebLoginSpecs.all.size)
        CloudPanWebLoginSpecs.all.forEach {
            assertTrue(it.loginUrl.startsWith("https://"))
            assertTrue(it.cookieUrls.isNotEmpty())
        }
        assertEquals("https://www.guangyapan.com",
            CloudPanWebLoginSpecs.of(CloudPanProvider.GUANGYA)!!.loginUrl)
        assertTrue(CloudPanLoginMethod.WEB in
            CloudPanLoginSpecs.of(CloudPanProvider.GUANGYA)!!.methods)
    }

    @Test
    fun `Cookie合并去重`() {
        assertEquals("a=1; b=3; c=4",
            CloudPanWebCapture.mergeCookies(listOf("a=1; b=2", "b=3; c=4", "")))
    }

    @Test
    fun `自动保存只认登录标记`() {
        // 匿名访客 Cookie 不自动保存
        assertNull(CloudPanWebCapture.credential(CloudPanProvider.QUARK,
            "visitor=abcdefghijklmnop; other=value123456", emptyMap(), auto = true))
        // 有 __puus 标记才自动保存
        val cred = CloudPanWebCapture.credential(CloudPanProvider.QUARK,
            "__puus=abc123; __uid=xyz789; other=value123456", emptyMap(), auto = true)
        assertNotNull(cred)
        assertTrue(cred!!["quark_cookie"]!!.contains("__puus=abc123"))
        // 手动完成登录可捕获无标记 Cookie
        assertNotNull(CloudPanWebCapture.credential(CloudPanProvider.MOBILE139,
            "session=abcdefghijklmnop; other=value123456", emptyMap(), auto = false))
    }

    @Test
    fun `Token类网盘从页面存储捕获`() {
        // 阿里 refresh_token 藏在 token JSON 里
        val ali = CloudPanWebCapture.credential(CloudPanProvider.ALIYUN, "",
            mapOf("token" to """{"access_token":"a1","refresh_token":"r1234567890abcdef"}"""),
            auto = true)
        assertEquals("r1234567890abcdef", ali!!["aliyun_refresh_token"])
        // 123 authorToken 去 Bearer 前缀
        val pan123 = CloudPanWebCapture.credential(CloudPanProvider.PAN123, "",
            mapOf("authorToken" to "Bearer eyJhbGciOiJIUzI1NiJ9token"), auto = true)
        assertEquals("eyJhbGciOiJIUzI1NiJ9token", pan123!!["pan123_token"])
        // AList token
        val alist = CloudPanWebCapture.credential(CloudPanProvider.ALIST, "",
            mapOf("token" to "alist-token-123456"), auto = true)
        assertEquals("alist-token-123456", alist!!["alist_token"])
        // 光鸭 token 存入 guangya_cookie 且格式校验放行
        val gy = CloudPanWebCapture.credential(CloudPanProvider.GUANGYA, "",
            mapOf("access_token" to "guangya-token-123456"), auto = true)
        assertEquals("guangya-token-123456", gy!!["guangya_cookie"])
        assertNull(CloudPanCredentialCheck.check(CloudPanProvider.GUANGYA, gy))
    }

    @Test
    fun `页面存储解析`() {
        val raw = "\"{\\\"token\\\":\\\"abc123456789\\\"}\""
        assertEquals("abc123456789", CloudPanWebCapture.parseStorage(raw)["token"])
        assertTrue(CloudPanWebCapture.parseStorage("null").isEmpty())
        assertTrue(CloudPanWebCapture.parseStorage(null).isEmpty())
    }
}
