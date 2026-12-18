package dev.yingzhou.app.push

import android.content.Context
import android.net.Uri
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.subscription.SubscriptionParser
import kotlinx.coroutines.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class PushResolver(private val context: Context) {
    private val client = dev.yingzhou.app.net.SharedHttp.builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    data class Probe(val text: String, val url: String, val mime: String, val headers: Map<String, String>,
        /** true=响应本身就是媒体（按 MIME 判定）；空 text 不等于媒体，204/空 JSON 不能误判直链。 */
        val media: Boolean = false)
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
                        return@withContext Probe("", target, mime, scoped, media = true)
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
                payload = if (result.media) PushPayload(result.url, format = result.mime, headers = result.headers)
                    else PushPayloadCodec.decode(result.text)
            }
            if (payload.parse == 0) return@withTimeout payload
        }
        progress("正在查找网页媒体…")
        val original = payload
        val target = if (parseService.isBlank()) payload.url else {
            require(parseService.startsWith("http://") || parseService.startsWith("https://")) { "解析服务须为 HTTP(S)" }
            // 裸服务地址须补 ?url=（同仓 ParseServiceRules 已有正确拼接，勿尾拼成必 404）。
            ParseServiceRules.targetUrl(parseService, payload.url) { Uri.encode(it) }
        }
        val result = probe(target, SubscriptionParser.scopedHeaders(payload.url, target, payload.headers))
        if (result.media) return@withTimeout PushPayload(result.url, original.title, result.mime, result.headers)
        val decoded = runCatching { PushPayloadCodec.decode(result.text) }.getOrNull() ?: PushPayloadCodec.scriptPayload(result.text)
        if (decoded != null && decoded.parse == 0 && PushPayloadCodec.isMedia(decoded.url))
            return@withTimeout decoded.copy(title = decoded.title.ifBlank { original.title }, headers =
                SubscriptionParser.scopedHeaders(result.url, decoded.url, result.headers) + decoded.headers)
        progress("正在嗅探播放请求（最多 20 秒，可取消）…")
        val found = PushWebSniffer.sniff(context, result.url, result.headers)
        found.copy(title = original.title.ifBlank { found.title })
    }
    fun parseServices(): List<Pair<String, String>> =
        parseServiceEntries().map { it.name to it.url }

    /** 订阅 parses 全量（type：1=JSON 解析接口，0=网页解析需嗅探；ext.flag/header 一并读）。 */
    fun parseServiceEntries(): List<ParseServiceRules.Service> =
        AppGraph.content.subscriptions.all().flatMap { config ->
            val array = config.raw.optJSONArray("parses") ?: return@flatMap emptyList()
            (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.let { obj ->
                val url = obj.optString("url")
                if (!url.startsWith("http")) return@let null
                val ext = obj.optJSONObject("ext")
                val flags = buildList {
                    val flagArray = ext?.optJSONArray("flag")
                    if (flagArray != null) for (i in 0 until flagArray.length())
                        flagArray.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                    (ext?.opt("flag") as? String)?.takeIf { it.isNotBlank() }?.let { add(it) }
                }
                val extHeaders = SubscriptionParser.headers(
                    ext?.opt("header") ?: ext?.opt("headers"))
                ParseServiceRules.Service(
                    obj.optString("name", "订阅解析"), url, obj.optInt("type", 0),
                    flags, extHeaders)
            } }
        }.distinctBy { it.url }

    /**
     * parse=1 线路的确定性还原（播放链用）：按 ext.flag 排序后逐个试 JSON 解析
     * 接口（只 probe 不嗅探，单个失败快速跳过），再试一个网页解析（含嗅探），
     * 最后直接嗅探原网页。解析返回 parse!=0 的嵌套网页不再直接判死，
     * 拿它当新页面嗅探一次；相对 url 按解析响应地址补全；直链判定用
     * PlaybackChainRules（认 m.php?data= 等伪装 HLS），不再只认扩展名。
     * 全部失败抛带人话原因的异常，不静默。
     */
    suspend fun resolveViaParses(url: String, headers: Map<String, String> = emptyMap(),
                                 lineFlag: String = ""): PushPayload {
        val services = parseServiceEntries()
        val (jsonServices, webService) = ParseServiceRules.ordered(services, lineFlag)
        val errors = mutableListOf<String>()
        for (service in jsonServices) {
            try {
                val target = ParseServiceRules.targetUrl(service.url, url) { Uri.encode(it) }
                val probeHeaders = SubscriptionParser.scopedHeaders(url, target, headers) +
                    service.headers
                val result = probe(target, probeHeaders)
                if (result.media)
                    return PushPayload(result.url, format = result.mime, headers = result.headers)
                if (result.text.isBlank()) { errors += "${service.name} 返回空响应"; continue }
                val decoded = runCatching { PushPayloadCodec.decode(result.text) }.getOrNull()
                    ?: PushPayloadCodec.scriptPayload(result.text)
                if (decoded == null) { errors += "${service.name} 未返回直链"; continue }
                val absolute = if (decoded.url.startsWith("http://", true) ||
                    decoded.url.startsWith("https://", true)) decoded.url
                    else SubscriptionParser.resolve(result.url, decoded.url)
                val mergedHeaders = SubscriptionParser.scopedHeaders(
                    result.url, absolute, result.headers) + decoded.headers
                if (decoded.parse == 0 &&
                    dev.yingzhou.app.player.PlaybackChainRules.isDirectMediaUrl(absolute))
                    return decoded.copy(url = absolute, headers = mergedHeaders)
                if (absolute.startsWith("http")) {
                    // 嵌套解析：解析接口回的是另一个播放页，嗅探它而不是判死整线。
                    try {
                        val sniffed = resolve(absolute, PushMode.PARSE)
                        return sniffed.copy(headers = mergedHeaders + sniffed.headers)
                    } catch (e: TimeoutCancellationException) {
                        // 业务超时不是用户取消：记失败继续换解析/换线，不能冒充取消卡死 Loading。
                        errors += "${service.name} 嗅探超时"
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        errors += "${service.name} 返回播放页且嗅探失败"
                    }
                } else errors += "${service.name} 未返回直链"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { errors += "${service.name} ${e.message?.take(40).orEmpty()}" }
        }
        // 网页解析服务（只试第一个 flag 匹配/通用的，嗅探最长 20 秒）或直接嗅探原页。
        try {
            return resolve(url, PushMode.PARSE, webService?.url.orEmpty())
        } catch (e: TimeoutCancellationException) {
            throw IllegalStateException(
                "解析线还原失败：解析/嗅探超时。${errors.take(2).joinToString("；")}" +
                    "。可换一条直链线路。", e)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            val tried = if (services.isEmpty()) "订阅未带解析服务（parses），已直接嗅探原网页仍失败"
                else "已试 ${jsonServices.size} 个 JSON 解析" +
                    (if (webService != null) " + 1 个网页解析" else "")
            throw IllegalStateException(
                "解析线还原失败：$tried。${errors.take(2).joinToString("；")}" +
                    "。可换一条直链线路，或在接口管理换带解析的订阅。", e)
        }
    }
}
