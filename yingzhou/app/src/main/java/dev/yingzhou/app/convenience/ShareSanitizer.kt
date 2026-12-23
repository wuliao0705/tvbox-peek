package dev.yingzhou.app.convenience

import java.net.URI
import java.net.URLEncoder

/**
 * 分享脱敏 + 深链（自主想法 22+26，纯逻辑可单测）。
 *
 * 27-C 已有 YZ1 口令与 yingzhou://open/<动作> 深链；本文件补两块缺口：
 * 1) 通用分享文本脱敏：链接里的 token/key/cookie/签名等鉴权参数、
 *    URL userinfo、Authorization/Cookie 头行一律剥离，并回报剥了什么
 *    （分享前预览明示，不静默改文本）。接口口令分享是用户明确授权
 *    带链接本身，不走脱敏（界面已有明示），本规则只用于剧目/通用分享。
 * 2) 剧目深链：yingzhou://open/search?q=片名[&ep=集号][&pos=毫秒]，
 *    只带片名与进度坐标，永不带源地址/token；对方没装映舟时分享
 *    文本里的人读部分仍可直接搜片名。
 */
object ShareSanitizer {

    data class Result(val text: String, val removed: List<String>) {
        val changed: Boolean get() = removed.isNotEmpty()
        fun previewNote(): String =
            if (removed.isEmpty()) "" else "分享前已剥离：${removed.joinToString("、")}"
    }

    private val SENSITIVE_PARAMS = setOf(
        "token", "access_token", "auth", "authorization", "cookie", "session",
        "sessionid", "key", "apikey", "api_key", "secret", "password", "passwd",
        "pwd", "sign", "signature", "sig", "credential", "ticket", "code",
        "openid", "unionid", "uid", "user_id", "account", "phone", "mobile",
    )
    private val URL_REGEX = Regex("https?://[^\\s，。；、）】\"'<>]+", RegexOption.IGNORE_CASE)
    private val HEADER_LINE = Regex(
        "(?im)^\\s*(authorization|cookie|set-cookie|x-api-key)\\s*:\\s*.*$",
    )

    fun sanitize(text: String): Result {
        val removed = linkedSetOf<String>()
        var out = HEADER_LINE.replace(text) { match ->
            removed += "${match.groupValues[1]} 头"
            "${match.groupValues[1]}: [已脱敏]"
        }
        out = URL_REGEX.replace(out) { match ->
            sanitizeUrl(match.value, removed)
        }
        return Result(out, removed.toList())
    }

    private fun sanitizeUrl(raw: String, removed: MutableSet<String>): String {
        // 尾随标点不属于链接本体，剥离后原样缀回。
        val trail = raw.takeLastWhile { it in ".,;:!?)" }
        val core = raw.dropLast(trail.length)
        val uri = runCatching { URI(core) }.getOrNull() ?: return raw
        if (uri.host.isNullOrBlank()) return raw
        var changed = false
        if (!uri.userInfo.isNullOrBlank()) {
            removed += "链接里的账号密码"; changed = true
        }
        val keptParams = uri.rawQuery.orEmpty().split('&').filter { pair ->
            if (pair.isBlank()) return@filter false
            val name = pair.substringBefore('=').lowercase()
            val sensitive = name in SENSITIVE_PARAMS ||
                SENSITIVE_PARAMS.any { name.endsWith("_$it") || name.endsWith(it) && name.length > it.length }
            if (sensitive) { removed += "参数 $name"; changed = true }
            !sensitive
        }
        if (!changed) return raw
        val rebuilt = buildString {
            append(uri.scheme).append("://").append(uri.host)
            if (uri.port > 0) append(':').append(uri.port)
            append(uri.rawPath.orEmpty())
            if (keptParams.isNotEmpty()) append('?').append(keptParams.joinToString("&"))
            // fragment 可能带 token，一并丢弃并明示。
            if (!uri.rawFragment.isNullOrBlank()) removed += "链接锚点"
        }
        return rebuilt + trail
    }

    /** 剧目深链：只带片名/集号/进度，坐标越界直接不带（不编造）。 */
    fun titleDeepLink(name: String, episode: Int = 0, positionMs: Long = 0L): String? {
        val clean = name.trim().take(120)
        if (clean.isBlank()) return null
        val q = URLEncoder.encode(clean, "UTF-8").replace("+", "%20")
        return buildString {
            append("yingzhou://open/search?q=").append(q)
            if (episode in 1..10000) append("&ep=").append(episode)
            if (positionMs in 1..(24L * 60 * 60 * 1000)) append("&pos=").append(positionMs)
        }
    }

    /**
     * 剧目分享整段：人读标题 + YZ1 口令（27-C）+ 深链。
     * 整段再过一遍脱敏（备注里若混入带 token 链接会被剥离并明示）。
     */
    fun titleShareText(
        name: String,
        remarks: String = "",
        typeName: String = "",
        episode: Int = 0,
        positionMs: Long = 0L,
    ): Result {
        val base = YzShareCode.titleShareText(name, remarks, typeName)
        val link = titleDeepLink(name, episode, positionMs)
        val full = if (link == null) base else "$base\n在映舟打开：$link"
        return sanitize(full)
    }
}
