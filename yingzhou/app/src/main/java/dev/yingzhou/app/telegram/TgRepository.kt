package dev.yingzhou.app.telegram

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
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
) {
    suspend fun page(username: String, before: Long? = null, query: String = ""): TgPage =
        withContext(Dispatchers.IO) {
            val url = buildString {
                append("https://t.me/s/").append(username)
                val params = mutableListOf<String>()
                if (before != null && before > 0) params += "before=$before"
                if (query.isNotBlank()) params += "q=" + URLEncoder.encode(query.trim(), "UTF-8")
                if (params.isNotEmpty()) append("?").append(params.joinToString("&"))
            }
            val (code, html) = fetch(url)
            when (TgParser.classify(html, code)) {
                TgParser.PageKind.NOT_FOUND ->
                    throw YingzhouException("频道 @$username 不存在或已改名", "检查用户名拼写，或粘贴频道分享链接重新添加。")
                TgParser.PageKind.PREVIEW_OFF ->
                    throw YingzhouException("频道 @$username 未开启网页预览",
                        "该频道只能在 Telegram App 内看；私有频道需二期账号授权。")
                TgParser.PageKind.UNKNOWN ->
                    throw YingzhouException("读取频道失败（HTTP $code）", "网络或 Telegram 限流，稍后重试；也可检查代理/网络。")
                TgParser.PageKind.OK -> Unit
            }
            TgParser.parsePage(html, username)
        }

    /** 播放前重取新直链（token 过期自动刷新）。返回 mediaUrl to thumb。 */
    suspend fun freshMedia(channel: String, postId: Long): Pair<String, String> =
        withContext(Dispatchers.IO) {
            val (code, html) = fetch("https://t.me/$channel/$postId?embed=1")
            val (media, thumb) = TgParser.parseEmbedMedia(html)
            if (media.isBlank()) throw YingzhouException(
                "这条消息取不到直链（HTTP $code）",
                "可能已删除、转为私有，或网页预览不支持该媒体；回频道列表换一条，或在 Telegram 打开原消息。")
            media to thumb
        }

    private fun fetch(url: String): Pair<Int, String> {
        val request = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            .build()
        return try {
            client.newCall(request).execute().use { resp ->
                resp.code to (resp.body?.string().orEmpty())
            }
        } catch (e: Exception) {
            throw YingzhouException("连不上 Telegram：${e.message.orEmpty().take(80)}",
                "检查网络/代理后重试。公开频道读取不需要登录。")
        }
    }

    companion object {
        const val UA = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
    }
}
