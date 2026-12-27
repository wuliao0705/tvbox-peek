package dev.yingzhou.app.subscription

import kotlinx.coroutines.CancellationException
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.TlsVersion
import java.io.EOFException
import java.net.SocketException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * 接口/资源下载传输。重定向手动逐跳跟随（凭据 header 不跨源），所有跳与所有
 * 兜底策略共用一个总时限与重定向计数。
 *
 * TLS 兼容阶梯：部分 CDN/网盘站在握手阶段直接断开 OkHttp（Conscrypt）的
 * ClientHello，真机报 SSLHandshakeException → EOFException，curl/浏览器却正常
 * （如 pan.meil.wang 的 2423 加密接口）。单策略无解，故握手被中断时逐级换
 * 引擎/连接规格重试同一跳：
 *   默认 OkHttp → 平台引擎（Cronet，Chromium TLS 指纹，API 34+）
 *   → COMPATIBLE_TLS + HTTP/1.1 → 仅 TLS 1.2 + HTTP/1.1。
 * 证书链/域名校验失败（CertificateException、SSLPeerUnverifiedException）
 * 绝不降级重试，直接报错；所有策略都保持系统信任与主机名校验。
 * 某策略成功过一跳后，后续跳优先复用它（302 签名地址多为同站）。
 */
