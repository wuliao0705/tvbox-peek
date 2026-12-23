package dev.yingzhou.app.data

/**
 * URL 校验/解码共用口径（优化56-路B 合并：此前 DataBackup、YzShareCode 各写一份
 * isHttpUrl，PlaybackChainRules、MagnetLink、LivePlaylist 各写一份 percentDecode，
 * 逐字等价才合并，行为不变）。纯逻辑，可单测。
 * 注意与 SubscriptionUrls.isHttp 不同：这里不做规范化，带空白直接判非法。
 */
object UrlCodec {

    /** 严格 http(s) 地址：无空白、URI 可解析、scheme 为 http/https 且有 host。 */
    fun isHttpUrl(url: String): Boolean {
        if (url.any { it.isWhitespace() }) return false
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        return uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank()
    }

    /** 只解 %XX，保留 +（不是 form 编码）。非法 % 原样保留，UTF-8 解码。 */
    fun percentDecode(value: String): String {
        if ('%' !in value) return value
        val bytes = java.io.ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            val hex = if (value[i] == '%' && i + 2 < value.length)
                value.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (hex != null) { bytes.write(hex); i += 3 }
            else { bytes.write(value[i].toString().toByteArray(Charsets.UTF_8)); i++ }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }
}
