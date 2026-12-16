package dev.yingzhou.app.data

import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * 有上限地读响应体文本。源站/远端配置不可信：无上限 `body.string()`
 * 遇到超大或无限流响应会把整份内容读进内存直至 OOM 崩溃。
 * 超限抛 IOException，由各调用方既有的网络失败路径处理。
 */
internal fun ResponseBody?.stringBounded(limitBytes: Int): String {
    val body = this ?: return ""
    require(limitBytes > 0)
    if (body.contentLength() > limitBytes) throw IOException("响应超过 ${limitBytes / 1024} KiB 上限")
    val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
    val out = ByteArrayOutputStream(minOf(limitBytes, 64 * 1024))
    body.byteStream().use { input ->
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (out.size() + read > limitBytes) throw IOException("响应超过 ${limitBytes / 1024} KiB 上限")
            out.write(buffer, 0, read)
        }
    }
    return out.toByteArray().toString(charset)
}

/** 有上限地读用户选的文件文本；超限返回 null，避免选错大文件时 OOM。 */
internal fun java.io.InputStream.readTextBounded(limitBytes: Int): String? {
    require(limitBytes > 0)
    val out = ByteArrayOutputStream(minOf(limitBytes, 64 * 1024))
    use { input ->
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (out.size() + read > limitBytes) return null
            out.write(buffer, 0, read)
        }
    }
    return out.toByteArray().toString(Charsets.UTF_8)
}
