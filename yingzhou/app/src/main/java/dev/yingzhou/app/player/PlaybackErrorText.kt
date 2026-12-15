package dev.yingzhou.app.player

// 作者：无聊
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource

/** Show response status and source-provided error codes, without URLs or tokens. */
object PlaybackErrorText {
    private val safeCode = Regex("[A-Za-z0-9_.:-]{1,100}")

    fun describe(error: PlaybackException): String {
        val http = generateSequence<Throwable>(error) { it.cause }
            .take(12).filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
        if (http == null) return "播放失败 ${error.errorCodeName}\n${error.message.orEmpty()}"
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
            append("$route HTTP ${http.responseCode}\n${error.errorCodeName}")
            if (safeCode.matches(code)) append("\n源错误：$code")
            if (safeCode.matches(stage)) append(" · $stage")
        }
    }

    private fun header(headers: Map<String, List<String>>, name: String): String =
        headers.entries.firstOrNull { it.key.equals(name, true) }?.value?.firstOrNull().orEmpty()
}
