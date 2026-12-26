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
import java.io.EOFException
import java.net.SocketException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * 加密接口（pan.meil.wang 2423）真机 TLS 断连的回归单测：
 * 握手 EOF 必须换引擎/连接规格重试，证书校验失败绝不降级，
 * 302 签名地址必须逐跳跟随且带浏览器 UA。
 * 用拦截器注入响应/异常，不依赖真实 socket（CI/本机网络策略都可跑）。
 */
class SubscriptionTransportTest {
    private fun clientWith(interceptor: Interceptor): OkHttpClient =
        OkHttpClient.Builder().addInterceptor(interceptor).build()

    private fun respond(request: Request, code: Int, headers: Map<String, String> = emptyMap(),
        body: String = ""): Response = Response.Builder()
        .request(request).protocol(Protocol.HTTP_1_1).code(code).message("test")
        .apply { headers.forEach { (k, v) -> header(k, v) } }
        .body(body.toResponseBody("application/json".toMediaType()))
        .build()

    private fun handshakeEof(): SSLHandshakeException =
        SSLHandshakeException("handshake").apply { initCause(EOFException()) }

    @Test fun followsRedirectWithBrowserUa() {
        val requests = CopyOnWriteArrayList<Request>()
        val client = clientWith { chain ->
            val request = chain.request(); requests += request
            when {
                request.url.encodedPath.contains("/f/bzds1/meijia.json") ->
                    respond(request, 302, mapOf("Location" to "/api/v4/file/content/xx/0/meijia.json?sign=abc"))
                request.url.encodedPath.contains("/api/v4/file/content/") ->
                    respond(request, 200, body = "2423deadbeef")
                else -> respond(request, 404)
            }
        }
        val transport = SubscriptionTransport(client,
            PlatformHttpTransport.Downloader { _, _, _, _ -> null })
        val result = transport.download(
            "https://pan.meil.wang/f/bzds1/meijia.json", emptyMap(), 1024 * 1024)
        assertEquals("2423deadbeef", String(result.bytes))
        assertTrue(result.url.contains("/api/v4/file/content/"))
        assertEquals(2, requests.size)
        requests.forEach { req ->
            assertTrue(req.header("User-Agent").orEmpty().startsWith("Mozilla/5.0"))
            assertEquals("*/*", req.header("Accept"))
        }
    }

    @Test fun handshakeEofFallsBackToPlatformEngine() {
        // 复刻真机：OkHttp 握手被对端掐断（SSLHandshakeException → EOFException）。
        val platformCalls = AtomicInteger(0)
        val platformHeaders = CopyOnWriteArrayList<Map<String, String>>()
        val client = clientWith { throw handshakeEof() }
        val transport = SubscriptionTransport(client,
            PlatformHttpTransport.Downloader { _, headers, _, _ ->
                platformCalls.incrementAndGet(); platformHeaders += headers
                PlatformHttpTransport.Response(200, null, "2423cafe".toByteArray(), null, "h2")
            })
        val result = transport.download(
            "https://pan.meil.wang/f/bzds1/meijia.json", emptyMap(), 1024 * 1024)
        assertEquals("2423cafe", String(result.bytes))
        assertEquals(1, platformCalls.get())
        // 平台引擎也必须拿到浏览器 UA，而不是 okhttp UA。
        assertTrue(platformHeaders.single().values.any { it.startsWith("Mozilla/5.0") })
    }

    @Test fun platformStickyAcrossRedirect() {
        // 平台引擎成功后 302 签名跳继续走平台引擎，不再回 OkHttp 撞握手。
        val okHttpCalls = AtomicInteger(0)
        val platformUrls = CopyOnWriteArrayList<String>()
        val client = clientWith { okHttpCalls.incrementAndGet(); throw handshakeEof() }
        val transport = SubscriptionTransport(client,
            PlatformHttpTransport.Downloader { url, _, _, _ ->
                platformUrls += url
                if (url.contains("/f/")) PlatformHttpTransport.Response(
                    302, "https://pan.meil.wang/api/v4/file/content/xx/0/meijia.json?sign=abc",
                    ByteArray(0), null, "h2")
                else PlatformHttpTransport.Response(200, null, "2423cafe".toByteArray(), null, "h2")
            })
        val result = transport.download(
            "https://pan.meil.wang/f/bzds1/meijia.json", emptyMap(), 1024 * 1024)
        assertEquals("2423cafe", String(result.bytes))
        assertEquals(1, okHttpCalls.get())
        assertEquals(2, platformUrls.size)
    }

