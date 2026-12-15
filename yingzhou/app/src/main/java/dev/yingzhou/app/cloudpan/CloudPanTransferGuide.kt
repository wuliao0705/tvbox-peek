package dev.yingzhou.app.cloudpan

/**
 * 网盘分享转存引导与直连诊断（纯逻辑，可单测）。
 *
 * 边界写死：分享链接不假装免登录直连、不绕付费墙/会员限速；正规路径是
 * 用户在官方页面登录后转存到自己账号，再经自己配置的 AList/WebDAV 播放。
 * 直连诊断只根据状态码/Content-Type/Content-Range 说清卡在哪一步，
 * 403 不直接断言付费墙（也可能是签名过期/防盗链）。
 */
object CloudPanTransferGuide {

    fun steps(share: CloudPanShare, providerConfigured: Boolean, alistConfigured: Boolean): List<String> {
        val code = if (share.extractCode.isNotBlank()) "（提取码 ${share.extractCode} 已识别）" else ""
        val out = mutableListOf(
            "已识别${share.provider.label}分享$code。分享链接需登录官方账号转存，不能免登录直连播放。",
            "点「打开分享链接转存」，在${share.provider.label}官方页面登录自己账号，把文件保存/转存到自己网盘。",
        )
        out += when {
            alistConfigured ->
                "转存后回到这里，粘贴 AList 里对应的文件路径（如 /${share.provider.label}/电影.mkv）即可播放，同目录字幕自动匹配。"
            providerConfigured ->
                "已配置${share.provider.label}凭据；再配置 AList 挂载该网盘后，粘贴文件路径即可统一播放。"
            else ->
                "然后点「一键配置网盘」填 AList 服务（挂载${share.provider.label}）或 WebDAV，粘贴文件路径播放。${share.provider.credentialHint}"
        }
        return out
    }

    data class DirectDiagnosis(
        val playable: Boolean,
        val seekable: Boolean,
        val diagnosis: CloudPanDiagnosis?,
        val advice: String,
    )

    /**
     * 直连播放诊断：输入一次小 Range GET 的响应特征。
     * 200 且是 HTML = 登录页/分享页伪装成直链；200 媒体但无 Content-Range = 能播但不能拖动；
     * 206 + Content-Range = 正常可拖动直链。
     */
    fun diagnoseDirect(
        statusCode: Int,
        contentType: String,
        hasContentRange: Boolean,
    ): DirectDiagnosis {
        val mime = contentType.substringBefore(';').trim().lowercase()
        val isMedia = mime.startsWith("video/") || mime.startsWith("audio/") ||
            mime.contains("mpegurl") || mime.contains("dash+xml") || mime == "application/octet-stream"
        return when {
            statusCode == 401 || statusCode == 403 -> DirectDiagnosis(false, false,
                CloudPanDiagnosis.CONFIG_INVALID,
                "直链被拒绝（HTTP $statusCode）：可能是登录失效、签名过期或防盗链。请重新登录/转存后取新直链，不要反复重试同一条。")
            statusCode == 404 || statusCode == 410 -> DirectDiagnosis(false, false,
                CloudPanDiagnosis.SHARE_EXPIRED,
                "直链已失效（HTTP $statusCode）：文件可能已删除或分享已取消，请向分享者索取新链接并重新转存。")
            statusCode == 429 -> DirectDiagnosis(false, false,
                CloudPanDiagnosis.RATE_LIMITED,
                "被限流（HTTP 429）：稍后再试，或换 AList 服务播放；不要用破解限速工具。")
            statusCode in 300..399 -> DirectDiagnosis(false, false,
                CloudPanDiagnosis.UNSUPPORTED_DIRECT,
                "直链在跳转（HTTP $statusCode）：多半跳回登录页或分享页。先转存到自己账号，再用 AList 文件路径播放。")
            statusCode == 200 && (mime.startsWith("text/html") || mime.startsWith("text/plain")) ->
                DirectDiagnosis(false, false, CloudPanDiagnosis.UNSUPPORTED_DIRECT,
                    "返回的是网页而不是媒体文件：这条是分享/登录页链接，不是可播放直链。请按转存引导操作。")
            statusCode == 206 && hasContentRange && isMedia ->
                DirectDiagnosis(true, true, null, "直链正常，支持拖动播放。")
            statusCode == 200 && isMedia ->
                DirectDiagnosis(true, false, null,
                    "直链可播放，但服务器忽略 Range 请求，拖动进度可能重新缓冲或失败。")
            statusCode in 200..299 && isMedia ->
                DirectDiagnosis(true, hasContentRange, null, "直链可播放。")
            else -> DirectDiagnosis(false, false, CloudPanDiagnosis.NETWORK,
                "直连失败（HTTP $statusCode）：检查网络与链接后重试，或改走转存 + AList 路径。")
        }
    }
}
