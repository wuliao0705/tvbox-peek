package dev.yingzhou.app.subscription

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** The facade has no Android types in its signatures: plain JVM and API 24-33 stay usable. */
object PlatformHttpTransport {
    data class Response(val status: Int, val location: String?, val bytes: ByteArray,
                        val charset: String?, val protocol: String = "",
                        val retryAfter: String? = null)
    fun interface Downloader {
        /** null means the platform is unavailable; the caller retains the original TLS failure. */
        fun download(url: String, headers: Map<String, String>, limit: Int, deadlineNanos: Long): Response?
    }

    private class Unavailable : RuntimeException()
    @Volatile private var applicationContext: Any? = null

    /** Call once from Application.onCreate with the Application itself; no Activity is retained. */
    fun initialize(application: Any) { applicationContext = application }

    fun defaultDownloader(): Downloader = Downloader { url, headers, limit, deadline ->
        val context = applicationContext
        if (context == null) null else try {
            val sdk = Class.forName("android.os.Build\$VERSION").getField("SDK_INT").getInt(null)
            if (sdk < 34) null else Api34.download(context as android.content.Context, url, headers, limit, deadline)
        } catch (_: ReflectiveOperationException) { null }
        catch (_: Unavailable) { null }
        catch (_: LinkageError) { null }
    }

