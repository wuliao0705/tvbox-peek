package dev.yingzhou.app.recommendation

import java.net.URI
import okhttp3.HttpUrl.Companion.toHttpUrl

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

/**
 * 优化03：TMDB 详情页形式（与推荐货架 [TmdbStyle] 是两回事，不要混）。
 * 用户定方向搞多个形式可切换：现版保留为夜航版（默认，不擅自换），
 * 新增沉浸版（半屏 backdrop+集卡行上首屏）；架构预留第三种，
 * 以后加枚举值 + 呈现分支即可，持久化按 name 存、未知值回落夜航版。
 */
enum class DetailStyle(val label: String, val hint: String) {
    NIGHT_VOYAGE("夜航版", "现在的样子：海报标题卡+选集一行"),
    IMMERSIVE("沉浸版", "半屏背景大图+评分简介集卡上首屏"),
    ;

    /** 详情页快捷切换：按枚举顺序轮换（两种即互换，加第三种自动轮转）。 */
    fun next(): DetailStyle = entries[(ordinal + 1) % entries.size]
}

object TmdbEndpoints {
    const val OFFICIAL_API = "https://api.themoviedb.org"
    const val PROXY1_API = "https://api.tmdb.org"
    const val OFFICIAL_IMAGE = "https://image.tmdb.org/t/p"
    const val APPLY_URL = "https://www.themoviedb.org/settings/api"
    const val SIGNUP_URL = "https://www.themoviedb.org/signup"

    /**
     * TMDB 图片地址（优化56-路B 合并：DiscoverRepository 与 TitleDetailRepository
     * 此前各写一份 image()，逐字等价）。图片基址只接受 https、无账号信息、无查询串
     * 的地址，路径不以 / 开头或基址非法时返回空串，不拼半截地址。
     * 按用途分档：背景大图 w780，海报 w342、头像 w185、剧照 w300 已够 3x 屏。
     */
    fun imageUrl(imageBase: String, path: String, size: String = "w780"): String {
        if (path.isBlank() || !path.startsWith('/')) return ""
        return try {
            val base = imageBase.toHttpUrl()
            if (!base.isHttps || base.username.isNotEmpty() || base.password.isNotEmpty() || base.query != null) ""
            else imageBase.trimEnd('/') + "/" + size + path
        } catch (_: IllegalArgumentException) { "" }
    }

    fun proxyOf(name: String?): TmdbProxy =
        TmdbProxy.entries.firstOrNull { it.name == name } ?: TmdbProxy.OFFICIAL

    fun styleOf(name: String?): TmdbStyle =
        TmdbStyle.entries.firstOrNull { it.name == name } ?: TmdbStyle.STYLE2

    /** 详情形式解析：未知/空值回落夜航版（现版默认），旧存档无此键不受影响。 */
    fun detailStyleOf(name: String?): DetailStyle =
        DetailStyle.entries.firstOrNull { it.name == name } ?: DetailStyle.NIGHT_VOYAGE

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
