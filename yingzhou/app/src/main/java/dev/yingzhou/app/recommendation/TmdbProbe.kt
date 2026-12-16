package dev.yingzhou.app.recommendation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** 探活结论：只含状态与耗时，永不含 Token 内容。 */
data class TmdbProbeResult(
    val ok: Boolean,
    val message: String,
    val latencyMs: Long = -1,
    val host: String = "",
)

/**
 * TMDB 探活：GET {生效API地址}/3/authentication，Bearer 鉴权（官方校验端点），
 * 再轻探海报域名是否可达（任意 HTTP 响应即算通）。
 * 与正式调用同一纪律：无 cookie、不跟随跳转、Token 只发给所选代理的 origin。
 * 集成开关关闭时也允许探活，方便先验证再开启。
 */
object TmdbProbe {

    suspend fun probe(config: DiscoverConfig): TmdbProbeResult {
        val token = config.token.trim()
        if (token.isEmpty()) {
            return TmdbProbeResult(false, "还没填 Access Token，先按教程获取再探活")
        }
        if (TmdbEndpoints.tokenKind(token) == TmdbEndpoints.TokenKind.API_KEY_LIKE) {
            return TmdbProbeResult(
                false,
                "这串像 v3 API Key（短串），不是 Read Access Token；请到 TMDB 设置页复制 API Read Access Token 长串",
            )
        }
        val base = TmdbEndpoints.normalizeBase(config.effectiveApiBase)
            ?: return TmdbProbeResult(false, "代理地址不合法：只接受 https 地址，且不能带账号/查询串")
        val url = "$base/3/authentication".toHttpUrlOrNull()
            ?: return TmdbProbeResult(false, "代理地址不合法，请检查填写")
        val client = DiscoverRepository.publicClient()
        val started = System.currentTimeMillis()
        val code = try {
            execute(client, Request.Builder().url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .header("User-Agent", "Yingzhou (Android; TMDB settings probe)")
                .build())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = when (e) {
                is java.net.UnknownHostException -> "域名解析失败，检查代理地址或网络"
                is java.net.SocketTimeoutException -> "连接超时，代理或网络不通，换 Proxy 1/官方再试"
                is javax.net.ssl.SSLException -> "TLS 握手失败，代理证书有问题"
                else -> "连接失败（${e.javaClass.simpleName}），检查网络或换代理"
            }
            return TmdbProbeResult(false, reason, host = url.host)
        }
        val latency = System.currentTimeMillis() - started
        val apiOk = code == 200
        var message = TmdbEndpoints.probeMessage(code)
        if (apiOk) {
            // 海报域名单独轻探：API 通但图片域名不通时明确区分，免得以为全坏了。
            val imageBase = TmdbEndpoints.normalizeImageBase(config.effectiveImageBase)
            val imageOk = imageBase?.let { base2 ->
                runCatching {
                    execute(client, Request.Builder().url("$base2/w92/probe.jpg")
                        .header("User-Agent", "Yingzhou (Android; TMDB settings probe)")
                        .build()) > 0
                }.getOrDefault(false)
            } ?: false
            message += if (imageOk) " · 海报域名可达" else " · 但海报域名不可达，海报可能加载不出"
        }
        return TmdbProbeResult(apiOk, message, latency, url.host)
    }

    /** 只取状态码并立刻关闭响应体，不下载内容。 */
    private suspend fun execute(client: okhttp3.OkHttpClient, request: Request): Int =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val code = response.code
                    response.close()
                    if (continuation.isActive) continuation.resume(code)
                }
            })
        }
}
