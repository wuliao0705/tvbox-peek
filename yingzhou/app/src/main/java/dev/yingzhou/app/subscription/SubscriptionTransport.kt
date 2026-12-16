package dev.yingzhou.app.subscription

import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Default trust on both transports; only a TLS connection reset may use the platform engine.
 * Every hop and both transports share one deadline and one redirect counter. */
class SubscriptionTransport(
    private val client: OkHttpClient = dev.yingzhou.app.net.SharedHttp.builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build(),
    private val platform: PlatformHttpTransport.Downloader = PlatformHttpTransport.defaultDownloader(),
    private val budgetNanos: Long = TimeUnit.SECONDS.toNanos(40),
) {
    private fun mayFallback(error: Exception, stage: String): Boolean {
        val chain = generateSequence<Throwable>(error) { it.cause }.take(8).toList()
        return stage == "TLS" && SubscriptionFailure.from(error, stage).code == "TLS_CONNECTION" &&
            chain.none { it is javax.net.ssl.SSLException || it is java.security.cert.CertificateException || it is java.security.GeneralSecurityException } &&
            chain.any { it is java.net.SocketException && it.message.orEmpty().contains("reset", ignoreCase = true) }
    }
    private fun httpFailure(code: Int) = SubscriptionFailure("HTTP", "HTTP_$code", when (code) {
        401, 403 -> "服务端拒绝访问，请检查接口授权是否有效"
        404 -> "配置不存在，请检查地址"
        429 -> "请求过于频繁，请稍后重试"
        else -> "服务端返回HTTP $code，请稍后重试"
    })
    fun download(url: String, headers: Map<String, String>, limit: Int): SubscriptionDownload {
        val started = System.nanoTime()
        // One shared budget across retries: at most 2 backoff retries on timeout/429/5xx.
        val deadline = started + budgetNanos.coerceIn(1, TimeUnit.SECONDS.toNanos(40))
        var attempt = 0
        while (true) {
            try {
                val result = downloadImpl(url, headers, limit, deadline)
                dev.yingzhou.app.diagnostics.AppLog.record("接口", "下载配置", method = "GET", url = url,
                    status = 200, elapsedMs = (System.nanoTime() - started) / 1_000_000,
                    detail = "已取得 ${result.bytes.size} 字节" + if (attempt > 0) "（重试 $attempt 次后）" else "")
                return result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val reason = failure as? SubscriptionFailure ?: SubscriptionFailure.from(failure, "连接")
                val httpCode = reason.code.removePrefix("HTTP_").toIntOrNull()
                val retryable = reason.code == "TIMEOUT" || httpCode == 429 || (httpCode != null && httpCode in 500..599)
                val backoffMs = if (attempt == 0) 600L else 1500L
                if (retryable && attempt < 2 &&
                    deadline - System.nanoTime() > TimeUnit.MILLISECONDS.toNanos(backoffMs + 2000)) {
                    attempt++
                    dev.yingzhou.app.diagnostics.AppLog.record("接口", "下载重试", level = "WARN",
                        method = "GET", url = url, status = httpCode ?: 0,
                        detail = "${reason.code}，${backoffMs}ms 后第 $attempt 次重试")
                    try { Thread.sleep(backoffMs) } catch (interrupted: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw CancellationException("下载已取消")
                    }
                    continue
                }
                dev.yingzhou.app.diagnostics.AppLog.record("接口", "下载失败", level = "error", method = "GET", url = url,
                    status = httpCode ?: 0,
                    elapsedMs = (System.nanoTime() - started) / 1_000_000, detail = "${reason.stage} · ${reason.code}")
                throw failure
            }
        }
    }
    private fun downloadImpl(url: String, headers: Map<String, String>, limit: Int,
        deadline: Long): SubscriptionDownload {
        require(limit >= 0)
        var target = SubscriptionUrls.normalize(url) ?: url; var scoped = headers
        var usePlatform = false
        fun redirectHeaders(from: String, to: String, original: Map<String, String>): Map<String, String> {
            val a = java.net.URI(from); val b = java.net.URI(to)
            fun port(u: java.net.URI) = if (u.port >= 0) u.port else if (u.scheme.equals("https", true)) 443 else 80
            if (a.scheme.equals(b.scheme, true) && a.host.equals(b.host, true) && port(a) == port(b)) return original
            // Explicit credential headers never cross an origin; keep ordinary custom headers intact.
            return SubscriptionParser.scopedHeaders(from, to, original).filterKeys {
                it.lowercase() !in setOf("host", "referer", "cookie2", "origin", "x-api-key", "api-key", "x-auth-token", "x-access-token", "token")
            }
        }
        val phase = java.util.concurrent.atomic.AtomicReference("连接")
        // System trust/hostname verification and OkHttp ConnectionSpec remain enabled.
        val observed = client.newBuilder().followRedirects(false).followSslRedirects(false).eventListener(object : okhttp3.EventListener() {
            override fun dnsStart(call: okhttp3.Call, domainName: String) { phase.set("DNS") }
            override fun dnsEnd(call: okhttp3.Call, domainName: String, inetAddressList: List<java.net.InetAddress>) { phase.set("连接") }
            override fun secureConnectStart(call: okhttp3.Call) { phase.set("TLS") }
            override fun secureConnectEnd(call: okhttp3.Call, handshake: okhttp3.Handshake?) { phase.set("HTTP") }
            override fun responseHeadersStart(call: okhttp3.Call) { phase.set("HTTP") }
        }).build()
        try {
            repeat(6) { hop ->
                require(java.net.URI(target).scheme in setOf("http", "https")) { "资源只接受 HTTP(S)" }
                val request = Request.Builder().url(target)
                // One malformed header from a subscription must not kill the whole
                // import; skip it like the reading transport does.
                scoped.forEach { (key, value) -> runCatching { request.header(key, value) } }
                if (scoped.keys.none { it.equals("User-Agent", true) })
                    request.header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36")
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0) throw SubscriptionFailure("连接", "TIMEOUT", "下载总时限已到，请稍后重试")
                var primaryError: Exception? = null
                val response = if (usePlatform) null else {
                    val call = observed.newCall(request.build())
                    call.timeout().timeout(remaining, TimeUnit.NANOSECONDS)
                    try { call.execute() } catch (e: Exception) {
                        if (!mayFallback(e, phase.get()) || !java.net.URI(target).scheme.equals("https", true)) throw e
                        primaryError = e; null
                    }
                }
                if (response == null) {
                    val fallback = try { platform.download(target, scoped, limit, deadline) }
                        catch (_: LinkageError) { null }
                    if (fallback == null) throw primaryError ?: SubscriptionFailure("连接", "TLS_CONNECTION", "平台安全传输不可用")
                    if (System.nanoTime() >= deadline) throw SubscriptionFailure("连接", "TIMEOUT", "下载总时限已到，请稍后重试")
                    usePlatform = true
                    if (fallback.status in setOf(301, 302, 303, 307, 308)) {
                        if (hop >= 5) throw SubscriptionFailure("HTTP", "REDIRECT_LIMIT", "重定向超过5次")
                        val location = fallback.location ?: throw SubscriptionFailure("HTTP", "REDIRECT_LOCATION", "重定向未提供Location")
                        val next = SubscriptionParser.resolve(target, location)
                        if (java.net.URI(next).scheme !in setOf("http", "https"))
                            throw SubscriptionFailure("HTTP", "INSECURE_REDIRECT", "已阻止重定向至非HTTP(S)地址")
                        if (java.net.URI(next).scheme == "http") {
                            // 用户主动填的接口允许 https→http 降级；凭据 header 已剥离并记录。
                            dev.yingzhou.app.diagnostics.AppLog.record("接口", "重定向降级", level = "WARN",
                                method = "GET", url = next, detail = "https 重定向至 http，已剥离凭据 header")
                            usePlatform = false // 平台引擎只走 https，降级后回 OkHttp
                        }
                        scoped = redirectHeaders(target, next, scoped); target = next
                        phase.set("连接")
                    } else {
                        if (fallback.status !in 200..299) throw httpFailure(fallback.status)
                        if (fallback.bytes.size > limit) throw SubscriptionFailure("读取", "TOO_LARGE", "配置超过大小限制")
                        return SubscriptionDownload(fallback.bytes, target, fallback.charset)
                    }
                    return@repeat
                }
                response.use { response ->
                    if (response.code in setOf(301,302,303,307,308)) {
                        if (hop >= 5) throw SubscriptionFailure("HTTP", "REDIRECT_LIMIT", "重定向超过5次")
                        val location = response.header("Location") ?: throw SubscriptionFailure("HTTP", "REDIRECT_LOCATION", "重定向未提供Location")
                        val next = SubscriptionParser.resolve(target, location)
                        if (java.net.URI(next).scheme !in setOf("http", "https"))
                            throw SubscriptionFailure("HTTP", "INSECURE_REDIRECT", "已阻止重定向至非HTTP(S)地址")
                        if (java.net.URI(target).scheme == "https" && java.net.URI(next).scheme == "http")
                            dev.yingzhou.app.diagnostics.AppLog.record("接口", "重定向降级", level = "WARN",
                                method = "GET", url = next, detail = "https 重定向至 http，已剥离凭据 header")
                        scoped = redirectHeaders(target, next, scoped); target = next
                        phase.set("连接")
                    } else {
                        if (!response.isSuccessful) throw SubscriptionFailure("HTTP", "HTTP_${response.code}", when(response.code) {
                            401, 403 -> "服务端拒绝访问，请检查接口授权是否有效"
                            404 -> "配置不存在，请检查地址"
                            429 -> "请求过于频繁，请稍后重试"
                            else -> "服务端返回HTTP ${response.code}，请稍后重试"
                        })
                        phase.set("读取")
                        val body = response.body ?: throw SubscriptionFailure("读取", "EMPTY", "响应没有正文")
                        if (body.contentLength() > limit) throw SubscriptionFailure("读取", "TOO_LARGE", "配置超过大小限制")
                        val output = java.io.ByteArrayOutputStream()
                        body.byteStream().use { input -> val buffer = ByteArray(16384); while (true) {
                            if (System.nanoTime() >= deadline) throw SubscriptionFailure("连接", "TIMEOUT", "下载总时限已到，请稍后重试")
                            val n = input.read(buffer); if (n < 0) break
                            if (output.size() + n > limit) throw SubscriptionFailure("读取", "TOO_LARGE", "配置超过大小限制")
                            output.write(buffer,0,n)
                        } }
                        return SubscriptionDownload(output.toByteArray(), target, body.contentType()?.charset()?.name())
                    }
                }
            }
            throw SubscriptionFailure("HTTP", "REDIRECT", "重定向失败")
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { throw SubscriptionFailure.from(e, phase.get()) }
    }
}