    @Test fun platformUnavailableContinuesDegradedLadder() {
        // 平台引擎不可用（API<34）时不能直接放弃：兼容 TLS、TLS1.2 还要各试一次。
        val okHttpCalls = AtomicInteger(0)
        val platformCalls = AtomicInteger(0)
        val client = clientWith { okHttpCalls.incrementAndGet(); throw handshakeEof() }
        val transport = SubscriptionTransport(client,
            PlatformHttpTransport.Downloader { _, _, _, _ -> platformCalls.incrementAndGet(); null },
            budgetNanos = TimeUnit.SECONDS.toNanos(20))
        try {
            transport.download("https://pan.meil.wang/f/9rqtX/meilansese1.json",
                emptyMap(), 1024 * 1024)
            fail("全部策略被断开时应报错")
        } catch (e: SubscriptionFailure) {
            assertEquals("TLS", e.code)
        }
        assertEquals(1, platformCalls.get())
        assertEquals("默认+兼容TLS+TLS1.2 共三次", 3, okHttpCalls.get())
    }

    @Test fun certFailureNeverDegrades() {
        val okHttpCalls = AtomicInteger(0)
        val platformCalls = AtomicInteger(0)
        val client = clientWith {
            okHttpCalls.incrementAndGet()
            throw SSLHandshakeException("cert").apply { initCause(CertificateException()) }
        }
        val transport = SubscriptionTransport(client,
            PlatformHttpTransport.Downloader { _, _, _, _ -> platformCalls.incrementAndGet(); null })
        try {
            transport.download("https://pan.meil.wang/f/bzds1/meijia.json", emptyMap(), 1024)
            fail("证书校验失败应直接报错")
        } catch (e: SubscriptionFailure) {
            assertEquals("TLS_CERTIFICATE", e.code)
        }
        assertEquals(1, okHttpCalls.get())
        assertEquals(0, platformCalls.get())
    }

    @Test fun interruptionClassification() {
        assertTrue(SubscriptionTransport.isConnectionInterruption(handshakeEof(), "TLS"))
        assertTrue(SubscriptionTransport.isConnectionInterruption(
            SocketException("Connection reset"), "连接"))
        assertTrue(SubscriptionTransport.isConnectionInterruption(EOFException(), "读取"))
        // 正文截断：OkHttp 抛 ProtocolException unexpected end of stream，须换策略重试
        assertTrue(SubscriptionTransport.isConnectionInterruption(
            java.net.ProtocolException("unexpected end of stream"), "读取"))
        // 通用 SSLException（无 EOF 链）在握手阶段也换引擎兜底。
        assertTrue(SubscriptionTransport.isConnectionInterruption(
            javax.net.ssl.SSLException("handshake aborted"), "TLS"))
        // 证书/域名校验失败绝不降级重试。
        val certFailure = SSLHandshakeException("cert").apply { initCause(CertificateException()) }
        assertFalse(SubscriptionTransport.isConnectionInterruption(certFailure, "TLS"))
        assertFalse(SubscriptionTransport.isConnectionInterruption(
            SSLPeerUnverifiedException("hostname"), "TLS"))
        // DNS/超时换策略无用（超时由外层退避重试）。
        assertFalse(SubscriptionTransport.isConnectionInterruption(UnknownHostException("x"), "DNS"))
        assertFalse(SubscriptionTransport.isConnectionInterruption(
            java.net.SocketTimeoutException("t"), "TLS"))
        assertFalse(SubscriptionTransport.isConnectionInterruption(
            SubscriptionFailure("HTTP", "HTTP_403", "拒绝"), "HTTP"))
    }

