package dev.yingzhou.app.push

// 作者：无聊
/**
 * 网页嗅探候选评分（纯规则，可单测）。
 *
 * 此前 PushWebSniffer 只认扩展名（PushPayloadCodec.isMedia 旧版）：
 *  - m.php?data= 伪装 HLS、/hls/ 路径、type=m3u8 等无扩展名清单全漏，
 *    嗅探 20 秒超时后整线判死（咕噜类 py 源已实证这类端点是真清单）；
 *  - 反过来 .ts/.m4s 分片、广告/统计请求若带媒体扩展名会被误当正片，
 *    Exo 拿到单个分片只能播几秒或直接报错。
 * 评分：>=80 强候选立即采用；50..79 弱候选（伪装清单）先记下，
 * 给强候选留一小段宽限期；<50 不采用。
 */
object SniffCandidateRules {

    private val strongExt = Regex(
        "(?i)\\.(m3u8|mpd|mp4|m4v|mkv|webm|mov|mp3|m4a|aac|flac|ogg|wav)(?:[?#]|$)",
    )
    private val segmentExt = Regex("(?i)\\.(ts|m4s|cmfv|cmfa)(?:[?#]|$)")
    private val nonMediaExt = Regex(
        "(?i)\\.(js|css|png|jpe?g|gif|webp|svg|ico|woff2?|ttf|json|html?|xml|txt|map)(?:[?#]|$)",
    )
    /** 广告/统计/追踪常见路径词：即使带媒体扩展名也不当正片。 */
    private val junkHints = listOf(
        "/ads/", "/ad/", "doubleclick", "googlesyndication", "google-analytics",
        "/analytics", "/tracker", "/tracking", "/beacon", "/stat?", "/stats?",
        "hm.baidu.com", "cnzz", "umeng", "/log?", "/collect?",
    )

    /**
     * 候选评分。accept 为请求头 Accept（WebView 发媒体请求时常带
     * application/vnd.apple.mpegurl 或 video 类型，是无扩展名清单的强证据）。
     */
    fun score(url: String, accept: String = ""): Int {
        val raw = url.trim()
        if (!raw.startsWith("http://", true) && !raw.startsWith("https://", true)) return 0
        val lower = raw.lowercase()
        val path = lower.substringBefore('?').substringBefore('#')
        // junk 词只看 host+path：query 里带 /ads/ 参数的正片不误杀。
        val hostPath = lower.substringBefore('?').substringBefore('#')
        if (junkHints.any { it in hostPath }) return 0
        if (segmentExt.containsMatchIn(path)) return 0
        val acceptLower = accept.lowercase()
        // Accept 明示清单/媒体：无扩展名也算强候选（播放器内核自己发的请求）。
        if ("mpegurl" in acceptLower || "dash+xml" in acceptLower) return 90
        if (strongExt.containsMatchIn(path)) {
            // 清单优先于文件：同页先出现的预告 mp4 不该抢正片 m3u8 的位，
            // 但两者都 >=80 立即采用，顺序问题靠页面请求先后，评分只作记录。
            return if (path.endsWith(".m3u8") || path.endsWith(".mpd")) 95 else 85
        }
        if (nonMediaExt.containsMatchIn(path)) return 0
        // 伪装 HLS 端点：m.php?data=（咕噜实证）、任意 .php?data= 清单。
        if (path.endsWith(".php") &&
            Regex("[?&]data=[^&#]+").containsMatchIn(lower)) return 70
        if ("/hls/" in path || path.split('/').any { it == "m3u8" || it == "hls" || it == "mpd" || it == "dash" } ||
            Regex("[?&]path=[^&#]*%2f[^&#]*\\.(m3u8|mpd)(&|#|$)").containsMatchIn(lower) ||
            Regex("[?&](type=m3u8|format=hls|type=mpd|format=dash)(&|#|$)").containsMatchIn(lower)) return 65
        if (acceptLower.startsWith("video/") || acceptLower.startsWith("audio/")) return 60
        return 0
    }

    fun isCandidate(url: String, accept: String = ""): Boolean = score(url, accept) >= 50
    fun isStrong(url: String, accept: String = ""): Boolean = score(url, accept) >= 80

    /** 推断容器格式（给播放器/网关后缀用）；认不出返回空，不瞎猜。 */
    fun inferFormat(url: String, accept: String = ""): String {
        val lower = url.lowercase()
        val path = lower.substringBefore('?').substringBefore('#')
        val acceptLower = accept.lowercase()
        return when {
            path.endsWith(".m3u8") || "mpegurl" in acceptLower ||
                (path.endsWith(".php") && Regex("[?&]data=[^&#]+").containsMatchIn(lower)) ||
                "/hls/" in path || path.split('/').any { it == "m3u8" || it == "hls" } ||
                Regex("[?&]path=[^&#]*\\.m3u8(&|#|$)").containsMatchIn(lower) ||
                Regex("[?&](type=m3u8|format=hls)(&|#|$)").containsMatchIn(lower) -> "m3u8"
            path.endsWith(".mpd") || "dash+xml" in acceptLower ||
                path.split('/').any { it == "mpd" || it == "dash" } ||
                Regex("[?&]path=[^&#]*\\.mpd(&|#|$)").containsMatchIn(lower) ||
                Regex("[?&](type=mpd|format=dash)(&|#|$)").containsMatchIn(lower) -> "mpd"
            else -> ""
        }
    }
}
