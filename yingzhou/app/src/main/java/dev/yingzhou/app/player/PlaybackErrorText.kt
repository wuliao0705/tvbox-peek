package dev.yingzhou.app.player

// 作者：无聊
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource

/** Show response status and source-provided error codes, without URLs or tokens. */
object PlaybackErrorText {
    private val safeCode = Regex("[A-Za-z0-9_.:-]{1,100}")

    /** 错误码/HTTP 状态 -> 人话原因 + 下一步（纯函数可单测）。 */
    fun humanReason(errorCodeName: String, httpCode: Int = 0): String = when {
        httpCode == 401 || httpCode == 403 ->
            "源站拒绝访问（HTTP $httpCode）：多半是防盗链或网盘未登录。已自动重试/换线仍不行就换线路，网盘线先去网盘配置登录"
        httpCode == 404 || httpCode == 410 ->
            "播放地址已失效（HTTP $httpCode）：源站删了这集或签名过期。重试会重新取址，仍不行换线路"
        httpCode == 416 -> "源站不支持断点续播（HTTP 416）：重试从头播，或换线路"
        httpCode == 429 -> "源站限流（HTTP 429）：稍等一会再重试，或换线路"
        httpCode in 500..599 -> "源站服务器错误（HTTP $httpCode）：源站自己的问题，换线路或稍后再试"
        httpCode > 0 -> "源站返回 HTTP $httpCode：换一条线路试试"
        "TIMEOUT" in errorCodeName -> "连接源站超时：网络慢或源站挂了。已自动重试，仍不行换线路"
        // B站/油管 HTML 专区实测：分片走本机网关时上游断流/网关排队超时，
        // Exo 报的就是 IO_UNSPECIFIED（不是 HTTP 状态错）。说清链路与下一步，
        // 别只甩一个错误码让用户猜。
        "IO_UNSPECIFIED" in errorCodeName ->
            "媒体分片传输中断（源站或本机网关连接被关/超时，常见于签名过期或 CDN 断流）：" +
                "已自动重试，仍失败会自动换备用线路；都没有就回 HTML 专区重新打开该视频再播"
        "NETWORK" in errorCodeName || "CONNECTION" in errorCodeName ->
            "连不上源站：检查网络，或源站已失效，换一条线路"
        "PARSING" in errorCodeName || "CONTAINER" in errorCodeName ->
            "地址返回的不是可播媒体（多半是解析页/分享页没还原成功）：换直链线路"
        "DECODING" in errorCodeName || "DECODER" in errorCodeName ->
            "本机解不了这个编码：可在播放功能里切软解/硬解，或换线路"
        "FILE_NOT_FOUND" in errorCodeName -> "播放地址不存在：重试重新取址，或换线路"
        "BEHIND_LIVE_WINDOW" in errorCodeName -> "直播窗口已过期：重新打开该频道"
        else -> "播放失败：可重试重新取址，或换一条线路"
    }

    /** 根因摘要：只留异常类型与脱敏消息（去 URL/token），供诊断不泄地址。 */
    internal fun sanitizeCause(text: String): String =
        text.replace(Regex("https?://\\S+"), "<url>")
            .replace(Regex("(?i)(token|sign|key)=[^&\\s]+"), "$1=<redacted>")
            .take(90).trim()

    fun describe(error: PlaybackException): String {
        val http = generateSequence<Throwable>(error) { it.cause }
            .take(12).filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
        if (http == null) {
            val root = generateSequence<Throwable>(error) { it.cause }.take(12).last()
            val cause = sanitizeCause(
                root.javaClass.simpleName +
                    (root.message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""))
            return humanReason(error.errorCodeName) +
                "\n（${error.errorCodeName} · $cause）"
        }
        val code = header(http.headerFields, "X-HG-Error-Code")
        val stage = header(http.headerFields, "X-HG-Stage")
        val route = try {
            val uri = http.dataSpec.uri
            when {
                uri.getQueryParameter("type")?.contains("manifest") == true -> "播放清单"
                uri.getQueryParameter("type")?.endsWith("init") == true -> "初始化片段"
                uri.getQueryParameter("type")?.endsWith("seg") == true -> "媒体分片"
                uri.path?.endsWith(".m3u8", true) == true -> "播放清单"
                else -> "媒体请求"
            }
        } catch (_: Exception) { "媒体请求" }
        return buildString {
            append(humanReason(error.errorCodeName, http.responseCode))
            append("\n（$route HTTP ${http.responseCode} · ${error.errorCodeName}）")
            if (safeCode.matches(code)) append("\n源错误：$code")
            if (safeCode.matches(stage)) append(" · $stage")
        }
    }

    private fun header(headers: Map<String, List<String>>, name: String): String =
        headers.entries.firstOrNull { it.key.equals(name, true) }?.value?.firstOrNull().orEmpty()
}
