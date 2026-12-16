package dev.yingzhou.app.telegram

import dev.yingzhou.app.data.stringBounded

import dev.yingzhou.app.data.YingzhouException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 公开频道免登录读取：t.me/s 网页预览 + embed 单条重取直链。
 * 不带任何账号凭据；失败如实分类报错，不编造内容。
 */
class TgRepository(
    private val client: OkHttpClient = dev.yingzhou.app.net.SharedHttp.builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
) {
    suspend fun page(username: String, before: Long? = null, query: String = ""): TgPage =
        withContext(Dispatchers.IO) {
            val url = buildString {
                append("/s/").append(username)
                val params = mutableListOf<String>()
                if (before != null && before > 0) params += "before=$before"
                if (query.isNotBlank()) params += "q=" + URLEncoder.encode(query.trim(), "UTF-8")
                if (params.isNotEmpty()) append("?").append(params.joinToString("&"))
            }
            val (code, html) = fetchAnyHost(url)
            when (TgParser.classify(html, code)) {
                TgParser.PageKind.NOT_FOUND ->
                    throw YingzhouException("频道 @$username 不存在或不是公开频道", "检查用户名拼写；群组/个人账号没有频道预览，请粘贴公开频道分享链接重新添加。")
                TgParser.PageKind.PREVIEW_OFF ->
                    throw YingzhouException("频道 @$username 未开启网页预览",
                        "该频道只能在 Telegram App 内看；私有频道需二期账号授权。")
                TgParser.PageKind.UNKNOWN ->
                    throw YingzhouException("读取频道失败（HTTP $code）", "Telegram 限流或返回异常，稍后重试；若一直如此，检查代理/VPN 是否放行映舟。")
                TgParser.PageKind.OK -> Unit
            }
            TgParser.parsePage(html, username)
        }

    /** 私有频道邀请链接预览（免登录、免 api_id）：只读 og 元信息。 */
    suspend fun invitePreview(inviteUrl: String): TgInvitePreview =
        withContext(Dispatchers.IO) {
            val path = inviteUrl.substringAfter("t.me", "")
                .substringAfter("telegram.me", "").substringAfter("telegram.dog", "")
                .ifBlank { throw YingzhouException("邀请链接无效", "粘贴 t.me/+xxxx 形式的私有频道邀请链接。") }
            val (_, html) = fetchAnyHost(path)
            TgParser.parseInvitePreview(html, inviteUrl)
        }

    /** 播放前重取新直链（token 过期自动刷新）。返回 mediaUrl to thumb。 */
    suspend fun freshMedia(channel: String, postId: Long): Pair<String, String> =
        withContext(Dispatchers.IO) {
            val (code, html) = fetchAnyHost("/$channel/$postId?embed=1")
            val (media, thumb) = TgParser.parseEmbedMedia(html)
            if (media.isBlank()) throw YingzhouException(
                "这条消息取不到直链（HTTP $code）",
                "可能已删除、转为私有，或网页预览不支持该媒体；回频道列表换一条，或在 Telegram 打开原消息。")
            media to thumb
        }

    /**
     * 三个官方域名依次试（t.me / telegram.me / telegram.dog，实测均可读 /s/ 预览）：
     * 某域名连不上/限流/5xx 时换下一个；频道不存在/预览关闭是确定结论，不换域名空转。
     * 全失败给明确诊断——国内直连 t.me 常被墙，需开代理/VPN（映舟跟随系统 VPN）。
     */
    private fun fetchAnyHost(path: String): Pair<Int, String> {
        var lastError = ""
        var lastUnknown: Pair<Int, String>? = null
        for (host in HOSTS) {
            val result = runCatching { fetch("https://$host$path") }
            result.onSuccess { (code, html) ->
                when (TgParser.classify(html, code)) {
                    TgParser.PageKind.OK, TgParser.PageKind.NOT_FOUND,
                    TgParser.PageKind.PREVIEW_OFF -> return code to html
                    TgParser.PageKind.UNKNOWN -> {
                        lastUnknown = code to html
                        lastError = "$host HTTP $code"
                    }
                }
            }.onFailure { e ->
                lastError = "$host ${e.message.orEmpty().take(60)}"
            }
        }
        lastUnknown?.let { return it }
        throw YingzhouException("连不上 Telegram（$lastError）",
            "t.me 三个域名都连不上：国内网络直连常被墙，请开代理/VPN 后重试" +
                "（映舟跟随系统 VPN，如 FlClash 全局/规则模式需放行映舟）。公开频道不需要登录。")
    }

    private fun fetch(url: String): Pair<Int, String> {
        val request = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .build()
        return client.newCall(request).execute().use { resp ->
            resp.code to resp.body.stringBounded(4 * 1024 * 1024)
        }
    }

    companion object {
        val HOSTS = listOf("t.me", "telegram.me", "telegram.dog")
        const val UA = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
    }
}