    /** Isolated so old API devices never verify android.net.http classes. Platform defaults verify TLS. */
    @android.annotation.TargetApi(34)
    internal object Api34 {
        fun download(context: android.content.Context, url: String, headers: Map<String, String>,
                     limit: Int, deadline: Long): Response {
            val uri = java.net.URI(url)
            require(uri.scheme.equals("https", true))
            val executor = Executors.newSingleThreadExecutor()
            var engine: android.net.http.HttpEngine? = null
            var request: android.net.http.UrlRequest? = null
            val done = CountDownLatch(1)
            val terminal = CountDownLatch(1)
            val result = AtomicReference<Response?>()
            val error = AtomicReference<Exception?>()
            val output = ByteArrayOutputStream()
            val closeRequested = java.util.concurrent.atomic.AtomicBoolean(false)
            fun closeEngine() { try { engine?.shutdown() } catch (_: Exception) { } finally { executor.shutdown() } }
            fun finish() {
                terminal.countDown(); done.countDown()
                if (closeRequested.get()) closeEngine()
            }
            fun remaining(): Long = deadline - System.nanoTime()
            fun timeout() = SubscriptionFailure("连接", "TIMEOUT", "下载总时限已到，请稍后重试")
            try {
                if (remaining() <= 0) throw timeout()
                val builder = android.net.http.HttpEngine.Builder(context.applicationContext ?: context)
                    .setEnableHttp2(true).setEnableQuic(true)
                    .setEnableHttpCache(android.net.http.HttpEngine.Builder.HTTP_CACHE_DISABLED, 0)
                    // 与 OkHttp 路径同一浏览器 UA；okhttp UA 会被部分网盘站/WAF 断握手。
                    .setUserAgent(headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value
                        ?: SubscriptionTransport.BROWSER_UA)
                // 不 addQuicHint：强制 QUIC 先行在运营商 UDP 受限时只会拖慢/失败，
                // 本兜底要的是 Chromium 的 TLS 指纹，TCP 路径即可。
                engine = try { builder.build() } catch (_: RuntimeException) { throw Unavailable() }
                val callback = object : android.net.http.UrlRequest.Callback {
                    private fun fail(r: android.net.http.UrlRequest, e: Exception) {
                        error.compareAndSet(null, e); r.cancel(); done.countDown()
                    }
                    override fun onRedirectReceived(r: android.net.http.UrlRequest, info: android.net.http.UrlResponseInfo, next: String) {
                        // Never follow inside HttpEngine: the caller owns the shared redirect/header policy.
                        result.set(Response(info.httpStatusCode, next, ByteArray(0), null, info.negotiatedProtocol))
                        r.cancel(); done.countDown()
                    }
                    override fun onResponseStarted(r: android.net.http.UrlRequest, info: android.net.http.UrlResponseInfo) {
                        if (remaining() <= 0) { fail(r, timeout()); return }
                        // 错误状态不读正文（与 OkHttp 路径同口径）：403 的
                        // WAF 拦截页常 >limit，旧版读满后报 TOO_LARGE，
                        // UA 梯队/Retry-After 全被挡掉，导入直接失败。
                        if (info.httpStatusCode !in 200..299) {
                            val retryAfter = info.headers.asList
                                .firstOrNull { it.key.equals("Retry-After", true) }?.value
                            result.set(Response(info.httpStatusCode, null, ByteArray(0),
                                null, info.negotiatedProtocol, retryAfter))
                            r.cancel(); done.countDown(); return
                        }
                        val length = info.headers.asList.firstOrNull { it.key.equals("Content-Length", true) }?.value?.toLongOrNull()
                        if (length != null && length > limit) {
                            fail(r, SubscriptionFailure("读取", "TOO_LARGE", "配置超过大小限制")); return
                        }
                        r.read(ByteBuffer.allocateDirect(16384))
                    }
                    override fun onReadCompleted(r: android.net.http.UrlRequest, info: android.net.http.UrlResponseInfo, buffer: ByteBuffer) {
                        if (remaining() <= 0) { fail(r, timeout()); return }
                        buffer.flip()
                        if (buffer.remaining() > limit - output.size()) {
                            fail(r, SubscriptionFailure("读取", "TOO_LARGE", "配置超过大小限制")); return
                        }
                        val chunk = ByteArray(buffer.remaining()); buffer.get(chunk); output.write(chunk)
                        buffer.clear(); r.read(buffer)
                    }
                    override fun onSucceeded(r: android.net.http.UrlRequest, info: android.net.http.UrlResponseInfo) {
                        val type = info.headers.asList.firstOrNull { it.key.equals("Content-Type", true) }?.value
                        val charset = type?.let { Regex("(?i)(?:^|;)\\s*charset\\s*=\\s*[\"']?([^;\\s\"']+)").find(it)?.groupValues?.get(1) }
                        result.set(Response(info.httpStatusCode, null, output.toByteArray(), charset, info.negotiatedProtocol))
                        finish()
                    }
                    override fun onFailed(r: android.net.http.UrlRequest, info: android.net.http.UrlResponseInfo?, e: android.net.http.HttpException) {
                        error.set(e); finish()
                    }
                    override fun onCanceled(r: android.net.http.UrlRequest, info: android.net.http.UrlResponseInfo?) { finish() }
                }
                val rb = engine.newUrlRequestBuilder(url, executor, callback)
                // Cronet 对 Host/Content-Length/Connection 等受限头直接抛错；
                // 单个坏 header 不能杀掉整条兜底路径，跳过即可。
                headers.forEach { (key, value) ->
                    if (key.lowercase() !in setOf("host", "content-length", "connection", "user-agent"))
                        runCatching { rb.addHeader(key, value) }
                }
                request = rb.build(); request.start()
                val left = remaining()
                if (left <= 0 || !done.await(left, TimeUnit.NANOSECONDS)) throw timeout()
                if (remaining() <= 0) throw timeout()
                error.get()?.let { throw SubscriptionFailure.from(it, "连接") }
                return result.get() ?: throw SubscriptionFailure("连接", "CONNECTION", "平台请求未取得可用响应")
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt(); throw kotlinx.coroutines.CancellationException("下载已取消").also { it.initCause(e) }
            } finally {
                closeRequested.set(true)
                request?.cancel()
                // A canceled active request closes from its terminal callback, without blocking this caller.
                if (request == null || terminal.count == 0L) closeEngine()
            }
        }
    }
}
