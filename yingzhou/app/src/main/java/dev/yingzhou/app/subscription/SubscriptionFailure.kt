package dev.yingzhou.app.subscription

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import javax.net.ssl.SSLException

/** Safe to display/persist. Never embeds an endpoint, response body or exception message. */
class SubscriptionFailure(
    val stage: String,
    val code: String,
    val explanation: String,
    /** 异常类名链，只供日志/诊断，绝不进用户可见 message（23 条实证）。 */
    val rootCause: String = "",
    val diagnosticId: String = UUID.randomUUID().toString().take(8),
    /** 服务端 Retry-After 换算毫秒（429/5xx，优化27-C）；0=无此头。 */
    val retryAfterMs: Long = 0,
) : Exception("$stage · $code：$explanation（诊断号 $diagnosticId）") {
    companion object {
        fun from(error: Exception, stage: String): SubscriptionFailure {
            if (error is SubscriptionFailure) return error
            val chain = generateSequence<Throwable>(error) { it.cause }.take(8).toList()
            val root = chain.joinToString(" → ") { it.javaClass.simpleName }
            val (code, hint) = when {
                chain.any { it is UnknownHostException } -> "DNS" to "域名解析失败，请检查网络，或确认域名没有写错；可换网络重试"
                chain.any { it is javax.net.ssl.SSLPeerUnverifiedException || it is java.security.cert.CertificateException } -> "TLS_CERTIFICATE" to "证书链或域名校验未通过，已停止连接"
                chain.any { it is SSLException } -> "TLS" to "安全连接失败，未取得可用响应；证书校验保持开启"
                chain.any { it is SocketTimeoutException } -> "TIMEOUT" to "连接或读取超时，对方站点较慢或无响应，请稍后重试"
                stage == "TLS" -> "TLS_CONNECTION" to "TLS握手未完成，连接被中断；未关闭证书验证"
                stage == "格式" -> "FORMAT" to "响应无法解析为支持的配置，请确认链接返回的是配置正文，不是网页或下载页"
                stage == "保存" -> "IO" to "写入失败，请检查可用空间；原配置已保留"
                chain.any { it is IOException } -> "CONNECTION" to "连接中断或读取失败，请检查服务端与网络"
                else -> "INVALID" to "操作未完成，原配置已保留"
            }
            return SubscriptionFailure(stage, code, hint, root)
        }
    }
}
