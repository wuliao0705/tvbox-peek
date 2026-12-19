package dev.yingzhou.app.ui.htmlzone

// HTML 界面已于 2026-12-19 删除（优化清单 11），fm 桥/WebView 代码 2026-12-19 收尾删除：
// 本文件只保留旧历史/收藏还原层——HtmlPlayback 供 PlaybackSource kind=HTML
// 续播切集还原（token v1/v2 均可读），HtmlMagnetRules 供磁力归一（单测覆盖）。
// 页面现场 resolver 已无入口：resolve:true 的旧记录只能靠 pageUrl 嗅探兜底，
// 无 pageUrl 的占位地址明说无法还原，不假装能播。

import android.content.Context
import dev.yingzhou.app.cloudpan.CloudPanLinkParser
import dev.yingzhou.app.cloudpan.CloudPanProvider
import dev.yingzhou.app.cloudpan.CloudPanResolver
import dev.yingzhou.app.cloudpan.CloudPanStore
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.YingzhouException
import dev.yingzhou.app.player.PlaybackChainRules
import dev.yingzhou.app.push.MagnetLink
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** 页面给的一集：url 可能是直链、data: 清单、播放页或 resolver 占位（如 meep://0）。 */
data class HtmlEpisode(
    val name: String,
    val url: String,
    val pageUrl: String = "",
    val resolve: Boolean = false,
    val format: String = "",
    val headers: Map<String, String> = emptyMap(),
    val extJson: String = "",
)

/** 地址分类（纯规则，可单测）：决定起播前走哪条还原路。 */
object HtmlRestoreRules {
    enum class Kind { DATA_MEDIA, DIRECT, PAGE, PAN_SHARE, MAGNET, UNKNOWN_SCHEME, EMPTY }

    /**
     * @param declaredFormat 页面/resolver 声明的容器格式：油管单流是
     * googlevideo /videoplayback 无扩展名直链，只看 URL 会被判 PAGE
     * 送去网页嗅探必挂；声明了 video 星号 / dash / mpegurl 就按直链走。
     * 网盘分享链优先于声明格式（分享页声明什么都不能直播）。
     */
    fun kindOf(url: String, declaredFormat: String = ""): Kind {
        val raw = url.trim().substringBefore('|')
        if (raw.isBlank()) return Kind.EMPTY
        val lower = raw.lowercase()
        if (lower.startsWith("data:")) {
            val mime = lower.substringAfter("data:").substringBefore(';').substringBefore(',')
            return if (mime.startsWith("video/") || mime.startsWith("audio/") ||
                "dash+xml" in mime || "mpegurl" in mime) Kind.DATA_MEDIA else Kind.UNKNOWN_SCHEME
        }
        if (lower.startsWith("magnet:")) return Kind.MAGNET
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return if (PlaybackChainRules.isDirectMediaUrl(raw)) Kind.DIRECT else Kind.UNKNOWN_SCHEME
        }
        if (CloudPanLinkParser.parse(raw) != null) return Kind.PAN_SHARE
        if (PlaybackChainRules.isDirectMediaUrl(raw)) return Kind.DIRECT
        val fmt = declaredFormat.trim().lowercase()
        if (fmt.startsWith("video/") || fmt.startsWith("audio/") ||
            "dash+xml" in fmt || "mpegurl" in fmt ||
            fmt in setOf("mp4", "m3u8", "mpd", "hls", "dash")) return Kind.DIRECT
        return Kind.PAGE
    }

    /** data: 清单的容器格式（页面没声明 format 时靠 mime 定，Exo 不靠猜）。 */
    fun dataFormat(url: String, declared: String = ""): String {
        if (declared.isNotBlank()) return declared
        val mime = url.trim().lowercase().substringAfter("data:", "")
            .substringBefore(';').substringBefore(',')
        return when {
            "dash+xml" in mime -> "application/dash+xml"
            "mpegurl" in mime -> "application/x-mpegURL"
            mime.startsWith("video/") || mime.startsWith("audio/") -> mime
            else -> ""
        }
    }

}

