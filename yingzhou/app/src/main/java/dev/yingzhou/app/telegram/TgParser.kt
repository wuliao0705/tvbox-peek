package dev.yingzhou.app.telegram

/**
 * t.me/s/<channel> 网页预览 HTML 解析（纯逻辑，无 Android 依赖，可单测）。
 *
 * 页面结构（2026-12-16 实测 t.me/s/telegram）：
 * - 频道头：og:title / og:description / og:image，订阅数 tgme_channel_info_counter 第一个 counter_value。
 * - 消息块：data-post="channel/id" 切分；视频 tgme_widget_message_video src（telesco.pe mp4 带 token），
 *   封面 tgme_widget_message_video_thumb 的 background-image，时长 message_video_duration；
 *   图片 tgme_widget_message_photo_wrap 的 background-image；文字 tgme_widget_message_text；
 *   日期 time datetime，浏览 tgme_widget_message_views。
 * - 分页：href="/s/<channel>?before=<id>"。
 * 解析容错：字段缺失给空，不编造；一条坏消息不拖垮整页。
 */
object TgParser {

    fun parsePage(html: String, username: String): TgPage {
        val channel = parseChannel(html, username)
        val messages = parseMessages(html, username)
        // 用户名大小写与页面 href 可能不一致（如输入 Telegram），游标匹配不分大小写。
        val cursor = Regex("""href="(?:https?://[^"/]+)?/s/${Regex.escape(username)}\?[^"]*?before=(\d+)"""",
                RegexOption.IGNORE_CASE)
            .findAll(html).map { it.groupValues[1].toLong() }.minOrNull()
            ?.takeIf { c -> messages.isEmpty() || c <= messages.minOf { it.postId } }
        return TgPage(channel, messages, cursor)
    }

    fun parseChannel(html: String, username: String): TgChannel? {
        val title = og(html, "og:title")
        val desc = og(html, "og:description")
        val avatar = og(html, "og:image")
        if (title.isBlank() && avatar.isBlank()) return null
        val subscribers = Regex("""tgme_channel_info_counter[^>]*>\s*<span class="counter_value">([^<]+)</span>""")
            .find(html)?.groupValues?.get(1)?.trim().orEmpty()
        return TgChannel(username, cleanText(title), cleanText(desc), avatar, subscribers)
    }

