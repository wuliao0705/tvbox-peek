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
}
