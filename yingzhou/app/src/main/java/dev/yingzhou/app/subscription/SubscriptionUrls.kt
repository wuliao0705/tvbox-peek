package dev.yingzhou.app.subscription

import java.net.IDN
import java.net.URI

/**
 * URL 规范化：中文域名转 punycode，路径/查询中的非 ASCII 与空格做百分号编码。
 * java.net.URI 对 IDN host 返回 null、且直接拒绝中文字符，导入地址、线路 url、
 * 站点 api 在校验/下载前都先过这里。已编码的 %XX 保持不变，不重复编码。
 */
object SubscriptionUrls {
    private val schemePattern = Regex("^([A-Za-z][A-Za-z0-9+.-]*)://(.*)$", RegexOption.DOT_MATCHES_ALL)

    /** 返回规范化后的绝对 URL；无法识别为 scheme:// 形式时返回 null。 */
    fun normalize(raw: String): String? {
        val value = raw.trim()
        val match = schemePattern.matchEntire(value) ?: return null
        val scheme = match.groupValues[1].lowercase()
        var rest = match.groupValues[2]
        val fragment = rest.substringAfter('#', "").also { rest = rest.substringBefore('#') }
        val query = rest.substringAfter('?', "").also { rest = rest.substringBefore('?') }
        val slash = rest.indexOf('/')
        val authority = if (slash >= 0) rest.substring(0, slash) else rest
        val path = if (slash >= 0) rest.substring(slash) else ""
        val userInfo = authority.substringBeforeLast('@', "")
        val hostPort = authority.substringAfterLast('@')
        val host: String
        val port: String
        if (hostPort.startsWith("[")) {
            val close = hostPort.indexOf(']')
            if (close < 0) return null
            host = hostPort.substring(0, close + 1)
            val tail = hostPort.substring(close + 1)
            if (tail.isNotEmpty() && !tail.matches(Regex(":[0-9]*"))) return null
            port = tail
        } else {
            val colon = hostPort.lastIndexOf(':')
            if (colon >= 0 && hostPort.substring(colon + 1).all { it.isDigit() }) {
                host = hostPort.substring(0, colon); port = hostPort.substring(colon)
            } else { host = hostPort; port = "" }
        }
        if (scheme in setOf("http", "https") && host.isBlank()) return null
        if (port.isNotEmpty()) {
            val portNumber = port.removePrefix(":").toIntOrNull()
            if (portNumber == null || portNumber !in 1..65535) return null
        }
        val asciiHost = when {
            host.startsWith("[") -> host
            host.isEmpty() && scheme == "file" -> ""
            else -> asciiHost(host) ?: return null
        }
        return buildString {
            append(scheme).append("://")
            if (userInfo.isNotEmpty()) append(encodeLoose(userInfo)).append('@')
            append(asciiHost).append(port)
            append(encodeLoose(path))
            if (query.isNotEmpty()) append('?').append(encodeLoose(query))
            if (fragment.isNotEmpty()) append('#').append(encodeLoose(fragment))
        }
    }

    fun isHttp(raw: String): Boolean {
        val normalized = normalize(raw) ?: return false
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return false
        return uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank()
    }

    private fun asciiHost(host: String): String? {
        val trimmed = host.trim().trimEnd('.')
        if (trimmed.isEmpty()) return null
        val labels = trimmed.split('.')
        if (labels.any { it.isEmpty() }) return null
        return try {
            labels.joinToString(".") { label ->
                if (label.all { it.code < 128 }) label.lowercase() else IDN.toASCII(label).lowercase()
            }
        } catch (_: Exception) { null }
    }

    /**
     * 对相对引用或 URL 片段做最小百分号编码：只编码非 ASCII、空格与控制字符
     * 及 URI 非法字符，保留结构字符（/?#&= 等）与已有 %XX。
     */
    fun encodeLoose(value: String): String {
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            when {
                c == '%' && i + 2 < value.length && value[i + 1].isHex() && value[i + 2].isHex() -> {
                    out.append(value, i, i + 3); i += 3
                }
                c.code in 33..126 && c !in "<>\"^`{|}\\" -> { out.append(c); i++ }
                else -> {
                    // 按码点编码，避免代理对被拆开
                    val codePoint = Character.codePointAt(value, i)
                    for (byte in String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8))
                        out.append('%').append("%02X".format(byte.toInt() and 0xFF))
                    i += Character.charCount(codePoint)
                }
            }
        }
        return out.toString()
    }

    private fun Char.isHex() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
}
