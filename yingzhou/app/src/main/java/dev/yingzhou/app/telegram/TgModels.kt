package dev.yingzhou.app.telegram

/**
 * Telegram 频道连接观看：一期公开频道免登录。
 *
 * 路线（2026-12-16 实测）：公开频道有服务端渲染的网页预览
 * https://t.me/s/<username>（每页 20 条，?before=<postId> 向前翻页，?q= 服务端搜索），
 * 消息块 data-post="channel/id"，视频为 telesco.pe mp4 直链（带 token、会过期），
 * 单条 https://t.me/<channel>/<id>?embed=1 可随时重取新直链。
 * 私有频道免 api_id 路径（不申请、不登录账号）：
 *  ① 邀请链接网页预览：t.me/+hash 页面 og 元信息可读频道名/简介/头像/成员数，
 *     识别保存并可跳 Telegram 打开（消息正文网页读不了，不冒充能读）。
 *  ② 自备机器人转发：BotFather 建机器人（免 api_id）→ 加为私有频道管理员 →
 *     Bot API getUpdates 收 channel_post 新帖，20MB 内媒体可直链播放。
 *  ③ 私有消息链接 t.me/c/<内部id>/<帖id> 识别保存、跳 Telegram 打开。
 * api_id/api_hash 账号授权只作可选兜底，不再是唯一入口。
 * 只借鉴公开预览协议与同类开源思路（telegram-me Apache-2.0、telegram-channel-viewer MIT），不抄代码。
 */

enum class TgMediaKind(val label: String) {
    VIDEO("视频"), PHOTO("图片"), AUDIO("音频"), VOICE("语音"),
    DOCUMENT("文件"), ROUND_VIDEO("圆视频"), TEXT("文字"), OTHER("其他"),
}

data class TgChannel(
    val username: String,
    val title: String = "",
    val description: String = "",
    val avatar: String = "",
    /** 订阅数原文（如 8.95M），页面没给则空，不编造。 */
    val subscribers: String = "",
    val addedAt: Long = 0,
) {
    val displayTitle: String get() = title.ifBlank { "@$username" }
    val pageUrl: String get() = "https://t.me/$username"
}

data class TgMessage(
    val channel: String,
    val postId: Long,
    val kind: TgMediaKind,
    /** 消息文字（已清洗），可作标题。 */
    val text: String = "",
    /** 视频/音频直链（带 token 会过期，播放前重取，不落盘）。 */
    val mediaUrl: String = "",
    val thumb: String = "",
    /** 时长原文（如 0:06 / 1:02:03），无则空。 */
    val duration: String = "",
    /** ISO 时间原文。 */
    val dateIso: String = "",
    val views: String = "",
    /** 相册内媒体数量（>1 表示一条消息多图/多视频，预览只给其一）。 */
    val mediaCount: Int = 1,
) {
    val token: String get() = "$channel/$postId"
    val postUrl: String get() = "https://t.me/$channel/$postId"
    val title: String get() {
        val line = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return when {
            line.isEmpty() -> "${kind.label} · #$postId"
            line.length > 80 -> line.take(80) + "…"
            else -> line
        }
    }
    val playable: Boolean get() = kind == TgMediaKind.VIDEO || kind == TgMediaKind.ROUND_VIDEO ||
        kind == TgMediaKind.AUDIO || kind == TgMediaKind.VOICE
}

/** 私有频道邀请链接预览（免登录可读的元信息）。 */
data class TgInvitePreview(
    val url: String, val title: String = "", val description: String = "",
    val avatar: String = "", val members: String = "",
)

data class TgPage(
    val channel: TgChannel?,
    val messages: List<TgMessage>,
    /** 下一页游标（更旧消息），null 表示没有更旧或页面未给。 */
    val beforeCursor: Long?,
)

/** 粘贴内容识别结果。 */
sealed interface TgLink {
    data class Channel(val username: String) : TgLink
    data class Post(val username: String, val postId: Long) : TgLink
    /** 私有频道邀请链接：可解析预览元信息，消息需机器人转发/跳 TG。 */
    data class Invite(val raw: String) : TgLink
    /** 私有频道单条消息 t.me/c/<内部id>/<帖id>：识别保存、跳 TG 打开。 */
    data class PrivatePost(val chatId: String, val postId: Long) : TgLink
    data class Invalid(val reason: String) : TgLink
}

object TgLinkParser {
    private val usernameRe = Regex("[A-Za-z][A-Za-z0-9_]{3,31}")
    private val reserved = setOf("s", "joinchat", "addstickers", "addemoji", "share", "proxy",
        "setlanguage", "iv", "login", "c", "a", "bg", "boost", "giftcode", "premium")

    /**
     * 识别：@username / username / t.me/username / t.me/s/username /
     * telegram.me/username / t.me/username/123（单条）/ t.me/+xxx、t.me/joinchat/xxx（邀请）。
     * 混在一段分享文字里也能抠出链接。
     */
    fun parse(input: String): TgLink {
        val text = input.trim()
        if (text.isEmpty()) return TgLink.Invalid("请输入频道链接或用户名")
        // tg:// 深链：resolve?domain= / join?invite=
        Regex("""tg://resolve\?domain=([A-Za-z][A-Za-z0-9_]{3,31})(?:&post=(\d+))?""")
            .find(text)?.let { m ->
                val post = m.groupValues[2].toLongOrNull()
                return if (post != null && post > 0) TgLink.Post(m.groupValues[1], post)
                    else TgLink.Channel(m.groupValues[1])
            }
        Regex("""tg://join\?invite=([\w-]+)""").find(text)?.let {
            return TgLink.Invite("https://t.me/+" + it.groupValues[1])
        }
        // 私有消息链接 t.me/c/<内部id>/<帖id>（c 是保留段，别当用户名）。
        Regex("""(?:https?://)?(?:t\.me|telegram\.me|telegram\.dog)/c/(\d+)/(\d+)""")
            .find(text)?.let { m ->
                return TgLink.PrivatePost(m.groupValues[1],
                    m.groupValues[2].toLongOrNull() ?: 0L)
            }
        // 邀请链接优先判别，避免把 +xxx 当用户名。
        Regex("""(?:https?://)?(?:t\.me|telegram\.me|telegram\.dog)/(\+[\w-]+|joinchat/[\w-]+)""")
            .find(text)?.let {
                val raw = it.value
                return TgLink.Invite(if (raw.startsWith("http")) raw else "https://$raw")
            }
        Regex("""(?:https?://)?(?:t\.me|telegram\.me|telegram\.dog)/(?:s/)?([A-Za-z][A-Za-z0-9_]{3,31})(?:/(\d+))?""")
            .find(text)?.let { m ->
                val name = m.groupValues[1]
                if (name.lowercase() in reserved) return TgLink.Invalid("这不是频道链接，请粘贴 t.me/频道名")
                val post = m.groupValues[2].toLongOrNull()
                return if (post != null && post > 0) TgLink.Post(name, post) else TgLink.Channel(name)
            }
        val bare = text.removePrefix("@").trim()
        if (usernameRe.matches(bare) && bare.lowercase() !in reserved) return TgLink.Channel(bare)
        return TgLink.Invalid("没认出频道：粘贴 t.me/频道名、@频道名，或单条消息链接")
    }

    fun isValidUsername(name: String): Boolean =
        usernameRe.matches(name) && name.lowercase() !in reserved
}
