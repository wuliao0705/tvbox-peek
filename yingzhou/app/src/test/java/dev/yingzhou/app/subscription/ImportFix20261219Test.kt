package dev.yingzhou.app.subscription

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 23 条推荐接口真机导入失败四例回归：
 * clun 403 UA 梯队、哈吉米中文路径不截断、东篱 **base64（21 已覆盖，
 * 这里锁定形态）、直播 M3U 分流摘要、错误文案不带英文类名。
 * 仓库交付环境无 JDK，这些用例未实际执行。
 */
class ImportFix20261219Test {
    private fun respond(request: Request, code: Int, body: String = ""): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(code).message("test")
            .body(body.toResponseBody("application/json".toMediaType())).build()

    private fun transport(interceptor: Interceptor) = SubscriptionTransport(
        OkHttpClient.Builder().addInterceptor(interceptor).build(),
        PlatformHttpTransport.Downloader { _, _, _, _ -> null })

    @Test fun chineseFilenameNotTruncated() {
        val url = "https://17264.kstore.space/哈基米.png"
        assertEquals(url, SubscriptionUrls.cleanInput(url))
        assertEquals(url, SubscriptionUrls.cleanInput("哈吉米：$url（159 站）"))
        assertEquals(url, SubscriptionUrls.cleanInput("${url}好用记得收藏"))
        assertEquals(url, SubscriptionUrls.cleanInput("17264.kstore.space/哈基米.png"))
        assertEquals("https://17264.kstore.space/%E5%93%88%E5%9F%BA%E7%B1%B3.png",
            SubscriptionUrls.normalize(SubscriptionUrls.cleanInput(url)))
        // 查询里的中文逗号经全角转半角后保留，不在提取时截断（评审 P2）。
        assertEquals("https://example.com/?q=你好,世界",
            SubscriptionUrls.cleanInput("https://example.com/?q=你好，世界"))
    }

    @Test fun forbiddenRetriesWithUaLadderAndReferer() {
        val requests = CopyOnWriteArrayList<Request>()
        val transport = transport { chain ->
            val request = chain.request(); requests += request
            if (requests.size < 3) respond(request, 403)
            else respond(request, 200, """{"sites":[]}""")
        }
        val result = transport.download("https://clun.top/box.json", emptyMap(), 1024 * 1024)
        assertEquals("""{"sites":[]}""", String(result.bytes))
        assertEquals(3, requests.size)
        assertTrue(requests[0].header("User-Agent").orEmpty().startsWith("Mozilla/5.0"))
        assertEquals("okhttp/4.12.0", requests[1].header("User-Agent"))
        assertEquals("https://clun.top/", requests[1].header("Referer"))
        assertTrue(requests[2].header("User-Agent").orEmpty().startsWith("Dalvik/"))
    }

    @Test fun forbiddenExhaustedGivesHumanHint() {
        val requests = CopyOnWriteArrayList<Request>()
        val transport = transport { chain ->
            val request = chain.request(); requests += request; respond(request, 403)
        }
        try {
            transport.download("https://clun.top/lib/iptv.m3u", emptyMap(), 1024 * 1024)
            fail("应抛 403")
        } catch (e: SubscriptionFailure) {
            assertEquals(SubscriptionTransport.UA_LADDER.size, requests.size)
            assertTrue(e.message.orEmpty().contains("疑似站方拦截"))
            assertTrue(e.message.orEmpty().contains("换网络"))
            assertFalse(e.message.orEmpty().contains("授权"))
        }
    }

    @Test fun notFoundDoesNotRetry() {
        val requests = CopyOnWriteArrayList<Request>()
        val transport = transport { chain ->
            val request = chain.request(); requests += request; respond(request, 404)
        }
        try {
            transport.download("https://17264.kstore.space/", emptyMap(), 1024)
            fail("应抛 404")
        } catch (e: SubscriptionFailure) {
            assertEquals(1, requests.size)
            assertTrue(e.message.orEmpty().contains("中文文件名不要漏"))
        }
    }

    @Test fun callerUaRespectedNoLadder() {
        val requests = CopyOnWriteArrayList<Request>()
        val transport = transport { chain ->
            val request = chain.request(); requests += request; respond(request, 403)
        }
        try {
            transport.download("https://clun.top/box.json",
                mapOf("User-Agent" to "CustomUA/1.0"), 1024)
            fail("应抛 403")
        } catch (_: SubscriptionFailure) {
            assertEquals(1, requests.size)
            assertEquals("CustomUA/1.0", requests[0].header("User-Agent"))
        }
    }

    @Test fun dongliStarStarBase64Decodes() {
        // 东篱实测形态：随机前缀 + ** + base64(配置 JSON)
        val json = """{"sites":[{"key":"a","name":"站A","type":1,"api":"https://example.com/api"}]}"""
        val wrapped = "SWKYkz1W**" + Base64.getEncoder().encodeToString(json.toByteArray())
        assertEquals(json, SubscriptionCodec.decode(wrapped.toByteArray()))
        val config = SubscriptionParser.parse("https://chigua.eu.org", wrapped)
        assertEquals(1, config.sites.size)
    }

    @Test fun failureMessageHasNoClassName() {
        val failure = SubscriptionFailure.from(
            IllegalStateException("boom"), "格式")
        assertFalse(failure.message.orEmpty().contains("IllegalStateException"))
        assertTrue(failure.message.orEmpty().contains("无法解析"))
        assertTrue(failure.rootCause.contains("IllegalStateException"))
    }

    @Test fun liveM3uImportSummaryNotesLiveZone() {
        val m3u = "#EXTM3U\n#EXTINF:-1,频道一\nhttps://example.com/live.m3u8\n"
        val config = SubscriptionParser.parse("https://clun.top/lib/iptv.m3u", m3u)
        assertEquals(1, config.liveCount)
        assertTrue(config.liveNote.contains("已转到直播区块"))
        assertTrue(config.importSummary.contains("已转到直播区块"))
    }
}