/**
 * 选集 token 编解码：url + \u0001 + JSON 元数据（请求头/格式/resolve/pageUrl/ext/会话）。
 * 旧版 token（\u0001 后直接是请求头 JSON）继续可读，历史记录不失效。
 */
object HtmlTokenCodec {
    data class Decoded(val episode: HtmlEpisode, val session: String)

    fun encode(episode: HtmlEpisode, session: String): String {
        val meta = JSONObject()
            .put("v", 2)
            .put("name", episode.name)
            .put("pageUrl", episode.pageUrl)
            .put("resolve", episode.resolve)
            .put("format", episode.format)
            .put("session", session)
            .put("h", JSONObject(episode.headers as Map<*, *>))
        if (episode.extJson.isNotBlank()) meta.put("ext", episode.extJson)
        return episode.url + "\u0001" + meta.toString()
    }

    fun decode(token: String): Decoded {
        val parts = token.split("\u0001", limit = 2)
        val url = parts[0]
        if (parts.size < 2) return Decoded(HtmlEpisode("", url), "")
        val meta = runCatching { JSONObject(parts[1]) }.getOrNull()
            ?: return Decoded(HtmlEpisode("", url), "")
        if (meta.optInt("v") != 2) {
            // 旧版：整段就是请求头。
            val headers = buildMap { meta.keys().forEach { put(it, meta.optString(it)) } }
            return Decoded(HtmlEpisode("", url, headers = headers), "")
        }
        val headers = meta.optJSONObject("h")?.let { h ->
            buildMap { h.keys().forEach { put(it, h.optString(it)) } }
        }.orEmpty()
        return Decoded(
            HtmlEpisode(
                name = meta.optString("name"), url = url,
                pageUrl = meta.optString("pageUrl"),
                resolve = meta.optBoolean("resolve"),
                format = meta.optString("format"),
                headers = headers,
                extJson = meta.optString("ext"),
            ),
            meta.optString("session"),
        )
    }
}

/** 旧 HTML 历史/收藏切集还原：所有地址先还原成可播媒体再交给播放器。 */
object HtmlPlayback {

    /** 切集/续播还原（PlaybackSource 的 HTML 分支调用）。 */
    suspend fun resolveToken(context: Context, token: String): PlayerData {
        val decoded = HtmlTokenCodec.decode(token)
        return restore(context, decoded.episode)
    }

