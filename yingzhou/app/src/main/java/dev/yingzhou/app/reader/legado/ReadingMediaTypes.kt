package dev.yingzhou.app.reader.legado

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import dev.yingzhou.app.data.ContentKind
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.YingzhouException
import java.net.URI
import java.util.Locale

/** Archive v15 BookSourceType, not BookType's bit flags. Source labels never decide a resolved chapter. */
object ReadingMediaTypes {
    @JvmStatic fun sourceLabel(type: String): String? = when (type) {
        "0" -> "文字"
        "1" -> "音频"
        "2" -> "图片/漫画"
        "3" -> "下载"
        "4" -> "视频"
        else -> null
    }

    internal fun sourceType(value: JsonElement?): String? {
        if (value == null || value.isJsonNull) return "0" // Legacy missing field means text.
        if (!value.isJsonPrimitive || value.asJsonPrimitive.isBoolean) return null
        return value.asString.trim().takeIf { sourceLabel(it) != null }
    }

    @JvmStatic fun declaredKind(value: String): ContentKind? {
        val type = value.substringBefore(';').trim().lowercase(Locale.ROOT)
        return when {
            type in setOf("novel", "text", "book", "text/plain", "text/html", "application/xhtml+xml") -> ContentKind.TEXT
            type in setOf("pics", "image", "images", "comic", "manga", "album") || type.startsWith("image/") -> ContentKind.IMAGES
            type in setOf("audio", "video", "music", "audiobook", "hls", "m3u8", "mpd", "dash",
                "application/vnd.apple.mpegurl", "application/x-mpegurl", "application/dash+xml", "application/ogg") ||
                type.startsWith("audio/") || type.startsWith("video/") -> ContentKind.VIDEO
            else -> null // mixed/file/unknown is not text.
        }
    }

    @JvmStatic fun urlKind(value: String): ContentKind? {
        val raw = value.trim()
        if (raw.startsWith("novel://", true)) return ContentKind.TEXT
        if (raw.startsWith("pics://", true)) return ContentKind.IMAGES
        val uri = try { URI(raw) } catch (_: Exception) { return null }
        if (uri.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https", "proxy")) return null
        val extension = uri.path.orEmpty().substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (extension) {
            "m3u8", "mpd", "mp4", "m4v", "mkv", "webm", "avi", "mov", "ts", "m2ts", "mpeg", "mpg", "3gp",
            "mp3", "m4a", "aac", "flac", "wav", "ogg", "oga", "opus", "weba", "ac3" -> ContentKind.VIDEO
            "jpg", "jpeg", "png", "webp", "gif", "avif", "bmp" -> ContentKind.IMAGES
            else -> null
        }
    }

    /** Validate the resolved result only; preserve its URL, headers, token identity and source session. */
    @JvmStatic fun validateChapter(data: PlayerData): PlayerData {
        if (data.parse != 0) throw YingzhouException("此章节需要网页解析，尚未返回可播放内容")
        val url = data.url.trim()
        if (url.isEmpty()) throw YingzhouException("此章节没有返回内容")
        val actual = urlKind(url)
        if (url.startsWith("novel://", true) || url.startsWith("pics://", true)) {
            if (url.substringAfter("://").isBlank()) throw YingzhouException("此章节正文或图片为空")
            // Older text-only adapters wrap even a pure media URL in a novel envelope.
            // Only unwrap an entire known media URL, never links embedded in ordinary prose.
            if (actual == ContentKind.TEXT) {
                val body = url.substringAfter("://").trim()
                val value = if (body.startsWith("{")) try {
                    val obj = JsonParser.parseString(body).asJsonObject
                    val node = obj.get("content") ?: obj.get("text") ?: obj.get("body")
                    node?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString.orEmpty()
                } catch (_: Exception) { "" } else body
                val media = value.trim()
                val mediaKind = urlKind(media)
                if (media.startsWith("http", true) && mediaKind in setOf(ContentKind.VIDEO, ContentKind.IMAGES))
                    return validateChapter(data.copy(url = media, contentType = ""))
            }
            return data.copy(contentType = if (actual == ContentKind.TEXT) "novel" else "pics")
        }
        val uri = try { URI(url) } catch (_: Exception) { throw YingzhouException("章节地址格式无效") }
        if (uri.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https") || uri.host.isNullOrBlank() || uri.rawUserInfo != null)
            throw YingzhouException("章节媒体必须返回完整 HTTP(S) 地址")
        // 下载源声明（file/download/octet-stream）优先于扩展名：.mp4 下载文件
        // 不能误判视频送播放器，诚实报下载未适配。
        val declaredRaw = listOf(data.contentType, data.format)
            .map { it.substringBefore(';').trim().lowercase(Locale.ROOT) }
        if (declaredRaw.any { it in setOf("file", "download", "application/octet-stream") })
            throw YingzhouException("此章节是下载文件，不能直接播放；下载源可导入，文件阅读尚未适配")
        val declared = declaredKind(data.contentType) ?: declaredKind(data.format)
        if (actual == ContentKind.IMAGES) return data.copy(contentType = "pics")
        if (actual == ContentKind.VIDEO) return data.copy(contentType = mediaDeclaration(data))
        val ext = uri.path.orEmpty().substringAfterLast('.').lowercase(Locale.ROOT)
        if (ext in setOf("zip", "rar", "7z", "epub", "pdf", "mobi", "azw", "azw3", "exe", "apk"))
            throw YingzhouException("此章节是下载文件，不能直接播放；下载源可导入，文件阅读尚未适配")
        if (declared == ContentKind.VIDEO) return data.copy(contentType = mediaDeclaration(data))
        throw YingzhouException("章节内容类型未知或尚未适配；请返回 novel://、pics:// 或带 audio/video 声明的媒体直链")
    }

    private fun mediaDeclaration(data: PlayerData): String = when {
        declaredKind(data.contentType) == ContentKind.VIDEO -> data.contentType
        declaredKind(data.format) == ContentKind.VIDEO -> data.format
        data.url.substringBefore('?').substringBefore('#').substringAfterLast('.').lowercase(Locale.ROOT) in
            setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "oga", "opus", "weba", "ac3") -> "audio"
        else -> "video" // AUDIO and VIDEO share the existing Exo path; never infer from a source name.
    }
}
