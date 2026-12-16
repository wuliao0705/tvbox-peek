package dev.yingzhou.app.wechat

// 作者：无聊
// 思路来源：公众号文章媒体一并提取类工具（如 qiye45/wechatDownload，无许可证只学思路不抄）。
// 只提取公开文章 HTML 里已有的媒体地址，不绕过任何访问控制；提取不到返回空。

/** 文章内媒体全集：视频走已有 WxParser，这里补音频/图片/合集。 */
data class WxArticleMedia(
    val audios: List<String> = emptyList(),
    val images: List<String> = emptyList(),
    val albumName: String = "",
    val albumUrl: String = "",
)

object WxMediaExtract {

    fun extract(html: String): WxArticleMedia = WxArticleMedia(
        audios = audios(html),
        images = images(html),
        albumName = album(html).first,
        albumUrl = album(html).second,
    )

    /** 音频：mpvoice.qpic.cn 直链、<audio src>、JS 变量 voiceUrl/audioUrl。按去参 URL 去重。 */
    fun audios(html: String): List<String> {
        val out = LinkedHashMap<String, String>()
        fun add(url: String) {
            val u = WxParser.unescape(url).trim()
            if (u.startsWith("http")) out.putIfAbsent(u.substringBefore('?'), u)
        }
        Regex("""https?://mpvoice\.qpic\.cn/[^\s"'\\<>]+""").findAll(html).forEach { add(it.value) }
        Regex("""<audio[^>]*(?:src|data-src)="([^"]+)"""").findAll(html).forEach { add(it.groupValues[1]) }
        listOf("voiceUrl", "audioUrl", "mpVoiceUrl").forEach { name ->
            Regex("""(?:var\s+)?$name\s*=\s*["']([^"']+)["']""").find(html)
                ?.groupValues?.get(1)?.let(::add)
        }
        return out.values.toList()
    }

    /** 正文图片：data-src 优先（懒加载真图），其次 src；只收 mmbiz/qpic 域，滤掉表情与占位小图。 */
    fun images(html: String): List<String> {
        val out = LinkedHashMap<String, String>()
        Regex("""<img[^>]+>""").findAll(html).forEach { tag ->
            val t = tag.value
            val url = attr(t, "data-src").ifBlank { attr(t, "src") }
            val u = WxParser.unescape(url).trim()
            if (!u.startsWith("http")) return@forEach
            if ("mmbiz.qpic.cn" !in u && "mmbiz.qlogo.cn" !in u) return@forEach
            if ("wx_fmt=gif" in u && "data-type=\"gif\"" in t) return@forEach // 动图表情不收
            out.putIfAbsent(u.substringBefore('?'), u)
        }
        return out.values.toList()
    }

    /** 合集（专辑）：appmsgalbum 链接与合集名，拿到即可做合集列表入口。 */
    fun album(html: String): Pair<String, String> {
        val url = Regex("""https?://mp\.weixin\.qq\.com/mp/appmsgalbum\?[^\s"'\\<>]+""")
            .find(html)?.value?.let { WxParser.unescape(it) }.orEmpty()
        if (url.isBlank()) return "" to ""
        val name = Regex("""album_name\s*[:=]\s*["']([^"']+)["']""").find(html)
            ?.groupValues?.get(1)?.let { WxParser.cleanText(it) }.orEmpty()
            .ifBlank {
                Regex("""合集[^<]{0,4}<[^>]+>([^<]{1,60})<""").find(html)
                    ?.groupValues?.get(1)?.let { WxParser.cleanText(it) }.orEmpty()
            }
        return name to url
    }

    private fun attr(tag: String, name: String): String =
        Regex("""$name="([^"]+)"""").find(tag)?.groupValues?.get(1).orEmpty()
}
