package dev.yingzhou.app.reader.legado.runtime

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/** Production DNS and socket use the same checked address list; redirects are handled explicitly. */
object ReadingHttpTransport : RuntimeHttp.Transport {
    private val client = OkHttpClient.Builder()
        .dns(object : Dns { override fun lookup(hostname: String) = Dns.SYSTEM.lookup(hostname).onEach(RuntimeHttp::checkAddress) })
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .build()

    override fun execute(request: RuntimeHttp.Request): RuntimeHttp.Response {
        var url = request.url
        var method = request.method
        var body = request.body
        val headers = request.headers.toMutableMap()
        val deadline = System.nanoTime() + request.timeoutMillis * 1_000_000L
        repeat(6) { redirect ->
            require(url !in request.stopUrls) { "已到下一章节边界" }
            val remaining = ((deadline - System.nanoTime()) / 1_000_000L).coerceAtMost(12_000L)
            require(remaining > 0) { "书源请求超时" }
            val builder = Request.Builder().url(RuntimeHttp.checkedUrl(url))
            headers.forEach { (name, value) -> builder.header(name, value) }
            builder.header("Accept-Encoding", "identity")
            val bytes = body.toByteArray(charset(request.charset))
            require(bytes.size <= RuntimeHttp.MAX_BODY) { "请求正文过大" }
            val contentType = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value
            val payload = if (method in setOf("GET", "HEAD")) null else bytes.toRequestBody(contentType?.toMediaTypeOrNull())
            builder.method(method, payload)
            client.newBuilder().callTimeout(remaining, TimeUnit.MILLISECONDS)
                .connectTimeout(remaining, TimeUnit.MILLISECONDS).readTimeout(remaining, TimeUnit.MILLISECONDS).build()
                .newCall(builder.build()).execute().use { response ->
                    val next = response.header("Location")
                    if (response.code in 300..399 && next != null) {
                        require(redirect < 5) { "重定向过多" }
                        val target = RuntimeHttp.join(url, next)
                        if (RuntimeHttp.origin(url) != RuntimeHttp.origin(target)) headers.clear()
                        if (response.code == 303 || (response.code in setOf(301, 302) && method == "POST")) {
                            method = "GET"; body = ""
                        }
                        url = target
                    } else {
                        require((response.body?.contentLength() ?: -1) <= RuntimeHttp.MAX_BODY) { "响应正文过大" }
                        val output = ByteArrayOutputStream()
                        response.body?.byteStream()?.use { input ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val size = input.read(buffer)
                                if (size < 0) break
                                require(System.nanoTime() < deadline) { "书源请求超时" }
                                require(output.size() + size <= RuntimeHttp.MAX_BODY) { "响应正文过大" }
                                output.write(buffer, 0, size)
                            }
                        }
                        val encoding = response.body?.contentType()?.charset(charset(request.charset)) ?: charset(request.charset)
                        val raw = output.toByteArray()
                        return RuntimeHttp.Response(url, response.code, raw, String(raw, encoding), response.headers.toMultimap())
                    }
                }
        }
        error("重定向过多")
    }
}
