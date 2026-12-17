package dev.yingzhou.app.jar

import android.content.Context
import android.os.Looper
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.yingzhou.app.net.SharedHttp
import dev.yingzhou.app.push.PushWebSniffer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

// 作者：无聊
/**
 * SpiderApi 宿主服务真实现（此前三处 multiReq/webParse 一律抛 Unsupported，
 * 依赖这两项的 JAR 站直接全线失败）。三处 SpiderApi 匿名实现统一走这里。
 *
 * multiReq 协议（catvod 生态）：入参 JsonArray，元素 {url, method?, headers?, data?}，
 * headers 可为对象或 JSON 字符串，data 可为字符串或对象；返回 JsonArray 字符串，
 * 与入参等长同序，元素 {code, status, content, body, headers, url}（字段冗余，
 * 兼容只认 code/content 与只认 status/body 的 spider）。单请求失败不拖垮整批：
 * 该位 code=0、content=""、error=异常类名。
 *
 * webParse 协议：入参网页 url + headers JSON 字符串，宿主 WebView 嗅探媒体请求，
 * 返回 {"url":直链,"header":{...},"headers":{...},"parse":0}（header/headers 双写兼容）。
 * 阻塞调用（spider 本就在 IO 线程同步调用）；主线程调用直接报错防死锁。
 *
 * 安全口径：JAR 是用户主动导入、在进程内运行的受信代码，且 localProxy 本机地址
 * 是合法 multiReq 目标，故不拦内网/本机；只做数量、并发、超时与响应大小封顶。
 */
object SpiderHostServices {

    data class ReqSpec(
        val url: String,
        val method: String,
        val headers: Map<String, String>,
        val body: String?,
        val contentType: String?,
    )

    private const val MAX_REQUESTS = 32
    private const val PARALLEL = 8
    private const val PER_REQUEST_TIMEOUT_MS = 15_000L
    private const val TOTAL_TIMEOUT_MS = 35_000L
    private const val MAX_BODY_BYTES = 4 * 1024 * 1024

    /** 请求元素解析（纯逻辑可单测）：字段别名与两种 headers/data 形态都认。 */
    fun parseRequest(element: JsonElement): ReqSpec? {
        // 元素直接是 URL 字符串的形态也认（简单 GET 批量）。
        if (element.isJsonPrimitive && element.asJsonPrimitive.isString) {
            val url = element.asString.trim()
            return if (url.startsWith("http://", true) || url.startsWith("https://", true))
                ReqSpec(url, "GET", emptyMap(), null, null) else null
        }
        val obj = element.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        fun str(name: String): String =
            obj.get(name)?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
        val url = str("url").ifBlank { str("href") }
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
        val headers = LinkedHashMap<String, String>()
        fun putHeaders(source: JsonObject) = source.entrySet().forEach { (k, v) ->
            if (v.isJsonPrimitive && k.isNotBlank()) headers[k.trim()] = v.asString
        }
        when (val h = obj.get("headers") ?: obj.get("header")) {
            null -> Unit
            else -> when {
                h.isJsonObject -> putHeaders(h.asJsonObject)
                h.isJsonPrimitive -> runCatching {
                    JsonParser.parseString(h.asString).takeIf { it.isJsonObject }
                        ?.asJsonObject?.let(::putHeaders)
                }
                else -> Unit
            }
        }
        val dataElement = obj.get("data") ?: obj.get("body") ?: obj.get("params")
        val body: String? = when {
            dataElement == null || dataElement.isJsonNull -> null
            dataElement.isJsonPrimitive -> dataElement.asString
            dataElement.isJsonObject -> {
                val ct = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value.orEmpty()
                if ("form" in ct.lowercase()) dataElement.asJsonObject.entrySet()
                    .filter { it.value.isJsonPrimitive }
                    .joinToString("&") { (k, v) ->
                        "${java.net.URLEncoder.encode(k, "UTF-8")}=" +
                            java.net.URLEncoder.encode(v.asString, "UTF-8")
                    }
                else dataElement.toString()
            }
            else -> dataElement.toString()
        }
        val method = str("method").uppercase().ifBlank { if (body != null) "POST" else "GET" }
        // GET/HEAD 的 params 此前被当 body 丢弃（OkHttp GET 无 body）：拼到 query。
        if ((method == "GET" || method == "HEAD") && !body.isNullOrBlank()) {
            val sep = if ('?' in url) "&" else "?"
            return ReqSpec(url + sep + body.trimStart('?', '&'), method, headers, null, null)
        }
        val contentType = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value
            ?: if (body != null && body.trimStart().startsWith("{")) "application/json; charset=utf-8"
            else if (body != null) "application/x-www-form-urlencoded; charset=utf-8" else null
        return ReqSpec(url, method, headers, body, contentType)
    }

    /** 单响应元素组装（纯逻辑可单测）：字段冗余兼容各家 spider。 */
    fun responseElement(code: Int, content: String, headers: Map<String, String>,
                        url: String, error: String = ""): JsonObject = JsonObject().apply {
        addProperty("code", code)
        addProperty("status", code)
        addProperty("content", content)
        addProperty("body", content)
        addProperty("url", url)
        if (error.isNotBlank()) addProperty("error", error)
        val headerObj = JsonObject().apply { headers.forEach { (k, v) -> addProperty(k, v) } }
        add("headers", headerObj)
        add("header", headerObj.deepCopy())
    }

