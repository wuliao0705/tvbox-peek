package dev.yingzhou.app.reader

import java.net.URI
import java.net.URLEncoder

/** Adapt only known local image/proxy routes; signed upstream URLs stay byte-for-byte intact. */
object ReaderProxyUrls {
    fun sourceRoute(raw: String, gatewayPort: Int): String {
        if (raw.startsWith("proxy://", true)) return raw
        val uri = runCatching { URI(raw) }.getOrNull() ?: return raw
        if (uri.scheme?.lowercase() !in setOf("http", "https") ||
            uri.host?.lowercase() !in setOf("127.0.0.1", "localhost", "[::1]", "::1")) return raw
        val known = uri.port == gatewayPort && gatewayPort > 0 || uri.port in 9976..9981
        if (!known) return raw
        if (uri.path == "/proxy" && uri.rawQuery != null) {
            // MediaGateway.normalize replaces an old sourceKey with the current retained reader slot.
            return "proxy://" + uri.rawQuery
        }
        if (uri.path != "/img" || uri.rawQuery.isNullOrBlank()) return raw
        val token = uri.rawQuery
        if (!token.matches(Regex("[A-Za-z0-9_-]+={0,2}")) || token.length > 24000) return raw
        val target = runCatching { String(decodeUrlToken(token), Charsets.UTF_8) }.getOrNull() ?: return raw
        val upstream = runCatching { URI(target) }.getOrNull() ?: return raw
        if (upstream.scheme?.lowercase() !in setOf("http", "https") || upstream.host.isNullOrBlank()) return raw
        return "proxy://type=img&url=" + URLEncoder.encode(target, "UTF-8")
    }
    private fun decodeUrlToken(token: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val text = token.trimEnd('=')
        require(text.length % 4 != 1)
        val out = java.io.ByteArrayOutputStream(text.length * 3 / 4)
        var value = 0; var bits = 0
        for (char in text) {
            val digit = alphabet.indexOf(char)
            require(digit >= 0)
            value = (value shl 6) or digit; bits += 6
            if (bits >= 8) { bits -= 8; out.write((value ushr bits) and 255) }
        }
        require(bits == 0 || value and ((1 shl bits) - 1) == 0)
        return out.toByteArray()
    }
}