    /**
     * 单集还原管线（旧历史/收藏）：
     * 1) resolve:true 原靠页面现场解析，界面已删、无保活 WebView 可回调：
     *    带 pageUrl 网页走下方嗅探兜底，无 pageUrl 的占位地址明说无法还原；
     *    url 本身已是直链/解析页时照常按地址分类还原，不因 resolve 标记判死。
     * 2) data: 清单按 mime 定格式；直链补请求头归一与格式推断；
     * 3) 解析页/分享页走 PushResolver.resolveViaParses（JSON 解析→网页嗅探 m3u8/mp4），
     *    请求头全程透传合并；
     * 4) 网盘分享链不假装能播：夸克/百度已登录直连转存，其余抛登录引导；
     *    磁力与未知占位同理明说。
     */
    suspend fun restore(context: Context, episode: HtmlEpisode): PlayerData {
        val ep = episode
        if (ep.resolve &&
            HtmlRestoreRules.kindOf(ep.url) == HtmlRestoreRules.Kind.UNKNOWN_SCHEME &&
            ep.pageUrl.isBlank()
        ) {
            throw YingzhouException(
                "这一集要靠页面现场解析，但 HTML 页面已关闭",
                "HTML 界面已删除，这条旧记录靠页面现场解析已无法还原；换其他站源或用推送播放同一资源。",
            )
        }
        val (cleanUrl, pipeHeaders) = PlaybackChainRules.splitPipeHeaders(ep.url)
        val headers = pipeHeaders + ep.headers
        return when (HtmlRestoreRules.kindOf(cleanUrl, ep.format)) {
            HtmlRestoreRules.Kind.DATA_MEDIA -> PlayerData(
                url = cleanUrl, header = PlaybackChainRules.normalizeHeaders(cleanUrl, headers),
                format = HtmlRestoreRules.dataFormat(cleanUrl, ep.format),
            )
            HtmlRestoreRules.Kind.DIRECT -> PlayerData(
                url = cleanUrl,
                header = PlaybackChainRules.normalizeHeaders(cleanUrl, headers),
                format = PlaybackChainRules.inferFormat(cleanUrl, ep.format),
            )
            HtmlRestoreRules.Kind.PAGE -> {
                val target = cleanUrl
                val payload = try {
                    dev.yingzhou.app.push.PushResolver(context.applicationContext)
                        .resolveViaParses(target, headers)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw YingzhouException(
                        e.message ?: "解析页还原失败",
                        "地址是解析/分享网页，已试订阅解析与网页嗅探仍没拿到 m3u8/mp4 直链，可换一条线路。",
                    )
                }
                PlayerData(
                    url = payload.url,
                    header = PlaybackChainRules.normalizeHeaders(payload.url, headers + payload.headers),
                    format = PlaybackChainRules.inferFormat(
                        payload.url, ep.format.ifBlank { payload.format }),
                    subtitle = payload.subtitle,
                )
            }
            HtmlRestoreRules.Kind.PAN_SHARE -> {
                // 夸克/百度已登录时直连转存取链，
                // 不再登录了还报不能播；多文件需选集时引导走网盘播放选文件。
                val store = CloudPanStore(context)
                val share = CloudPanLinkParser.parse(cleanUrl)
                if (share != null &&
                    (share.provider == CloudPanProvider.QUARK ||
                        share.provider == CloudPanProvider.BAIDU) &&
                    store.isConfigured(share.provider)) {
                    when (val result = CloudPanResolver.resolve(cleanUrl, store)) {
                        is CloudPanResolver.Result.Playable -> PlayerData(
                            url = result.payload.url,
                            header = PlaybackChainRules.normalizeHeaders(
                                result.payload.url, headers + result.payload.headers),
                            format = PlaybackChainRules.inferFormat(
                                result.payload.url, ep.format),
                            subtitle = result.payload.subtitle,
                        )
                        is CloudPanResolver.Result.FileList -> throw YingzhouException(
                            "分享里有 ${result.files.size} 个文件，需先选文件",
                            "把分享链接粘到首页「推送」的网盘模式选文件播放，或只分享单个视频文件。",
                        )
                    }
                } else {
                    throw YingzhouException(
                        "这是网盘分享链接，不能直接播放",
                        "先在设置「网盘一键登录」登录对应网盘（夸克/百度登录后自动转存播放），再把分享链接粘到首页「推送」网盘模式；或配置 AList 后走网盘播放。",
                    )
                }
            }
            HtmlRestoreRules.Kind.MAGNET -> throw YingzhouException(
                "这是磁力链接，需先选文件",
                "把磁力链接粘到首页「推送」的磁力模式选文件播放。",
            )
            HtmlRestoreRules.Kind.EMPTY -> throw YingzhouException("播放地址为空")
            HtmlRestoreRules.Kind.UNKNOWN_SCHEME -> {
                // resolve 占位且页面已失效、但带 pageUrl 网页：嗅探兜底。
                if (ep.pageUrl.startsWith("http")) {
                    restore(context, ep.copy(url = ep.pageUrl, resolve = false))
                } else {
                    throw YingzhouException(
                        "页面给的地址不是可播媒体：${cleanUrl.take(60)}",
                        "换一条直链线路，或把链接粘到首页「推送」播放。",
                    )
                }
            }
        }
    }
}

/** 磁力入口归一（纯规则，可单测）：magnet 直达、thunder 解内层、其余 null。 */
object HtmlMagnetRules {
    fun normalize(url: String, declaredType: String = ""): String? {
        val raw = url.trim()
        val candidate = when {
            raw.startsWith("magnet:", true) -> raw
            raw.startsWith("thunder://", true) -> MagnetLink.decodeThunder(raw) ?: return null
            declaredType.equals("magnet", true) -> MagnetLink.extract(raw) ?: return null
            else -> return null
        }
        return candidate.takeIf { MagnetLink.isValid(it) }
    }
}
