package dev.yingzhou.app.wechat

// 作者：无聊

/** 微信公众号文章引用（纯逻辑）。biz 为公众号标识，mid/idx/sn 定位一篇文章。 */
data class WxArticleRef(
    val biz: String = "",
    val mid: String = "",
    val idx: String = "",
    val sn: String = "",
    val url: String,
) {
    /** 去掉时效参数（chksm/scene/shareid 等）后的稳定链接。 */
    val canonicalUrl: String get() = WxLinkParser.canonical(this)
}

data class WxVideo(
    val url: String,
    val cover: String = "",
    val durationSec: Int = 0,
    val vid: String = "",
)

data class WxArticle(
    val ref: WxArticleRef,
    val title: String = "",
    val accountName: String = "",
    val author: String = "",
    val cover: String = "",
    val digest: String = "",
    val videos: List<WxVideo> = emptyList(),
    val addedAt: Long = 0L,
)

/** 公众号收藏（按 biz 去重）。 */
data class WxAccount(
    val biz: String,
    val name: String = "",
    val avatar: String = "",
    val addedAt: Long = 0L,
)

object WxLinkParser {
    private val URL_RE = Regex("""https?://mp\.weixin\.qq\.com/[^\s"'<>，。；;）)]+""")

    /** 从分享文本里提取第一条公众号文章链接并解析参数；不是公众号链接返回 null。 */
    fun parse(text: String): WxArticleRef? {
        val raw = URL_RE.find(text)?.value?.replace("&amp;", "&") ?: return null
        val query = raw.substringAfter('?', "")
        fun param(key: String): String =
            Regex("""(?:^|&)${Regex.escape(key)}=([^&]*)""").find(query)
                ?.groupValues?.get(1)?.let { urlDecode(it) }.orEmpty()
        return WxArticleRef(
            biz = param("__biz"), mid = param("mid"),
            idx = param("idx"), sn = param("sn"), url = raw,
        )
    }

    fun canonical(ref: WxArticleRef): String {
        if (ref.biz.isBlank()) return ref.url.substringBefore('#')
        val sb = StringBuilder("https://mp.weixin.qq.com/s?__biz=")
            .append(urlEncode(ref.biz))
        if (ref.mid.isNotBlank()) sb.append("&mid=").append(urlEncode(ref.mid))
        if (ref.idx.isNotBlank()) sb.append("&idx=").append(urlEncode(ref.idx))
        if (ref.sn.isNotBlank()) sb.append("&sn=").append(urlEncode(ref.sn))
        return sb.toString()
    }

    internal fun urlDecode(s: String): String = runCatching {
        java.net.URLDecoder.decode(s, "UTF-8")
    }.getOrDefault(s)

    internal fun urlEncode(s: String): String = runCatching {
        java.net.URLEncoder.encode(s, "UTF-8")
    }.getOrDefault(s)
}
