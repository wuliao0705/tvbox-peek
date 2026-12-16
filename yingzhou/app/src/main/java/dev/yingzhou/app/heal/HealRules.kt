package dev.yingzhou.app.heal

// 作者：无聊

/**
 * 换源自愈纯逻辑：探活分类、镜像候选排序、中文诊断、退避。
 * 只做公开站点的可用性检测与用户已配置接口之间的切换，不绕过付费墙与访问控制。
 */
enum class ProbeState { OK, TIMEOUT, DNS_FAIL, TLS_FAIL, HTTP_4XX, HTTP_5XX, NEED_LOGIN, BLOCKED, EMPTY, UNKNOWN }

data class ProbeResult(
    val url: String,
    val state: ProbeState,
    val httpCode: Int = 0,
    val latencyMs: Long = 0L,
    val checkedAt: Long = 0L,
) {
    val alive: Boolean get() = state == ProbeState.OK
}

object HealRules {

    /** 由 HTTP 码与正文特征分类。body 只取前段特征，不保存全文。 */
    fun classify(httpCode: Int, bodySample: String, errorKind: String = ""): ProbeState {
        when (errorKind.lowercase()) {
            "timeout" -> return ProbeState.TIMEOUT
            "dns", "unknownhost" -> return ProbeState.DNS_FAIL
            "tls", "ssl", "certificate" -> return ProbeState.TLS_FAIL
        }
        if (httpCode == 0) return ProbeState.UNKNOWN
        val body = bodySample.take(4096).lowercase()
        if (httpCode in 200..299) {
            return when {
                body.isBlank() -> ProbeState.EMPTY
                "just a moment" in body || "cloudflare" in body && "challenge" in body ->
                    ProbeState.BLOCKED
                "请登录" in bodySample || "login required" in body -> ProbeState.NEED_LOGIN
                else -> ProbeState.OK
            }
        }
        return when (httpCode) {
            408 -> ProbeState.TIMEOUT
            429 -> ProbeState.BLOCKED
            401, 403 -> if ("login" in body || "请登录" in bodySample) {
                ProbeState.NEED_LOGIN
            } else ProbeState.BLOCKED
            in 400..499 -> ProbeState.HTTP_4XX
            in 500..599 -> ProbeState.HTTP_5XX
            else -> ProbeState.UNKNOWN
        }
    }

    fun diagnose(result: ProbeResult): String = when (result.state) {
        ProbeState.OK -> "正常，延迟 ${result.latencyMs}ms"
        ProbeState.TIMEOUT -> "连接超时，站点可能已下线或网络不通"
        ProbeState.DNS_FAIL -> "域名解析失败，域名可能已失效或被墙"
        ProbeState.TLS_FAIL -> "证书异常，站点配置可能已变更"
        ProbeState.HTTP_4XX -> "站点返回 ${result.httpCode}，接口路径可能已变更"
        ProbeState.HTTP_5XX -> "站点服务器错误 ${result.httpCode}，稍后重试或换镜像"
        ProbeState.NEED_LOGIN -> "需要登录后才能访问"
        ProbeState.BLOCKED -> "被站点防护拦截（${result.httpCode}）"
        ProbeState.EMPTY -> "站点返回空内容，接口可能已失效"
        ProbeState.UNKNOWN -> "未知故障，建议换镜像试试"
    }

    /**
     * 镜像候选排序：存活优先、延迟低优先、最近成功优先。
     * 输入为用户已配置/已导入的候选接口探活结果，不生成未授权地址。
     */
    fun rankMirrors(results: List<ProbeResult>): List<ProbeResult> =
        results.sortedWith(
            compareByDescending<ProbeResult> { it.alive }
                .thenBy { if (it.latencyMs > 0) it.latencyMs else Long.MAX_VALUE }
                .thenByDescending { it.checkedAt },
        )

    /** 故障时挑下一个可用镜像；没有存活的返回 null 并由上层给诊断报告。 */
    fun pickReplacement(currentUrl: String, results: List<ProbeResult>): ProbeResult? {
        val current = currentUrl.trim().trimEnd('/')
        return rankMirrors(results).firstOrNull {
            it.alive && it.url.trim().trimEnd('/') != current
        }
    }

    /** 指数退避秒数（封顶 30 分钟），attempt 从 0 起。 */
    fun backoffSec(attempt: Int): Long {
        val a = attempt.coerceIn(0, 10)
        return minOf(30L * (1L shl a), 1800L)
    }

    /** 汇总诊断报告（纯文本，可分享给用户看）。 */
    fun report(name: String, results: List<ProbeResult>): String {
        val sb = StringBuilder("接口诊断：$name\n")
        if (results.isEmpty()) return sb.append("尚无探活记录").toString()
        rankMirrors(results).forEach { r ->
            sb.append(if (r.alive) "● " else "○ ")
                .append(r.url).append(" — ").append(diagnose(r)).append('\n')
        }
        val alive = results.count { it.alive }
        sb.append("可用 $alive/${results.size}")
        return sb.toString()
    }
}
