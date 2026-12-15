package dev.yingzhou.app.push

import android.content.Context
import android.net.Uri
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.subscription.SubscriptionParser
import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class PushResolver(private val context: Context) {
    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    data class Probe(val text: String, val url: String, val mime: String, val headers: Map<String, String>)
    private suspend fun execute(call: Call): Response = suspendCancellableCoroutine { c ->
        c.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (c.isActive) c.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                if (c.isActive) c.resume(response) { _, value, _ -> value.close() } else response.close()
            }
        })
    }
    suspend fun probe(url: String, headers: Map<String, String> = emptyMap()): Probe = withContext(Dispatchers.IO) {
        var target = url; var scoped = headers
        repeat(6) { hop ->
            val request = Request.Builder().url(target).apply { scoped.forEach { (k, v) -> header(k, v) } }.build()
            val call = client.newCall(request)
            val cancelWatcher = launch { try { awaitCancellation() } finally { call.cancel() } }
            try { execute(call).use { response ->
                if (response.code in setOf(301,302,303,307,308)) {
                    require(hop < 5) { "重定向超过 5 次" }
                    val next = response.header("Location")?.let { SubscriptionParser.resolve(target, it) } ?: error("重定向缺少地址")
                    scoped = SubscriptionParser.scopedHeaders(target, next, scoped); target = next
                } else {
                    require(response.isSuccessful) { "请求失败 HTTP ${response.code}" }
                    val body = response.body ?: error("服务器响应为空")
                    val mime = response.header("Content-Type").orEmpty().substringBefore(';').lowercase()
                    // A media response is not downloaded into memory. ExoPlayer streams it next.
                    if (mime.startsWith("video/") || mime.startsWith("audio/") || mime.contains("mpegurl") || mime.contains("dash+xml"))
                        return@withContext Probe("", target, mime, scoped)
                    require(body.contentLength() <= 1024 * 1024) { "解析响应超过 1 MiB" }
                    val bytes = body.byteStream().use { input ->
                        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192)
                        while (true) { ensureActive(); val n = input.read(buf); if (n < 0) break
                            require(out.size() + n <= 1024 * 1024) { "解析响应超过 1 MiB" }; out.write(buf, 0, n) }
                        out.toByteArray()
                    }
                    return@withContext Probe(String(bytes, Charsets.UTF_8), target, mime, scoped)
                }
            } } catch (e: IOException) { ensureActive(); throw e }
            finally { cancelWatcher.cancel(); call.cancel() }
        }
        error("重定向失败")
    }
    suspend fun resolve(input: String, mode: PushMode, parseService: String = "", progress: (String) -> Unit = {}): PushPayload = withTimeout(45_000) {
        var payload = PushPayloadCodec.decode(input)
        if (payload.url.startsWith("content://")) {
            withContext(Dispatchers.IO) {
                context.contentResolver.openAssetFileDescriptor(Uri.parse(payload.url), "r")?.use { } ?: error("无法读取所选文件，请重新选择")
            }
            return@withTimeout payload
        }
        require(!payload.url.startsWith("magnet:")) { "请在磁力模式选择媒体文件" }
        if (mode == PushMode.DIRECT && payload.parse == 0) return@withTimeout payload
        if (mode == PushMode.INTERFACE || input.trim().startsWith("{")) {
            if (!input.trim().startsWith("{")) {
                progress("正在读取接口媒体 JSON…")
                val result = probe(payload.url, payload.headers)
                payload = if (result.text.isBlank()) PushPayload(result.url, format = result.mime, headers = result.headers)
                    else PushPayloadCodec.decode(result.text)
            }
            if (payload.parse == 0) return@withTimeout payload
        }
        progress("正在查找网页媒体…")
        val original = payload
        val target = if (parseService.isBlank()) payload.url else {
            require(parseService.startsWith("http://") || parseService.startsWith("https://")) { "解析服务须为 HTTP(S)" }
            if (parseService.contains("{url}")) parseService.replace("{url}", Uri.encode(payload.url)) else parseService + Uri.encode(payload.url)
        }
        val result = probe(target, SubscriptionParser.scopedHeaders(payload.url, target, payload.headers))
        if (result.text.isBlank()) return@withTimeout PushPayload(result.url, original.title, result.mime, result.headers)
        val decoded = runCatching { PushPayloadCodec.decode(result.text) }.getOrNull() ?: PushPayloadCodec.scriptPayload(result.text)
        if (decoded != null && decoded.parse == 0 && PushPayloadCodec.isMedia(decoded.url))
            return@withTimeout decoded.copy(title = decoded.title.ifBlank { original.title }, headers =
                SubscriptionParser.scopedHeaders(result.url, decoded.url, result.headers) + decoded.headers)
        progress("正在嗅探播放请求（最多 20 秒，可取消）…")
        val found = PushWebSniffer.sniff(context, result.url, result.headers)
        found.copy(title = original.title.ifBlank { found.title })
    }
    fun parseServices(): List<Pair<String, String>> = AppGraph.content.subscriptions.all().flatMap { config ->
        val array = config.raw.optJSONArray("parses") ?: return@flatMap emptyList()
        (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.let { obj ->
            val url = obj.optString("url"); if (url.startsWith("http")) obj.optString("name", "订阅解析") to url else null
        } }
    }
}
