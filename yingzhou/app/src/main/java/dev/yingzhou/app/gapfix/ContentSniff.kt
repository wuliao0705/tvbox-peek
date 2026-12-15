package dev.yingzhou.app.gapfix

/**
 * 内容辨型（纯逻辑）：URL 后缀/MIME/实际内容互相矛盾时以内容为准。
 *
 * 背景：直播频道表与 HLS 播放列表都以 #EXTM3U 开头、EPG 常以 gzip
 * 发布、源站 200 返回登录 HTML 被当空结果——全 App 多区块同病。
 * 本对象只看头部字节/文本特征分类，调用方据此分发解析器。
 */
object ContentSniff {

    enum class Kind {
        HLS_PLAYLIST,      // 视频分片列表，交播放器
        LIVE_CHANNEL_LIST, // 直播频道表，交频道解析
        GZIP,              // 需先解压（EPG/订阅）
        HTML_PAGE,         // 疑似登录/防护/错误页，不是数据
        JSON, XML, TEXT, EMPTY, UNKNOWN
    }

    /** 字节头辨型：gzip 魔数、BOM、首个非空白字节。 */
    fun sniffBytes(head: ByteArray): Kind {
        if (head.isEmpty()) return Kind.EMPTY
        if (head.size >= 2 && head[0] == 0x1F.toByte() && head[1] == 0x8B.toByte()) {
            return Kind.GZIP
        }
        var offset = 0
        // UTF-8 BOM
        if (head.size >= 3 && head[0] == 0xEF.toByte() &&
            head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte()
        ) offset = 3
        val text = String(head, offset, head.size - offset, Charsets.UTF_8)
        return sniffText(text)
    }

    fun sniffText(text: String): Kind {
        val t = text.trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        if (t.isEmpty()) return Kind.EMPTY
        val lower = t.lowercase()
        if (lower.startsWith("<!doctype html") || lower.startsWith("<html")) return Kind.HTML_PAGE
        if (t.startsWith("#EXTM3U")) {
            // HLS 专有标签出现即播放列表；只有 EXTINF 频道条目即频道表。
            val hlsTags = listOf(
                "#EXT-X-TARGETDURATION", "#EXT-X-MEDIA-SEQUENCE",
                "#EXT-X-STREAM-INF", "#EXT-X-ENDLIST", "#EXT-X-KEY",
            )
            return if (hlsTags.any { t.contains(it) }) Kind.HLS_PLAYLIST
            else Kind.LIVE_CHANNEL_LIST
        }
        return when (t.first()) {
            '{', '[' -> Kind.JSON
            '<' -> Kind.XML
            else -> Kind.TEXT
        }
    }

    /** HTML 是否像登录/防护页：含密码框或明确登录文案。 */
    fun looksLikeLoginPage(html: String): Boolean {
        val lower = html.lowercase()
        return lower.contains("type=\"password\"") || lower.contains("type='password'") ||
            lower.contains("请登录") || lower.contains("login required") ||
            lower.contains("sign in to continue")
    }
}
