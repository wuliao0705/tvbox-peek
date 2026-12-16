package dev.yingzhou.app.reader

import java.net.URI

/**
 * 阅读网络 TLS 降级规则（爱丽丝 SSL 失败根因对策）。
 *
 * 现象：alicesw6.homes（Cloudflare）/ www.alicesw.com 双域名，桌面与代理侧
 * TLS 正常、SSR 200；手机 OkHttp 直连报 SSL 失败。常见成因是 SNI 干扰/
 * 握手重置、HTTP2 ALPN 不兼容、TLS 版本/套件协商失败——都发生在请求发出
 * 之前。降级顺序（全程保留证书校验，绝不信任所有证书）：
 * 1. COMPATIBLE_TLS + HTTP/1.1 重试同地址；
 * 2. 已知双域名站（爱丽丝）换另一域名同路径重试。
 * 证书本身无效（过期/域名不符）不靠降级掩盖：换域名仍走完整校验。
 */
object ReaderTlsFallbackRules {

    /** 已知双域名互备站：任一域名握手失败时换另一域名（同路径同查询）。 */
    private val hostPairs = mapOf(
        "alicesw6.homes" to "www.alicesw.com",
        "www.alicesw.com" to "alicesw6.homes",
    )

    /** 是否 TLS 层失败（握手/协议/重置），区别于 HTTP 状态与普通超时。 */
    fun isTlsFailure(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            if (current is javax.net.ssl.SSLException) return true
            val message = current.message.orEmpty()
            if (current is java.net.SocketException &&
                listOf("reset", "abort", "broken pipe").any { it in message.lowercase() } &&
                message.contains("handshake", ignoreCase = true)) return true
            if (message.contains("SSL handshake", ignoreCase = true) ||
                message.contains("handshake failure", ignoreCase = true) ||
                message.contains("Connection reset", ignoreCase = true) &&
                current is javax.net.ssl.SSLException) return true
            current = current.cause
        }
        return false
    }

    /** 握手失败时请求未发出，非幂等方法也可安全重试；其余失败只重试 GET/HEAD。 */
    fun canRetry(method: String, error: Throwable): Boolean =
        method.uppercase() in setOf("GET", "HEAD") || isTlsFailure(error)

    /** 备用域名地址；无已知配对或地址不合法返回 null。只换 host，保 scheme/路径/查询。 */
    fun alternateHostUrl(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val alternate = hostPairs[uri.host?.lowercase()] ?: return null
        return runCatching {
            URI(uri.scheme, null, alternate, -1, uri.path, uri.query, null).toString()
        }.getOrNull()
    }

    /** 降级计划：先同址兼容规格，再换域名兼容规格；无备用域名只有一步。 */
    enum class Step { COMPATIBLE_SAME_HOST, COMPATIBLE_ALTERNATE_HOST }

    fun plan(url: String): List<Step> =
        if (alternateHostUrl(url) != null) Step.entries else listOf(Step.COMPATIBLE_SAME_HOST)
}
