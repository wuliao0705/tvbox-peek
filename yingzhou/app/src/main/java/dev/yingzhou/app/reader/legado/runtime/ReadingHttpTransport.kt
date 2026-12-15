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
        .dns(object : Dns { override fun lookup(hostname: String) = RuntimeHttp.publicAddresses(Dns.SYSTEM.lookup(hostname)) })
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(true)
        .build()

    override fun execute(request: RuntimeHttp.Request): RuntimeHttp.Response {
        var url = request.url
        var method = request.method
        var body = request.body
        val headers = request.headers.toMutableMap()
        val deadline = System.nanoTime() + request.timeoutMillis * 1_000_000L
        repeat(6) { redirect ->
            require(url !in request.stopUrls) { "已到下一章节边界" }
            val remaining = ((deadline - System.nanoTime()) / 1_000_000L).coerceAtMost(30_000L)
            require(remaining > 0) { "书源请求超时" }
            val builder = Request.Builder().url(RuntimeHttp.checkedUrl(url))
            // Skip a single malformed header instead of failing the whole source request;
            // OkHttp rejects non-ASCII/control values that curl and Archive tolerate.
            headers.forEach { (name, value) -> runCatching { builder.header(name, value) } }
            // No Accept-Encoding override: let OkHttp negotiate gzip like Archive.
            // Identity encoding makes several CDNs return challenge/empty bodies on phones.
            val bytes = body.toByteArray(charset(request.charset))
            require(bytes.size <= RuntimeHttp.MAX_BODY) { "请求正文过大" }
            val contentType = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value
            val payload = if (method in setOf("GET", "HEAD")) null else bytes.toRequestBody(contentType?.toMediaTypeOrNull())
            builder.method(method, payload)
            client.newBuilder().callTimeout(remaining, TimeUnit.MILLISECONDS)
                .connectTimeout(minOf(remaining, 10_000L), TimeUnit.MILLISECONDS).readTimeout(remaining, TimeUnit.MILLISECONDS).build()
                .newCall(builder.build()).execute().use { response ->
                    val next = response.header("Location")
                    if (response.code in 300..399 && next != null) {
                        require(redirect < 5) { "重定向过多" }
                        val target = RuntimeHttp.join(url, next)
                        if (RuntimeHttp.origin(url) != RuntimeHttp.origin(target)) {
                            headers.clear()
                        } else {
                            // Merge Set-Cookie into the explicit Cookie header instead of
                            // dropping either side; login redirects depend on both.
                            val jar = response.headers("Set-Cookie").mapNotNull {
                                it.substringBefore(';').trim().takeIf { c -> c.contains('=') }
                            }
                            if (jar.isNotEmpty()) {
                                val existing = headers.entries.firstOrNull { it.key.equals("Cookie", true) }?.value
                                    ?.split(';')?.map { it.trim() }?.filter { it.contains('=') }.orEmpty()
                                val merged = (existing + jar).associateBy { it.substringBefore('=').trim() }
                                headers.keys.removeAll { it.equals("Cookie", true) }
                                headers["Cookie"] = merged.values.joinToString("; ")
                            }
                        }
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
                        // OkHttp only auto-decodes gzip it negotiated itself; a source-set
                        // Accept-Encoding leaves compressed bytes that must be decoded here.
                        val raw = RuntimeHttp.decodeBody(output.toByteArray(), response.header("Content-Encoding"))
                        return RuntimeHttp.Response(url, response.code, raw, RuntimeHttp.decodeText(raw, encoding.name()), response.headers.toMultimap())
                    }
                }
        }
        error("重定向过多")
    }
}