    fun parseMessages(html: String, username: String): List<TgMessage> {
        val marks = Regex("""data-post="([A-Za-z0-9_]+)/(\d+)"""").findAll(html).toList()
        if (marks.isEmpty()) return emptyList()
        val out = mutableListOf<TgMessage>()
        val seen = mutableSetOf<Long>()
        marks.forEachIndexed { i, m ->
            val postId = m.groupValues[2].toLongOrNull() ?: return@forEachIndexed
            if (!seen.add(postId)) return@forEachIndexed
            val start = m.range.first
            val end = marks.getOrNull(i + 1)?.range?.first ?: html.length
            val block = html.substring(start, end.coerceAtMost(html.length))
            runCatching { parseBlock(block, username, postId) }.getOrNull()?.let { out += it }
        }
        // 页面内按时间升序，展示要最新在前。
        return out.sortedByDescending { it.postId }
    }

    private fun parseBlock(block: String, username: String, postId: Long): TgMessage {
        val videoSrc = Regex("""<video[^>]*\ssrc="([^"]+)"""").find(block)?.groupValues?.get(1)
            ?.let(::unescape).orEmpty()
        val videoThumb = bgImage(block, "tgme_widget_message_video_thumb")
        val duration = Regex("""message_video_duration[^>]*>([^<]+)</time>""")
            .find(block)?.groupValues?.get(1)?.trim().orEmpty()
        val photos = Regex("""tgme_widget_message_photo_wrap[^>]*style="[^"]*background-image:url\('([^']+)'\)"""")
            .findAll(block).map { unescape(it.groupValues[1]) }.toList()
        val audioSrc = Regex("""<audio[^>]*\ssrc="([^"]+)"""").find(block)?.groupValues?.get(1)
            ?.let(::unescape).orEmpty()
        val isRound = "tgme_widget_message_roundvideo" in block || "round_video" in block
        val isVoice = "tgme_widget_message_voice" in block
        val isDocument = "tgme_widget_message_document" in block
        val text = Regex("""tgme_widget_message_text[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
            .find(block)?.groupValues?.get(1)?.let(::htmlToText).orEmpty()
        val date = Regex("""<time datetime="([^"]+)"""").find(block)?.groupValues?.get(1).orEmpty()
        val views = Regex("""tgme_widget_message_views">([^<]+)</span>""")
            .find(block)?.groupValues?.get(1)?.trim().orEmpty()
        val videoCount = Regex("""tgme_widget_message_video_wrap""").findAll(block).count()
        val mediaCount = maxOf(videoCount, photos.size, 1)
        val kind = when {
            videoSrc.isNotBlank() && isRound -> TgMediaKind.ROUND_VIDEO
            videoSrc.isNotBlank() -> TgMediaKind.VIDEO
            audioSrc.isNotBlank() && isVoice -> TgMediaKind.VOICE
            audioSrc.isNotBlank() -> TgMediaKind.AUDIO
            photos.isNotEmpty() -> TgMediaKind.PHOTO
            isDocument -> TgMediaKind.DOCUMENT
            text.isNotBlank() -> TgMediaKind.TEXT
            else -> TgMediaKind.OTHER
        }
        return TgMessage(
            channel = username, postId = postId, kind = kind, text = text,
            mediaUrl = videoSrc.ifBlank { audioSrc },
            thumb = videoThumb.ifBlank { photos.firstOrNull().orEmpty() },
            duration = duration, dateIso = date, views = views, mediaCount = mediaCount,
        )
    }

    /** embed 单条页取新直链；取不到返回空（调用方明确报错，不拿旧链冒充）。 */
    fun parseEmbedMedia(html: String): Pair<String, String> {
        val video = Regex("""<video[^>]*\ssrc="([^"]+)"""").find(html)?.groupValues?.get(1)
            ?.let(::unescape).orEmpty()
        val audio = Regex("""<audio[^>]*\ssrc="([^"]+)"""").find(html)?.groupValues?.get(1)
            ?.let(::unescape).orEmpty()
        val thumb = bgImage(html, "tgme_widget_message_video_thumb")
        return video.ifBlank { audio } to thumb
    }

    /** 页面判别：频道不存在 / 预览关闭 / 正常。 */
    enum class PageKind { OK, NOT_FOUND, PREVIEW_OFF, UNKNOWN }

    fun classify(html: String, httpCode: Int): PageKind = when {
        httpCode == 404 -> PageKind.NOT_FOUND
        "tgme_widget_message_wrap" in html || "data-post=" in html -> PageKind.OK
        // 频道不存在/是群组或用户：/s/<name> 302 到联系页（实测 200、og:title
        // "Telegram: Contact @x"、Send Message、无频道信息），不是预览关闭。
        "Telegram: Contact @" in html -> PageKind.NOT_FOUND
        "tgme_page" in html && "Send Message" in html &&
            "tgme_channel_info" !in html -> PageKind.NOT_FOUND
        // 频道存在但网页预览关：有频道信息/订阅数，却没有消息块。
        "tgme_channel_info" in html || "Preview channel" in html ||
            "Join Channel" in html -> PageKind.PREVIEW_OFF
        httpCode == 429 || httpCode >= 500 -> PageKind.UNKNOWN
        else -> PageKind.UNKNOWN
    }

    /** 私有频道邀请页预览：og 元信息 + 成员数（消息正文不可读，不编造）。 */
    fun parseInvitePreview(html: String, url: String): TgInvitePreview {
        val members = Regex("""([0-9][0-9.,]*[KMB]?)\s*(?:subscribers|members)""",
            RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1).orEmpty()
        return TgInvitePreview(
            url = url,
            title = cleanText(og(html, "og:title"))
                .removePrefix("Telegram: Join Group Chat").trim(),
            description = cleanText(og(html, "og:description")),
            avatar = og(html, "og:image"),
            members = members,
        )
    }

    private fun og(html: String, property: String): String =
        Regex("""property="$property" content="([^"]*)"""").find(html)?.groupValues?.get(1)
            ?.let(::unescape).orEmpty()

    private fun bgImage(block: String, cls: String): String =
        Regex("""$cls"[^>]*style="[^"]*background-image:url\('([^']+)'\)""")
            .find(block)?.groupValues?.get(1)?.let(::unescape).orEmpty()

    fun htmlToText(raw: String): String {
        var s = raw.replace(Regex("""(?i)<br\s*/?>"""), "\n")
            .replace(Regex("""(?i)</p>"""), "\n")
            .replace(Regex("""<[^>]+>"""), "")
        s = unescape(s)
        return s.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n").trim()
    }

    fun cleanText(raw: String): String = unescape(raw).trim()

    fun unescape(raw: String): String = raw
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&nbsp;", " ")
        .replace(Regex("""&#(\d+);""")) { m ->
            m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
        }
}
