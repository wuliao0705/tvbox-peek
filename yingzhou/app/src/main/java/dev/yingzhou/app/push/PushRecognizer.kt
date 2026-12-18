package dev.yingzhou.app.push

import dev.yingzhou.app.cloudpan.CloudPanLinkParser

/**
 * 推送识别：粘贴任意文本自动判断该走哪种模式，
 * 免得用户先选模式再粘贴。识别顺序：磁力 > 网盘 > 接口配置 > 直链 > 解析。
 */
object PushRecognizer {
    data class Result(val mode: PushMode, val reason: String, val extracted: String = "")

    private val ed2k = Regex("(?i)ed2k://\\|file\\|[^\\s]+")
    private val thunder = Regex("(?i)thunder://[a-z0-9+/=]+")
    private val url = Regex("(?i)https?://[^\\s\"'<>]+")

    fun recognize(input: String): Result? {
        val text = input.trim()
        if (text.isEmpty()) return null
        MagnetLink.extract(text)?.let { return Result(PushMode.MAGNET, "识别为磁力链接", it) }
        // Classify even a malformed btih magnet as MAGNET so the magnet flow
        // reports the bad hash instead of falling through to unrecognized.
        Regex("(?i)magnet:\\?[^\\s\"'<>]*xt=urn:btih:[^\\s\"'<>]+").find(text)?.let {
            return Result(PushMode.MAGNET, "识别为磁力链接", it.value)
        }
        ed2k.find(text)?.let {
            return Result(PushMode.MAGNET, "识别为电驴链接（暂不支持，请换磁力或 .torrent）", it.value)
        }
        thunder.find(text)?.let { hit ->
            // thunder:// 解出内层地址再分流，不把迅雷壳当解析页。
            val inner = MagnetLink.decodeThunder(hit.value)
            return when {
                inner != null && MagnetLink.isValid(inner) ->
                    Result(PushMode.MAGNET, "识别为迅雷链接（内层为磁力）", inner)
                inner != null && PushPayloadCodec.isMedia(inner) ->
                    Result(PushMode.DIRECT, "识别为迅雷链接（内层为直链）", inner)
                inner != null -> Result(PushMode.PARSE, "识别为迅雷链接", inner)
                else -> Result(PushMode.PARSE, "识别为迅雷链接", hit.value)
            }
        }
        CloudPanLinkParser.parse(text)?.let {
            return Result(PushMode.CLOUD, "识别为${it.provider.label}分享", it.url)
        }
        if (text.startsWith("{")) {
            return if ("\"sites\"" in text || "\"spider\"" in text)
                Result(PushMode.INTERFACE, "识别为接口配置 JSON")
            else Result(PushMode.INTERFACE, "识别为媒体 JSON")
        }
        val firstUrl = url.find(text)?.value?.trimEnd(')', ']', '}', ',', '。')
        if (firstUrl != null) {
            return when {
                PushPayloadCodec.isMedia(firstUrl) ->
                    Result(PushMode.DIRECT, "识别为媒体直链", firstUrl)
                firstUrl.contains("?play=") ||
                    firstUrl.substringBefore('?').lowercase().let { p ->
                        p.endsWith(".json") || p.endsWith(".py") ||
                            p.endsWith("index.js.md5") || p.endsWith("/index.js") ||
                            "drpy" in p
                    } ->
                    Result(PushMode.INTERFACE, "识别为接口地址", firstUrl)
                firstUrl.substringBefore('?').lowercase().let { p ->
                    p.endsWith(".m3u") || p.endsWith(".txt")
                } ->
                    Result(PushMode.INTERFACE, "识别为直播源地址", firstUrl)
                else -> Result(PushMode.PARSE, "识别为网页链接，将解析播放地址", firstUrl)
            }
        }
        // AList/WebDAV 路径形如 /夸克/电影.mkv
        if (text.startsWith("/") && Regex("(?i)\\.(mp4|mkv|webm|mov|m3u8|mpd|mp3|m4a|flac|aac|ogg|wav)(?:[?#]|$)").containsMatchIn(text))
            return Result(PushMode.CLOUD, "识别为网盘文件路径", text)
        return null
    }
}
