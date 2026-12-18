package dev.yingzhou.app.gateway

// 作者：无聊
import android.util.Base64
import dev.yingzhou.app.python.PythonBridge
import dev.yingzhou.app.jar.JarProxyRegistry
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.LinkedHashMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** App-owned loopback HTTP gateway. Python JSON/base64 ends here; clients receive bytes. */
class MediaGateway(private val bridge: PythonBridge) : AutoCloseable {
    private val server = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = server.localPort
    val baseUrl: String get() = "http://127.0.0.1:$port"
    @Volatile private var running = true
    // 核心线程数必须等于上限：ThreadPoolExecutor 先填满队列才扩到 max，
    // 旧口径 core=2/queue=40 实际只有 2 条并发——DASH 视频+音频两条轨
    // 的流式 copyTo 长时间占满后，封面/新分片请求全在队列里等，
    // ExoPlayer 读超时（20s）先到，报 ERROR_CODE_IO_UNSPECIFIED。
    // B站/油管同走网关、同时失败就是这条共用链路。流式连接一条占一线程，
    // 16 条覆盖双轨+封面+预载，队列只作突发缓冲。
    private val workers = ThreadPoolExecutor(16, 16, 30, TimeUnit.SECONDS,
        ArrayBlockingQueue<Runnable>(64), ThreadPoolExecutor.AbortPolicy())
    private val client = dev.yingzhou.app.net.SharedHttp.builder()
        .addInterceptor(dev.yingzhou.app.diagnostics.RequestLogInterceptor("网络"))
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private data class Upstream(val url: String, val headers: Map<String, String>, val stamp: Long)
    private data class Fetched(val response: Response, val effectiveHeaders: Map<String, String>, val crossedOrigin: Boolean)
    private val upstreams = object : LinkedHashMap<String, Upstream>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Upstream>?): Boolean = size > 4096
    }
    init {
        thread(name = "yingzhou-gateway", isDaemon = true) {
            while (running) {
                try {
                    val socket = server.accept().apply { soTimeout = 40_000 }
                    try { workers.execute { socket.use { serve(it) } } }
                    catch (_: java.util.concurrent.RejectedExecutionException) { socket.close() }
                } catch (_: java.io.IOException) { if (!running) break }
            }
        }
    }

    fun relay(url: String, headers: Map<String, String> = emptyMap(), format: String = ""): String =
        register(url, headers, format, "/relay")

    /**
     * fm.res 形态（WebHTV/fongmi 页面约定）：返回含 /webResource 的回环地址，
     * headers 服务端绑定（不进 URL），Range/拖动请求每次都补齐 UA/Referer。
     * 此前 fm.res 是原样返回垫片，带 Referer 的封面裂图、YouTube/B站
     * data: 清单 BaseURL 拖动 403（页面注释明示依赖此网关）。
     */
    fun webResource(url: String, headers: Map<String, String> = emptyMap(), format: String = ""): String =
        register(url, headers, format, "/webResource")

    private fun register(url: String, headers: Map<String, String>, format: String, prefix: String): String {
        if (url.startsWith("$baseUrl/")) return url
        val uri = URI(url)
        require(uri.scheme?.lowercase() in setOf("http", "https")) { "媒体代理仅接受 HTTP(S) 地址" }
        val key = MessageDigest.getInstance("SHA-256")
            .digest((url + "\n" + format + "\n" + headers.toSortedMap().toString()).toByteArray())
            .take(16).joinToString("") { "%02x".format(it.toInt() and 255) }
        synchronized(upstreams) { upstreams[key] = Upstream(url, headers.toMap(), System.currentTimeMillis()) }
        // Keep suffix: Media3 determines HLS from the extension before the query.
        // 源声明 format=m3u8 但地址无扩展名时也要给 HLS 后缀，否则清单不重写。
        val suffix = when (dev.yingzhou.app.player.PlaybackChainRules.inferFormat(url, format)) {
            "m3u8", "hls", "application/vnd.apple.mpegurl", "application/x-mpegurl" -> "/index.m3u8"
            "mpd", "dash", "application/dash+xml" -> "/index.mpd"
            else -> "/media"
        }
        return "$baseUrl$prefix/$key$suffix"
    }

    fun normalize(url: String, sourceKey: String): String {
        if (!url.startsWith("proxy://")) return url
        val query = url.removePrefix("proxy://").removePrefix("?")
        val parsed = parseQuery(query).toMutableMap()
        parsed["do"] = parsed["do"] ?: "py"
        parsed["sourceKey"] = sourceKey
        return "$baseUrl/proxy?" + parsed.entries.joinToString("&") {
            java.net.URLEncoder.encode(it.key, "UTF-8") + "=" + java.net.URLEncoder.encode(it.value, "UTF-8")
        }
    }

    private fun serve(socket: Socket) {
        var committed = false
        var head = false
        val output = socket.getOutputStream()
        try {
            if (!socket.inetAddress.isLoopbackAddress) { send(output, 403, "text/plain", byteArrayOf()); return }
            val input = BufferedInputStream(socket.getInputStream())
            val first = readLine(input, 8192).split(' ', limit = 3)
            require(first.size >= 2) { "无效 HTTP 请求" }
            val method = first[0].uppercase()
            head = method == "HEAD"
            val headers = linkedMapOf<String, String>()
            var size = 0
            while (true) {
                val line = readLine(input, 8192)
                size += line.length
                require(size <= 32768) { "HTTP 请求头过长" }
                if (line.isEmpty()) break
                val at = line.indexOf(':')
                if (at > 0) headers[line.substring(0, at).trim().lowercase()] = line.substring(at + 1).trim()
            }
            if (method !in setOf("GET", "HEAD", "POST", "OPTIONS")) { send(output, 405, "text/plain", byteArrayOf()); return }
            if (method == "OPTIONS") { send(output, 204, "text/plain", byteArrayOf()); return }
            require(headers["transfer-encoding"].isNullOrBlank()) { "请求正文采用固定长度传输" }
            val length = headers["content-length"]?.toIntOrNull() ?: 0
            require(length in 0..1_048_576) { "HTTP 请求体过长" }
            val requestBody = ByteArray(length)
            var position = 0
            while (position < length) {
                val n = input.read(requestBody, position, length - position)
                require(n > 0) { "HTTP 请求体截断" }; position += n
            }
            val uri = URI(first[1])
            val query = parseQuery(uri.rawQuery.orEmpty()).toMutableMap()
            when {
                uri.path == "/health" -> send(output, 200, "application/json", "{\"ok\":true,\"app\":\"映舟\"}".toByteArray(), head = head)
                uri.path == "/proxy" -> {
                    val sourceKey = query["sourceKey"] ?: query["siteKey"] ?: ""
                    if (sourceKey.isBlank()) { send(output, 400, "text/plain", "缺少源实例标识".toByteArray(), head = head); return }
                    if (requestBody.isNotEmpty()) query["body"] = String(requestBody, StandardCharsets.UTF_8)
                    if (sourceKey.startsWith("jar:")) {
                        require(JarProxyRegistry.canHandle(sourceKey)) { "JAR播放实例已过期，请重新加载站点" }
                        val response = JarProxyRegistry.dispatch(sourceKey, query,
                            headers.filterKeys { it !in setOf("host", "connection", "content-length") }, method)
                        response.body.use { body ->
                            val length = response.headers.entries.firstOrNull { it.key.equals("content-length", true) }
                                ?.value?.toLongOrNull() ?: -1L
                            writeHead(output, response.status, response.mime, response.headers, length)
                            committed = true
                            if (!head && response.status !in setOf(204, 304)) body.copyTo(output, 64 * 1024)
                        }
                        output.flush()
                        return
                    }
                    val data = runBlocking { bridge.call("proxy", mapOf(
                        "sourceKey" to sourceKey, "params" to query,
                        "headers" to headers.filterKeys { it !in setOf("host", "connection", "content-length") },
                        "method" to method)) }
                    val encoded = data.optString("body")
                    require(encoded.length <= 90_000_000) { "源代理响应超过内存上限" }
                    val bytes = if (data.optBoolean("base64", false) || data.optString("bodyEncoding") == "base64")
                        Base64.decode(encoded, Base64.DEFAULT) else encoded.toByteArray(StandardCharsets.UTF_8)
                    val responseHeaders = mutableMapOf<String, String>()
                    data.optJSONObject("headers")?.let { h -> h.keys().forEach { responseHeaders[it] = h.optString(it) } }
                    send(output, data.optInt("status", 200), data.optString("mime", "application/octet-stream"), bytes, responseHeaders, head)
                }
                uri.path.startsWith("/relay/") || uri.path.startsWith("/webResource") -> {
                    if (method !in setOf("GET", "HEAD")) {
                        send(output, 405, "text/plain", byteArrayOf(), mapOf("Allow" to "GET, HEAD"), head); return
                    }
                    // /webResource?url=&headers= 查询形态（页面自拼兜底）：现场注册后同路服务，
                    // Range 不经重定向丢失。headers 为 JSON 对象字符串，限长防滥用。
                    val upstream = if (uri.path == "/webResource" && query["url"] != null) {
                        val target = query.getValue("url")
                        require(target.length <= 8192 &&
                            (target.startsWith("http://", true) || target.startsWith("https://", true))) {
                            "webResource 仅接受 HTTP(S) 地址" }
                        val headerJson = query["headers"].orEmpty()
                        require(headerJson.length <= 8192) { "webResource headers 过长" }
                        val parsed = if (headerJson.isBlank()) emptyMap() else runCatching {
                            val obj = org.json.JSONObject(headerJson)
                            obj.keys().asSequence().associateWith { obj.optString(it) }
                                .filterValues { it.isNotBlank() }
                        }.getOrDefault(emptyMap())
                        Upstream(target, parsed, System.currentTimeMillis())
                    } else {
                        val key = uri.path.removePrefix("/relay/")
                            .removePrefix("/webResource/").substringBefore('/')
                        synchronized(upstreams) { upstreams[key] }
                    }
                    if (upstream == null || System.currentTimeMillis() - upstream.stamp > 7_200_000) {
                        send(output, 410, "text/plain", "媒体代理上下文已过期，请重新播放".toByteArray(), head = head); return
                    }
                    val requestHeaders = upstream.headers.toMutableMap()
                    for (keyHeader in listOf("range", "if-range", "if-none-match", "if-modified-since"))
                        headers[keyHeader]?.let { incoming ->
                            requestHeaders.keys.filter { it.equals(keyHeader, true) }.toList().forEach { requestHeaders.remove(it) }
                            requestHeaders[keyHeader] = incoming
                        }
                    val fetched = fetchUpstream(upstream.url, requestHeaders, head)
                    fetched.response.use { response ->
                        val body = response.body
                        val mime = response.header("Content-Type").orEmpty().ifBlank { "application/octet-stream" }
                        // m.php?data= 伪装 HLS（咕噜）：上游路径/Content-Type 都不像清单，
                        // 只认 .m3u8/mpegurl 会跳过清单重写，相对分片解析到 relay 路径必挂。
                        val isHls = response.request.url.encodedPath.endsWith(".m3u8", true) || mime.contains("mpegurl", true) ||
                            dev.yingzhou.app.player.PlaybackChainRules.inferFormat(upstream.url) == "m3u8" ||
                            uri.path.endsWith("/index.m3u8", true)
                        if (isHls && response.code == 200 && !head) {
                            require((body?.contentLength() ?: 0) <= 4_194_304) { "HLS 清单过大" }
                            val raw = body?.byteStream()?.use { readBounded(it, 4_194_304) }.orEmpty()
                            require(raw.length <= 4_194_304) { "HLS 清单过大" }
                            val rewritten = rewritePlaylist(raw, response.request.url.toString(), fetched.effectiveHeaders)
                            send(output, response.code, "application/vnd.apple.mpegurl", rewritten.toByteArray(), mapOf("Cache-Control" to "no-store"))
                        } else {
                            val outHeaders = response.headers.toMap().filterKeys { it.lowercase() !in HOP_HEADERS + setOf("content-length", "content-type") }
                            val contentLength = response.header("Content-Length")?.toLongOrNull() ?: body?.contentLength() ?: -1L
                            writeHead(output, response.code, mime, outHeaders, contentLength)
                            committed = true
                            if (!head) body?.byteStream()?.use { it.copyTo(output, 64 * 1024) }
                        }
                    }
                }
                else -> send(output, 404, "text/plain", byteArrayOf(), head = head)
            }
            output.flush()
        } catch (e: Exception) {
            // 已发出响应头后上游断流：只能关 socket，播放器看到的是截断的
            // body（IO_UNSPECIFIED）。留一条诊断，别让它无声消失。
            if (committed) runCatching {
                dev.yingzhou.app.diagnostics.AppLog.record(
                    "网络", "网关上游断流", "WARN",
                    detail = e.javaClass.simpleName + ": " + (e.message ?: "").take(80))
            }
            if (!committed) try {
                val status = if (e is IllegalArgumentException) 400 else 502
                send(output, status, "text/plain; charset=utf-8", (e.message ?: "媒体代理请求失败").take(500).toByteArray(), head = head)
            } catch (_: Exception) { }
        }
    }

    /** Follow redirects explicitly: a stripped credential never returns on A -> B -> A. */
    private fun fetchUpstream(url: String, headers: Map<String, String>, head: Boolean): Fetched {
        var target = url
        var effective = headers.filter { (key, value) -> validHeader(key, value) }
        // 媒体分片禁止透明 gzip：不显式声明时 OkHttp 自动加 Accept-Encoding: gzip，
        // 上游若压缩，OkHttp 解压后剥掉 Content-Length/Content-Encoding，
        // 网关只能 close-delimited 转发，播放器拿不到长度、Range 语义也对不上。
        // 页面绑定头里显式给了 Accept-Encoding 的以页面为准。
        if (effective.keys.none { it.equals("accept-encoding", true) }) {
            effective = effective + ("Accept-Encoding" to "identity")
        }
        var crossedOrigin = false
        for (hop in 0..5) {
            val request = Request.Builder().url(target)
            effective.forEach { (key, value) -> request.header(key, value) }
            if (head) request.head()
            val response = client.newCall(request.build()).execute()
            val location = response.header("Location")
            if (response.code !in setOf(301, 302, 303, 307, 308) || location == null)
                return Fetched(response, effective.toMap(), crossedOrigin)
            try {
                if (hop >= 5) throw java.io.IOException("媒体重定向超过 5 次")
                val next = response.request.url.resolve(location)
                    ?: throw java.io.IOException("媒体重定向地址无效")
                if (next.scheme !in setOf("http", "https"))
                    throw java.io.IOException("媒体重定向只接受 HTTP(S)")
                val from = response.request.url.toString()
                val to = next.toString()
                if (!sameOrigin(from, to)) crossedOrigin = true
                effective = scopedHeaders(from, to, effective)
                target = to
            } finally { response.close() }
        }
        throw java.io.IOException("媒体重定向处理结束")
    }

    internal fun rewritePlaylist(text: String, finalUrl: String, headers: Map<String, String>): String {
        // m3u8 广告段过滤（播放器设置可关）：先剔除异源短广告段再重写地址。
        val source = if (dev.yingzhou.app.player.advanced.PlaybackUpgradeFlags.adFilter)
            runCatching { dev.yingzhou.app.player.M3u8AdFilter.filter(text) }.getOrDefault(text) else text
        val origin = URI(finalUrl)
        val attribute = Regex("URI=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
        fun absolute(value: String): String {
            val target = origin.resolve(value).toString()
            return if (target.startsWith("http://") || target.startsWith("https://"))
                relay(target, scopedHeaders(finalUrl, target, headers)) else value
        }
        return source.removePrefix("\uFEFF").lineSequence().joinToString("\n") { line ->
            val clean = line.trim()
            when {
                clean.isEmpty() -> line
                clean.startsWith("#") -> attribute.replace(line) { "URI=\"${absolute(it.groupValues[1])}\"" }
                else -> absolute(clean)
            }
        } + "\n"
    }

    private fun sameOrigin(from: String, to: String): Boolean {
        val origin = URI(from)
        val target = URI(to)
        fun normalizedPort(uri: URI) = if (uri.port >= 0) uri.port else if (uri.scheme.equals("https", true)) 443 else 80
        return origin.scheme.equals(target.scheme, true) && origin.host.equals(target.host, true) &&
            normalizedPort(origin) == normalizedPort(target)
    }

    private fun scopedHeaders(from: String, to: String, headers: Map<String, String>): Map<String, String> =
        if (sameOrigin(from, to)) headers else headers.filterKeys {
            it.lowercase() !in setOf("authorization", "cookie", "proxy-authorization", "host")
        }

    private fun send(output: OutputStream, code: Int, mime: String, bytes: ByteArray,
                     headers: Map<String, String> = emptyMap(), head: Boolean = false) {
        val declared = if (head) headers.entries.firstOrNull { it.key.equals("Content-Length", true) }?.value?.toLongOrNull() else null
        val bodyAllowed = code !in setOf(204, 304) && code >= 200
        writeHead(output, code, mime, headers, if (bodyAllowed) declared ?: bytes.size.toLong() else 0L)
        if (!head && bodyAllowed) output.write(bytes)
    }
    private fun writeHead(output: OutputStream, code: Int, mime: String,
                          headers: Map<String, String>, length: Long) {
        val status = code.takeIf { it in 100..599 } ?: 502
        val reason = when (status) {
            200 -> "OK"; 204 -> "No Content"; 206 -> "Partial Content"; 301 -> "Moved Permanently"
            302 -> "Found"; 304 -> "Not Modified"; 400 -> "Bad Request"; 403 -> "Forbidden"
            404 -> "Not Found"; 405 -> "Method Not Allowed"; 410 -> "Gone"
            416 -> "Range Not Satisfiable"; 500 -> "Internal Server Error"; 502 -> "Bad Gateway"
            503 -> "Service Unavailable"; else -> "Response"
        }
        val text = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: ${mime.replace("\r", "").replace("\n", "")}\r\n")
            append("Connection: close\r\n")
            if (length >= 0) append("Content-Length: $length\r\n")
            headers.forEach { (key, value) ->
                if (key.lowercase() !in HOP_HEADERS + setOf("content-type", "content-length") && validHeader(key, value))
                    append("$key: $value\r\n")
            }
            append("\r\n")
        }
        output.write(text.toByteArray(StandardCharsets.ISO_8859_1))
    }
    private fun validHeader(name: String, value: String): Boolean =
        name.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) && '\r' !in value && '\n' !in value

    private fun parseQuery(raw: String): Map<String, String> = raw.split('&').filter { it.isNotEmpty() }
        .associate { field ->
            val at = field.indexOf('=')
            val key = if (at >= 0) field.substring(0, at) else field
            val value = if (at >= 0) field.substring(at + 1) else ""
            URLDecoder.decode(key, "UTF-8") to URLDecoder.decode(value, "UTF-8")
        }
    private fun readLine(input: BufferedInputStream, limit: Int): String {
        val bytes = java.io.ByteArrayOutputStream()
        while (true) {
            val value = input.read()
            if (value < 0 || value == 10) break
            if (value != 13) bytes.write(value)
            require(bytes.size() <= limit) { "HTTP 请求行过长" }
        }
        return bytes.toString("ISO-8859-1")
    }
    private fun readBounded(input: java.io.InputStream, limit: Int): String {
        val result = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(result.size() + n <= limit) { "HLS 清单过大" }
            result.write(buffer, 0, n)
        }
        return result.toString("UTF-8")
    }
    override fun close() {
        running = false
        try { server.close() } catch (_: Exception) { }
        workers.shutdownNow()
        synchronized(upstreams) { upstreams.clear() }
    }
    companion object {
        private val HOP_HEADERS = setOf("connection", "keep-alive", "proxy-authenticate", "proxy-authorization",
            "te", "trailer", "transfer-encoding", "upgrade")
    }
}
