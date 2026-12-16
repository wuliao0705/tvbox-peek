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
        // OkHttp has no Brotli decoder here: never declare br, keep the rest.
        headers.keys.firstOrNull { it.equals("Accept-Encoding", true) }?.let { key ->
            val stripped = RuntimeText.stripBrotli(headers[key])
            if (stripped.isNullOrEmpty()) headers.remove(key) else headers[key] = stripped.orEmpty()
        }
        // Cookies live in a per-origin jar for the whole redirect chain: a hop
        // only ever sends cookies belonging to its own origin, intermediate
        // Set-Cookie values land in the jar (login redirects depend on it),
        // and returning to an earlier origin restores that origin's cookies.
        val cookieJar = mutableMapOf<String, String>()
        headers.keys.firstOrNull { it.equals("Cookie", true) }?.let { key ->
            headers.remove(key)?.takeIf { it.isNotEmpty() }?.let { cookieJar[RuntimeHttp.origin(url)] = it }
        }
        val intermediateSetCookies = mutableListOf<String>()
        val requestCharset = runCatching { charset(request.charset) }.getOrDefault(Charsets.UTF_8)
        val deadline = System.nanoTime() + request.timeoutMillis * 1_000_000L
        repeat(6) { redirect ->
            require(url !in request.stopUrls) { "已到下一章节边界" }
            val remaining = ((deadline - System.nanoTime()) / 1_000_000L).coerceAtMost(30_000L)
            require(remaining > 0) { "书源请求超时" }
            val builder = Request.Builder().url(RuntimeHttp.checkedUrl(url))
            // Skip a single malformed header instead of failing the whole source request;
            // OkHttp rejects non-ASCII/control values that curl and Archive tolerate.
            headers.forEach { (name, value) -> runCatching { builder.header(name, value) } }
            cookieJar[RuntimeHttp.origin(url)]?.takeIf { it.isNotEmpty() }?.let { builder.header("Cookie", it) }
            // No Accept-Encoding override beyond stripping br: let OkHttp negotiate
            // gzip like Archive. Identity encoding makes several CDNs return
            // challenge/empty bodies on phones.
            val bytes = body.toByteArray(requestCharset)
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
                        // Intermediate Set-Cookie lands in the jar under the origin
                        // that set it, whatever the next hop's origin is.
                        val setCookies = response.headers("Set-Cookie")
                        if (setCookies.isNotEmpty()) {
                            val origin = RuntimeHttp.origin(url)
                            cookieJar[origin] = RuntimeText.mergeCookies(cookieJar[origin], setCookies)
                            intermediateSetCookies.addAll(setCookies)
                        }
                        if (RuntimeHttp.origin(url) != RuntimeHttp.origin(target)) {
                            // Cross-origin hops keep UA/Referer and every other
                            // header; only credentials are stripped (Cookie is
                            // already scoped by the jar above).
                            headers.keys.removeAll { it.equals("Authorization", true) }
                        }
                        if (response.code == 303 || (response.code in setOf(301, 302) && method == "POST")) {
                            method = "GET"; body = ""
                            headers.keys.removeAll { it.equals("Content-Type", true) }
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
                        // OkHttp only auto-decodes gzip it negotiated itself; a source-set
                        // Accept-Encoding leaves compressed bytes that must be decoded here.
                        val raw = RuntimeHttp.decodeBody(output.toByteArray(), response.header("Content-Encoding"))
                        // BOM > explicit options.charset > Content-Type charset >
                        // <meta charset> sniff > UTF-8 (see RuntimeText).
                        val headerCharset = response.body?.contentType()?.parameter("charset")
                        val encoding = RuntimeText.resolveCharset(request.charset, headerCharset, raw)
                        val responseHeaders = response.headers.toMultimap()
                            .mapValues { it.value.toMutableList() }.toMutableMap()
                        // Surface intermediate Set-Cookie values on the final
                        // response so the caller's cookie jar persists them too,
                        // not just the landing response's own cookies.
                        if (intermediateSetCookies.isNotEmpty()) {
                            val list = responseHeaders.entries
                                .firstOrNull { it.key.equals("Set-Cookie", true) }?.value
                                ?: mutableListOf<String>().also { responseHeaders["Set-Cookie"] = it }
                            for (cookie in intermediateSetCookies) if (cookie !in list) list.add(cookie)
                        }
                        return RuntimeHttp.Response(url, response.code, raw, RuntimeHttp.decodeText(raw, encoding), responseHeaders)
                    }
                }
        }
        error("重定向过多")
    }
}