    @Test fun strategyOrderLadder() {
        assertEquals(
            listOf(SubscriptionTransport.Strategy.DEFAULT, SubscriptionTransport.Strategy.PLATFORM,
                SubscriptionTransport.Strategy.COMPATIBLE_HTTP11, SubscriptionTransport.Strategy.TLS12_HTTP11),
            SubscriptionTransport.strategyOrder(https = true, sticky = null))
        assertEquals(
            listOf(SubscriptionTransport.Strategy.DEFAULT, SubscriptionTransport.Strategy.COMPATIBLE_HTTP11),
            SubscriptionTransport.strategyOrder(https = false, sticky = null))
        // 成功过的策略后续跳优先（302 同站签名地址）。
        assertEquals(SubscriptionTransport.Strategy.PLATFORM,
            SubscriptionTransport.strategyOrder(true, SubscriptionTransport.Strategy.PLATFORM).first())
        assertEquals(SubscriptionTransport.Strategy.DEFAULT,
            SubscriptionTransport.strategyOrder(false, SubscriptionTransport.Strategy.PLATFORM).first())
    }

    @Test fun userInfoBecomesBasicAuthAndRedacts() {
        // 唐门猫源形态 user:pass@host：必须转 Basic 头且地址去凭据。
        val requests = CopyOnWriteArrayList<Request>()
        val client = clientWith { chain ->
            val request = chain.request(); requests += request
            respond(request, 200, body = "ok")
        }
        val transport = SubscriptionTransport(client,
            PlatformHttpTransport.Downloader { _, _, _, _ -> null })
        val result = transport.download(
            "http://user1:pass1@cat.example.com/index.js.md5", emptyMap(), 1024)
        assertEquals("ok", String(result.bytes))
        val req = requests.single()
        assertEquals("", req.url.username)
        assertEquals("Basic " + java.util.Base64.getEncoder()
            .encodeToString("user1:pass1".toByteArray()), req.header("Authorization"))
        assertEquals("http://cat.example.com/index.js.md5",
            SubscriptionTransport.redactUrl("http://user1:pass1@cat.example.com/index.js.md5"))
    }

    @Test fun redirectLocationUserInfoBecomesBasic() {
        // Location 自带 user:pass@：下一跳必须带 Basic 且地址去凭据。
        val requests = CopyOnWriteArrayList<Request>()
        val client = clientWith { chain ->
            val request = chain.request(); requests += request
            if (request.url.encodedPath.contains("/start"))
                respond(request, 302, mapOf(
                    "Location" to "https://user1:pass1@cat.example.com/index.js.md5"))
            else respond(request, 200, body = "ok")
        }
        val transport = SubscriptionTransport(client,
            PlatformHttpTransport.Downloader { _, _, _, _ -> null })
        assertEquals("ok", String(transport.download(
            "https://example.com/start", emptyMap(), 1024).bytes))
        val second = requests[1]
        assertEquals("", second.url.username)
        assertEquals("Basic " + java.util.Base64.getEncoder()
            .encodeToString("user1:pass1".toByteArray()), second.header("Authorization"))
    }

    @Test fun cancelStopsPlatformEngineWait() {
        // 平台引擎阻塞时取消：调用方立刻退出，不等满总时限。
        val platformStarted = java.util.concurrent.CountDownLatch(1)
        val client = clientWith { throw handshakeEof() }
        val transport = SubscriptionTransport(client,
            PlatformHttpTransport.Downloader { _, _, _, _ ->
                platformStarted.countDown()
                Thread.sleep(30_000)
                PlatformHttpTransport.Response(200, null, "late".toByteArray(), null, "h2")
            }, budgetNanos = TimeUnit.SECONDS.toNanos(40))
        val error = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        val thread = Thread {
            try { transport.download("https://example.com/a.json", emptyMap(), 1024) }
            catch (e: Throwable) { error.set(e) }
        }
        thread.start()
        assertTrue(platformStarted.await(5, TimeUnit.SECONDS))
        transport.cancelActiveDownloads()
        thread.join(5_000)
        assertFalse(thread.isAlive)
        assertTrue(error.get() is kotlinx.coroutines.CancellationException)
    }

