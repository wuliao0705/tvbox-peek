package dev.yingzhou.app.recommendation

import java.net.URI

/**
 * TMDB 设置的纯逻辑：代理预设、地址规范化、Token 形态识别、探活文案。
 * 不依赖 Android，单测直接覆盖。
 *
 * 代理口径（安全优先）：
 * - 官方：api.themoviedb.org；
 * - Proxy 1：api.tmdb.org，TMDB 自己的备用 API 域名（与官方同一服务，
 *   官方域名被 DNS 拦截时可绕开），海报仍走 image.tmdb.org；
 * - Proxy 2 / 自定义：用户自填的反向代理地址槽位。不内置任何不明第三方
 *   公共代理——Access Token 会以 Bearer 头发给所选代理，内置陌生域名
 *   等于把用户凭据送给第三方。UI 必须提示只填可信（最好自建）的反代。
 */
enum class TmdbProxy { OFFICIAL, PROXY1, PROXY2, CUSTOM }

/** 推荐货架样式：样式一竖版海报卡，样式二横版大图卡（截图同款，默认）。 */
enum class TmdbStyle { STYLE1, STYLE2 }

object TmdbEndpoints {
    const val OFFICIAL_API = "https://api.themoviedb.org"
    const val PROXY1_API = "https://api.tmdb.org"
    const val OFFICIAL_IMAGE = "https://image.tmdb.org/t/p"
    const val APPLY_URL = "https://www.themoviedb.org/settings/api"
    const val SIGNUP_URL = "https://www.themoviedb.org/signup"

    fun proxyOf(name: String?): TmdbProxy =
        TmdbProxy.entries.firstOrNull { it.name == name } ?: TmdbProxy.OFFICIAL

    fun styleOf(name: String?): TmdbStyle =
        TmdbStyle.entries.firstOrNull { it.name == name } ?: TmdbStyle.STYLE2

    /**
     * 规范化用户填写的代理/接口地址：无协议头自动补 https://，去掉末尾斜杠；
     * API 地址允许误填到 /3 结尾（自动剥掉，调用方统一拼 /3/...）。
     * 只接受 https、无账号信息、无查询串/片段的地址，其余返回 null。
     */
    fun normalizeBase(raw: String, stripVersionSuffix: Boolean = true): String? {
        var text = raw.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        if (!text.contains("://")) text = "https://$text"
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        if (uri.userInfo != null || uri.query != null || uri.fragment != null) return null
        var path = uri.path.orEmpty().trimEnd('/')
        if (stripVersionSuffix && path.endsWith("/3")) path = path.removeSuffix("/3")
        val port = if (uri.port > 0) ":${uri.port}" else ""
        return "https://${host.lowercase()}$port$path"
    }

    /** 海报地址规范化：填官方图片域名根路径时自动补 /t/p 前缀。 */
    fun normalizeImageBase(raw: String): String? {
        val base = normalizeBase(raw, stripVersionSuffix = false) ?: return null
        return if (base == "https://image.tmdb.org") OFFICIAL_IMAGE else base
    }

    enum class TokenKind { EMPTY, READ_ACCESS_TOKEN, API_KEY_LIKE, OTHER }

    /**
     * 区分 Read Access Token（JWT 长串，Bearer 用）与 v3 API Key（32 位十六进制短串）。
     * 填错成短 Key 是最常见的 401 原因，保存/探活时提前提示。
     */
    fun tokenKind(token: String): TokenKind {
        val value = token.trim()
        if (value.isEmpty()) return TokenKind.EMPTY
        if (value.count { it == '.' } == 2 && value.startsWith("eyJ")) {
            return TokenKind.READ_ACCESS_TOKEN
        }
        if (value.length == 32 && value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return TokenKind.API_KEY_LIKE
        }
        return TokenKind.OTHER
    }

    /** 探活 HTTP 状态码 -> 用户可读结论（不含凭据）。 */
    fun probeMessage(code: Int): String = when (code) {
        200 -> "连接成功，Access Token 有效"
        401 -> "Token 无效（401）：请确认填的是 API Read Access Token 长串，不是短 API Key"
        403 -> "被拒绝（403）：代理或网络拦截了请求，换代理再试"
        429 -> "已连通但请求受限（429），稍后再试"
        in 300..399 -> "代理返回跳转（$code），请填写跳转后的最终地址"
        else -> "接口返回 HTTP $code"
    }
}
