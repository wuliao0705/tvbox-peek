package dev.yingzhou.app.telegram

import android.content.Context
import dev.yingzhou.app.data.Episode
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.PlaybackConnection
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.player.PlaybackNavigation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * TG 播放交接：复用现有播放器（倍速/画中画/后台都在 PlaybackService）。
 * episode token 只存 "channel/postId"，不存带 token 的过期直链；
 * 每次解析（首播、换集、失败重试、历史恢复）都经 embed 重取新直链，天然自动刷新。
 */
object TgPlayback {
    private val repo = TgRepository()

    fun sourceId(channel: String) = "tg:$channel"

    suspend fun play(
        context: Context,
        channel: TgChannel,
        playable: List<TgMessage>,
        index: Int,
        resumeMs: Long = 0,
    ): PlaybackItem {
        require(playable.isNotEmpty() && index in playable.indices) { "没有可播放的媒体" }
        val current = playable[index]
        val data = resolveToken(sourceId(channel.username), current.token)
        val episodes = playable.map { Episode(it.title, it.token) }
        val group = PlayGroup("TG · ${channel.displayTitle}", episodes)
        val vod = Vod(
            vodId = current.postId.toString(), vodName = current.title,
            vodPic = current.thumb, vodRemarks = channel.displayTitle,
            typeName = "Telegram", vodPlayFrom = group.name,
        )
        val item = PlaybackItem(
            title = current.title, episodeName = current.title, data = data,
            sourceId = sourceId(channel.username), vodId = current.postId.toString(),
            groupIndex = 0, episodeIndex = index, episodeToken = current.token,
            resumeMs = resumeMs, vod = vod, groups = listOf(group),
            sourceExtend = "", sourceKey = "", pythonPath = "", sourceKind = "TG",
        )
        return accept(context, item)
    }

    /**
     * 机器人转发直链播放：直链含 bot token，只进播放器内存，
     * episodeToken/历史只存 chat/post 标识，绝不落 token。
     */
    suspend fun playDirect(context: Context, post: TgBotPost): PlaybackItem {
        require(post.playable) { "这条媒体取不到直链（可能超过 Bot API 20MB 上限）" }
        val group = PlayGroup("TG 私有 · ${post.chatTitle}",
            listOf(Episode(post.title, "bot/${post.chatId}/${post.postId}")))
        val vod = Vod(vodId = post.postId.toString(), vodName = post.title,
            vodRemarks = post.chatTitle, typeName = "Telegram", vodPlayFrom = group.name)
        return accept(context, PlaybackItem(
            title = post.title, episodeName = post.title,
            data = PlayerData(url = post.mediaUrl,
                header = mapOf("User-Agent" to TgRepository.UA)),
            sourceId = "tg-bot:${post.chatId}", vodId = post.postId.toString(),
            groupIndex = 0, episodeIndex = 0,
            episodeToken = "bot/${post.chatId}/${post.postId}",
            resumeMs = 0, vod = vod, groups = listOf(group),
            sourceExtend = "", sourceKey = "", pythonPath = "", sourceKind = "TG_BOT",
        ))
    }

    private suspend fun accept(context: Context, item: PlaybackItem): PlaybackItem =
        withContext(Dispatchers.Main.immediate) {
            val connection = PlaybackConnection(context)
            try {
                connection.bind()
                val service = withTimeout(8_000) { connection.service.filterNotNull().first() }
                currentCoroutineContext().ensureActive()
                check(!service.isStopped) { "播放服务已停止，请重试" }
                service.accept(item)
                val accepted = service.activeItem() ?: error("播放服务未接受媒体")
                PlaybackNavigation.requestActive()
                accepted
            } finally { connection.close() }
        }

    /** PlaybackSource kind=TG 入口：token=channel/postId，重取新直链。 */
    suspend fun resolveToken(sourceId: String, token: String): PlayerData {
        val channel = token.substringBefore('/', sourceId.removePrefix("tg:"))
        val postId = token.substringAfter('/', "").toLongOrNull()
            ?: throw dev.yingzhou.app.data.YingzhouException("TG 消息标识无效，请回频道列表重新点开")
        val (media, _) = repo.freshMedia(channel, postId)
        return PlayerData(url = media, header = mapOf("User-Agent" to TgRepository.UA))
    }

    /** 历史恢复：sourceId=tg:<channel>，vodId=postId；重取直链后单集播放。 */
    suspend fun restore(context: Context, sourceId: String, vodId: String, resumeMs: Long = 0): PlaybackItem {
        val channelName = sourceId.removePrefix("tg:")
        val postId = vodId.toLongOrNull()
            ?: throw dev.yingzhou.app.data.YingzhouException("TG 历史记录已失效，请回频道列表重新点开")
        val message = TgMessage(channelName, postId, TgMediaKind.VIDEO)
        return play(context, TgChannel(channelName), listOf(message), 0, resumeMs)
    }
}
