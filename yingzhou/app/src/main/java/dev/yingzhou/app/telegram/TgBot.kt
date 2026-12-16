package dev.yingzhou.app.telegram

import dev.yingzhou.app.data.YingzhouException
import dev.yingzhou.app.data.stringBounded
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 私有频道免 api_id 路径：自备机器人转发。
 *
 * 用户在 @BotFather 建机器人（免申请 api_id/api_hash），把机器人加为私有
 * 频道管理员后，Bot API getUpdates 能收到 channel_post 新帖；媒体经
 * getFile 拿 file_path 拼直链（Bot API 下载上限 20MB，超限如实标注）。
 * 只收机器人加入之后的新帖，历史消息 Bot API 拿不到——不冒充全量。
 * token 加密存本机（TgAuthStore），直链含 token 只在内存播放、不落盘不进历史。
 */
data class TgBotPost(
    val chatId: Long,
    val chatTitle: String,
    val postId: Long,
    val kind: TgMediaKind,
    val text: String = "",
    /** 含 bot token 的直链：仅内存使用，禁止持久化/日志。 */
    val mediaUrl: String = "",
    val fileSize: Long = 0,
    val dateEpoch: Long = 0,
) {
    val title: String get() = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
        ?.take(80)?.ifBlank { null } ?: "${kind.label} · #$postId"
    val playable: Boolean get() = mediaUrl.isNotBlank() &&
        (kind == TgMediaKind.VIDEO || kind == TgMediaKind.ROUND_VIDEO ||
            kind == TgMediaKind.AUDIO || kind == TgMediaKind.VOICE)
    val overBotLimit: Boolean get() = fileSize > BOT_DOWNLOAD_LIMIT
    companion object { const val BOT_DOWNLOAD_LIMIT = 20L * 1024 * 1024 }
}

class TgBotRepository(
    private val client: OkHttpClient = dev.yingzhou.app.net.SharedHttp.builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
) {
    /** 校验 token 并返回机器人用户名（getMe）。 */
    suspend fun verify(token: String): String = withContext(Dispatchers.IO) {
        val result = call(token, "getMe")
        result.optString("username").ifBlank { "机器人" }
    }

    /** 拉机器人收到的频道新帖（最新在前）。offset 游标由调用方保存推进。 */
    suspend fun channelPosts(token: String, offset: Long = 0): Pair<List<TgBotPost>, Long> =
        withContext(Dispatchers.IO) {
            val query = "allowed_updates=%5B%22channel_post%22%5D&limit=50" +
                if (offset > 0) "&offset=$offset" else ""
            val arr = callArray(token, "getUpdates?$query")
            val posts = mutableListOf<TgBotPost>()
            var nextOffset = offset
            for (i in 0 until arr.length()) {
                val update = arr.optJSONObject(i) ?: continue
                nextOffset = maxOf(nextOffset, update.optLong("update_id") + 1)
                val post = update.optJSONObject("channel_post") ?: continue
                parsePost(token, post)?.let(posts::add)
            }
            posts.sortedByDescending { it.dateEpoch } to nextOffset
        }

    private fun parsePost(token: String, post: JSONObject): TgBotPost? {
        val chat = post.optJSONObject("chat") ?: return null
        val (kind, media) = when {
            post.has("video") -> TgMediaKind.VIDEO to post.optJSONObject("video")
            post.has("video_note") -> TgMediaKind.ROUND_VIDEO to post.optJSONObject("video_note")
            post.has("audio") -> TgMediaKind.AUDIO to post.optJSONObject("audio")
            post.has("voice") -> TgMediaKind.VOICE to post.optJSONObject("voice")
            post.has("photo") -> TgMediaKind.PHOTO to null
            post.has("document") -> TgMediaKind.DOCUMENT to post.optJSONObject("document")
            else -> TgMediaKind.TEXT to null
        }
        val fileId = media?.optString("file_id").orEmpty()
        val fileSize = media?.optLong("file_size") ?: 0L
        // 超 20MB Bot API 不给下载：不请求 getFile，列表里标注跳 TG 看。
        val url = if (fileId.isNotBlank() && fileSize in 1..TgBotPost.BOT_DOWNLOAD_LIMIT) {
            runCatching {
                val file = call(token, "getFile?file_id=$fileId")
                file.optString("file_path").takeIf { it.isNotBlank() }
                    ?.let { "https://api.telegram.org/file/bot$token/$it" }.orEmpty()
            }.getOrDefault("")
        } else ""
        return TgBotPost(
            chatId = chat.optLong("id"),
            chatTitle = chat.optString("title").ifBlank { "私有频道" },
            postId = post.optLong("message_id"),
            kind = kind,
            text = post.optString("caption").ifBlank { post.optString("text") },
            mediaUrl = url, fileSize = fileSize,
            dateEpoch = post.optLong("date"),
        )
    }

    private fun call(token: String, method: String): JSONObject {
        val root = request(token, method)
        return root.optJSONObject("result")
            ?: throw YingzhouException("机器人接口无结果", "确认机器人已加为频道管理员后重试。")
    }

    private fun callArray(token: String, method: String): org.json.JSONArray {
        val root = request(token, method)
        return root.optJSONArray("result") ?: org.json.JSONArray()
    }

    private fun request(token: String, method: String): JSONObject {
        val clean = token.trim()
        require(clean.matches(Regex("[0-9]+:[A-Za-z0-9_-]{20,}"))) {
            "机器人 token 格式不对（应为 123456:ABC-…，在 @BotFather 创建后复制）"
        }
        val req = Request.Builder()
            .url("https://api.telegram.org/bot$clean/$method")
            .header("User-Agent", TgRepository.UA).build()
        return client.newCall(req).execute().use { resp ->
            val body = resp.body.stringBounded(4 * 1024 * 1024)
            val root = runCatching { JSONObject(body) }.getOrNull()
            if (!resp.isSuccessful || root?.optBoolean("ok") != true) {
                // 错误信息不带 token；401 多半 token 错/被重置，409 是别处在轮询。
                throw YingzhouException(
                    "机器人接口失败（HTTP ${resp.code}）",
                    when (resp.code) {
                        401 -> "token 无效或已被 BotFather 重置，重新复制填入。"
                        409 -> "该机器人在别处被轮询占用，停掉另一处再试。"
                        else -> root?.optString("description").orEmpty()
                            .ifBlank { "检查代理/VPN 是否放行映舟后重试。" }
                    })
            }
            root
        }
    }
}
