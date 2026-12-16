package dev.yingzhou.app.social

// 作者：无聊

/**
 * B站/抖音公开视频聚合（纯逻辑）。
 * 只解析公开链接与公开标识，不登录、不绕过平台限制；直链有时效，播放前重新取。
 */
enum class SocialPlatform { BILIBILI, DOUYIN }

sealed interface SocialRef {
    val platform: SocialPlatform
    data class BiliVideo(val bvid: String = "", val aid: Long = 0L) : SocialRef {
        override val platform get() = SocialPlatform.BILIBILI
    }
    data class BiliUp(val mid: Long) : SocialRef {
        override val platform get() = SocialPlatform.BILIBILI
    }
    data class DouyinVideo(val awemeId: String) : SocialRef {
        override val platform get() = SocialPlatform.DOUYIN
    }
    data class DouyinUser(val secUid: String) : SocialRef {
        override val platform get() = SocialPlatform.DOUYIN
    }
    data class ShortLink(override val platform: SocialPlatform, val url: String) : SocialRef
}

data class SocialSubscription(
    val platform: SocialPlatform,
    /** mid 或 sec_uid，订阅去重键。 */
    val ownerId: String,
    val name: String = "",
    val avatar: String = "",
    val lastSeenId: String = "",
    val lastCheckedAt: Long = 0L,
    val addedAt: Long = 0L,
) {
    val key: String get() = "${platform.name}:$ownerId"
}

data class SocialVideo(
    val platform: SocialPlatform,
    val id: String,
    val title: String = "",
    val cover: String = "",
    val durationSec: Int = 0,
    val publishedAt: Long = 0L,
    val ownerName: String = "",
)

object SocialLinkParser {
    private val BV_RE = Regex("""BV[0-9A-Za-z]{10}(?![0-9A-Za-z])""")
    private val BILI_SPACE_RE = Regex("""space\.bilibili\.com/(\d+)""")
    private val BILI_AV_RE = Regex("""(?:av|aid=)(\d{3,})""")
    private val DOUYIN_VIDEO_RE = Regex("""douyin\.com/video/(\d+)""")
    private val DOUYIN_USER_RE = Regex("""douyin\.com/user/([A-Za-z0-9_\-]+)""")
    private val DOUYIN_SHORT_RE = Regex("""https?://v\.douyin\.com/[A-Za-z0-9]+/?""")
    private val BILI_SHORT_RE = Regex("""https?://b23\.tv/[A-Za-z0-9]+""")

    /** 从分享文本解析公开视频/UP主/作者引用；短链需联网展开，单独返回 ShortLink。 */
    fun parse(text: String): SocialRef? {
        BV_RE.find(text)?.let { return SocialRef.BiliVideo(bvid = it.value) }
        BILI_SPACE_RE.find(text)?.let { m ->
            m.groupValues[1].toLongOrNull()?.takeIf { it > 0 }
                ?.let { return SocialRef.BiliUp(it) }
        }
        DOUYIN_VIDEO_RE.find(text)?.let { return SocialRef.DouyinVideo(it.groupValues[1]) }
        DOUYIN_USER_RE.find(text)?.let { return SocialRef.DouyinUser(it.groupValues[1]) }
        DOUYIN_SHORT_RE.find(text)?.let {
            return SocialRef.ShortLink(SocialPlatform.DOUYIN, it.value)
        }
        BILI_SHORT_RE.find(text)?.let {
            return SocialRef.ShortLink(SocialPlatform.BILIBILI, it.value)
        }
        if ("bilibili.com" in text) {
            BILI_AV_RE.find(text)?.let { m ->
                m.groupValues[1].toLongOrNull()?.takeIf { it > 0 }
                    ?.let { return SocialRef.BiliVideo(aid = it) }
            }
        }
        // 纯数字按 B站 mid 处理（用户手动输入 UP 主 ID）
        text.trim().toLongOrNull()?.takeIf { it > 0 }?.let { return SocialRef.BiliUp(it) }
        return null
    }

    /** B站公开接口地址（无需登录的公开数据；风控时上层明确提示）。 */
    fun biliUpVideosUrl(mid: Long, page: Int = 1, pageSize: Int = 30): String =
        "https://api.bilibili.com/x/space/arc/search?mid=$mid&pn=${page.coerceAtLeast(1)}" +
            "&ps=${pageSize.coerceIn(1, 50)}&order=pubdate"

    fun biliVideoViewUrl(ref: SocialRef.BiliVideo): String =
        if (ref.bvid.isNotBlank()) "https://api.bilibili.com/x/web-interface/view?bvid=${ref.bvid}"
        else "https://api.bilibili.com/x/web-interface/view?aid=${ref.aid}"

    /** 更新检测：最新一条 id 与上次记录不同即有更新（首次订阅不算更新）。 */
    fun hasUpdate(sub: SocialSubscription, latestId: String): Boolean =
        sub.lastSeenId.isNotBlank() && latestId.isNotBlank() && sub.lastSeenId != latestId
}