class SubscriptionTransport(
    private val client: OkHttpClient = dev.yingzhou.app.net.SharedHttp.builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build(),
    private val platform: PlatformHttpTransport.Downloader = PlatformHttpTransport.defaultDownloader(),
    private val budgetNanos: Long = TimeUnit.SECONDS.toNanos(40),
) {
    // 导入取消（哥哥 2026-12-26：导入一直转、返回键没反应）：阻塞式
    // call.execute() 不响应协程取消，必须显式 cancel 正在飞的 OkHttp call，
    // 否则镜像阶梯逐个 40 秒能转好几分钟且弹窗关不掉。
    private val activeCalls = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<okhttp3.Call, Boolean>())
    @Volatile private var cancelRequested = false

    /** 取消当前所有在飞下载；下一次 download() 开始时自动复位。 */
    fun cancelActiveDownloads() {
        cancelRequested = true
        activeCalls.forEach { runCatching { it.cancel() } }
    }

    /** 镜像循环在候选之间查：取消若落在上一候选失败与下一候选开始之间，
     *  下一候选的 download() 会复位标记把取消吞掉，必须先在这里拦住。 */
    fun isCancelRequested(): Boolean = cancelRequested

    internal enum class Strategy(val label: String) {
        DEFAULT("默认"), PLATFORM("平台引擎"), COMPATIBLE_HTTP11("兼容TLS+HTTP/1.1"), TLS12_HTTP11("TLS1.2+HTTP/1.1")
    }

    private sealed interface HopOutcome {
        class Redirect(val next: String, val scoped: Map<String, String>) : HopOutcome
        class Done(val download: SubscriptionDownload) : HopOutcome
    }

    private fun httpFailure(code: Int, retryAfterHeader: String? = null): SubscriptionFailure {
        val retryAfterMs = dev.yingzhou.app.gapfix.RetryPolicy
            .parseRetryAfterMs(retryAfterHeader, System.currentTimeMillis())
        return SubscriptionFailure("HTTP", "HTTP_$code", when (code) {
        // 403 多为站方按 UA/出口拦截（clun 真机双 403、服务端可拉实证），
        // 不是授权问题；UA 梯队重试后仍拒才走到这里。
        401 -> "服务端要求授权（401），该地址可能需要登录或令牌，请换公开地址"
        403, 406, 412 -> "疑似站方拦截（$code），已换请求方式重试仍被拒，可换网络或稍后重试"
        404 -> "配置不存在（404），请检查地址是否完整，中文文件名不要漏"
        429 -> if (retryAfterMs > 0)
            "请求过于频繁，服务端要求约 ${(retryAfterMs + 999) / 1000} 秒后再试"
            else "请求过于频繁，请稍后重试"
        in 500..599 -> "对方站点出错（$code），请稍后重试或换个接口"
        else -> "服务端返回HTTP $code，请稍后重试"
        }, retryAfterMs = retryAfterMs)
    }

    fun download(url: String, headers: Map<String, String>, limit: Int): SubscriptionDownload {
        cancelRequested = false
        val started = System.nanoTime()
        // One shared budget across retries: at most 2 backoff retries on timeout/429/5xx.
        val deadline = started + budgetNanos.coerceIn(1, TimeUnit.SECONDS.toNanos(40))
        var attempt = 0
        // UA 梯队（23 条 clun 真机 403）：调用方已指定 UA（站点 header）时
        // 尊重原样不轮换；未指定时首发浏览器 UA，被 403/406/412 拦截后
        // 逐级换 okhttp/Dalvik UA + 同源 Referer。正常路径零额外请求，
        // 404 等不重试，全部共用上面的总时限，不无界拖慢。
        val callerUa = headers.keys.any { it.equals("User-Agent", true) }
        var uaIndex = 0
        fun attemptHeaders(): Map<String, String> {
            if (uaIndex == 0 || callerUa) return headers
            val out = LinkedHashMap(headers)
            out["User-Agent"] = UA_LADDER[uaIndex]
            if (out.keys.none { it.equals("Referer", true) })
                sameOriginReferer(url)?.let { out["Referer"] = it }
            return out
        }
        while (true) {
            try {
                val result = downloadImpl(url, attemptHeaders(), limit, deadline)
                dev.yingzhou.app.diagnostics.AppLog.record("接口", "下载配置", method = "GET", url = redactUrl(url),
                    status = 200, elapsedMs = (System.nanoTime() - started) / 1_000_000,
                    detail = "已取得 ${result.bytes.size} 字节" + if (attempt > 0) "（重试 $attempt 次后）" else "")
                return result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // 取消落在失败处理窗口时绝不进退避重试：重试的 downloadImpl
                // 虽查标记，但退避+日志会让取消看起来没反应。
                if (cancelRequested) throw CancellationException("下载已取消")
                val reason = failure as? SubscriptionFailure ?: SubscriptionFailure.from(failure, "连接")
                val httpCode = reason.code.removePrefix("HTTP_").toIntOrNull()
                val retryable = reason.code in setOf("TIMEOUT", "CONNECTION", "TLS_CONNECTION") || httpCode == 429 || (httpCode != null && httpCode in 500..599)
                val uaRetryable = httpCode != null && httpCode in setOf(403, 406, 412) && !callerUa &&
                    uaIndex < UA_LADDER.lastIndex
                // 退避走统一 RetryPolicy（优化27-C）：指数退避+确定性抖动，
                // 429/5xx 尊重服务端 Retry-After；UA 梯队仍快速轮换。
                val policy = dev.yingzhou.app.gapfix.RetryPolicy
                val decision = policy.decide(
                    failure = when {
                        httpCode != null -> policy.fromHttpCode(httpCode)
                        reason.code == "TIMEOUT" -> dev.yingzhou.app.gapfix.RetryPolicy.Failure.TIMEOUT
                        else -> dev.yingzhou.app.gapfix.RetryPolicy.Failure.CONNECTION_RESET
                    },
                    attempt = attempt + 1,
                    retryAfterMs = reason.retryAfterMs,
                    seed = url.hashCode(),
                )
                val backoffMs = if (uaRetryable) 300L else decision.delayMs
                if ((uaRetryable || (retryable && decision.retry && attempt < 2)) &&
                    deadline - System.nanoTime() > TimeUnit.MILLISECONDS.toNanos(backoffMs + 2000)) {
                    if (uaRetryable) uaIndex++ else attempt++
                    dev.yingzhou.app.diagnostics.AppLog.record("接口", "下载重试", level = "WARN",
                        method = "GET", url = redactUrl(url), status = httpCode ?: 0,
                        detail = "${reason.code}，${backoffMs}ms 后重试" +
                            if (uaRetryable) "（换 UA 梯队第 $uaIndex 级）"
                            else "（第 $attempt 次，${decision.reason}）")
                    var slept = 0L
                    while (slept < backoffMs) {
                        if (cancelRequested) throw CancellationException("下载已取消")
                        val slice = minOf(100L, backoffMs - slept)
                        try { Thread.sleep(slice) } catch (interrupted: InterruptedException) {
                            Thread.currentThread().interrupt()
                            throw CancellationException("下载已取消")
                        }
                        slept += slice
                    }
                    continue
                }
                dev.yingzhou.app.diagnostics.AppLog.record("接口", "下载失败", level = "error", method = "GET", url = redactUrl(url),
                    status = httpCode ?: 0,
                    elapsedMs = (System.nanoTime() - started) / 1_000_000, detail = "${reason.stage} · ${reason.code}")
                throw failure
            }
        }
    }

    private fun downloadImpl(url: String, headers: Map<String, String>, limit: Int,
        deadline: Long): SubscriptionDownload {
        require(limit >= 0)
        var target = SubscriptionUrls.normalize(SubscriptionUrls.cleanInput(url)) ?: url
        var scoped = headers
        // 带账号密码的接口地址（user:pass@host，唐门猫源形态）：OkHttp 不会
        // 自动发 Authorization，旧版直接 401。拆出凭据转 Basic 头、地址去
        // 凭据（不进日志/重定向），跨源重定向时 scopedHeaders 会剥掉该头。
        run {
            val (clean, userInfo) = CatNodeSource.splitUserInfo(target)
            if (userInfo.isNotBlank()) {
                target = clean
                if (scoped.keys.none { it.equals("Authorization", true) })
                    scoped = scoped + ("Authorization" to CatNodeSource.basicAuthHeader(userInfo))
            }
        }
        var sticky: Strategy? = null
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
        // System trust/hostname verification stays enabled on every strategy.
        fun clientFor(strategy: Strategy): OkHttpClient {
            val builder = client.newBuilder().followRedirects(false).followSslRedirects(false)
                .retryOnConnectionFailure(true)
                .eventListener(object : okhttp3.EventListener() {
                    override fun dnsStart(call: okhttp3.Call, domainName: String) { phase.set("DNS") }
                    override fun dnsEnd(call: okhttp3.Call, domainName: String, inetAddressList: List<java.net.InetAddress>) { phase.set("连接") }
                    override fun secureConnectStart(call: okhttp3.Call) { phase.set("TLS") }
                    override fun secureConnectEnd(call: okhttp3.Call, handshake: okhttp3.Handshake?) { phase.set("HTTP") }
                    override fun responseHeadersStart(call: okhttp3.Call) { phase.set("HTTP") }
                })
            when (strategy) {
                Strategy.COMPATIBLE_HTTP11 -> builder
                    .connectionSpecs(listOf(ConnectionSpec.COMPATIBLE_TLS, ConnectionSpec.CLEARTEXT))
                    .protocols(listOf(Protocol.HTTP_1_1))
                    .connectTimeout(8, TimeUnit.SECONDS)
                Strategy.TLS12_HTTP11 -> builder
                    .connectionSpecs(listOf(
                        ConnectionSpec.Builder(ConnectionSpec.COMPATIBLE_TLS)
                            .tlsVersions(TlsVersion.TLS_1_2).build(),
                        ConnectionSpec.CLEARTEXT))
                    .protocols(listOf(Protocol.HTTP_1_1))
                    .connectTimeout(8, TimeUnit.SECONDS)
                else -> Unit
            }
            return builder.build()
        }
        fun effectiveHeaders(): Map<String, String> {
            // 浏览器 UA + Accept 对两条引擎一致下发；此前平台引擎拿到的是
            // okhttp UA，部分网盘站/WAF 会直接断握手或 403。
            val out = LinkedHashMap(scoped)
            if (out.keys.none { it.equals("User-Agent", true) }) out["User-Agent"] = BROWSER_UA
            if (out.keys.none { it.equals("Accept", true) }) out["Accept"] = "*/*"
            return out
        }
        fun resolveRedirect(from: String, location: String, hop: Int): HopOutcome.Redirect {
            if (hop >= 5) throw SubscriptionFailure("HTTP", "REDIRECT_LIMIT", "重定向超过5次")
            val next = SubscriptionParser.resolve(from, location)
            if (java.net.URI(next).scheme !in setOf("http", "https"))
                throw SubscriptionFailure("HTTP", "INSECURE_REDIRECT", "已阻止重定向至非HTTP(S)地址")
            if (java.net.URI(from).scheme == "https" && java.net.URI(next).scheme == "http")
                // 用户主动填的接口允许 https→http 降级；凭据 header 已剥离并记录。
                dev.yingzhou.app.diagnostics.AppLog.record("接口", "重定向降级", level = "WARN",
                    method = "GET", url = redactUrl(next), detail = "https 重定向至 http，已剥离凭据 header")
            // Location 自带 user:pass@（网盘/猫源签名跳转形态）：OkHttp 不会
            // 自动转 Basic，旧版下一跳直接 401。拆出凭据只给这一跳的源，
            // 跨源再跳时 redirectHeaders 会剥掉。
            val (cleanNext, nextUserInfo) = CatNodeSource.splitUserInfo(next)
            val nextHeaders = redirectHeaders(from, cleanNext, scoped)
            return HopOutcome.Redirect(cleanNext, if (nextUserInfo.isBlank()) nextHeaders
                else nextHeaders.filterKeys { !it.equals("Authorization", true) } +
                    ("Authorization" to CatNodeSource.basicAuthHeader(nextUserInfo)))
        }
        fun attemptOkHttp(strategy: Strategy, hop: Int): HopOutcome {
            val request = Request.Builder().url(target)
            // One malformed header from a subscription must not kill the whole
            // import; skip it like the reading transport does.
            effectiveHeaders().forEach { (key, value) -> runCatching { request.header(key, value) } }
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) throw SubscriptionFailure("连接", "TIMEOUT", "下载总时限已到，请稍后重试")
            if (cancelRequested) throw CancellationException("下载已取消")
            val call = clientFor(strategy).newCall(request.build())
            call.timeout().timeout(remaining, TimeUnit.NANOSECONDS)
            activeCalls += call
            // 注册后复查：取消若落在上面检查与注册之间，cancelActiveDownloads
            // 扫不到这个 call，execute 会阻塞到总时限（返回键无反应竞态）。
            if (cancelRequested) call.cancel()
            try {
            call.execute().use { response ->
                if (response.code in setOf(301, 302, 303, 307, 308)) {
                    val location = response.header("Location")
                        ?: throw SubscriptionFailure("HTTP", "REDIRECT_LOCATION", "重定向未提供Location")
                    return resolveRedirect(target, location, hop)
                }
                if (!response.isSuccessful)
                    throw httpFailure(response.code, response.header("Retry-After"))
                phase.set("读取")
                val body = response.body ?: throw SubscriptionFailure("读取", "EMPTY", "响应没有正文")
                if (body.contentLength() > limit) throw SubscriptionFailure("读取", "TOO_LARGE", "配置超过大小限制")
                val output = java.io.ByteArrayOutputStream()
                body.byteStream().use { input -> val buffer = ByteArray(16384); while (true) {
                    if (System.nanoTime() >= deadline) throw SubscriptionFailure("连接", "TIMEOUT", "下载总时限已到，请稍后重试")
                    val n = input.read(buffer); if (n < 0) break
                    if (output.size() + n > limit) throw SubscriptionFailure("读取", "TOO_LARGE", "配置超过大小限制")
                    output.write(buffer, 0, n)
                } }
                // 正文截断（本地实测 IncompleteRead 同类）：长度对不上绝不能把
                // 半截 hex/JSON 交给解码层报「加密配置」，要换策略/重试。
                val declared = body.contentLength()
                if (declared >= 0 && output.size().toLong() != declared)
                    throw SubscriptionFailure("读取", "CONNECTION",
                        "响应正文被截断（${output.size()}/$declared 字节），请稍后重试")
                return HopOutcome.Done(SubscriptionDownload(output.toByteArray(), target, body.contentType()?.charset()?.name()))
            }
            } catch (e: java.io.IOException) {
                if (call.isCanceled() || cancelRequested)
                    throw CancellationException("下载已取消")
                throw e
            } finally { activeCalls -= call }
        }
        fun attemptPlatform(hop: Int): HopOutcome? {
            if (deadline - System.nanoTime() <= 0)
                throw SubscriptionFailure("连接", "TIMEOUT", "下载总时限已到，请稍后重试")
            if (cancelRequested) throw CancellationException("下载已取消")
            // 平台引擎是阻塞 latch 等待，协程取消/掐 call 都够不着它：放守护
            // 线程里跑、调用线程 100ms 轮询取消标记，取消时调用方立刻退出
            // （后台 Cronet 请求跑到自身时限为止、结果丢弃），不再等满 40 秒。
            val platformUrl = target; val platformHeaders = effectiveHeaders()
            val fallback = try {
                val future = java.util.concurrent.CompletableFuture.supplyAsync(
                    { platform.download(platformUrl, platformHeaders, limit, deadline) },
                    PLATFORM_EXECUTOR)
                var result: PlatformHttpTransport.Response? = null
                var done = false
                while (!done) {
                    if (cancelRequested) {
                        future.cancel(true)
                        throw CancellationException("下载已取消")
                    }
                    try {
                        result = future.get(100, java.util.concurrent.TimeUnit.MILLISECONDS)
                        done = true
                    } catch (_: java.util.concurrent.TimeoutException) {
                        if (System.nanoTime() >= deadline) {
                            future.cancel(true)
                            throw SubscriptionFailure("连接", "TIMEOUT", "下载总时限已到，请稍后重试")
                        }
                    } catch (e: java.util.concurrent.ExecutionException) {
                        when (val cause = e.cause) {
                            is Exception -> throw cause
                            is LinkageError -> throw cause
                            else -> throw e
                        }
                    } catch (e: InterruptedException) {
                        // 调用线程被中断（协程取消的线程侧信号）：转取消异常，
                        // 旧版原样抛进阶梯被包装成 INVALID 还可能继续换策略。
                        Thread.currentThread().interrupt()
                        future.cancel(true)
                        throw CancellationException("下载已取消")
                    }
                }
                result
            } catch (_: LinkageError) { null }
            if (cancelRequested) throw CancellationException("下载已取消")
            if (fallback == null) return null // 平台引擎不可用（API<34/未初始化），继续下一策略
            if (System.nanoTime() >= deadline) throw SubscriptionFailure("连接", "TIMEOUT", "下载总时限已到，请稍后重试")
            if (fallback.status in setOf(301, 302, 303, 307, 308)) {
                val location = fallback.location
                    ?: throw SubscriptionFailure("HTTP", "REDIRECT_LOCATION", "重定向未提供Location")
                return resolveRedirect(target, location, hop)
            }
            if (fallback.status !in 200..299) throw httpFailure(fallback.status, fallback.retryAfter)
            if (fallback.bytes.size > limit) throw SubscriptionFailure("读取", "TOO_LARGE", "配置超过大小限制")
            return HopOutcome.Done(SubscriptionDownload(fallback.bytes, target, fallback.charset))
        }
        try {
            repeat(6) { hop ->
                require(java.net.URI(target).scheme in setOf("http", "https")) { "资源只接受 HTTP(S)" }
                val https = java.net.URI(target).scheme.equals("https", true)
                var firstError: Exception? = null
                val order = strategyOrder(https, sticky)
                for ((strategyIndex, strategy) in order.withIndex()) {
                    phase.set("连接")
                    try {
                        val outcome = if (strategy == Strategy.PLATFORM) attemptPlatform(hop)
                            else attemptOkHttp(strategy, hop)
                        if (outcome == null) continue // 平台不可用，试下一策略
                        sticky = strategy
                        when (outcome) {
                            is HopOutcome.Done -> return outcome.download
                            is HopOutcome.Redirect -> {
                                scoped = outcome.scoped; target = outcome.next
                                // 平台引擎只走 https，降级到 http 后不能再粘它。
                                if (sticky == Strategy.PLATFORM &&
                                    !java.net.URI(target).scheme.equals("https", true)) sticky = null
                            }
                        }
                        return@repeat
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        if (firstError == null) firstError = e
                        val next = order.getOrNull(strategyIndex + 1)
                        // 超时/DNS 只升到平台引擎（换 DNS/QUIC/路由才有意义），
                        // 且剩余预算够平台引擎跑一轮；升兼容 TLS 只会再超时一次。
                        val escalate = next != null && shouldEscalate(
                            e, phase.get(), next == Strategy.PLATFORM) &&
                            (next != Strategy.PLATFORM ||
                                deadline - System.nanoTime() > TimeUnit.SECONDS.toNanos(8))
                        if (!escalate) throw e
                        dev.yingzhou.app.diagnostics.AppLog.record("接口", "连接兜底", level = "WARN",
                            method = "GET", url = redactUrl(target).substringBefore('?'),
                            detail = "${strategy.label} 被中断（${phase.get()} · ${e.javaClass.simpleName}），换下一策略重试")
                    }
                }
                throw firstError ?: SubscriptionFailure("连接", "CONNECTION", "下载未取得可用响应")
            }
            throw SubscriptionFailure("HTTP", "REDIRECT", "重定向失败")
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { throw SubscriptionFailure.from(e, phase.get()) }
    }

    companion object {
        /** 平台引擎阻塞下载的守护线程池（取消时中断等待，不占调用线程）。 */
        private val PLATFORM_EXECUTOR = java.util.concurrent.Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "yz-platform-http").apply { isDaemon = true }
        }

        /** 日志用地址脱敏：user:pass@ 一律剥掉，凭据不进诊断日志。 */
        internal fun redactUrl(url: String): String =
            CatNodeSource.splitUserInfo(url).first

        const val BROWSER_UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

        /** 403 拦截时的 UA 梯队：首发浏览器 UA（既有行为），其后 TVBox 常见形态。 */
        internal val UA_LADDER = listOf(
            BROWSER_UA,
            "okhttp/4.12.0",
            "Dalvik/2.1.0 (Linux; U; Android 13; Pixel 7 Build/TQ3A.230901.001)",
            "okhttp/3.15.0",
        )

        internal fun sameOriginReferer(url: String): String? = runCatching {
            val uri = java.net.URI(SubscriptionUrls.normalize(url) ?: url)
            if (uri.scheme !in setOf("http", "https") || uri.host.isNullOrBlank()) null
            else "${uri.scheme}://${uri.host}" +
                (if (uri.port >= 0) ":${uri.port}" else "") + "/"
        }.getOrNull()

        /** https 全阶梯；http 无 TLS，只保留 HTTP/1.1 兼容重试。sticky 成功策略排最前。 */
        internal fun strategyOrder(https: Boolean, sticky: Strategy?): List<Strategy> {
            val base = if (https) listOf(Strategy.DEFAULT, Strategy.PLATFORM,
                Strategy.COMPATIBLE_HTTP11, Strategy.TLS12_HTTP11)
            else listOf(Strategy.DEFAULT, Strategy.COMPATIBLE_HTTP11)
            if (sticky == null || sticky !in base) return base
            return listOf(sticky) + base.filter { it != sticky }
        }

        /**
         * 是否值得换引擎/连接规格重试：握手或连接被对端中断（EOF/reset）。
         * 证书链、域名校验、DNS、超时、HTTP 状态都不在此列——换策略也无用，
         * 证书问题更不能靠降级绕过。
         */
        internal fun isConnectionInterruption(error: Exception, stage: String): Boolean {
            if (error is SubscriptionFailure) return error.code == "CONNECTION"
            val chain = generateSequence<Throwable>(error) { it.cause }.take(8).toList()
            if (chain.any { it is SSLPeerUnverifiedException ||
                    it is java.security.cert.CertificateException ||
                    it is java.security.GeneralSecurityException }) return false
            if (chain.any { it is java.net.UnknownHostException ||
                    it is java.net.SocketTimeoutException }) return false
            val interrupted = chain.any { it is EOFException } ||
                chain.any { it is java.net.ProtocolException &&
                    it.message.orEmpty().contains("unexpected end", true) } ||
                chain.any { it is SocketException && it.message.orEmpty().let { m ->
                    m.contains("reset", true) || m.contains("closed", true) ||
                        m.contains("aborted", true) || m.contains("broken pipe", true)
                } }
            // SSLHandshakeException → EOFException 是真机实报形态：握手被对端掐断。
            if (chain.any { it is SSLHandshakeException }) return interrupted || stage == "TLS"
            // 通用 SSLException 在握手阶段（证书类已在上方排除）同样换引擎：
            // 部分站掐握手只抛 SSLException 无 EOF 链，旧条件永不兜底。
            if (chain.any { it is SSLException }) return interrupted || stage == "TLS"
            return interrupted && stage in setOf("连接", "TLS", "HTTP", "读取")
        }

        /**
         * 阶梯是否继续：连接中断全阶梯换；连接超时/DNS 失败只值得升到
         * 平台引擎（Chromium 自带 DNS/QUIC/不同路由，OkHttp 默认策略
         * 超时后旧版直接外层重试同一策略，永远轮不到平台引擎——真机
         * 「TLS 下载失败」里混着这类）。证书/域名校验失败永不升。
         * 猫源运行时下载共用同一判定（nextIsPlatform 按其阶梯传）。
         */
        internal fun shouldEscalate(error: Exception, stage: String,
            nextIsPlatform: Boolean): Boolean {
            if (isConnectionInterruption(error, stage)) return true
            if (!nextIsPlatform) return false
            if (error is SubscriptionFailure) return error.code in setOf("TIMEOUT", "DNS")
            val chain = generateSequence<Throwable>(error) { it.cause }.take(8).toList()
            if (chain.any { it is SSLPeerUnverifiedException ||
                    it is java.security.cert.CertificateException ||
                    it is java.security.GeneralSecurityException }) return false
            return chain.any { it is java.net.UnknownHostException ||
                it is java.net.SocketTimeoutException }
        }
    }
}
