package dev.yingzhou.app.diagnostics

import java.net.URI

/** Log paths may carry credentials too: retain an origin and extension, never raw paths or queries. */
object LogRedaction {
    private val sensitive = "authorization|proxy-authorization|cookie|set-cookie|access[_-]?token|user[_-]?token|refresh[_-]?token|token|api[_-]?key|password|passwd|secret|session|csrf|sign|signature"
    private val urls = Regex("https?://[^\\s<>\"']+", RegexOption.IGNORE_CASE)
    private val localPaths = Regex("(?:file://)?/(?:data|storage|sdcard|var|home|tmp)/[^\\s\"'<>]*", RegexOption.IGNORE_CASE)
    private val headers = Regex("(?im)([\"']?(?:authorization|proxy-authorization|cookie|set-cookie)[\"']?\\s*[:=]\\s*)([^\\r\\n]*)")
    // 裸 JWT（TMDB Read Access Token 形态）与长十六进制令牌：无字段名也脱敏。
    private val jwt = Regex("eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{5,}")
    private val longHex = Regex("(?i)\\b[0-9a-f]{40,}\\b")
    private val fields = Regex("(?i)([\"']?(?:$sensitive)[\"']?\\s*[:=]\\s*)(?:\"(?:\\\\.|[^\"\\\\])*\"|'[^']*'|[^\\s,;}]+)")
    fun address(value: String): String {
        if (value.isBlank()) return "本地资源"
        return runCatching {
            val uri = URI(value)
            if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrBlank()) return@runCatching "资源地址已隐藏"
            val host = if (':' in uri.host) "[${uri.host}]" else uri.host
            val extension = uri.path.orEmpty().substringAfterLast('.', "").lowercase()
                .takeIf { it in setOf("json", "m3u8", "mp4", "mpd", "jpg", "jpeg", "png", "webp", "py", "jar", "txt", "xml") }
            "${uri.scheme}://$host${if (uri.port > 0) ":${uri.port}" else ""}" +
                if (uri.path.isNullOrBlank() || uri.path == "/") "/" else "/[路径已隐藏]${extension?.let { ".$it" }.orEmpty()}"
        }.getOrDefault("资源地址已隐藏")
    }
    fun text(value: String, limit: Int = 2400): String {
        var safe = value.replace(urls) { address(it.value) }.replace(localPaths, "[本地路径已隐藏]")
        // Header values can contain spaces and several name/value pairs. Remove the whole remaining line first.
        safe = headers.replace(safe) { it.groupValues[1] + "[隐藏]" }
        safe = Regex("(?i)Bearer\\s+[^\\s\",;]+ ".trimEnd()).replace(safe, "Bearer [隐藏]")
        safe = fields.replace(safe) { it.groupValues[1] + "[隐藏]" }
        safe = jwt.replace(safe, "[令牌已隐藏]").replace(longHex, "[令牌已隐藏]")
        return safe.take(limit.coerceIn(0, 12_000))
    }
}