    private fun fetch(spec: ReqSpec): JsonObject {
        val client = SharedHttp.builder()
            .callTimeout(PER_REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS).build()
        val builder = Request.Builder().url(spec.url)
        spec.headers.forEach { (k, v) ->
            // Content-Length/Host 交给 OkHttp，spider 给的旧值会让请求直接失败。
            if (!k.equals("host", true) && !k.equals("content-length", true) &&
                '\r' !in v && '\n' !in v) builder.header(k, v)
        }
        val body = spec.body?.toRequestBody(spec.contentType?.toMediaTypeOrNull())
        when (spec.method) {
            "GET" -> builder.get()
            "HEAD" -> builder.head()
            else -> builder.method(spec.method,
                body ?: ByteArray(0).toRequestBody(spec.contentType?.toMediaTypeOrNull()))
        }
        client.newCall(builder.build()).execute().use { response ->
            val bytes = response.body?.byteStream()?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (out.size() <= MAX_BODY_BYTES) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, minOf(n, MAX_BODY_BYTES + 1 - out.size()))
                }
                out.toByteArray()
            } ?: ByteArray(0)
            val charset = response.header("Content-Type")?.substringAfter("charset=", "")
                ?.substringBefore(';')?.trim()?.takeIf { it.isNotBlank() }
                ?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8
            if (bytes.size > MAX_BODY_BYTES) return responseElement(0, "", emptyMap(),
                response.request.url.toString(), "BodyTooLarge")
            val content = String(bytes, charset)
            val headers = response.headers.names().associateWith { name ->
                response.headers.values(name).joinToString(", ")
            }
            return responseElement(response.code, content, headers,
                response.request.url.toString())
        }
    }

    /** 并行批量请求：等长同序、单失败占位、总时限封顶。阻塞调用。 */
    fun multiReq(requests: JsonArray): String {
        // 超过上限也保持等长同序：超额位占位报错，spider 按下标取不会错位。
        val specs = (0 until minOf(requests.size(), MAX_REQUESTS)).map { parseRequest(requests[it]) }
        val overflow = (requests.size() - MAX_REQUESTS).coerceAtLeast(0)
        if (specs.isEmpty()) return "[]"
        val pool = Executors.newFixedThreadPool(minOf(PARALLEL, specs.size))
        try {
            val futures = specs.map { spec ->
                pool.submit(Callable {
                    if (spec == null) responseElement(0, "", emptyMap(), "", "BadRequest")
                    else try { fetch(spec) } catch (e: Exception) {
                        responseElement(0, "", emptyMap(), spec.url, e.javaClass.simpleName)
                    }
                })
            }
            val deadline = System.nanoTime() + TOTAL_TIMEOUT_MS * 1_000_000L
            val out = JsonArray()
            futures.forEachIndexed { index, future ->
                val remainMs = (deadline - System.nanoTime()) / 1_000_000L
                // 已完成的请求不因排在慢请求后面被改成超时。
                out.add(if (future.isDone) try { future.get() } catch (e: Exception) {
                    responseElement(0, "", emptyMap(), specs[index]?.url.orEmpty(),
                        e.javaClass.simpleName)
                } else if (remainMs <= 0) {
                    future.cancel(true)
                    responseElement(0, "", emptyMap(), specs[index]?.url.orEmpty(), "Timeout")
                } else try {
                    future.get(remainMs, TimeUnit.MILLISECONDS)
                } catch (e: Exception) {
                    future.cancel(true)
                    responseElement(0, "", emptyMap(), specs[index]?.url.orEmpty(),
                        e.javaClass.simpleName)
                })
            }
            repeat(overflow) { out.add(responseElement(0, "", emptyMap(), "", "TooManyRequests")) }
            return out.toString()
        } finally {
            pool.shutdownNow()
        }
    }

    /** headers JSON 字符串 -> Map（纯逻辑可单测；非法输入返回空表不抛）。 */
    fun parseHeadersJson(headers: String): Map<String, String> {
        val text = headers.trim()
        if (!text.startsWith("{")) return emptyMap()
        return runCatching {
            val obj = JsonParser.parseString(text).asJsonObject
            obj.entrySet().filter { it.value.isJsonPrimitive }
                .associate { it.key to it.value.asString }
        }.getOrDefault(emptyMap())
    }

    /** webParse 返回组装（纯逻辑可单测）：header/headers 双写。 */
    fun webParseResult(url: String, headers: Map<String, String>): String =
        JsonObject().apply {
            addProperty("url", url)
            addProperty("parse", 0)
            val headerObj = JsonObject().apply { headers.forEach { (k, v) -> addProperty(k, v) } }
            add("header", headerObj)
            add("headers", headerObj.deepCopy())
        }.toString()

    /** 网页嗅探（阻塞）：复用 PushWebSniffer 的 WebView 嗅探，25 秒封顶。 */
    fun webParse(context: Context, url: String, headers: String): String {
        require(url.startsWith("http://", true) || url.startsWith("https://", true)) {
            "webParse 只接受 http(s) 网页地址"
        }
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "webParse 不能在主线程调用（会死锁）"
        }
        val payload = runBlocking {
            withTimeout(25_000L) {
                PushWebSniffer.sniff(context.applicationContext, url, parseHeadersJson(headers))
            }
        }
        return webParseResult(payload.url, payload.headers)
    }
}
