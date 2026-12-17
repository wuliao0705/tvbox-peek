package dev.yingzhou.app.reader.legado

import java.net.URI
import java.util.Locale

/**
 * 四类书源（小说/漫画/视频/音频）统一分发规则（纯 Kotlin）。
 * 原则与 ReadingMediaTypes 一致：只认解析结果本身，源名/源类型只作详情页标签兜底，
 * 绝不凭书源名字把一章判成某种媒体。音频与视频在此明确分开（旧路径同走 Exo 但标签/verb 不同）。
 */
enum class MediaKind { TEXT, IMAGES, AUDIO, VIDEO, DOWNLOAD, UNKNOWN }

enum class MediaTarget { READER, COMIC, AUDIO_PLAYER, VIDEO_PLAYER, NONE }

object MediaDispatchRules {
    private val audioExt = setOf("mp3", "m4a", "aac", "flac", "wav", "oga", "opus", "weba", "ac3", "amr", "wma")
    private val videoExt = setOf("mp4", "m4v", "mkv", "webm", "avi", "mov", "ts", "m2ts", "mpeg", "mpg", "3gp", "flv")
    private val imageExt = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "bmp")
    private val downloadExt = setOf("zip", "rar", "7z", "epub", "pdf", "mobi", "azw", "azw3", "exe", "apk", "txt")
    private val streamExt = setOf("m3u8", "mpd") // 可能是音频流也可能是视频流，看声明

    fun extension(url: String): String {
        val path = try { URI(url.trim()).path.orEmpty() } catch (_: Exception) {
            url.substringBefore('?').substringBefore('#')
        }
        return path.substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)
    }

    /** 声明类型（contentType/format）归一：audio/…、video/…、image/…、novel/pics 等别名。 */
    fun declaredKind(declared: String): MediaKind? {
        val type = declared.substringBefore(';').trim().lowercase(Locale.ROOT)
        return when {
            type in setOf("novel", "text", "book", "text/plain", "text/html", "application/xhtml+xml") -> MediaKind.TEXT
            type in setOf("pics", "image", "images", "comic", "manga", "album") || type.startsWith("image/") -> MediaKind.IMAGES
            type in setOf("audio", "music", "audiobook") || type.startsWith("audio/") -> MediaKind.AUDIO
            type in setOf("video", "hls", "dash") || type.startsWith("video/") -> MediaKind.VIDEO
            type in setOf("application/vnd.apple.mpegurl", "application/x-mpegurl", "application/dash+xml") -> MediaKind.VIDEO
            type == "application/ogg" -> MediaKind.AUDIO
            type in setOf("download", "file", "application/octet-stream") -> MediaKind.DOWNLOAD
            else -> null
        }
    }

    /**
     * 章节分发：novel://、pics:// 信封最优先；其次真实扩展名；m3u8/mpd/ogg 按声明分音频/视频；
     * 无扩展名直链才看声明；都没有判 UNKNOWN（诚实报错，不猜）。
     */
    fun classifyChapter(url: String, declared: String = "", format: String = ""): MediaKind {
        val raw = url.trim()
        if (raw.startsWith("novel://", true)) return MediaKind.TEXT
        if (raw.startsWith("pics://", true)) return MediaKind.IMAGES
        val declaredKind = declaredKind(declared) ?: declaredKind(format)
        // 下载源声明优先于扩展名：下载源的 .mp4/.mp3 是待下载文件，不是可播媒体，
        // 不能误判视频/音频直接送播放器（bookSourceType=3 同理经 declared 传入）。
        if (declaredKind == MediaKind.DOWNLOAD) return MediaKind.DOWNLOAD
        return when (val ext = extension(raw)) {
            in audioExt -> MediaKind.AUDIO
            in videoExt -> MediaKind.VIDEO
            in imageExt -> MediaKind.IMAGES
            in downloadExt -> MediaKind.DOWNLOAD
            in streamExt -> if (declaredKind == MediaKind.AUDIO) MediaKind.AUDIO else MediaKind.VIDEO
            "ogg" -> if (declaredKind == MediaKind.VIDEO) MediaKind.VIDEO else MediaKind.AUDIO
            else -> declaredKind ?: MediaKind.UNKNOWN
        }
    }

    fun target(kind: MediaKind): MediaTarget = when (kind) {
        MediaKind.TEXT -> MediaTarget.READER
        MediaKind.IMAGES -> MediaTarget.COMIC
        MediaKind.AUDIO -> MediaTarget.AUDIO_PLAYER
        MediaKind.VIDEO -> MediaTarget.VIDEO_PLAYER
        MediaKind.DOWNLOAD, MediaKind.UNKNOWN -> MediaTarget.NONE
    }

    fun playable(kind: MediaKind): Boolean = target(kind) != MediaTarget.NONE

    /** 不可播放时的诚实说明（下载源/未知类型不假装能播）。 */
    fun unplayableReason(kind: MediaKind): String = when (kind) {
        MediaKind.DOWNLOAD -> "此章节是下载文件，不能直接打开；文件阅读尚未适配"
        MediaKind.UNKNOWN -> "章节内容类型未知；请返回 novel://、pics:// 或带 audio/video 声明的媒体直链"
        else -> ""
    }

    data class DetailFormat(val label: String, val unit: String, val directory: String, val verb: String)

    /**
     * 详情页格式判定：先看选集真实 URL 的类型分布（混合=多媒体），再看声明，
     * 最后才用 bookSourceType 兜底标签（0文字/1音频/2图片/3下载/4视频）。
     */
    fun detailFormat(declared: String, episodeUrls: List<String>, sourceType: String = ""): DetailFormat {
        val kinds = episodeUrls.asSequence()
            .map { classifyChapter(it, declared) }
            .filter { it != MediaKind.UNKNOWN }
            .distinct().take(3).toList()
        if (kinds.size > 1) return DetailFormat("多媒体", "项", "内容目录", "打开")
        val kind = kinds.singleOrNull() ?: declaredKind(declared) ?: when (sourceType.trim()) {
            "0" -> MediaKind.TEXT
            "1" -> MediaKind.AUDIO
            "2" -> MediaKind.IMAGES
            "3" -> MediaKind.DOWNLOAD
            "4" -> MediaKind.VIDEO
            else -> MediaKind.UNKNOWN
        }
        return when (kind) {
            MediaKind.TEXT -> DetailFormat("文字", "章", "章节目录", "阅读")
            MediaKind.IMAGES -> DetailFormat("漫画", "话", "漫画目录", "阅读")
            MediaKind.AUDIO -> DetailFormat("音频", "集", "音频列表", "收听")
            MediaKind.VIDEO -> DetailFormat("视频", "集", "视频选集", "播放")
            MediaKind.DOWNLOAD -> DetailFormat("下载", "项", "文件列表", "查看")
            MediaKind.UNKNOWN -> DetailFormat("", "项", "内容目录", "打开")
        }
    }
}
