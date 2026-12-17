package dev.yingzhou.app.reader

import kotlinx.coroutines.*
import kotlin.coroutines.coroutineContext
import okhttp3.*
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Bounded GET. Cancellation owns both awaiting headers and every blocking body read. */
class ReaderNetwork(private val client: OkHttpClient = dev.yingzhou.app.net.SharedHttp.builder()
    .addInterceptor(dev.yingzhou.app.diagnostics.RequestLogInterceptor("阅读"))
    .connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
    .callTimeout(30, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()) {
    data class Payload(val bytes: ByteArray, val mime: String, val charset: String?) {
        fun text(): String = try { bytes.toString(charset?.let { java.nio.charset.Charset.forName(it) } ?: Charsets.UTF_8) }
            catch (_: Exception) { bytes.toString(Charsets.UTF_8) }
    }
    @OptIn(InternalCoroutinesApi::class)
    suspend fun get(url: String, headers: Map<String, String> = emptyMap(), limit: Int = ReaderProtocol.MAX_TEXT): Payload = withTimeoutOrNull(REQUEST_BUDGET_MS) { withContext(Dispatchers.IO) {
        require(limit in 1..MAX_IMAGE)
        var target = url
        var effective = headers.filter { (k, v) -> k.isNotBlank() && k.all { it.code in 33..126 && it != ':' } && '\r' !in v && '\n' !in v && k.lowercase() !in setOf("host", "connection", "content-length") }
        var redirects = 0
        var retries = 0
        var activeClient = client
        var tlsFallbackStep = 0
        while (true) {
            coroutineContext.ensureActive()
            val request = try { Request.Builder().url(target).apply { effective.forEach { (k, v) -> header(k, v) } }.get().build() }
                catch (_: Exception) { throw ReaderException("阅读地址无效") }
            val call = activeClient.newCall(request)
            val opened = AtomicReference<Response?>()
            val cancellation = coroutineContext[Job]?.invokeOnCompletion(onCancelling = true, invokeImmediately = true) { cause ->
                if (cause != null) { call.cancel(); runCatching { opened.get()?.close() } }
            }
            try {
                val response = call.await()
                opened.set(response)
                response.use { r ->
                    coroutineContext.ensureActive()
                    if (r.code in setOf(301, 302, 303, 307, 308) && r.header("Location") != null) {
                        if (redirects++ == 5) throw ReaderException("阅读地址重定向次数过多")
                        val next = r.request.url.resolve(r.header("Location")!!) ?: throw ReaderException("阅读重定向无效")
                        if (next.scheme !in setOf("http", "https") || (r.request.url.scheme == "https" && next.scheme != "https"))
                            throw ReaderException("阅读地址跳转无效")
                        if (next.scheme != r.request.url.scheme || next.host != r.request.url.host || next.port != r.request.url.port)
                            effective = effective.filterKeys { it.lowercase() !in setOf("cookie", "authorization", "proxy-authorization") }
                        target = next.toString()
                    } else {
                        if (!r.isSuccessful) throw ReaderException("内容加载失败（HTTP ${r.code}），请重试")
                        val body = r.body ?: throw ReaderException("服务器没有返回内容")
                        if (body.contentLength() > limit) throw ReaderException("内容超过下载上限")
                        val data = body.byteStream().use { input ->
                            val out = ByteArrayOutputStream(minOf(limit, 65536)); val buffer = ByteArray(16384)
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                if (out.size() + n > limit) throw ReaderException("内容超过下载上限")
                                out.write(buffer, 0, n)
                            }
                            out.toByteArray()
                        }
                        val ct = body.contentType()
                        return@withContext Payload(data, ct?.let { "${it.type}/${it.subtype}" }.orEmpty(), ct?.charset()?.name())
                    }
                }
            } catch (e: IOException) {
                coroutineContext.ensureActive()
                // GET is idempotent. Retry only the current hop, never restore credentials
                // stripped by an earlier redirect or re-run the Python player token.
                // TLS 握手失败此前被 retryable 排除、一次不重试（爱丽丝 SSL 失败即死）：
                // 现在降级 COMPATIBLE_TLS+HTTP/1.1 重试一次，已知双域名站再换备用域名，
                // 全程保留证书校验；换域名时剥 Cookie/Authorization。
                // 两步降级（与 ReaderTlsFallbackRules.plan 一致）：先同址兼容规格，
                // 仍握手失败再换备用域名；旧实现第一步就跳备用域名且只试一次，
                // 同址本可通时反而把登录态剥掉、备用域名再挂就直接判死。
                val alternate = if (tlsFallbackStep == 1)
                    ReaderTlsFallbackRules.alternateHostUrl(target) else null
                if (ReaderTlsFallbackRules.isTlsFailure(e) &&
                    (tlsFallbackStep == 0 || alternate != null)) {
                    tlsFallbackStep++
                    activeClient = client.newBuilder()
                        .connectionSpecs(listOf(ConnectionSpec.COMPATIBLE_TLS, ConnectionSpec.CLEARTEXT))
                        .protocols(listOf(Protocol.HTTP_1_1)).build()
                    if (alternate != null) {
                        target = alternate
                        effective = effective.filterKeys {
                            it.lowercase() !in setOf("cookie", "authorization", "proxy-authorization")
                        }
                    }
                    dev.yingzhou.app.diagnostics.AppLog.record("阅读", "TLS降级重试", "WARN",
                        method = "GET", url = target, detail = e.javaClass.simpleName)
                    continue
                }
                val retry = retries == 0 && retryable(e)
                dev.yingzhou.app.diagnostics.AppLog.record("阅读", if (retry) "网络重试" else "内容请求失败", "WARN",
                    method = "GET", url = target, detail = e.javaClass.simpleName)
                if (!retry) throw ReaderException("网络请求失败，请重试", e)
                retries++
            } finally { opened.getAndSet(null)?.close(); cancellation?.dispose() }
        }
        @Suppress("UNREACHABLE_CODE")
        throw ReaderException("阅读请求失败")
    } } ?: throw ReaderException("网络请求超时，请重试")
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun Call.await(): Response = suspendCancellableCoroutine { c ->
        c.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (c.isActive) c.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                if (!c.isActive) { response.close(); return }
                c.resume(response) { response.close() }
            }
        })
    }
    companion object {
        const val MAX_IMAGE = 20 * 1024 * 1024
        private const val REQUEST_BUDGET_MS = 45_000L
        private fun retryable(e: IOException): Boolean = when (e) {
            is javax.net.ssl.SSLException, is java.net.ProtocolException,
            is java.net.UnknownHostException -> false
            is java.io.InterruptedIOException -> e is java.net.SocketTimeoutException
            else -> true
        }
    }
}
