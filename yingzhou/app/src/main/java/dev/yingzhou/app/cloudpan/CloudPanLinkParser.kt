package dev.yingzhou.app.cloudpan

import java.net.URI
import java.net.URLDecoder

/**
 * 网盘分享链接识别：从粘贴的整段文本（标题+链接+提取码）抽出链接、
 * 提取码、标题线索，判定网盘类型与分享 ID。纯逻辑、无网络，可单测。
 */
object CloudPanLinkParser {

    private val urlRegex = Regex("""https?://[^\s<>"']+""")
    private val codeLabelRegex = Regex(
        """(?:提取码|访问码|提取密码|分享密码|密码|口令|pwd|code|password)\s*[:：=]?\s*([A-Za-z0-9]{3,8})""",
        RegexOption.IGNORE_CASE,
    )
    private val codeParamRegex = Regex(
        """[?&#](?:pwd|code|password|extractCode)=([A-Za-z0-9]{3,8})""", RegexOption.IGNORE_CASE)

    fun looksLikeCloudPan(text: String): Boolean = parse(text) != null

    fun parse(text: String): CloudPanShare? {
        val raw = text.trim()
        if (raw.isEmpty()) return null
        val match = urlRegex.findAll(raw).firstOrNull { candidate ->
            val host = runCatching { URI(cleanUrl(candidate.value)).host }.getOrNull().orEmpty()
            CloudPanProvider.fromHost(host) != CloudPanProvider.UNKNOWN
        } ?: return null
        val url = cleanUrl(match.value)
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val provider = CloudPanProvider.fromHost(uri.host.orEmpty())
        if (provider == CloudPanProvider.UNKNOWN) return null
        val code = codeParamRegex.find(url)?.groupValues?.get(1)
            ?: codeLabelRegex.find(raw.replace(url, " "))?.groupValues?.get(1)
            ?: ""
        return CloudPanShare(
            provider = provider,
            url = url,
            shareId = extractShareId(provider, uri),
            extractCode = code,
            titleHint = titleHint(raw, match.range.first),
        )
    }

    private fun cleanUrl(value: String): String =
        value.trim().trimEnd('。', '，', ',', '；', ';', '、', ')', '）', ']', '>', '"', '\'')

    private fun titleHint(raw: String, urlStart: Int): String {
        val before = raw.substring(0, urlStart).trim(' ', '\n', '\r', '\t', ':', '：')
        return before.lineSequence().lastOrNull()?.trim()?.take(80).orEmpty()
    }

    private fun extractShareId(provider: CloudPanProvider, uri: URI): String {
        val segments = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
            .map { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
        val query = uri.rawQuery.orEmpty().split('&').mapNotNull {
            val idx = it.indexOf('=')
            if (idx > 0) it.substring(0, idx) to it.substring(idx + 1) else null
        }.toMap()
        fun after(marker: String): String =
            segments.dropWhile { it != marker }.getOrNull(1) ?: segments.lastOrNull().orEmpty()
        return when (provider) {
            CloudPanProvider.TIANYI -> query["code"] ?: after("t")
            CloudPanProvider.BAIDU -> query["surl"]?.let { "1$it" } ?: after("s")
            CloudPanProvider.MOBILE139 -> segments.lastOrNull().orEmpty()
            else -> after("s")
        }.substringBefore('#')
    }

    /** 把提取码补进分享链接；已带提取码参数时原样返回。 */
    fun urlWithExtractCode(share: CloudPanShare): String {
        if (share.extractCode.isBlank() || codeParamRegex.containsMatchIn(share.url)) return share.url
        val param = if (share.provider == CloudPanProvider.TIANYI) "accessCode" else "pwd"
        val sep = if ('?' in share.url) "&" else "?"
        return "${share.url}$sep$param=${share.extractCode}"
    }
}
