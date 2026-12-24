package dev.yingzhou.app.convenience

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 统一入口总线（优化27-C）：桌面长按快捷、yingzhou:// 深链、应用内
 * 快捷（快捷导入识别到剧目口令等）都先投递到这里，导航根消费后
 * 落到真实页面。不新造页面：继续播放=最近一条真实历史续播（无历史
 * 落历史页并明示）、搜索=全局搜索页、阅读=阅读专区、直播=直播区块。
 */
object AppEntry {

    sealed interface Request {
        data object Continue : Request
        /** ep/pos 为分享深链携带的集号/进度坐标（0=未带），找源后定位用。 */
        data class Search(val keyword: String = "", val episode: Int = 0,
            val positionMs: Long = 0L) : Request
        data object Reading : Request
        data object Live : Request
        data object History : Request
        data object Favorites : Request
        data object Follow : Request
        /** 插件宿主 API：打开某条记录详情（resume=true 直达续播），
         *  导航根走 openRecorded 同一链路（恢复站源/文件夹判定）。 */
        data class Detail(val sourceId: String, val vodId: String,
            val resume: Boolean = false,
            /** py 书架继续阅读的章节坐标（-1=未带，走默认续播/目录首位）。 */
            val group: Int = -1, val episode: Int = -1) : Request
    }

    private val _pending = MutableStateFlow<Request?>(null)
    val pending = _pending.asStateFlow()

    fun request(request: Request) { _pending.value = request }
    fun consumed() { _pending.value = null }

    /**
     * 深链解析（纯逻辑可单测）：yingzhou://open/<动作>[?q=关键词]。
     * 未知动作返回 null（调用方明示无法识别，不静默当首页打开）。
     */
    fun parseDeepLink(scheme: String?, host: String?, path: String?, query: String?): Request? {
        if (scheme != "yingzhou" || host != "open") return null
        val action = path.orEmpty().trim('/').substringBefore('/').lowercase()
        val keyword = query.orEmpty().split('&').firstNotNullOfOrNull { pair ->
            val (k, v) = pair.split('=', limit = 2).let {
                it.firstOrNull().orEmpty() to it.getOrNull(1).orEmpty()
            }
            if (k == "q" || k == "keyword") {
                runCatching { java.net.URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
                    .trim().take(80).ifBlank { null }
            } else null
        }.orEmpty()
        fun param(name: String): String? = query.orEmpty().split('&')
            .firstNotNullOfOrNull { pair ->
                val (k, v) = pair.split('=', limit = 2).let {
                    it.firstOrNull().orEmpty() to it.getOrNull(1).orEmpty()
                }
                if (k == name) v else null
            }
        return when (action) {
            "continue" -> Request.Continue
            "search" -> Request.Search(keyword,
                episode = param("ep")?.toIntOrNull()?.takeIf { it in 1..10000 } ?: 0,
                positionMs = param("pos")?.toLongOrNull()
                    ?.takeIf { it in 1..(24L * 60 * 60 * 1000) } ?: 0L)
            "reading" -> Request.Reading
            "live" -> Request.Live
            "history" -> Request.History
            "favorites" -> Request.Favorites
            "follow" -> Request.Follow
            else -> null
        }
    }

    /** 是否是映舟深链（哪怕动作未知也要明示，而不是当普通打开）。 */
    fun isDeepLink(scheme: String?, host: String?): Boolean =
        scheme == "yingzhou" && host == "open"
}
