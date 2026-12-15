package dev.yingzhou.app.wechat

// 作者：无聊

/**
 * 公众号文章 HTML 解析（纯逻辑，可单测）。
 * 视频形态：mpvideo.qpic.cn 直链、video_iframe 的 data-mpvid、
 * og:video、<video src>、JS 变量 videoUrl/oriVideoUrl。
 * 只提取公开文章里已有的媒体地址，不绕过任何访问控制；提取不到就返回空并由上层提示。
 */
object WxParser {

    fun parseArticle(html: String, ref: WxArticleRef): WxArticle {
        val title = og(html, "og:title").ifBlank {
            Regex("""<title>([^<]*)</title>""").find(html)?.groupValues?.get(1)
                ?.let(::cleanText).orEmpty()
        }
        val account = Regex("""id="js_name"[^>]*>([^<]+)<""").find(html)
            ?.groupValues?.get(1)?.let(::cleanText).orEmpty()
            .ifBlank { jsVar(html, "nickname") }
        return WxArticle(
            ref = ref,
            title = title,
            accountName = account,
            author = jsVar(html, "author"),
            cover = og(html, "og:image"),
            digest = og(html, "og:description"),
            videos = parseVideos(html),
        )
    }

    fun parseVideos(html: String): List<WxVideo> {
        val out = LinkedHashMap<String, WxVideo>()
        fun add(url: String, cover: String = "", vid: String = "") {
            val u = unescape(url).trim()
            if (!u.startsWith("http")) return
            val key = u.substringBefore('?')
            if (key !in out) out[key] = WxVideo(u, unescape(cover), 0, vid)
        }
        // og:video
        og(html, "og:video").takeIf { it.isNotBlank() }?.let { add(it) }
        og(html, "og:video:url").takeIf { it.isNotBlank() }?.let { add(it) }
        // <video src / data-src>
        Regex("""<video[^>]*(?:src|data-src)="([^"]+)"""").findAll(html)
            .forEach { add(it.groupValues[1]) }
        // mpvideo 直链（文章内嵌播放器 JS 数据）
        Regex("""https?://mpvideo\.qpic\.cn/[^\s"'\\<>]+""").findAll(html)
            .forEach { add(it.value) }
        // JS 变量
        listOf("videoUrl", "oriVideoUrl", "mpVideoUrl").forEach { name ->
            jsVar(html, name).takeIf { it.isNotBlank() }?.let { add(it) }
        }
        // video_iframe 只有 vid 没有直链时保留 vid 占位，上层明确提示需在微信内打开
        val vids = Regex("""data-mpvid="([^"]+)"""").findAll(html)
            .map { it.groupValues[1] }.distinct().toList()
        if (out.isEmpty()) {
            vids.forEach { vid -> out["vid:$vid"] = WxVideo(url = "", vid = vid) }
        } else {
            // 给已有直链补 vid（顺序对应）
            val keys = out.keys.toList()
            vids.forEachIndexed { i, vid ->
                val k = keys.getOrNull(i) ?: return@forEachIndexed
                if (out[k]?.vid.isNullOrBlank()) out[k] = out[k]!!.copy(vid = vid)
            }
        }
        return out.values.toList()
    }

    /** 文章是否被删除/违规/需验证等不可读状态，给中文诊断；正常返回空串。 */
    fun diagnose(html: String): String = when {
        html.isBlank() -> "文章页面为空，可能已被删除"
        "该内容已被发布者删除" in html || "此内容因违规无法查看" in html -> "该文章已被删除或因违规无法查看"
        "环境异常" in html && "完成验证" in html -> "微信要求完成验证后才能查看，请在微信内打开一次"
        "请在微信客户端打开" in html -> "该链接只能在微信客户端内打开"
        else -> ""
    }

    private fun og(html: String, property: String): String =
        Regex("""<meta[^>]+property="${Regex.escape(property)}"[^>]+content="([^"]*)"""")
            .find(html)?.groupValues?.get(1)?.let(::cleanText).orEmpty()
            .ifBlank {
                Regex("""<meta[^>]+content="([^"]*)"[^>]+property="${Regex.escape(property)}"""")
                    .find(html)?.groupValues?.get(1)?.let(::cleanText).orEmpty()
            }

    private fun jsVar(html: String, name: String): String =
        Regex("""(?:var\s+)?${Regex.escape(name)}\s*=\s*["']([^"']*)["']""")
            .find(html)?.groupValues?.get(1)?.let(::cleanText).orEmpty()

    internal fun cleanText(s: String): String = unescape(s)
        .replace(Regex("""<[^>]+>"""), " ")
        .replace(Regex("""\s+"""), " ").trim()

    internal fun unescape(s: String): String = s
        .replace("&amp;", "&").replace("&quot;", "\"")
        .replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
        .replace("\\/", "/").replace("\\u0026", "&")
}