    @Test fun cancelActiveDownloadsStopsInFlight() {
        // 导入取消：阻塞中的 call 被掐断并抛 CancellationException，不等超时。
        val started = java.util.concurrent.CountDownLatch(1)
        val client = clientWith { chain ->
            started.countDown()
            // 模拟真机 socket 阻塞：call.cancel() 后抛 Canceled。
            repeat(100) {
                if (chain.call().isCanceled()) throw java.io.IOException("Canceled")
                Thread.sleep(100)
            }
            respond(chain.request(), 200, body = "late")
        }
        val transport = SubscriptionTransport(client,
            PlatformHttpTransport.Downloader { _, _, _, _ -> null })
        val error = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        val thread = Thread {
            try { transport.download("https://example.com/a.json", emptyMap(), 1024) }
            catch (e: Throwable) { error.set(e) }
        }
        thread.start()
        assertTrue(started.await(5, TimeUnit.SECONDS))
        transport.cancelActiveDownloads()
        thread.join(5_000)
        assertFalse(thread.isAlive)
        assertTrue(error.get() is kotlinx.coroutines.CancellationException)
    }

    @Test fun timeoutAndDnsEscalateOnlyToPlatform() {
        // 超时/DNS 只升平台引擎（换 DNS/QUIC/路由），不升兼容 TLS
        // 再超时一轮；证书失败永不升。
        val timeout = java.net.SocketTimeoutException("connect timed out")
        assertTrue(SubscriptionTransport.shouldEscalate(timeout, "连接", nextIsPlatform = true))
        assertFalse(SubscriptionTransport.shouldEscalate(timeout, "连接", nextIsPlatform = false))
        assertTrue(SubscriptionTransport.shouldEscalate(
            UnknownHostException("x"), "DNS", nextIsPlatform = true))
        assertFalse(SubscriptionTransport.shouldEscalate(
            UnknownHostException("x"), "DNS", nextIsPlatform = false))
        val certFailure = SSLHandshakeException("cert").apply { initCause(CertificateException()) }
        assertFalse(SubscriptionTransport.shouldEscalate(certFailure, "TLS", nextIsPlatform = true))
        // 连接中断全阶梯都升。
        assertTrue(SubscriptionTransport.shouldEscalate(handshakeEof(), "TLS", nextIsPlatform = false))
    }

    @Test fun connectTimeoutFallsBackToPlatformEngine() {
        // 真机形态：OkHttp 连接超时（非握手 EOF），旧版外层重试同一
        // 策略、永远轮不到平台引擎。
        val platformCalls = AtomicInteger(0)
        val client = clientWith { throw java.net.SocketTimeoutException("connect timed out") }
        val transport = SubscriptionTransport(client,
            PlatformHttpTransport.Downloader { _, _, _, _ ->
                platformCalls.incrementAndGet()
                PlatformHttpTransport.Response(200, null, "ok".toByteArray(), null, "h3")
            })
        assertEquals("ok", String(transport.download(
            "https://example.com/a.json", emptyMap(), 1024).bytes))
        assertEquals(1, platformCalls.get())
    }

    @Test fun platform403StillEntersUaLadder() {
        // 平台引擎拿到 403（WAF 按 UA 拦）必须进 UA 梯队重试，
        // 不能被错误页正文/状态处理挡掉。
        val platformUas = CopyOnWriteArrayList<String>()
        val client = clientWith { throw handshakeEof() }
        val transport = SubscriptionTransport(client,
            PlatformHttpTransport.Downloader { _, headers, _, _ ->
                platformUas += headers.entries
                    .firstOrNull { it.key.equals("User-Agent", true) }?.value.orEmpty()
                if (platformUas.size == 1) PlatformHttpTransport.Response(
                    403, null, ByteArray(0), null, "h2", retryAfter = "1")
                else PlatformHttpTransport.Response(200, null, "ok".toByteArray(), null, "h2")
            })
        assertEquals("ok", String(transport.download(
            "https://example.com/a.json", emptyMap(), 1024).bytes))
        assertEquals(2, platformUas.size)
        assertTrue(platformUas[0].startsWith("Mozilla/5.0"))
        assertEquals(SubscriptionTransport.UA_LADDER[1], platformUas[1])
    }
}
