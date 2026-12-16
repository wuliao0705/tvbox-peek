package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.reader.legado.IMPORT_BYTES
import dev.yingzhou.app.reader.legado.IMPORT_LIMIT
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal fun readImportBytes(input: InputStream, python: Boolean): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16384)
    val limit = if (python) 2 * 1024 * 1024 else IMPORT_BYTES
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        require(out.size() + n <= limit) { if (python) "Python 文件超过 2 MiB" else IMPORT_LIMIT }
        out.write(buffer, 0, n)
    }
    require(out.size() > 0) { "书源内容为空" }
    return out.toByteArray()
}

internal fun ByteArray.importText(): String = try {
    if (size >= 2 && ((this[0].toInt() == -1 && this[1].toInt() == -2) ||
            (this[0].toInt() == -2 && this[1].toInt() == -1))) toString(Charsets.UTF_16)
    else decodeToString(throwOnInvalidSequence = true)
} catch (_: java.nio.charset.CharacterCodingException) {
    error("书源编码错误，请使用 UTF-8 的 JSON 或 TXT 文件")
}

/** Validate the actual socket destinations, not just a preliminary DNS lookup. */
internal object ReadingImportNetwork {
    private const val RESTRICTED = "仅接受公网书源地址，不能使用本机或内网地址"
    private fun publicV4(a: Int, b: Int, c: Int): Boolean = when (a) {
        0, 10, 127 -> false
        100 -> b !in 64..127
        169 -> b != 254
        172 -> b !in 16..31
        192 -> b != 168 && !(b == 0 && c in listOf(0, 2)) && !(b == 88 && c == 99)
        198 -> b !in 18..19 && !(b == 51 && c == 100)
        203 -> !(b == 0 && c == 113)
        else -> a < 224
    }

    internal fun publicAddress(address: InetAddress): Boolean {
        val x = address.address.map { it.toInt() and 255 }
        if (x.size == 4) return publicV4(x[0], x[1], x[2])
        // Global unicast only; exclude transition, special use and documentation blocks.
        return x[0] in 32..63 && !(x[0] == 32 && (x[1] == 2 || x[1] == 1 &&
            (x[2] <= 1 || x[2] == 13 && x[3] == 184))) && !(x[0] == 63 && x[1] == 255)
    }

    internal fun checked(raw: String): HttpUrl {
        require(raw.length in 1..4096 && raw.none { it.isISOControl() || it == '\\' }) { "网址为空、过长或含非法字符" }
        val url = raw.toHttpUrlOrNull() ?: error("请输入完整的 https:// 或 http:// 网址")
        require(url.username.isEmpty() && url.password.isEmpty()) { "请勿在网址中包含用户名或密码" }
        val host = url.host.trimEnd('.')
        require('.' in host && !host.endsWith(".localhost") && !host.endsWith(".local") &&
            !host.endsWith(".localdomain") && !host.endsWith(".lan") && !host.endsWith(".internal") &&
            !host.endsWith(".home.arpa")) { RESTRICTED }
        if (host.all { it.isDigit() || it == '.' }) {
            val parts = host.split('.').map { it.toIntOrNull() ?: -1 }
            require(parts.size == 4 && parts.all { it in 0..255 } && parts.joinToString(".") == host &&
                publicV4(parts[0], parts[1], parts[2])) { RESTRICTED }
        }
        return url.newBuilder().fragment(null).build()
    }

    private val http by lazy {
        dev.yingzhou.app.net.SharedHttp.builder().proxy(Proxy.NO_PROXY).cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> = Dns.SYSTEM.lookup(hostname).also {
                    if (it.any { ip -> !publicAddress(ip) }) throw UnknownHostException(RESTRICTED)
                }
            }).build()
    }

    internal fun redirect(from: HttpUrl, location: String): HttpUrl {
        val next = checked(from.resolve(location)?.toString() ?: error("重定向网址无效"))
        require(next.host == from.host && (next.scheme == from.scheme && next.port == from.port ||
            !from.isHttps && next.isHttps && from.port == 80 && next.port == 443)) { "已阻止跨域重定向，请直接填写最终书源网址" }
        return next
    }

    private suspend fun get(url: HttpUrl): Response = suspendCancellableCoroutine { wait ->
        val call = http.newCall(Request.Builder().url(url).header("Accept", "application/json, text/plain, */*").build())
        wait.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = wait.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                wait.resume(response) { _, res, _ -> res.close() }
            }
        })
    }

    suspend fun download(raw: String): String = try {
        withTimeoutOrNull(25_000) {
            var url = checked(raw)
            repeat(4) {
                get(url).use { r ->
                    if (r.isRedirect) url = redirect(url, r.header("Location") ?: error("未提供重定向网址"))
                    else {
                        check(r.isSuccessful) { "获取书源失败（HTTP ${r.code}），请检查网址" }
                        val body = r.body ?: error("服务器没有返回内容")
                        require(body.contentLength() <= IMPORT_BYTES) { IMPORT_LIMIT }
                        return@withTimeoutOrNull readImportBytes(body.byteStream(), false).importText()
                    }
                }
            }
            error("重定向过多，请直接填写书源网址")
        } ?: error("获取书源超时，请稍后再试")
    } catch (e: UnknownHostException) {
        error(if (e.message == RESTRICTED) RESTRICTED else "无法解析域名，请检查网络和网址")
    } catch (_: java.io.InterruptedIOException) {
        error("获取书源超时，请稍后再试")
    } catch (_: javax.net.ssl.SSLException) {
        error("无法验证安全连接，请检查书源网址和证书")
    } catch (_: IOException) {
        error("下载失败，请检查网络或改用本地导入")
    }
}
