package dev.yingzhou.app.subscription

/** Response metadata is kept separately from the byte-exact immutable payload.
 * Decoding (plain/base64/hex/242x/image-disguised) lives in SubscriptionCodec. */
data class SubscriptionDownload(val bytes: ByteArray, val url: String, val charset: String? = null) {
    fun text(): String = SubscriptionCodec.decode(bytes, charset)
}

/** JSON-with-comments without corrupting URLs, quoted commas or escape sequences. */
object SubscriptionDocument {
    const val MAX_BYTES = 8 * 1024 * 1024

    /** SAF streams may not report their size; enforce the limit while reading. */
    fun readBounded(input: java.io.InputStream): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16384)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > MAX_BYTES)
                throw SubscriptionFailure("读取", "TOO_LARGE", "配置超过8 MiB大小限制")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    fun clean(text: String): String {
        val input = text.trimStart().removePrefix("\uFEFF").trim()
        val out = StringBuilder(input.length)
        // JSON5 单引号字符串同样是字符串：org.json 能读，但旧清洗只认双引号，
        // 单引号里的 https:// 会被当 // 注释吞掉整行。quote 记录当前引号字符。
        var quote: Char? = null; var escaped = false; var i = 0
        while (i < input.length) {
            val c = input[i]
            val open = quote
            if (open != null) {
                out.append(c)
                if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == open) quote = null
                i++; continue
            }
            when {
                c == '"' || c == '\'' -> { quote = c; out.append(c); i++ }
                c == '/' && input.getOrNull(i + 1) == '/' -> {
                    i += 2; while (i < input.length && input[i] != '\n') i++
                    out.append('\n')
                }
                c == '/' && input.getOrNull(i + 1) == '*' -> {
                    val end = input.indexOf("*/", i + 2)
                    require(end >= 0) { "配置注释未闭合" }; out.append(' '); i = end + 2
                }
                else -> { out.append(c); i++ }
            }
        }
        val stripped = out.toString(); out.setLength(0); quote = null; escaped = false; i = 0
        while (i < stripped.length) {
            val c = stripped[i]
            val open = quote
            if (open != null) {
                out.append(c)
                if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == open) quote = null
            } else if (c == '"' || c == '\'') { quote = c; out.append(c) }
            else if (c == ',') {
                var next = i + 1; while (next < stripped.length && stripped[next].isWhitespace()) next++
                if (stripped.getOrNull(next) != '}' && stripped.getOrNull(next) != ']') out.append(c)
            } else out.append(c)
            i++
        }
        return out.toString().trim()
    }
}
